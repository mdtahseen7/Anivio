@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.SubtitleView
import com.nuvio.app.R
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.tv.libass.media.AssHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

private const val SIDECAR_TAG = "NuvioSidecar"
private val sidecarParserFactory = DefaultSubtitleParserFactory()
private val mainHandler = Handler(Looper.getMainLooper())
private const val SIDECAR_RENDER_INTERVAL_MS = 100L
private const val EMPTY_CUE_SIGNATURE = 0x4E5556494FL // "NUVIO"

internal class SidecarSubtitleController(
    private val scope: CoroutineScope,
    private val getPlayer: () -> ExoPlayer?,
    private val layoutCues: (List<Cue>) -> List<Cue>,
    private val getSubtitleDelayMs: () -> Int = { 0 },
    /** Applies the ASS/SSA style override to cues when libass isn't drawing them. */
    private val styleAssCue: (Cue) -> Cue? = { it },
    /** Called when libass starts or stops drawing a subtitle file. */
    private val onAssTrackChanged: () -> Unit = {},
) {
    private var sidecarSubtitleJob: Job? = null
    /** Volatile: also checked off the main thread, before handing a file to libass. */
    @Volatile
    var activeSidecarSubtitleKey: String? = null
        private set
    /** The file libass is drawing, kept because a new media item makes libass drop its tracks. */
    private var assSubtitle: ByteArray? = null
    var sidecarTimedCues: List<CuesWithTiming> = emptyList()
        private set
    private var sidecarMime: String? = null
    private var lastSidecarCueSignature: Long? = null
    private var exoSubtitleViewRef: WeakReference<SubtitleView>? = null

    fun isSidecarActive(): Boolean = activeSidecarSubtitleKey != null

    fun canAttachAddonSubtitleViaSidecar(url: String): Boolean {
        val format = Format.Builder().setSampleMimeType(PlayerSubtitleUtils.mimeTypeFromUrl(url)).build()
        return sidecarParserFactory.supportsFormat(format)
    }

    fun bindSubtitleView(subtitleView: SubtitleView?) {
        exoSubtitleViewRef = subtitleView?.let { WeakReference(it) }
        if (subtitleView == null && activeSidecarSubtitleKey != null) {
            return
        }
        if (activeSidecarSubtitleKey != null && sidecarTimedCues.isNotEmpty()) {
            renderSidecarCuesAtCurrentPosition()
        }
    }

    fun stopSidecarAddonSubtitle(clearView: Boolean = true) {
        sidecarSubtitleJob?.cancel()
        sidecarSubtitleJob = null
        activeSidecarSubtitleKey = null
        sidecarTimedCues = emptyList()
        lastSidecarCueSignature = null
        clearAssTrack()
        if (clearView) {
            postToSubtitleView { view ->
                view.setTag(R.id.player_view_sidecar_generation_tag, null)
                view.setCues(emptyList())
            }
        }
    }

    fun startSidecarAddonSubtitle(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): Boolean {
        if (!canAttachAddonSubtitleViaSidecar(url)) return false

        val subtitleKey = url
        val urlMimeHint = PlayerSubtitleUtils.mimeTypeFromUrl(url)

        sidecarSubtitleJob?.cancel()
        activeSidecarSubtitleKey = null
        clearAssTrack()
        activeSidecarSubtitleKey = subtitleKey
        lastSidecarCueSignature = null
        sidecarTimedCues = emptyList()
        postToSubtitleView { view ->
            view.setTag(R.id.player_view_sidecar_generation_tag, subtitleKey)
            view.setCues(emptyList())
        }

        sidecarSubtitleJob = scope.launch {
            try {
                val rawBody = withContext(Dispatchers.IO) {
                    httpGetTextWithHeaders(url = url, headers = headers)
                }
                if (activeSidecarSubtitleKey != subtitleKey) return@launch

                // From the content alone: a URL ending in .ass can still serve plain text.
                val assHandler = getPlayer()?.getAssHandlerCompat()
                    ?.takeIf { PlayerSubtitleUtils.sniffSubtitleMimeType(rawBody) == MimeTypes.TEXT_SSA }
                if (assHandler != null) {
                    val bytes = rawBody.toByteArray(Charsets.UTF_8)
                    if (setAssTrack(assHandler, subtitleKey, bytes)) {
                        assSubtitle = bytes
                        Log.d(SIDECAR_TAG, "Sidecar subtitle ready url=$url mime=${MimeTypes.TEXT_SSA} source=libass (buffer preserved)")
                        onAssTrackChanged()
                    }
                    return@launch
                }

                val resolvedMime = PlayerSubtitleUtils.sniffSubtitleMimeType(rawBody, url)
                val parseResult = withContext(Dispatchers.Default) {
                    parseSidecarTimedCuesRobust(rawBody, url)
                }
                if (activeSidecarSubtitleKey != subtitleKey) return@launch

                if (parseResult.cues.isEmpty()) {
                    Log.w(
                        SIDECAR_TAG,
                        "Sidecar subtitle parse empty for url=$url urlMime=$urlMimeHint sniffed=$resolvedMime (buffer preserved; no media reload)"
                    )
                    activeSidecarSubtitleKey = null
                    sidecarTimedCues = emptyList()
                    postToSubtitleView { view ->
                        view.setTag(R.id.player_view_sidecar_generation_tag, null)
                        view.setCues(emptyList())
                    }
                    return@launch
                }

                sidecarMime = parseResult.effectiveMime
                sidecarTimedCues = parseResult.cues
                Log.d(
                    SIDECAR_TAG,
                    "Sidecar subtitle ready url=$url cues=${parseResult.cues.size} mime=${parseResult.effectiveMime} source=${parseResult.source} (buffer preserved)"
                )

                while (isActive && activeSidecarSubtitleKey == subtitleKey) {
                    renderSidecarCuesAtCurrentPosition()
                    delay(SIDECAR_RENDER_INTERVAL_MS)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (activeSidecarSubtitleKey != subtitleKey) return@launch
                Log.w(
                    SIDECAR_TAG,
                    "Sidecar subtitle failed url=$url: ${e.message} (buffer preserved; no media reload)"
                )
                activeSidecarSubtitleKey = null
                sidecarTimedCues = emptyList()
                postToSubtitleView { view ->
                    view.setTag(R.id.player_view_sidecar_generation_tag, null)
                    view.setCues(emptyList())
                }
            }
        }
        return true
    }

    /** Gives libass the active file again after a new media item made it drop every track. */
    fun restoreAssTrack() {
        val bytes = assSubtitle ?: return
        val key = activeSidecarSubtitleKey ?: return
        val assHandler = getPlayer()?.getAssHandlerCompat() ?: return
        sidecarSubtitleJob?.cancel()
        sidecarSubtitleJob = scope.launch {
            if (setAssTrack(assHandler, key, bytes)) onAssTrackChanged()
        }
    }

    /**
     * Parses [data] into libass off the main thread, unless [key] stopped being the active subtitle.
     * Holding the handler's own lock while checking means a stop either prevents this or clears it.
     */
    private suspend fun setAssTrack(assHandler: AssHandler, key: String, data: ByteArray): Boolean =
        withContext(Dispatchers.Default) {
            synchronized(assHandler) {
                (activeSidecarSubtitleKey == key).also { if (it) assHandler.setExternalTrack(data) }
            }
        }

    /** Call with [activeSidecarSubtitleKey] already cleared, so a load in progress can't add its track after this. */
    private fun clearAssTrack() {
        assSubtitle = null
        val assHandler = getPlayer()?.getAssHandlerCompat() ?: return
        assHandler.clearExternalTrack()
        onAssTrackChanged()
    }

    fun renderSidecarCuesAtCurrentPosition() {
        val cues = sidecarTimedCues
        if (cues.isEmpty() || activeSidecarSubtitleKey == null) return
        val player = getPlayer() ?: return
        val delayUs = getSubtitleDelayMs().toLong() * 1_000L
        val positionUs = (player.currentPosition.coerceAtLeast(0L) * 1_000L - delayUs).coerceAtLeast(0L)
        val active = collectActiveSidecarCues(cues, positionUs)
        val signature = activeCueSignature(active)
        if (signature == lastSidecarCueSignature) return
        lastSidecarCueSignature = signature
        val currentKey = activeSidecarSubtitleKey ?: return
        postToSubtitleView { view ->
            if (view.getTag(R.id.player_view_sidecar_generation_tag) == currentKey) {
                view.setCues(
                    layoutCues(
                        when (sidecarMime) {
                            MimeTypes.TEXT_VTT -> active.normalizeExternalVttPositions()
                            MimeTypes.TEXT_SSA -> active.mapNotNull(styleAssCue)
                            else -> active
                        }
                    )
                )
            }
        }
    }

    private fun postToSubtitleView(block: (SubtitleView) -> Unit) {
        val view = exoSubtitleViewRef?.get() ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block(view)
        } else {
            mainHandler.post {
                exoSubtitleViewRef?.get()?.let(block)
            }
        }
    }
}

