package com.nuvio.app.features.downloads

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.TsExtractor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.EOFException
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Downloads small real streams, made with ffmpeg, whose sound comes as two streams of its own, and reads
 * the result the way the player does. The audio segments are longer than the video's on purpose.
 */
// Robolectric because Media3 needs android.util collections here.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HlsSeparateAudioTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = HlsTestServer()
    private val finished get() = File(folder.root, FILE_NAME)
    private val files get() = AndroidHlsDownloadFiles(folder.root, FILE_NAME)

    @Before
    fun start() {
        server.start()
        listOf("ts", "fmp4").forEach { kind ->
            File("src/androidHostTest/resources/hls-separate-audio/$kind").listFiles()!!
                .forEach { server.files["/$kind/${it.name}"] = it.readBytes() }
        }
        publishBareAudio()
    }

    @After
    fun stop() = server.stop()

    @Test
    fun `every language is in the finished file`() = forEachKind { kind ->
        download(kind)

        val tracks = Playback(finished.readBytes()).play()
        assertEquals(setOf("video", "ja", "en"), tracks.keys)
        assertEquals(108, tracks.getValue("video").size)
        listOf("ja", "en").forEach { language ->
            val times = tracks.getValue(language)
            assertEquals(423, times.size, "$kind: every audio frame of $language is there once")
            assertTrue(times.zipWithNext().all { (a, b) -> abs(b - a - AUDIO_FRAME_US) < 100 }, "$kind: without gaps")
            assertTrue(abs(times.first() - tracks.getValue("video").first()) < 200_000, "$kind: in step with the video")
        }
    }

    @Test
    fun `the sound is there right after a jump`() = forEachKind { kind ->
        download(kind)
        val playback = Playback(finished.readBytes())

        assertTrue(abs(playback.durationUs - 9_000_000) < 200_000, "$kind lasts ${playback.durationUs}")
        for (seconds in 1..8) {
            val tracks = playback.play(fromUs = seconds * 1_000_000L)
            val videoStart = tracks.getValue("video").first()
            listOf("ja", "en").forEach { language ->
                val gap = tracks.getValue(language).first() - videoStart
                assertTrue(gap < 150_000, "$kind: $language starts $gap us late after a jump to $seconds s")
            }
        }
    }

    @Test
    fun `the app can be killed at any write and still end up with the same file`() = forEachKind { kind ->
        download(kind)
        val expected = finished.readBytes()
        var writes = 0

        do {
            writes++
            folder.root.listFiles()!!.forEach(File::delete)
            val killed = runCatching { download(kind, StoppingFiles(files, writes)) }.exceptionOrNull()
            if (killed != null && killed !is Stopped) throw killed
            download(kind)
            assertContentEquals(expected, finished.readBytes(), "$kind stopped at write $writes")
        } while (killed != null)
        assertTrue(writes > 10)
    }

    @Test
    fun `only what is missing is fetched after a drop`() {
        server.dropWhen { "/v3" in it }
        assertFailsWith<DownloadFailure.ConnectionLost> { download("ts") }
        server.recover()
        server.clearLog()

        download("ts")

        assertEquals(emptyList(), server.requests.filter { "/v0" in it || "/v1" in it || "a1-1.ts" in it })
    }

    @Test
    fun `a broken language does not cost the others`() {
        server.files.remove("/ts/a2.m3u8")

        download("ts")

        assertEquals(setOf("video", "ja"), Playback(finished.readBytes()).play().keys)
    }

    @Test
    fun `a video is never saved without its sound`() {
        server.files.remove("/ts/a1.m3u8")
        server.files.remove("/ts/a2.m3u8")
        assertFailsWith<DownloadFailure.LinkExpired> { download("ts") }

        server.files["/ts/master.m3u8"] =
            server.files.getValue("/ts/master.m3u8").decodeToString().replace("\"a", "\"/fmp4/a").encodeToByteArray()
        assertFailsWith<DownloadFailure.SeparateAudio> { download("ts") }
    }

    /** The same audio without a container, as some streams have it. */
    private fun publishBareAudio() {
        val ts = server.files.filterKeys { it.startsWith("/ts/") }
        ts.forEach { (path, bytes) -> server.files[path.replace("/ts/", "/aac/")] = bytes }
        ts.filterKeys { Regex("/a\\d-\\d\\.ts") in it }.forEach { (path, bytes) ->
            val (time, frames) = bareAudio(bytes)
            val owner = "com.apple.streaming.transportStreamTimestamp".encodeToByteArray() + 0
            val tag = owner + ByteArray(8) { (time ushr (56 - 8 * it)).toByte() }
            val id3 = "ID3".encodeToByteArray() + byteArrayOf(4, 0, 0, 0, 0, 0, (tag.size + 10).toByte()) +
                "PRIV".encodeToByteArray() + byteArrayOf(0, 0, 0, tag.size.toByte(), 0, 0) + tag
            server.files[path.replace("/ts/", "/aac/")] = id3 + frames
        }
    }

    private fun bareAudio(ts: ByteArray): Pair<Long, ByteArray> {
        var time = -1L
        var frames = ByteArray(0)
        for (start in ts.indices step 188) {
            if (ts.u16(start + 1) and 0x1FFF != 0x100) continue
            var payload = start + 4 + if (ts.u8(start + 3) and 0x20 != 0) 1 + ts.u8(start + 4) else 0
            if (ts.u8(start + 1) and 0x40 != 0) {
                val pts = payload + 9
                if (time < 0) {
                    time = ((ts.u8(pts) shr 1 and 7).toLong() shl 30) or ((ts.u16(pts + 1) shr 1).toLong() shl 15) or
                        (ts.u16(pts + 3) shr 1).toLong()
                }
                payload += 9 + ts.u8(payload + 8)
            }
            frames += ts.copyOfRange(payload, start + 188)
        }
        return time to frames
    }

    private fun forEachKind(check: (String) -> Unit) = listOf("ts", "aac", "fmp4").forEach { kind ->
        folder.root.listFiles()!!.forEach(File::delete)
        check(kind)
    }

    private fun download(kind: String, files: HlsDownloadFiles = this.files) = runBlocking {
        DownloadsHlsPipeline.run(
            playlistUrl = server.url("/$kind/master.m3u8"),
            headers = emptyMap(),
            files = files,
            onProgress = { _, _ -> },
            retry = HlsRetryPolicy(connectionDelaysMs = listOf(1, 1), refusedDelaysMs = listOf(1)),
        )
        System.getenv("KEEP_JOINED_VIDEOS")?.let { finished.copyTo(File(it, "$kind.mp4"), overwrite = true) }
    }

    private companion object {
        const val FILE_NAME = "Show S01E01.mp4"
        const val AUDIO_FRAME_US = 21_333L
    }
}

