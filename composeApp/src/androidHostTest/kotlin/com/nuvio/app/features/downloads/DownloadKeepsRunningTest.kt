package com.nuvio.app.features.downloads

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * A download whose worker is already running when a profile is opened, as happens when the app starts
 * again after it was closed in the middle of a download. Background work isn't set up here, so scheduling
 * does nothing, which is also what it does while the worker of a download is still running.
 */
class DownloadKeepsRunningTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = HlsTestServer()
    private val video = HlsTestVideo(seed = 1)
    private val item get() = DownloadsRepository.uiState.value.items.single()
    private val requestedSegments get() = server.requests.filter { "seg" in it }

    @Before
    fun start() {
        val context = TestContext(folder.root)
        DownloadsStorage.initialize(context)
        DownloadsPlatformDownloader.initialize(context)
        DownloadsRepository.onProfileChanged()
        server.start()
    }

    @After
    fun stop() {
        DownloadsRepository.clearLocalState()
        server.stop()
    }

    @Test
    fun `opening a profile does not leave a running download in the queue`() {
        val id = startAndStallAtTheSecondSegment()

        DownloadsRepository.onProfileChanged()
        assertEquals(DownloadStatus.Queued, item.status)
        server.recover()

        assertEquals(DownloadStatus.Downloading, DownloadsRepository.keepRunningForWorker(id))
        waitUntil { DownloadsRepository.keepRunningForWorker(id) == DownloadStatus.Completed }
        assertContentEquals(video.bytes, File(folder.root, "downloads/${item.fileName}").readBytes())
    }

    @Test
    fun `a paused download stays paused`() {
        val id = startAndStallAtTheSecondSegment()

        DownloadsRepository.pauseDownload(id)
        DownloadsRepository.onProfileChanged()
        server.recover()
        server.clearLog()

        assertEquals(DownloadStatus.Paused, DownloadsRepository.keepRunningForWorker(id))
        runBlocking { delay(200) }
        assertEquals(emptyList(), requestedSegments)
    }

    private fun startAndStallAtTheSecondSegment(): String {
        val path = video.publish(server, "/a")
        server.fault = { if ("seg1" in it) HlsTestServer.stalled(video.segments[1]) else null }
        DownloadsRepository.enqueueFromStream(
            contentType = "series",
            videoId = "show:1:1",
            parentMetaId = "show",
            parentMetaType = "series",
            title = "Show",
            logo = null,
            poster = null,
            background = null,
            seasonNumber = 1,
            episodeNumber = 1,
            episodeTitle = null,
            episodeThumbnail = null,
            stream = StreamItem(name = "Test", url = server.url(path), addonName = "Test", addonId = "test"),
        )
        DownloadsRepository.runDownloadForWorker(item.id)
        waitUntil { requestedSegments.any { "seg1" in it } }
        return item.id
    }

    private fun waitUntil(condition: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!condition()) delay(20) }
    }
}

/** Just enough of a phone for the downloads: a files folder and saved text. */
private class TestContext(private val root: File) : ContextWrapper(null) {
    private val saved = mutableMapOf<String, String?>()

    private val editor: SharedPreferences.Editor = fake { method, args ->
        if (method == "putString") saved[args[0] as String] = args[1] as String?
        if (method == "putString") editor() else null
    }
    private val preferences: SharedPreferences = fake { method, args ->
        when (method) {
            "getString" -> saved[args[0]] ?: args[1]
            "edit" -> editor
            else -> error("Not needed by the downloads: $method")
        }
    }

    private fun editor() = editor

    override fun getApplicationContext(): Context = this

    override fun getFilesDir(): File = root

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
}

private inline fun <reified T> fake(crossinline answer: (method: String, args: Array<Any?>) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        answer(method.name, args ?: emptyArray())
    } as T