internal data class SidecarParseResult(
    val cues: List<CuesWithTiming>,
    val effectiveMime: String,
    val source: String
)

internal fun parseSidecarTimedCuesRobust(rawText: String, sourceUrl: String): SidecarParseResult {
    val cleaned = rawText.replace("\uFEFF", "")
    val candidates = PlayerSubtitleUtils.sidecarMimeCandidates(cleaned, sourceUrl)
    for (mime in candidates) {
        val parsed = parseSidecarTimedCuesWithMime(cleaned, mime)
        if (parsed.isNotEmpty()) {
            val fixed = PlayerSubtitleRtlFix.fixTimedCues(parsed)
            return SidecarParseResult(
                fixed,
                mime,
                source = "media3"
            )
        }
    }

    val sniffedMime = PlayerSubtitleUtils.sniffSubtitleMimeType(cleaned, sourceUrl)
    val lenient = if (sniffedMime == MimeTypes.TEXT_SSA || sniffedMime == MimeTypes.APPLICATION_TTML) {
        emptyList()
    } else {
        parseSidecarTimedCuesLenient(cleaned, sourceUrl)
    }
    if (lenient.isNotEmpty()) {
        val fixed = PlayerSubtitleRtlFix.fixTimedCues(lenient)
        return SidecarParseResult(
            fixed,
            sniffedMime,
            source = "lenient"
        )
    }

    return SidecarParseResult(
        cues = emptyList(),
        effectiveMime = candidates.firstOrNull() ?: MimeTypes.APPLICATION_SUBRIP,
        source = "none"
    )
}

