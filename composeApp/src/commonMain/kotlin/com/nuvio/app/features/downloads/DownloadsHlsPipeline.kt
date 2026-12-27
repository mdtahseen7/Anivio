package com.nuvio.app.features.downloads

import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Default request headers used when the stream does not provide its own. Many providers
 * reject requests without a browser-like User-Agent (the playback path does the same).
 */
internal val DownloadDefaultRequestHeaders: Map<String, String> = mapOf(
    "User-Agent" to
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
)

internal fun Map<String, String>.withDefaultDownloadHeaders(): Map<String, String> {
    val hasUserAgent = keys.any { it.equals("User-Agent", ignoreCase = true) }
    return if (hasUserAgent) this else DownloadDefaultRequestHeaders + this
}

internal fun String.isHlsPlaylistUrl(): Boolean {
    val withoutQuery = substringBefore('?').substringBefore('#').lowercase()
    return withoutQuery.endsWith(".m3u8")
}

internal fun mergeDownloadHeaders(vararg layers: Map<String, String>?): Map<String, String> =
    layers
        .filterNotNull()
        .fold(mutableMapOf<String, String>()) { acc, layer ->
            layer.forEach { (key, value) ->
                val normalizedKey = key.trim()
                if (normalizedKey.isBlank() || value.isBlank()) return@forEach
                // Later layers win, but never let a generic default overwrite a real UA.
                acc[normalizedKey] = value.trim()
            }
            acc
        }
        .withDefaultDownloadHeaders()

/** How long a download waits for a dropped connection, and how often it asks again about a refused link. */
internal class HlsRetryPolicy(
    /** Waits between attempts while the connection is down or the server is overloaded. */
    val connectionDelaysMs: List<Long> = listOf(500, 1_000, 2_000, 4_000, 8_000, 15_000, 15_000, 15_000, 15_000, 15_000),
    /** Waits between attempts when the server answers, but refuses or sends something unusable. */
    val refusedDelaysMs: List<Long> = listOf(300, 600),
)

/** A part of a file, from `#EXT-X-BYTERANGE`. */
internal data class HlsByteRange(val offset: Long, val length: Long)

/** The server answered, but not with a usable piece of the video. */
private class UnusableResponseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Downloads an HLS playlist (and all of its segments) into one file.
 * Supports master playlists (picks the highest-bandwidth variant), media initialization
 * segments ([EXT-X-MAP]) and relative/absolute segment URIs. AES-128 encrypted playlists are
 * decrypted on the fly (key fetched from the EXT-X-KEY URI, IV explicit or derived from the
 * media sequence); SAMPLE-AES is rejected since it can only be undone inside the codec pipeline.
 *
 * When the sound comes as streams of its own, every language is joined into the same file, so the
 * download stays one file that any player can open.
 *
 * Every finished segment is recorded, so a later run carries on after the last one. It only does so
 * when the playlist still describes the same video and the server still sends the same bytes for what
 * was saved. Otherwise it starts over, because joining two different versions gives a broken file.
 */
internal object DownloadsHlsPipeline {

    private const val MAX_PLAYLIST_BYTES = 4L * 1024L * 1024L
    private const val MAX_SEGMENTS = 20_000

    /** How many segments to fetch concurrently. Bounded so memory stays modest while hiding latency. */
    private const val SEGMENT_CONCURRENCY = 6

    /** How many segments all downloads together fetch at once, so that several don't overload a server. */
    private const val TOTAL_CONCURRENCY = 12
    private const val MAX_AUDIO_TRACKS = 8

    private val requests = Semaphore(TOTAL_CONCURRENCY)

