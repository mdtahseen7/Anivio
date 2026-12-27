package com.nuvio.app.features.downloads

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HlsDownloadResumeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = HlsTestServer()
    private val video = HlsTestVideo(seed = 1)
    private val progress = mutableListOf<Pair<Long, Long?>>()

    private val finished get() = File(folder.root, FILE_NAME)
    private val partial get() = File(folder.root, "$FILE_NAME.part")
    private val record get() = File(folder.root, "$FILE_NAME.part.json")
    private val files get() = AndroidHlsDownloadFiles(folder.root, FILE_NAME)

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.stop()

    @Test
    fun `an uninterrupted download is the segments in order`() {
        download(video.publish(server, "/a"))

        assertFinished(video)
        assertEquals(video.segments.size + 1, server.requests.size)
        assertFalse(partial.exists())
    }

    @Test
    fun `a short drop is waited out without failing`() {
        val path = video.publish(server, "/a")
        val attempts = ConcurrentHashMap<String, Int>()
        server.dropWhen { it != path && attempts.merge(it, 1, Int::plus)!! <= 3 }

        download(path)

        assertFinished(video)
    }

    @Test
    fun `a server that is overloaded for a moment is waited out`() {
        val path = video.publish(server, "/a")
        val attempts = ConcurrentHashMap<String, Int>()
        server.fault = {
            when (attempts.merge(it, 1, Int::plus)) {
                1 -> HlsTestServer.status(503)
                2 -> HlsTestServer.status(429)
                else -> null
            }
        }

        download(path)

        assertFinished(video)
    }

    @Test
    fun `a segment cut off halfway is fetched again`() {
        val path = video.publish(server, "/a")
        val attempts = ConcurrentHashMap<String, Int>()
        server.fault = {
            if (it != path && attempts.merge(it, 1, Int::plus) == 1) {
                HlsTestServer.halfOf(server.files.getValue(it))
            } else {
                null
            }
        }

        download(path)

        assertFinished(video)
    }

    @Test
    fun `after a long drop it carries on from the last finished segment`() {
        val path = video.publish(server, "/a")
        failAtSegment(path, 9)

        assertContentEquals(video.segments.take(9).reduce(ByteArray::plus), partial.readBytes())
        val savedBytes = partial.length()

        server.recover()
        server.clearLog()
        progress.clear()
        download(path)

        assertFinished(video)
        // Only the last saved segment is fetched again, to check that it is still the same video.
        assertEquals((8..19).map { "/a/seg$it.ts" }, segmentRequests())
        assertEquals(savedBytes, progress.first().first)
        assertEquals(progress.map { it.first }.sorted(), progress.map { it.first })
        val shares = progress.map { (saved, total) -> saved.toDouble() / total!! }
        assertTrue(shares.zipWithNext().all { (before, after) -> after >= before - 0.001 }, "the progress never goes back")
        assertEquals(1.0, shares.last(), 0.001)
    }

    @Test
    fun `it can be interrupted many times`() {
        val path = video.publish(server, "/a")
        (1..19 step 2).forEach { failAtSegment(path, it) }
        server.recover()

        download(path)

        assertFinished(video)
    }

    @Test
    fun `the connection dropping again while resuming keeps what was saved`() {
        val path = video.publish(server, "/a")
        failAtSegment(path, 9)
        val saved = partial.readBytes()

        server.dropWhen { it != path }
        assertFailsWith<DownloadFailure.ConnectionLost> { download(path) }
        assertContentEquals(saved, partial.readBytes())
        server.dropWhen { true }
        assertFailsWith<DownloadFailure.ConnectionLost> { download(path) }
        assertContentEquals(saved, partial.readBytes())

        server.recover()
        download(path)
        assertFinished(video)
    }

    @Test
    fun `pausing stops at once and resuming carries on`() {
        val path = video.publish(server, "/a")
        server.fault = { if (it == "/a/seg10.ts") HlsTestServer.stalled(video.segments[10]) else null }

        runBlocking {
            val job = launch(Dispatchers.IO) { run(path) }
            while (partial.length() < video.segments.take(10).sumOf { it.size }) delay(5)
            // The request itself is stuck for 30 seconds; pausing must not wait for it.
            withTimeout(5_000) { job.cancelAndJoin() }
        }
        assertFalse(finished.exists(), "a paused download is never finished off")
        assertEquals(video.segments.take(10).sumOf { it.size }.toLong(), partial.length())

        server.recover()
        server.clearLog()
        download(path)

        assertFinished(video)
        assertEquals((9..19).map { "/a/seg$it.ts" }, segmentRequests())
    }

    @Test
    fun `the app can be killed at any write and still end up with the same file`() {
        val video = HlsTestVideo(seed = 1, segmentCount = 8, initialization = Random(10).nextBytes(300))
        val path = video.publish(server, "/a")
        val writes = CountingFiles(files).also { runBlocking { run(path, it) } }.count
        assertFinished(video)

        for (writeToKill in 1..writes) {
            for (moment in KillMoment.entries) {
                folder.root.listFiles()!!.forEach(File::delete)
                assertFailsWith<Killed>("$moment at write $writeToKill") {
                    runBlocking { run(path, KilledFiles(folder.root, files, writeToKill, moment)) }
                }
                download(path)
                assertFinished(video)
            }
        }
    }

    @Test
    fun `the app can be killed again and again`() {
        val path = video.publish(server, "/a")
        repeat(6) { seed ->
            folder.root.listFiles()!!.forEach(File::delete)
            val random = Random(seed)
            while (!finished.exists()) {
                val killer = KilledFiles(folder.root, files, 1 + random.nextInt(12), KillMoment.entries.random(random))
                runCatching { runBlocking { run(path, killer) } }
                    .exceptionOrNull()?.let { if (it !is Killed) throw it }
            }
            assertFinished(video)
        }
    }

    @Test
    fun `a finished file is recognised when the app was closed before that was noted`() {
        val path = video.publish(server, "/a")
        download(path)
        server.clearLog()

        download(path)

        assertFinished(video)
        assertEquals(emptyList(), server.requests)
    }

    @Test
    fun `a damaged record starts over`() {
        val path = video.publish(server, "/a")
        failAtSegment(path, 9)
        server.recover()
        record.writeText("""{"version":1,"savedSeg""")

        download(path)

        assertFinished(video)
    }

    @Test
    fun `a partial file that lost data starts over`() {
        val path = video.publish(server, "/a")
        failAtSegment(path, 9)
        server.recover()
        partial.writeBytes(partial.readBytes().dropLast(1).toByteArray())
        download(path)
        assertFinished(video)

        folder.root.listFiles()!!.forEach(File::delete)
        failAtSegment(path, 9)
        server.recover()
        partial.writeBytes(partial.readBytes().also { it[it.size - 5]++ })
        download(path)
        assertFinished(video)
    }

    @Test
    fun `a partial file from an older app version starts over`() {
        val path = video.publish(server, "/a")
        partial.writeBytes(video.segments.take(5).reduce(ByteArray::plus))

        download(path)

        assertFinished(video)
    }

    @Test
    fun `an expired link keeps what was saved`() {
        val path = video.publish(server, "/a")
        failAtSegment(path, 9)
        val saved = partial.readBytes()

        server.fault = { HlsTestServer.status(403) }
        val failure = assertFailsWith<DownloadFailure.LinkExpired> { download(path) }

        assertEquals(DownloadFailureReason.Link, failure.downloadFailureReason)
        assertContentEquals(saved, partial.readBytes())
        server.recover()
        download(path)
        assertFinished(video)
    }

    @Test
    fun `a link that expires during the download keeps the finished segments`() {
        val path = video.publish(server, "/a")
        server.fault = { if (it == "/a/seg9.ts") HlsTestServer.status(410) else null }

        assertFailsWith<DownloadFailure.LinkExpired> { download(path) }

        assertEquals(video.segments.take(9).sumOf { it.size }.toLong(), partial.length())
    }

    @Test
    fun `a web page is never saved as a segment`() {
        val path = video.publish(server, "/a")
        server.fault = {
            if (it == "/a/seg9.ts") MockResponse().setBody("\n<!DOCTYPE html><html>Expired</html>") else null
        }

        assertFailsWith<DownloadFailure.LinkExpired> { download(path) }

        assertEquals(video.segments.take(9).sumOf { it.size }.toLong(), partial.length())
    }

    @Test
    fun `a refreshed link for the same video carries on`() {
        failAtSegment(video.publish(server, "/a", query = "?token=old"), 9)
        server.recover()
        server.clearLog()

        download(video.publish(server, "/other-host", query = "?token=new"))

        assertFinished(video)
        // The first and the last saved segment are checked, because the links changed.
        assertEquals(
            (listOf(0) + (8..19)).map { "/other-host/seg$it.ts?token=new" },
            segmentRequests(),
        )
    }

    @Test
    fun `another version of the video starts over`() {
        failAtSegment(video.publish(server, "/a"), 9)
        server.recover()
        val otherQuality = HlsTestVideo(seed = 2)

        download(otherQuality.publish(server, "/b"))

        assertFinished(otherQuality)
    }

    @Test
    fun `a video with only the last saved segment in common starts over`() {
        failAtSegment(video.publish(server, "/a"), 9)
        server.recover()
        val other = HlsTestVideo(seed = 2)
        val path = other.publish(server, "/b")
        server.files["/b/seg8.ts"] = video.segments[8]

        download(path)

        assertContentEquals(
            (other.segments.take(8) + video.segments[8] + other.segments.drop(9)).reduce(ByteArray::plus),
            finished.readBytes(),
        )
    }

    @Test
    fun `a playlist that is cut differently starts over`() {
        failAtSegment(video.publish(server, "/a"), 9)
        server.recover()
        val longer = HlsTestVideo(seed = 1, segmentCount = 21)
        download(longer.publish(server, "/a"))
        assertFinished(longer)

        folder.root.listFiles()!!.forEach(File::delete)
        failAtSegment(video.publish(server, "/a"), 9)
        server.recover()
        val otherDurations = HlsTestVideo(seed = 1, durations = List(20) { if (it == 15) "3.5" else "4.0" })
        download(otherDurations.publish(server, "/a"))
        assertFinished(otherDurations)
    }

    @Test
    fun `it stays with the quality it started when a better one appears`() {
        publishMaster(1_000 to video.publish(server, "/low"), 2_000 to video.publish(server, "/medium"))
        failAtSegment("/master.m3u8", 9)
        server.recover()
        server.clearLog()
        publishMaster(
            1_000 to video.publish(server, "/low"),
            2_000 to video.publish(server, "/medium"),
            5_000 to HlsTestVideo(seed = 5).publish(server, "/high"),
        )

        download("/master.m3u8")

        assertFinished(video)
        assertTrue(segmentRequests().all { it.startsWith("/medium/") })
    }

    @Test
    fun `it starts over when the quality it started is gone`() {
        val low = HlsTestVideo(seed = 3)
        publishMaster(1_000 to low.publish(server, "/low"), 2_000 to video.publish(server, "/medium"))
        failAtSegment("/master.m3u8", 9)
        server.recover()
        publishMaster(1_000 to "/low/index.m3u8")

        download("/master.m3u8")

        assertFinished(low)
    }

    @Test
    fun `encrypted segments resume with and without a written IV`() {
        listOf(null, Random(9).nextBytes(16)).forEachIndexed { index, iv ->
            folder.root.listFiles()!!.forEach(File::delete)
            val encrypted = HlsTestVideo(seed = 4, key = Random(8).nextBytes(16), explicitIv = iv)
            val path = encrypted.publish(server, "/enc$index")
            failAtSegment(path, 9)
            server.recover()

            download(path)

            assertFinished(encrypted)
        }
    }

    @Test
    fun `an expired key keeps what was saved`() {
        val encrypted = HlsTestVideo(seed = 4, key = Random(8).nextBytes(16))
        val path = encrypted.publish(server, "/a")
        failAtSegment(path, 9)
        server.fault = { if ("key.bin" in it) HlsTestServer.status(403) else null }

        assertFailsWith<DownloadFailure.LinkExpired> { download(path) }

        assertEquals(encrypted.segments.take(9).sumOf { it.size }.toLong(), partial.length())
        server.recover()
        download(path)
        assertFinished(encrypted)
    }

    @Test
    fun `a new key for the same video carries on`() {
        val encrypted = HlsTestVideo(seed = 4, key = Random(8).nextBytes(16))
        failAtSegment(encrypted.publish(server, "/a"), 9)
        server.recover()
        server.clearLog()

        download(encrypted.publish(server, "/b", publishedKey = Random(80).nextBytes(16)))

        assertFinished(encrypted)
        assertEquals(13, segmentRequests().size)
    }

    @Test
    fun `an init segment is kept once and checked`() {
        val fragmented = HlsTestVideo(seed = 6, initialization = Random(60).nextBytes(700))
        val path = fragmented.publish(server, "/a")
        failAtSegment(path, 0)
        assertEquals(700, partial.length())
        failAtSegment(path, 9)
        server.recover()
        download(path)
        assertFinished(fragmented)

        folder.root.listFiles()!!.forEach(File::delete)
        failAtSegment(path, 9)
        server.recover()
        val otherInit = HlsTestVideo(seed = 6, initialization = Random(61).nextBytes(700))
        download(otherInit.publish(server, "/a"))
        assertFinished(otherInit)
    }

    @Test
    fun `segments that are parts of one file are not repeated`() {
        val ranged = HlsTestVideo(seed = 7, initialization = Random(70).nextBytes(500))
        val path = ranged.publishAsRanges(server, "/a")
        var allowed = 10
        server.dropWhen { it != path && synchronized(server) { --allowed < 0 } }
        assertFailsWith<DownloadFailure.ConnectionLost> { download(path) }
        assertTrue(partial.length() in 500 until ranged.bytes.size)

        server.recover()
        download(path)
        assertFinished(ranged)
    }

    @Test
    fun `a server that ignores byte ranges still gives the right parts`() {
        val ranged = HlsTestVideo(seed = 7)
        val path = ranged.publishAsRanges(server, "/a")
        server.fault = { if (it == path) null else MockResponse().setBody(okio.Buffer().write(ranged.bytes)) }

        download(path)

        assertFinished(ranged)
    }

    @Test
    fun `full storage keeps the finished segments`() {
        val path = video.publish(server, "/a")
        val full = object : HlsDownloadFiles by files {
            override fun writePartial(offset: Long, bytes: ByteArray) {
                if (offset < 25_000) return files.writePartial(offset, bytes)
                partial.appendBytes(bytes.copyOf(bytes.size / 2))
                throw DownloadStorageFullException()
            }
        }

        val failure = assertFailsWith<DownloadFailure.StorageFull> { runBlocking { run(path, full) } }
        assertEquals(DownloadFailureReason.User, failure.downloadFailureReason)

        server.clearLog()
        download(path)
        assertFinished(video)
        assertTrue(segmentRequests().size < video.segments.size)
    }

    @Test
    fun `deleting leaves no files behind`() {
        val path = video.publish(server, "/a")
        failAtSegment(path, 9)
        File(folder.root, "$FILE_NAME.part.json.tmp").writeText("half")

        assertTrue(files.discard())

        assertEquals(emptyList(), folder.root.list()!!.toList())
    }

    @Test
    fun `unsupported streams say so and are not retried`() {
        server.files["/a.m3u8"] =
            "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"k\"\n#EXTINF:4,\nseg.ts\n".encodeToByteArray()

        val failure = assertFailsWith<DownloadFailure.Unsupported> { download("/a.m3u8") }

        assertEquals(DownloadFailureReason.User, failure.downloadFailureReason)
    }

    private suspend fun run(path: String, files: HlsDownloadFiles = this.files) =
        DownloadsHlsPipeline.run(
            playlistUrl = server.url(path),
            headers = emptyMap(),
            files = files,
            onProgress = { downloaded, total -> synchronized(progress) { progress += downloaded to total } },
            retry = HlsRetryPolicy(connectionDelaysMs = listOf(1, 1, 1, 1, 1), refusedDelaysMs = listOf(1, 1)),
        )

    private fun download(path: String) = runBlocking { run(path) }

    private fun failAtSegment(path: String, index: Int) {
        server.dropWhen { "/seg$index.ts" in it }
        assertFailsWith<DownloadFailure.ConnectionLost> { download(path) }
    }

    private fun publishMaster(vararg variants: Pair<Int, String>) {
        server.files["/master.m3u8"] = buildString {
            appendLine("#EXTM3U")
            variants.forEach { (bandwidth, path) ->
                appendLine("#EXT-X-STREAM-INF:BANDWIDTH=$bandwidth")
                appendLine(path)
            }
        }.encodeToByteArray()
    }

    private fun segmentRequests(): List<String> = server.requests
        .filter { "/seg" in it }
        .sortedBy { it.substringAfter("/seg").substringBefore(".ts").toInt() }

    private fun assertFinished(expected: HlsTestVideo) = assertContentEquals(expected.bytes, finished.readBytes())

    private companion object {
        const val FILE_NAME = "Show S01E01.mp4"
    }
}