private fun parseSidecarTimedCuesWithMime(rawText: String, mimeType: String): List<CuesWithTiming> {
    val format = Format.Builder().setSampleMimeType(mimeType).build()
    if (!sidecarParserFactory.supportsFormat(format)) return emptyList()
    return try {
        val parser = sidecarParserFactory.create(format)
        val data = rawText.toByteArray(Charsets.UTF_8)
        val out = ArrayList<CuesWithTiming>(256)
        parser.parse(data, SubtitleParser.OutputOptions.allCues()) { cueGroup ->
            if (cueGroup.startTimeUs != C.TIME_UNSET) {
                out.add(cueGroup)
            }
        }
        out.sortBy { it.startTimeUs }
        out
    } catch (e: Exception) {
        Log.d(
            SIDECAR_TAG,
            "Sidecar Media3 parse failed mime=$mimeType: ${e.message}"
        )
        emptyList()
    }
}

internal fun parseSidecarTimedCuesLenient(rawText: String, sourceUrl: String): List<CuesWithTiming> {
    val syncCues = try {
        PlayerSubtitleCueParser.parseFromText(rawText, sourceUrl)
            .filter { it.text.isNotBlank() && it.startTimeMs >= 0L }
    } catch (_: Exception) {
        emptyList()
    }
    if (syncCues.isEmpty()) return emptyList()

    val out = ArrayList<CuesWithTiming>(syncCues.size)
    for (i in syncCues.indices) {
        val startUs = syncCues[i].startTimeMs * 1_000L
        val endUs = (syncCues[i].endTimeMs * 1_000L).coerceAtLeast(startUs + 1L)
        val durationUs = (endUs - startUs).coerceAtLeast(1L)
        val cue = Cue.Builder().setText(syncCues[i].text).build()
        out.add(CuesWithTiming(listOf(cue), startUs, durationUs))
    }
    return out
}

private fun collectActiveSidecarCues(
    cues: List<CuesWithTiming>,
    positionUs: Long
): List<Cue> {
    if (cues.isEmpty()) return emptyList()
    val active = ArrayList<Cue>(4)
    for (entry in cues) {
        if (entry.startTimeUs > positionUs) break
        val end = when {
            entry.endTimeUs != C.TIME_UNSET -> entry.endTimeUs
            entry.durationUs != C.TIME_UNSET -> entry.startTimeUs + entry.durationUs
            else -> Long.MAX_VALUE
        }
        if (positionUs < end) {
            active.addAll(entry.cues)
        }
    }
    return active
}

private fun activeCueSignature(cues: List<Cue>): Long {
    if (cues.isEmpty()) return EMPTY_CUE_SIGNATURE
    var hash = cues.size.toLong()
    for (cue in cues) {
        hash = 31L * hash + (cue.text?.hashCode()?.toLong() ?: 0L)
        hash = 31L * hash + cue.line.toBits().toLong()
        hash = 31L * hash + cue.position.toBits().toLong()
        hash = 31L * hash + cue.lineType.toLong()
        hash = 31L * hash + cue.lineAnchor.toLong()
        hash = 31L * hash + cue.positionAnchor.toLong()
        hash = 31L * hash + cue.size.toBits().toLong()
    }
    return hash
}
