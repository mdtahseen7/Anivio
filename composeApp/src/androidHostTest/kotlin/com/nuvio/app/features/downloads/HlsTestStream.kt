package com.nuvio.app.features.downloads

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/** Serves files from memory and can misbehave like a real connection does. */
internal class HlsTestServer {
    private val server = MockWebServer()
    val files = mutableMapOf<String, ByteArray>()

    /** Decides per request what goes wrong. Null serves the file as usual. */
    @Volatile
    var fault: (path: String) -> MockResponse? = { null }
    private val log = CopyOnWriteArrayList<String>()

    val requests: List<String> get() = log.toList()

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                log += path
                fault(path)?.let { return it }
                val body = files[path] ?: return MockResponse().setResponseCode(404)
                val range = request.getHeader("Range")?.removePrefix("bytes=")?.split('-')?.map(String::toInt)
                    ?: return MockResponse().setBody(Buffer().write(body))
                return MockResponse().setResponseCode(206)
                    .setBody(Buffer().write(body.copyOfRange(range[0], minOf(range[1] + 1, body.size))))
            }
        }
        server.start()
    }

    fun stop() = server.shutdown()

    fun url(path: String): String = server.url(path).toString()

    fun clearLog() = log.clear()

    /** The connection is gone for every path that matches. */
    fun dropWhen(matches: (String) -> Boolean) {
        fault = { path ->
            if (matches(path)) MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) else null
        }
    }

    fun recover() {
        fault = { null }
    }

    companion object {
        fun status(code: Int): MockResponse = MockResponse().setResponseCode(code)

        /** The connection breaks after about half of [body]. */
        fun halfOf(body: ByteArray): MockResponse = MockResponse()
            .setBody(Buffer().write(body))
            .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)

        fun stalled(body: ByteArray): MockResponse = MockResponse()
            .setBody(Buffer().write(body))
            .setBodyDelay(30, TimeUnit.SECONDS)
    }
}

/** One version of a video: the plain bytes of its segments and how they are published. */
internal class HlsTestVideo(
    seed: Int,
    segmentCount: Int = 20,
    val durations: List<String> = List(segmentCount) { "4.0" },
    private val initialization: ByteArray? = null,
    private val key: ByteArray? = null,
    private val explicitIv: ByteArray? = null,
) {
    val segments: List<ByteArray> = Random(seed).let { random ->
        List(segmentCount) { random.nextBytes(2_000 + random.nextInt(3_000)) }
    }
    val bytes: ByteArray =
        (listOfNotNull(initialization) + segments).fold(ByteArray(0)) { all, part -> all + part }

    /** Puts the video on [server] under [folder] and returns the path of its playlist. */
    fun publish(server: HlsTestServer, folder: String, query: String = "", publishedKey: ByteArray? = key): String {
        val playlist = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-TARGETDURATION:6")
            appendLine("#EXT-X-MEDIA-SEQUENCE:7")
            if (publishedKey != null) {
                append("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin$query\"")
                explicitIv?.let { append(",IV=0x").append(it.joinToString("") { byte -> "%02x".format(byte) }) }
                appendLine()
                server.files["$folder/key.bin$query"] = publishedKey
            }
            if (initialization != null) {
                appendLine("#EXT-X-MAP:URI=\"init.mp4$query\"")
                server.files["$folder/init.mp4$query"] = initialization
            }
            segments.forEachIndexed { index, segment ->
                appendLine("#EXTINF:${durations[index]},")
                appendLine("seg$index.ts$query")
                server.files["$folder/seg$index.ts$query"] =
                    if (publishedKey == null) segment else encrypt(segment, publishedKey, explicitIv ?: sequenceIv(7L + index))
            }
            appendLine("#EXT-X-ENDLIST")
        }
        val path = "$folder/index.m3u8$query"
        server.files[path] = playlist.encodeToByteArray()
        return path
    }

    /** Publishes the whole video as one file, with a byte range for each segment. */
    fun publishAsRanges(server: HlsTestServer, folder: String): String {
        val initLength = initialization?.size ?: 0
        val playlist = buildString {
            appendLine("#EXTM3U")
            if (initialization != null) appendLine("#EXT-X-MAP:URI=\"video.mp4\",BYTERANGE=\"$initLength@0\"")
            segments.forEachIndexed { index, segment ->
                appendLine("#EXTINF:4.0,")
                // Only the first range names its offset; the others continue from it.
                appendLine("#EXT-X-BYTERANGE:${segment.size}" + if (index == 0) "@$initLength" else "")
                appendLine("video.mp4")
            }
            appendLine("#EXT-X-ENDLIST")
        }
        server.files["$folder/video.mp4"] = bytes
        server.files["$folder/index.m3u8"] = playlist.encodeToByteArray()
        return "$folder/index.m3u8"
    }

    private fun encrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray =
        Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(data)
        }

    private fun sequenceIv(sequence: Long): ByteArray =
        ByteArray(8) + ByteArray(8) { index -> (sequence shr (8 * (7 - index))).toByte() }
}