private class Stopped : Error()

private class StoppingFiles(private val files: HlsDownloadFiles, private val stopAt: Int) : HlsDownloadFiles by files {
    private var count = 0

    override fun writePartial(offset: Long, bytes: ByteArray) = write { files.writePartial(offset, bytes) }

    override fun patchPartial(offset: Long, bytes: ByteArray) = write { files.patchPartial(offset, bytes) }

    override fun writeRecord(text: String) = write { files.writeRecord(text) }

    override fun finish() = write { files.finish() }

    private fun write(whole: () -> Unit) {
        whole()
        if (++count == stopAt) throw Stopped()
    }
}

/** Reads a file with the player's own readers and notes the time of every sample by track. */
private class Playback(private val bytes: ByteArray) {
    private val tracks = LinkedHashMap<Int, Track>()
    private lateinit var seekMap: SeekMap
    private val extractor: Extractor =
        listOf(FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED), TsExtractor(SubtitleParser.Factory.UNSUPPORTED))
            .first { it.sniff(input(0)) }

    val durationUs: Long get() = seekMap.durationUs

    init {
        extractor.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(id) { Track() }
            override fun endTracks() = Unit
            override fun seekMap(seekMap: SeekMap) {
                this@Playback.seekMap = seekMap
            }
        })
        read(0)
    }

    fun play(fromUs: Long = 0): Map<String, List<Long>> {
        tracks.values.forEach { it.times.clear() }
        assertTrue(fromUs == 0L || seekMap.isSeekable)
        val point = seekMap.getSeekPoints(fromUs).first
        extractor.seek(point.position, fromUs)
        read(point.position)
        return tracks.values.associate { track ->
            val format = track.format!!
            (if (format.sampleMimeType!!.startsWith("video")) "video" else format.language!!) to track.times.sorted()
        }
    }

    private fun read(from: Long) {
        var input = input(from)
        val holder = PositionHolder()
        while (true) {
            when (extractor.read(input, holder)) {
                Extractor.RESULT_END_OF_INPUT -> return
                Extractor.RESULT_SEEK -> input = input(holder.position)
            }
        }
    }

    private fun input(from: Long): DefaultExtractorInput {
        var position = from.toInt()
        val reader = DataReader { buffer, offset, length ->
            if (length == 0) return@DataReader 0
            if (position >= bytes.size) return@DataReader C.RESULT_END_OF_INPUT
            val count = minOf(length, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            count
        }
        return DefaultExtractorInput(reader, from, bytes.size.toLong())
    }

    private class Track : TrackOutput {
        var format: Format? = null
        val times = mutableListOf<Long>()

        override fun format(format: Format) {
            this.format = format
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val read = input.read(ByteArray(length), 0, length)
            if (read == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw EOFException()
            return read
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            times += timeUs
        }
    }
}
