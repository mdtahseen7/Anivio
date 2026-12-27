package com.nuvio.app.features.downloads

import android.app.Application
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.URI
import java.net.URLEncoder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * The download queue as the background worker runs it, also when a profile is opened in the middle of it,
 * as happens when the app starts again after it was closed. Without a worker nothing starts, and planning
 * one does nothing here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadKeepsRunningTest {
    private val server = HlsTestServer()
    private val video = HlsTestVideo(seed = 1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val items get() = DownloadsRepository.uiState.value.items
    private val item get() = items.single()
    private val requestedSegments get() = server.requests.filter { "seg" in it }

    @Before
    fun start() {
        val context = RuntimeEnvironment.getApplication()
        DownloadsStorage.initialize(context)
        DownloadsPlatformDownloader.initialize(context)
        DownloadsRepository.onProfileChanged()
        server.start()
    }

    @After
    fun stop() {
        scope.cancel()
        DownloadsRepository.clearLocalState()
        server.stop()
    }

    @Test
    fun `opening a profile does not leave a running download in the queue`() {
        val work = startAndStallAtTheSecondSegment()

        DownloadsRepository.onProfileChanged()
        server.recover()

        assertEquals(DownloadQueueResult.Done, runBlocking { withTimeout(20_000) { work.await() } })
        assertEquals(DownloadStatus.Completed, item.status)
        assertContentEquals(video.bytes, File(URI(item.localFileUri)).readBytes())
    }

    @Test
    fun `a paused download stays paused`() {
        startAndStallAtTheSecondSegment()

        DownloadsRepository.pauseDownload(item.id)
        DownloadsRepository.onProfileChanged()
        server.recover()
        server.clearLog()

        assertEquals(DownloadStatus.Paused, item.status)
        runBlocking { delay(200) }
        assertEquals(emptyList(), requestedSegments)
    }

    @Test
    fun `a season downloads three at a time and in order`() {
        repeat(5) { add(episode = it + 1, path = video.publish(server, "/e${it + 1}")) }
        server.fault = { if ("seg1.ts" in it) HlsTestServer.stalled(video.segments[1]) else null }
        val work = work()

        waitUntil { requestedSegments.count { "seg1.ts" in it } == 3 }
        assertEquals(listOf(1, 2, 3), items.filter { it.status == DownloadStatus.Downloading }.mapNotNull { it.episodeNumber }.sorted())
        assertEquals(listOf(4, 5), items.filter { it.status == DownloadStatus.Queued }.mapNotNull { it.episodeNumber }.sorted())

        // A free place goes to the next one.
        DownloadsRepository.pauseDownload(items.first { it.episodeNumber == 2 }.id)
        waitUntil { items.first { it.episodeNumber == 4 }.status == DownloadStatus.Downloading }

        server.recover()
        DownloadsRepository.onProfileChanged()
        assertEquals(DownloadQueueResult.Done, runBlocking { withTimeout(20_000) { work.await() } })
        assertEquals(4, items.count { it.status == DownloadStatus.Completed })
        assertEquals(DownloadStatus.Paused, items.first { it.episodeNumber == 2 }.status)
    }

    @Test
    fun `nothing starts without the background worker`() {
        add(episode = 1, path = video.publish(server, "/a"))

        runBlocking { delay(200) }

        assertEquals(DownloadStatus.Queued, item.status)
        assertEquals(emptyList(), server.requests)
    }

    @Test
    fun `an expired link is replaced and the download carries on`() {
        val search = DownloadLinkRenewer.search
        try {
            val dub = HlsTestVideo(seed = 2)
            val fresh = video.publish(server, "/fresh")
            add(episode = 1, path = video.publish(server, "/old"))
            server.fault = { if ("/old/seg9" in it) HlsTestServer.status(403) else null }
            DownloadLinkRenewer.search = { _, _ ->
                listOf(
                    stream(dub.publish(server, "/dub")),
                    stream(video.publish(server, "/low")).copy(description = "480p"),
                    stream(fresh),
                )
            }

            assertEquals(DownloadQueueResult.Done, runBlocking { withTimeout(20_000) { work().await() } })

            assertEquals(DownloadStatus.Completed, item.status)
            assertEquals(server.url(fresh), item.sourceUrl)
            assertContentEquals(video.bytes, File(URI(item.localFileUri)).readBytes())
            assertEquals(emptyList(), requestedSegments.filter { "/low/" in it || "/fresh/seg3.ts" in it || "/dub/seg12.ts" in it })
        } finally {
            DownloadLinkRenewer.search = search
        }
    }

    @Test
    fun `without the same source the download keeps its link and its progress`() {
        val search = DownloadLinkRenewer.search
        try {
            val old = video.publish(server, "/old")
            add(episode = 1, path = old)
            server.fault = { if ("/old/seg9" in it) HlsTestServer.status(403) else null }
            DownloadLinkRenewer.search = { _, _ -> listOf(stream(HlsTestVideo(seed = 2).publish(server, "/dub")), stream("/x.m3u8")) }

            assertEquals(DownloadQueueResult.Done, runBlocking { withTimeout(20_000) { work().await() } })

            assertEquals(DownloadStatus.Failed, item.status)
            assertEquals(server.url(old), item.sourceUrl)
            assertEquals(video.segments.take(9).sumOf { it.size }.toLong(), item.downloadedBytes)
        } finally {
            DownloadLinkRenewer.search = search
        }
    }

    @Test
    fun `a playlist behind a proxy link is downloaded as the whole video`() {
        val proxied = publishBehindProxy(video)
        add(episode = 1, path = proxied)

        assertEquals(DownloadQueueResult.Done, runBlocking { withTimeout(20_000) { work().await() } })

        assertEquals(DownloadStatus.Completed, item.status)
        assertContentEquals(video.bytes, File(URI(item.localFileUri)).readBytes())
    }

    @Test
    fun `a download that was stopped carries on behind a proxy link that does not name the playlist`() {
        val proxied = publishBehindProxy(video, link = "/watch/1")
        server.fault = { if ("seg9.ts" in it) HlsTestServer.stalled(video.segments[9]) else null }
        add(episode = 1, path = proxied)
        val work = work()
        waitUntil { item.downloadedBytes > 0L && requestedSegments.any { "seg9.ts" in it } }
        DownloadsRepository.pauseDownload(item.id)
        server.recover()
        server.clearLog()

        DownloadsRepository.resumeDownload(item.id)
        assertEquals(DownloadQueueResult.Done, runBlocking { withTimeout(20_000) { work.await(); work().await() } })

        assertContentEquals(video.bytes, File(URI(item.localFileUri)).readBytes())
        assertEquals(emptyList(), requestedSegments.filter { "seg1.ts" in it })
    }

    @Test
    fun `an answer that is not a video fails and leaves no file`() {
        listOf("<!DOCTYPE html><html></html>", "{\"error\":\"Forbidden\"}", "Forbidden", "").forEachIndexed { index, answer ->
            server.files["/play/$index"] = answer.encodeToByteArray()
            add(episode = index + 1, path = "/play/$index")
        }

        assertEquals(DownloadQueueResult.Done, runBlocking { withTimeout(20_000) { work().await() } })

        assertEquals(List(4) { DownloadStatus.Failed }, items.map { it.status })
        assertEquals(List(4) { null }, items.map { DownloadsPlatformDownloader.resolveLocalFileUri(null, it.fileName) })
    }

    @Test
    fun `a playlist that was saved as an episode is offered for download again`() = withOwnPublicFolder {
        add(episode = 1, path = publishBehindProxy(video))
        runBlocking { withTimeout(20_000) { work().await() } }
        waitUntil { PublicDownloadsFolder.contains(item.localFileUri) }
        val saved = File(URI(item.localFileUri))
        saved.writeText("#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n")

        DownloadsRepository.refreshMissingFiles()
        waitUntil { item.id in DownloadsRepository.uiState.value.missingIds }
        assertEquals(false, saved.exists())

        DownloadsRepository.downloadMissingAgain(item.id) {}
        waitUntil { item.status == DownloadStatus.Queued }
        runBlocking { withTimeout(20_000) { work().await() } }
        waitUntil { PublicDownloadsFolder.contains(item.localFileUri) }
        assertContentEquals(video.bytes, File(URI(item.localFileUri)).readBytes())
    }

    /** The folder is set up once per process, for the files of whichever test came first. */
    private fun withOwnPublicFolder(test: () -> Unit) {
        val files = PublicDownloadsFolder::class.java.getDeclaredField("files").apply { isAccessible = true }
        val shared = files.get(PublicDownloadsFolder)
        files.set(PublicDownloadsFolder, null)
        PublicDownloadsFolder.initialize(RuntimeEnvironment.getApplication())
        try {
            test()
        } finally {
            files.set(PublicDownloadsFolder, shared)
        }
    }

    /** Publishes [video] the way a proxy does: every link in its playlist leads through the proxy again. */
    private fun publishBehindProxy(video: HlsTestVideo, link: String? = null): String {
        fun proxied(path: String) = "/proxy?url=" + URLEncoder.encode("https://cdn.example$path", "UTF-8") + "&raw=1"

        val origin = video.publish(server, "/origin")
        val playlist = server.files.getValue(origin).decodeToString().lines().joinToString("\n") { line ->
            if (line.isEmpty() || line.startsWith("#")) return@joinToString line
            proxied("/origin/$line").also { server.files[it] = server.files.getValue("/origin/$line") }
        }
        return (link ?: proxied(origin)).also { server.files[it] = playlist.encodeToByteArray() }
    }

    private fun stream(path: String) =
        StreamItem(name = "Test", description = "1080p", url = server.url(path), addonName = "Test", addonId = "test")

    private fun startAndStallAtTheSecondSegment(): Deferred<DownloadQueueResult> {
        val path = video.publish(server, "/a")
        server.fault = { if ("seg1" in it) HlsTestServer.stalled(video.segments[1]) else null }
        add(episode = 1, path = path)
        return work().also { waitUntil { requestedSegments.any { "seg1" in it } } }
    }

    private fun work() = scope.async { DownloadsRepository.workThroughQueue() }

    private fun add(episode: Int, path: String) {
        DownloadsRepository.enqueueFromStream(
            contentType = "series",
            videoId = "show:1:$episode",
            parentMetaId = "show",
            parentMetaType = "series",
            title = "Show",
            logo = null,
            poster = null,
            background = null,
            seasonNumber = 1,
            episodeNumber = episode,
            episodeTitle = null,
            episodeThumbnail = null,
            stream = stream(path),
        )
        // The queue goes by the time that each was added.
        Thread.sleep(2)
    }

    private fun waitUntil(condition: () -> Boolean) = runBlocking {
        withTimeout(20_000) { while (!condition()) delay(20) }
    }
}