private class Killed : Error()

private enum class KillMoment { Before, Halfway, After }

private class CountingFiles(private val files: HlsDownloadFiles) : HlsDownloadFiles by files {
    var count = 0

    override fun writePartial(offset: Long, bytes: ByteArray) = files.writePartial(offset, bytes).also { count++ }

    override fun writeRecord(text: String) = files.writeRecord(text).also { count++ }

    override fun finish() = files.finish().also { count++ }
}

/** Stops the download at one write, the way a killed app would: before it, halfway through it or after it. */
private class KilledFiles(
    private val directory: File,
    private val files: HlsDownloadFiles,
    private val writeToKill: Int,
    private val moment: KillMoment,
) : HlsDownloadFiles by files {
    private var count = 0

    override fun writePartial(offset: Long, bytes: ByteArray) = write(
        halfway = { files.writePartial(offset, bytes.copyOf(bytes.size / 2)) },
        whole = { files.writePartial(offset, bytes) },
    )

    override fun writeRecord(text: String) = write(
        halfway = { File(directory, "Show S01E01.mp4.part.json.tmp").writeText(text.take(text.length / 2)) },
        whole = { files.writeRecord(text) },
    )

    // Renaming happens in one step, so there is no halfway.
    override fun finish() = write(halfway = {}, whole = { files.finish() })

    private fun write(halfway: () -> Unit, whole: () -> Unit) {
        if (++count != writeToKill) return whole()
        when (moment) {
            KillMoment.Before -> Unit
            KillMoment.Halfway -> halfway()
            KillMoment.After -> whole()
        }
        throw Killed()
    }
}