    /**
     * Returns once [files] holds the finished video. Throws a [DownloadFailure] when it can't get
     * there; what was saved so far stays, and the next run continues from it.
     *
     * With [onlySameVideo], a link that turns out to be another video than the saved part fails as
     * [DownloadFailure.OtherVideo] instead of starting over.
     */
    suspend fun run(
        playlistUrl: String,
        headers: Map<String, String>,
        files: HlsDownloadFiles,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        retry: HlsRetryPolicy = HlsRetryPolicy(),
        onlySameVideo: Boolean = false,
    ) {
        if (files.wasFinished()) return

        var record = files.loadRecord()
        if (record?.complete != true) {
            try {
                val source = openSource(playlistUrl, headers, record?.variantBandwidth, retry)
                if (record != null && !source.stillMatches(record)) {
                    if (onlySameVideo) throw DownloadFailure.OtherVideo()
                    files.discard()
                    record = null
                    onProgress(0L, null)
                }
                record = source.downloadRemaining(record, files, onProgress)
            } catch (error: HlsMuxException) {
                throw DownloadFailure.SeparateAudio(error)
            } catch (error: IndexOutOfBoundsException) {
                // Only the joining looks inside the segments, and one that is broken points outside itself.
                throw DownloadFailure.SeparateAudio(error)
            }
        }

        currentCoroutineContext().ensureActive()
        check(record.savedBytes > 0L) { "Empty response body" }
        record.separateAudio?.index?.let { files.completeIndex(it, end = record.savedBytes) }
        files.finish()
    }

    /** True when the app was closed right after the video was finished, before that was noted. */
    private fun HlsDownloadFiles.wasFinished(): Boolean {
        val record = readRecord()?.let(HlsDownloadRecord::decode) ?: return false
        return record.complete && partialLength() == 0L && finishedLength() == record.savedBytes
    }

    private suspend fun openSource(
        playlistUrl: String,
        headers: Map<String, String>,
        savedVariantBandwidth: Long?,
        retry: HlsRetryPolicy,
    ): HlsSource {
        val body = fetchPlaylist(playlistUrl, headers, retry)
        val variant = if (body.contains("#EXT-X-STREAM-INF")) {
            val variants = parseMasterPlaylist(body)
            variants.firstOrNull { it.bandwidth == savedVariantBandwidth }
                ?: variants.maxByOrNull { it.bandwidth }
                ?: throw DownloadFailure.Unsupported("Master playlist contains no variants")
        } else {
            null
        }
        val mediaPlaylistUrl = variant?.let { resolveSegmentUri(playlistUrl, it.uri) } ?: playlistUrl
        val mediaBody = if (variant == null) body else fetchPlaylist(mediaPlaylistUrl, headers, retry)
        val video = openStream(mediaPlaylistUrl, mediaBody, headers, retry)
        val audio = variant?.let { openAudio(body, it, playlistUrl, mediaPlaylistUrl, headers, retry) }.orEmpty()
        return HlsSource(video, audio, variant?.bandwidth)
    }

    private fun openStream(url: String, body: String, headers: Map<String, String>, retry: HlsRetryPolicy): HlsStream {
        val playlist = parseMediaPlaylist(body)
            ?: throw DownloadFailure.Unsupported("Unsupported HLS playlist format")

        if (playlist.sampleAesEncrypted) {
            throw DownloadFailure.Unsupported("Sample-AES encrypted HLS streams cannot be downloaded")
        }
        if (playlist.segments.isEmpty()) {
            throw DownloadFailure.Unsupported("HLS playlist contains no segments")
        }
        if (playlist.segments.size > MAX_SEGMENTS) {
            throw DownloadFailure.Unsupported("HLS playlist has too many segments to download")
        }
        return HlsStream(url, playlist, headers, retry)
    }

    /** The audio tracks that go with [variant] as streams of their own. A broken one is left out if another works. */
    private suspend fun openAudio(
        masterBody: String,
        variant: MasterPlaylistVariant,
        masterUrl: String,
        videoUrl: String,
        headers: Map<String, String>,
        retry: HlsRetryPolicy,
    ): List<SeparateAudio> {
        val tracks = mutableListOf<SeparateAudio>()
        var failure: DownloadFailure? = null
        parseAudioRenditions(masterBody, variant.audioGroup)
            .map { it.copy(uri = resolveSegmentUri(masterUrl, it.uri)) }
            .distinctBy { it.uri }
            .filterNot { it.uri == videoUrl }
            .take(MAX_AUDIO_TRACKS)
            .forEach { rendition ->
                try {
                    val body = fetchPlaylist(rendition.uri, headers, retry)
                    tracks += SeparateAudio(rendition.language, openStream(rendition.uri, body, headers, retry))
                } catch (error: DownloadFailure) {
                    if (error is DownloadFailure.ConnectionLost) throw error
                    failure = error
                }
            }
        if (tracks.isEmpty()) failure?.let { throw it }
        return tracks
    }

