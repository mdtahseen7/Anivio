package com.nuvio.app.features.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import com.nuvio.tv.libass.media.AssHandler
import com.nuvio.tv.libass.media.extractor.AssMatroskaExtractor
import com.nuvio.tv.libass.media.parser.AssSubtitleParserFactory
import com.nuvio.tv.libass.media.render.AssPositionRenderer
import com.nuvio.tv.libass.media.render.AssRenderersFactory
import java.util.Collections
import java.util.WeakHashMap

private val assHandlersByPlayer = Collections.synchronizedMap(WeakHashMap<ExoPlayer, AssHandler>())

/**
 * [videoEffectsActive] says the player renders through Media3's video effects path. That path reports
 * frame times relative to where playback started, not media times, so subtitles then follow the
 * player's position instead of each frame.
 */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.Builder.buildWithAssSupportCompat(
    context: Context,
    dataSourceFactory: DataSource.Factory = DefaultDataSource.Factory(context),
    extractorsFactory: ExtractorsFactory = DefaultExtractorsFactory(),
    renderersFactory: RenderersFactory = DefaultRenderersFactory(context),
    videoEffectsActive: Boolean = false,
): ExoPlayer {
    val assHandler = AssHandler()
    val assSubtitleParserFactory = CompatAssSubtitleParserFactory(assHandler)
    val assExtractorsFactory = extractorsFactory.withAssMkvSupportCompat(
        subtitleParserFactory = assSubtitleParserFactory,
        assHandler = assHandler
    )

    val mediaSourceFactory = DefaultMediaSourceFactory(
        dataSourceFactory,
        MatroskaClusterSeekExtractorsFactory(assExtractorsFactory)
    )
    mediaSourceFactory.setSubtitleParserFactory(assSubtitleParserFactory)

    val player = this
        .setMediaSourceFactory(AudioDelayMediaSourceFactory(mediaSourceFactory) { PlayerSettingsRepository.uiState.value.audioDelayMs.toLong() * 1000 })
        .setRenderersFactory(renderersFactory.withAssSupportCompat(assHandler))
        .build()

    assHandlersByPlayer[player] = assHandler

    assHandler.init(player)
    if (videoEffectsActive) {
        player.setVideoFrameMetadataListener(VideoFrameMetadataListener { _, _, _, _ -> })
    }
    return player
}

internal fun ExoPlayer.getAssHandlerCompat(): AssHandler? = assHandlersByPlayer[this]

/** Releases the player first: its loader and playback threads must stop using libass before it is freed. */
internal fun ExoPlayer.releaseWithAssSupportCompat() {
    val assHandler = assHandlersByPlayer.remove(this)
    try {
        release()
    } finally {
        assHandler?.release()
    }
}

/** Fraction of the screen's resolution libass draws at, from the "Subtitle render resolution" setting. */
internal fun libassRenderScaleFraction(setting: String): Float = when (setting) {
    "THREE_QUARTER" -> 0.75f
    "HALF" -> 0.5f
    "THIRD" -> 0.33f
    "QUARTER" -> 0.25f
    else -> 1f
}

/** Subtitles parsed while extracting report `application/x-media3-cues` and keep their own type in codecs. */
internal fun Format.isAssSubtitleFormat(): Boolean =
    sampleMimeType == MimeTypes.TEXT_SSA || codecs == MimeTypes.TEXT_SSA

/**
 * Track id for a subtitle file attached to the media item. libass pairs the selected track with the one
 * it draws by this id, and cannot create a track without one.
 */
internal fun attachedSubtitleTrackId(url: String): String =
    "attached_subtitle_${url.hashCode().toUInt().toString(16)}"

@OptIn(UnstableApi::class)
private class CompatAssSubtitleParserFactory(
    private val assHandler: AssHandler
) : SubtitleParser.Factory {
    private val delegate = AssSubtitleParserFactory(assHandler)

    override fun supportsFormat(format: Format): Boolean {
        return delegate.supportsFormat(normalizeSsaFormat(format))
    }

    override fun getCueReplacementBehavior(format: Format): Int {
        return delegate.getCueReplacementBehavior(normalizeSsaFormat(format))
    }

    override fun create(format: Format): SubtitleParser {
        return delegate.create(normalizeSsaFormat(format))
    }

    private fun normalizeSsaFormat(format: Format): Format {
        val isSsaByCodecs = format.codecs == MimeTypes.TEXT_SSA
        val isSsaByMime = format.sampleMimeType == MimeTypes.TEXT_SSA
        if (isSsaByCodecs && !isSsaByMime) {
            return format.buildUpon()
                .setSampleMimeType(MimeTypes.TEXT_SSA)
                .build()
        }
        return format
    }
}

@OptIn(UnstableApi::class)
private fun RenderersFactory.withAssSupportCompat(assHandler: AssHandler): RenderersFactory {
    val assRenderersFactory = AssRenderersFactory(assHandler, this)
    return RenderersFactory { eventHandler, videoListener, audioListener, textOutput, metadataOutput ->
        assRenderersFactory.createRenderers(eventHandler, videoListener, audioListener, textOutput, metadataOutput)
            .map { if (it is AssPositionRenderer) SubtitlePositionRenderer(assHandler) else it }
            .toTypedArray()
    }
}

/**
 * Drives libass from the playback position while no video frame reports its time: with video effects or
 * tunneling, and when the video stalls. Replaces [AssPositionRenderer], which takes the renderer offset
 * for a constant. It isn't when a file that can't be seeked is resumed, because that starts at 0, and
 * subtitles then ran ahead by the resume position.
 */
@OptIn(UnstableApi::class)
private class SubtitlePositionRenderer(private val assHandler: AssHandler) : NoSampleRenderer() {
    private var offsetUs = 0L

    override fun getName(): String = "SubtitlePositionRenderer"

    override fun onRendererOffsetChanged(offsetUs: Long) {
        this.offsetUs = offsetUs
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        if (System.nanoTime() - assHandler.lastVideoFrameCallbackNs <= FRAME_TIMES_MISSING_AFTER_NS) return
        val mediaTimeUs = positionUs - offsetUs
        assHandler.videoFrameCallback?.invoke(
            mediaTimeUs - assHandler.subtitleDelayUs + assHandler.audioDelayUs,
            C.TIME_UNSET,
        )
    }

    private companion object {
        const val FRAME_TIMES_MISSING_AFTER_NS = 500_000_000L
    }
}

@OptIn(UnstableApi::class)
private fun ExtractorsFactory.withAssMkvSupportCompat(
    subtitleParserFactory: SubtitleParser.Factory,
    assHandler: AssHandler
): ExtractorsFactory {
    return ExtractorsFactory {
        val extractors = createExtractors()
        extractors.forEachIndexed { index, extractor ->
            if (extractor is MatroskaExtractor) {
                extractors[index] = AssMatroskaExtractor(subtitleParserFactory, assHandler)
            }
        }
        extractors
    }
}