    private suspend fun fetchPlaylist(
        url: String,
        headers: Map<String, String>,
        retry: HlsRetryPolicy,
    ): String = withRetry(retry) {
        httpDownloadText(url = url, headers = headers, maxBytes = MAX_PLAYLIST_BYTES).also { body ->
            if (!body.contains("#EXTM3U")) {
                throw UnusableResponseException("Downloaded playlist is not a valid M3U8 document")
            }
        }
    }

    private class SeparateAudio(val language: String?, val stream: HlsStream)

    /** One opened media playlist, and how to get its pieces. */
    private class HlsStream(
        private val playlistUrl: String,
        val playlist: MediaPlaylist,
        private val headers: Map<String, String>,
        private val retry: HlsRetryPolicy,
    ) {
        val segments = playlist.segments
        val links = (listOfNotNull(playlist.initializationUri) + segments.map { it.uri }).map { resolveSegmentUri(playlistUrl, it) }

        // Fetched AES-128 keys by their URI, so a playlist that reuses one key fetches it once.
        private val keys = mutableMapOf<String, ByteArray>()
        private val keysLock = Mutex()

        // The init segment is not encrypted even in an AES-128 playlist, so it is used as-is.
        suspend fun fetchInitialization(): ByteArray =
            fetchVideoBytes(checkNotNull(playlist.initializationUri), playlist.initializationRange)

        suspend fun fetchSegment(segment: MediaSegment): ByteArray {
            val encryption = segment.encryption ?: return fetchVideoBytes(segment.uri, segment.range)
            val key = keyFor(encryption.keyUri)
            return fetchVideoBytes(segment.uri, segment.range) { raw ->
                hlsAes128CbcDecrypt(raw, key, encryption.iv)
            }
        }

        private suspend fun fetchVideoBytes(
            uri: String,
            range: HlsByteRange?,
            decrypt: (ByteArray) -> ByteArray = { it },
        ): ByteArray = withRetry(retry) {
            val url = resolveSegmentUri(playlistUrl, uri)
            val raw = requests.withPermit {
                if (range == null) {
                    httpDownloadBytes(url = url, headers = headers)
                } else {
                    httpDownloadRange(url = url, headers = headers, range = range).also {
                        if (it.size.toLong() != range.length) {
                            throw UnusableResponseException("The server ignored the byte range of a segment")
                        }
                    }
                }
            }
            if (raw.isEmpty()) throw UnusableResponseException("The server sent an empty segment")
            if (raw.looksLikeWebPage()) throw UnusableResponseException("The server sent a web page instead of a segment")
            try {
                decrypt(raw)
            } catch (error: Exception) {
                throw UnusableResponseException("A segment could not be decrypted", error)
            }
        }

        private suspend fun keyFor(keyUri: String): ByteArray = keysLock.withLock {
            keys.getOrPut(keyUri) {
                withRetry(retry) {
                    httpDownloadBytes(url = resolveSegmentUri(playlistUrl, keyUri), headers = headers).also {
                        if (it.size != 16) throw UnusableResponseException("Unexpected AES-128 key length ${it.size}")
                    }
                }
            }
        }
    }

    /** A video and the audio tracks to join it with, if they are separate. */
    private class HlsSource(
        private val video: HlsStream,
        private val audio: List<SeparateAudio>,
        private val variantBandwidth: Long?,
    ) {
        private val segments = video.segments
        private val structureHash = sha256Hex(
            (listOf(video) + audio.map { it.stream })
                .joinToString("\naudio\n") { it.playlist.structure() }
                .encodeToByteArray(),
        )
        private val linksHash = sha256Hex(
            (video.links + audio.flatMap { it.stream.links }).joinToString("\n").encodeToByteArray(),
        )

        private var audioReaders: List<HlsAudioReader<*>> = emptyList()
        private var savedMuxer: HlsAudioMuxer? = null

        /**
         * Whether [record] was saved from this same video. The playlist has to look the same, and the
         * last saved segment has to come back identical. With new links, the first one has to as well.
         * The hashes are of the decrypted bytes, so this also shows that the key still works.
         */
        suspend fun stillMatches(record: HlsDownloadRecord): Boolean {
            if (record.structureHash != structureHash) return false
            val muxer = muxer(record)
            if (record.initialization != null) {
                val initialization = if (muxer == null) video.fetchInitialization() else muxer.header
                if (initialization == null || record.initialization.sha256 != sha256Hex(initialization)) return false
            }
            val last = record.lastSegment ?: return true
            if (sha256Hex(video.fetchSegment(segments[record.savedSegments - 1])) != last.segmentSha256) return false
            return record.linksHash == linksHash ||
                record.savedSegments == 1 ||
                sha256Hex(video.fetchSegment(segments.first())) == record.firstSegment?.segmentSha256
        }

        suspend fun downloadRemaining(
            saved: HlsDownloadRecord?,
            files: HlsDownloadFiles,
            onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        ): HlsDownloadRecord {
            var record = saved?.copy(linksHash = linksHash, variantBandwidth = variantBandwidth)
                ?: HlsDownloadRecord(
                    structureHash = structureHash,
                    linksHash = linksHash,
                    variantBandwidth = variantBandwidth,
                )
            if (saved != null) onProgress(record.savedBytes, record.estimatedTotalBytes)
            val muxer = muxer(saved)

            fun save(bytes: ByteArray, next: HlsDownloadRecord) {
                try {
                    files.writePartial(record.savedBytes, bytes)
                    files.writeRecord(next.encode())
                } catch (error: DownloadStorageFullException) {
                    throw DownloadFailure.StorageFull(error)
                }
                record = next
                onProgress(record.savedBytes, record.estimatedTotalBytes)
            }

            fun HlsDownloadRecord.withAudio() = if (muxer == null) this else copy(
                separateAudio = HlsDownloadRecord.SavedAudio(muxer.cursors, (muxer as? HlsFmp4Muxer)?.index),
            )

            val initialization = if (muxer == null) {
                if (video.playlist.initializationUri == null || record.initialization != null) null else video.fetchInitialization()
            } else {
                muxer.header?.takeIf { record.initialization == null }
            }
            if (initialization != null) {
                val reserved = muxer?.reserved
                currentCoroutineContext().ensureActive()
                save(
                    bytes = if (reserved == null) initialization else initialization + reserved,
                    next = record.plusInitialization(initialization, reserved).withAudio(),
                )
            }

            // Fetch in bounded-concurrency windows, but save strictly in playlist order. A window that
            // fails halfway keeps the segments before the failed one.
            segments.indices.drop(record.savedSegments).chunked(SEGMENT_CONCURRENCY).forEach { window ->
                supervisorScope {
                    val pending = window.map { index -> async { video.fetchSegment(segments[index]) } }
                    val windowEnd = segments[window.last()].endSeconds
                    audioReaders.forEachIndexed { track, reader ->
                        reader.prefetch(this, audio[track].stream.segments.count { it.startSeconds < windowEnd })
                    }
                    pending.forEachIndexed { position, segment ->
                        val source = segment.await()
                        val bytes = muxer?.mux(window[position], source, record.savedBytes) ?: source
                        ensureActive()
                        save(bytes, record.plusSegment(bytes, segments.size, source).withAudio())
                    }
                }
            }
            return record
        }

        /** What joins the audio to the video, ready to carry on after [saved]. Null when nothing has to be joined. */
        private suspend fun muxer(saved: HlsDownloadRecord?): HlsAudioMuxer? {
            if (audio.isEmpty()) return null
            savedMuxer?.let { if (saved != null) return it }
            val cursors = saved?.separateAudio?.cursors
            val languages = audio.map { it.language }
            val fetch: suspend (Int, Int) -> ByteArray = { track, segment ->
                audio[track].stream.run { fetchSegment(segments[segment]) }
            }
            val streams = listOf(video) + audio.map { it.stream }
            var discontinuities = streams.map { it.playlist.discontinuities() }
            // Without the same marks in every playlist, only the times can tell what belongs together.
            if (discontinuities.distinctBy { it.last() }.size > 1) discontinuities = discontinuities.map { list -> list.map { 0 } }

            val isFragmentedMp4 = streams.map { it.playlist.initializationUri != null }.distinct()
            val (muxer, readers) = when (isFragmentedMp4.singleOrNull()) {
                true -> HlsFmp4Muxer.create(
                    videoInitialization = video.fetchInitialization(),
                    audioInitializations = audio.map { it.stream.fetchInitialization() },
                    cursors = cursors,
                    languages = languages,
                    videoDiscontinuities = discontinuities.first(),
                    audioDiscontinuities = discontinuities.drop(1),
                    fetch = fetch,
                )
                false -> HlsTsMuxer.create(
                    cursors = cursors,
                    languages = languages,
                    videoDiscontinuities = discontinuities.first(),
                    audioDiscontinuities = discontinuities.drop(1),
                    firstSegments = audio.indices.map { fetch(it, 0) },
                    fetch = fetch,
                )
                null -> throw HlsMuxException("The video and the audio have different formats")
            }
            savedMuxer = muxer
            audioReaders = readers
            return muxer
        }
    }

    /** Runs [request] until it works, waiting as [policy] says, and turns the last error into a [DownloadFailure]. */
    private suspend fun <T> withRetry(policy: HlsRetryPolicy, request: suspend () -> T): T {
        var connectionErrors = 0
        var refusals = 0
        while (true) {
            val wait = try {
                return request()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: DownloadFailure) {
                throw error
            } catch (error: Exception) {
                // A cancelled request can surface as an ordinary network error.
                currentCoroutineContext().ensureActive()
                if (error.isRefusal()) {
                    policy.refusedDelaysMs.getOrNull(refusals++) ?: throw DownloadFailure.LinkExpired(error)
                } else {
                    policy.connectionDelaysMs.getOrNull(connectionErrors++) ?: throw DownloadFailure.ConnectionLost(error)
                }
            }
            delay(wait)
        }
    }

    /** True when the server answered and asking for longer won't help. */
    private fun Exception.isRefusal(): Boolean = when (this) {
        is DownloadHttpException -> statusCode.isRefusedDownloadStatus
        is UnusableResponseException -> true
        // A malformed link or an oversized playlist.
        is IllegalArgumentException, is IllegalStateException -> true
        else -> false
    }

    private fun ByteArray.looksLikeWebPage(): Boolean {
        val start = copyOf(minOf(size, 64)).decodeToString().trimStart().lowercase()
        return start.startsWith("<!doctype html") || start.startsWith("<html")
    }

    private fun parseMasterPlaylist(body: String): List<MasterPlaylistVariant> {
        val variants = mutableListOf<MasterPlaylistVariant>()
        var pendingBandwidth = 0L
        var pendingAudioGroup: String? = null
        body.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXT-X-STREAM-INF") -> {
                    pendingBandwidth = Regex("BANDWIDTH=(\\d+)").find(line)
                        ?.groupValues
                        ?.get(1)
                        ?.toLongOrNull()
                        ?: 0L
                    pendingAudioGroup = Regex("[:,]AUDIO=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    variants += MasterPlaylistVariant(uri = line, bandwidth = pendingBandwidth, audioGroup = pendingAudioGroup)
                    pendingBandwidth = 0L
                    pendingAudioGroup = null
                }
            }
        }
        return variants
    }

    /**
     * The `#EXT-X-MEDIA:TYPE=AUDIO` lines with a playlist of their own, the default one first. Those
     * without one are already part of the video.
     */
    private fun parseAudioRenditions(body: String, group: String?): List<HlsAudioRendition> = body.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("#EXT-X-MEDIA:") && Regex("[:,]TYPE=AUDIO(,|$)").containsMatchIn(it) }
        .filter { group == null || Regex("GROUP-ID=\"([^\"]+)\"").find(it)?.groupValues?.get(1) == group }
        .sortedByDescending { Regex("[:,]DEFAULT=YES(,|$)").containsMatchIn(it) }
        .mapNotNull { line ->
            HlsAudioRendition(
                uri = Regex("[:,]URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: return@mapNotNull null,
                language = Regex("[:,]LANGUAGE=\"([^\"]+)\"").find(line)?.groupValues?.get(1),
            )
        }
        .toList()

    /**
     * Downloads any in-manifest subtitle renditions (`#EXT-X-MEDIA:TYPE=SUBTITLES`) referenced by an
     * HLS master playlist and returns the concatenated WebVTT text for each. ExoPlayer renders these
     * tracks automatically during online playback, so without this a downloaded episode would lose the
     * subtitles the user saw while streaming. Returns an empty list for media playlists or when no
     * subtitle renditions are present.
     */
    suspend fun extractSubtitles(
        playlistUrl: String,
        headers: Map<String, String>,
    ): List<HlsSubtitleTrack> {
        val masterBody = runCatching {
            httpDownloadText(url = playlistUrl, headers = headers, maxBytes = MAX_PLAYLIST_BYTES)
        }.getOrNull() ?: return emptyList()
        if (!masterBody.contains("#EXT-X-STREAM-INF")) return emptyList()

        val renditions = parseSubtitleRenditions(masterBody)
        if (renditions.isEmpty()) return emptyList()

        val tracks = mutableListOf<HlsSubtitleTrack>()
        renditions.forEachIndexed { index, rendition ->
            val subtitlePlaylistUrl = resolveSegmentUri(playlistUrl, rendition.uri)
            val text = runCatching {
                downloadWebVttTrack(subtitlePlaylistUrl, headers)
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                tracks += HlsSubtitleTrack(
                    language = rendition.language ?: rendition.name ?: "sub$index",
                    name = rendition.name,
                    content = text,
                )
            }
        }
        return tracks
    }

    /** Parses `#EXT-X-MEDIA:TYPE=SUBTITLES` lines out of a master playlist. */
    private fun parseSubtitleRenditions(body: String): List<SubtitleRendition> {
        val renditions = mutableListOf<SubtitleRendition>()
        body.lineSequence().map { it.trim() }.forEach { line ->
            if (!line.startsWith("#EXT-X-MEDIA:")) return@forEach
            val type = Regex("TYPE=([A-Za-z0-9-]+)").find(line)?.groupValues?.get(1)?.uppercase()
            if (type != "SUBTITLES") return@forEach
            val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: return@forEach
            val language = Regex("LANGUAGE=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
            val name = Regex("NAME=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
            renditions += SubtitleRendition(uri = uri, language = language, name = name)
        }
        return renditions
    }

    /**
     * Resolves a subtitle rendition URI (which may itself be a tiny media playlist pointing at one or
     * more .vtt segments, or a direct .vtt/.srt file) and returns a single concatenated WebVTT document.
     */
    private suspend fun downloadWebVttTrack(
        subtitleUri: String,
        headers: Map<String, String>,
    ): String {
        val lower = subtitleUri.substringBefore('?').lowercase()
        // A direct subtitle file (no playlist indirection).
        if (lower.endsWith(".vtt") || lower.endsWith(".srt") || lower.endsWith(".ass") || lower.endsWith(".ssa")) {
            return httpDownloadText(url = subtitleUri, headers = headers, maxBytes = MAX_PLAYLIST_BYTES)
        }

        val playlistBody = httpDownloadText(url = subtitleUri, headers = headers, maxBytes = MAX_PLAYLIST_BYTES)
        if (!playlistBody.contains("#EXTM3U")) {
            // Not a playlist after all — treat the body as the subtitle itself.
            return playlistBody
        }

        val segmentUris = playlistBody.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { resolveSegmentUri(subtitleUri, it) }
            .toList()
        if (segmentUris.isEmpty()) return ""

        val builder = StringBuilder()
        segmentUris.forEach { uri ->
            val part = runCatching {
                httpDownloadText(url = uri, headers = headers, maxBytes = MAX_PLAYLIST_BYTES)
            }.getOrNull().orEmpty()
            if (part.isNotBlank()) {
                if (builder.isNotEmpty()) builder.append('\n')
                builder.append(part)
            }
        }
        return builder.toString()
    }

    private fun parseMediaPlaylist(body: String): MediaPlaylist? {
        if (!body.contains("#EXTM3U")) return null

        var initializationUri: String? = null
        var initializationRange: HlsByteRange? = null
        var duration = ""
        var pendingRange: String? = null
        var discontinuity = false
        val rangeEnds = mutableMapOf<String, Long>()
        val segments = mutableListOf<MediaSegment>()
        var startSeconds = 0.0
        var sampleAesEncrypted = false

        // The active EXT-X-KEY applies to every following segment until the next EXT-X-KEY. A
        // media sequence counter is tracked so AES-128 segments without an explicit IV can derive
        // one from their sequence number per RFC 8216 §5.2.
        var currentKeyUri: String? = null
        var currentExplicitIv: ByteArray? = null
        var mediaSequence = parseStartMediaSequence(body)

        body.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("#EXT-X-MAP:") -> {
                    initializationUri = Regex("URI=\"([^\"]+)\"").find(line)
                        ?.groupValues
                        ?.get(1)
                    initializationRange = Regex("BYTERANGE=\"([^\"]+)\"").find(line)
                        ?.groupValues
                        ?.get(1)
                        ?.let { parseByteRange(it, defaultOffset = 0L) }
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([A-Za-z0-9-]+)").find(line)
                        ?.groupValues
                        ?.get(1)
                        ?.uppercase()
                    when (method) {
                        null, "NONE" -> {
                            currentKeyUri = null
                            currentExplicitIv = null
                        }
                        "AES-128" -> {
                            currentKeyUri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                            currentExplicitIv = Regex("IV=0[xX]([0-9A-Fa-f]+)").find(line)
                                ?.groupValues
                                ?.get(1)
                                ?.let(::hexToBytes)
                        }
                        else -> {
                            // SAMPLE-AES (or any other non-decryptable method): flag and stop.
                            sampleAesEncrypted = true
                        }
                    }
                }
                line.startsWith("#EXTINF:") -> duration = line.substringAfter(':').substringBefore(',').trim()
                line.startsWith("#EXT-X-BYTERANGE:") -> pendingRange = line.substringAfter(':')
                line == "#EXT-X-DISCONTINUITY" -> discontinuity = true
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val keyUri = currentKeyUri
                    val encryption = if (keyUri != null) {
                        SegmentEncryption(
                            keyUri = keyUri,
                            iv = currentExplicitIv ?: ivFromSequence(mediaSequence),
                        )
                    } else {
                        null
                    }
                    // A range without an offset starts where the previous range of the same file ended.
                    val range = pendingRange?.let { parseByteRange(it, defaultOffset = rangeEnds[line] ?: 0L) }
                    if (range != null) rangeEnds[line] = range.offset + range.length
                    segments += MediaSegment(
                        uri = line,
                        encryption = encryption,
                        range = range,
                        duration = duration,
                        discontinuity = discontinuity,
                        startSeconds = startSeconds,
                    )
                    startSeconds = segments.last().endSeconds
                    mediaSequence++
                    pendingRange = null
                    duration = ""
                    discontinuity = false
                }
            }
        }

        return MediaPlaylist(
            initializationUri = initializationUri,
            initializationRange = initializationRange,
            mediaSequence = parseStartMediaSequence(body),
            discontinuitySequence = Regex("#EXT-X-DISCONTINUITY-SEQUENCE:(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            segments = segments,
            sampleAesEncrypted = sampleAesEncrypted,
        )
    }

    /** Parses `length[@offset]`. */
    private fun parseByteRange(value: String, defaultOffset: Long): HlsByteRange? {
        val length = value.substringBefore('@').trim().toLongOrNull() ?: return null
        val offset = value.substringAfter('@', "").trim().toLongOrNull() ?: defaultOffset
        return HlsByteRange(offset, length)
    }

    private fun parseStartMediaSequence(body: String): Long =
        Regex("#EXT-X-MEDIA-SEQUENCE:(\\d+)").find(body)
            ?.groupValues
            ?.get(1)
            ?.toLongOrNull()
            ?: 0L

    /** 16-byte big-endian IV from a segment's media sequence number (RFC 8216 §5.2 default IV). */
    private fun ivFromSequence(sequence: Long): ByteArray {
        val iv = ByteArray(16)
        var value = sequence
        for (i in 0 until 8) {
            iv[15 - i] = (value and 0xFF).toByte()
            value = value ushr 8
        }
        return iv
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = if (hex.length % 2 == 1) "0$hex" else hex
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun resolveSegmentUri(playlistUrl: String, segmentUri: String): String {
        val raw = segmentUri.trim()
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            return raw
        }
        if (raw.startsWith("//")) {
            val scheme = playlistUrl.substringBefore(":", missingDelimiterValue = "")
            if (scheme.startsWith("http")) {
                return "$scheme:$raw"
            }
        }
        if (raw.startsWith("/")) {
            val schemeEnd = playlistUrl.indexOf("://")
            if (schemeEnd > 0) {
                val hostEnd = playlistUrl.indexOf('/', schemeEnd + 3)
                if (hostEnd > 0) {
                    return playlistUrl.substring(0, hostEnd) + raw
                }
                return playlistUrl + raw.trimStart('/')
            }
        }
        // Relative path: strip everything after the last '/' of the playlist path.
        val queryIndex = playlistUrl.indexOf('?')
        val baseUrl = if (queryIndex > 0) playlistUrl.substring(0, queryIndex) else playlistUrl
        val lastSlash = baseUrl.lastIndexOf('/')
        if (lastSlash > 0) {
            return baseUrl.substring(0, lastSlash + 1) + raw
        }
        error("Cannot resolve segment URI '$raw' against playlist '$playlistUrl'")
    }

    private data class MasterPlaylistVariant(
        val uri: String,
        val bandwidth: Long,
        /** The `GROUP-ID` of the audio that goes with this video. */
        val audioGroup: String?,
    )

    private data class MediaPlaylist(
        val initializationUri: String?,
        val initializationRange: HlsByteRange?,
        val mediaSequence: Long,
        val discontinuitySequence: Int,
        val segments: List<MediaSegment>,
        val sampleAesEncrypted: Boolean,
    ) {
        /** For each segment, the number of the part of the timeline that it belongs to. */
        fun discontinuities(): List<Int> {
            var number = discontinuitySequence
            return segments.map { segment -> if (segment.discontinuity) ++number else number }
        }

        /** Everything about the playlist that stays the same when only its links are refreshed. */
        fun structure(): String = buildString {
            append(mediaSequence).append('|').append(initializationUri != null).append('|').append(initializationRange)
            segments.forEach { segment ->
                append('\n').append(segment.duration)
                append('|').append(segment.range)
                append('|').append(segment.encryption != null)
                append('|').append(segment.discontinuity)
            }
        }
    }

    private data class MediaSegment(
        val uri: String,
        val encryption: SegmentEncryption?,
        val range: HlsByteRange?,
        val duration: String,
        val discontinuity: Boolean,
        val startSeconds: Double,
    ) {
        val endSeconds: Double get() = startSeconds + (duration.toDoubleOrNull() ?: 0.0)
    }

    private class SegmentEncryption(
        val keyUri: String,
        val iv: ByteArray,
    )
}

/** A subtitle track extracted from an HLS master playlist, as a concatenated WebVTT document. */
internal data class HlsSubtitleTrack(
    val language: String,
    val name: String?,
    val content: String,
)

private data class SubtitleRendition(
    val uri: String,
    val language: String?,
    val name: String?,
)

expect suspend fun httpDownloadText(
    url: String,
    headers: Map<String, String>,
    maxBytes: Long = 8L * 1024L * 1024L,
): String

expect suspend fun httpDownloadBytes(
    url: String,
    headers: Map<String, String>,
): ByteArray

/** Downloads one part of a file. Returns fewer bytes when the server can't provide the whole part. */
internal expect suspend fun httpDownloadRange(
    url: String,
    headers: Map<String, String>,
    range: HlsByteRange,
): ByteArray
