@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.graphics.Bitmap
import android.graphics.RectF
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.nuvio.app.R
import com.nuvio.tv.libass.media.AssHandler
import com.nuvio.tv.libass.media.widget.AssSubtitleSurfaceView
import kotlin.math.roundToInt

/**
 * The surface libass draws ASS/SSA subtitles on, above the video and below everything else in
 * [playerView]. It exists only while an ASS/SSA subtitle is on, so other videos pay nothing for it.
 */
internal class LibassOverlay(playerView: PlayerView) {
    private val container: FrameLayout = playerView.findViewById(R.id.libass_overlay_container)
    private val videoFrame: View = playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame)
    private var player: ExoPlayer? = null
    private var handler: AssHandler? = null
    private var surface: AssSubtitleSurfaceView? = null
    private var appliedMargins: LibassMargins? = null
    private var droppedFrames = 0L

    /**
     * The surface drops a frame when the size libass draws at changes meanwhile, which its own thread
     * does whenever the surface is created or resized. A subtitle that doesn't move would stay missing.
     */
    private val redrawDroppedFrames = object : Runnable {
        override fun run() {
            val surface = surface ?: return
            val dropped = surface.staleGenerationCount + surface.staleBeforeSwapCount
            if (dropped != droppedFrames) {
                droppedFrames = dropped
                redraw()
            }
            container.postDelayed(this, DROPPED_FRAME_CHECK_MS)
        }
    }

    init {
        // Rotation, picture-in-picture and the resize modes all move the video within the overlay.
        val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyMargins() }
        container.addOnLayoutChangeListener(onLayout)
        videoFrame.addOnLayoutChangeListener(onLayout)
    }

    /** Shows or hides the surface to match what [player] has selected. Call when either changes. */
    fun sync(player: ExoPlayer) {
        val handler = player.getAssHandlerCompat()?.takeIf { it.hasExternalTrack() || player.hasSelectedAssTrack() }
        if (handler !== this.handler) {
            detach()
            if (handler != null) attach(player, handler)
        }
        redraw()
    }

    /** Drops the surface if it still belongs to [player], which is about to be released. */
    fun release(player: ExoPlayer) {
        if (this.player === player) detach()
    }

    /**
     * Shows the current subtitle again after something about it changed. During playback the next video
     * frame draws it; while paused there is none, so it's asked for here.
     */
    fun redraw() {
        val player = player ?: return
        val handler = handler ?: return
        handler.forgetLastFrame()
        if (player.isPlaying) return
        surface?.requestRender(
            player.currentPosition * 1_000L - handler.subtitleDelayUs + handler.audioDelayUs,
            C.TIME_UNSET,
        )
    }

    private fun attach(player: ExoPlayer, handler: AssHandler) {
        val view = AssSubtitleSurfaceView(container.context, handler)
        this.player = player
        this.handler = handler
        surface = view
        handler.videoFrameCallback = view::requestRender
        applyMargins()
        // Runs after the view's own callback, which starts the renderer.
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = redraw()
            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        })
        container.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        container.postDelayed(redrawDroppedFrames, DROPPED_FRAME_CHECK_MS)
    }

    private fun detach() {
        handler?.videoFrameCallback = null
        container.removeCallbacks(redrawDroppedFrames)
        container.removeAllViews()
        droppedFrames = 0L
        player = null
        handler = null
        surface = null
        appliedMargins = null
    }

    private fun applyMargins() {
        val handler = handler ?: return
        if (videoFrame.width <= 0 || videoFrame.height <= 0) return
        val video = RectF(0f, 0f, videoFrame.width.toFloat(), videoFrame.height.toFloat())
        videoFrame.matrix.mapRect(video)
        video.offset(videoFrame.left.toFloat(), videoFrame.top.toFloat())
        val margins = libassMargins(container.width, container.height, video.left, video.top, video.right, video.bottom)
        if (margins == null || margins == appliedMargins) return
        appliedMargins = margins
        handler.setMargins(margins.top, margins.bottom, margins.left, margins.right)
        redraw()
    }
}

/**
 * Makes libass treat the next frame as new. It reports a frame equal to the last one as unchanged, and
 * the surface then keeps what it shows, which is nothing if it is new or dropped the last frame.
 */
private fun AssHandler.forgetLastFrame() {
    render?.renderFrameBitmap(BEFORE_ANY_SUBTITLE_MS, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
}

private const val BEFORE_ANY_SUBTITLE_MS = -1L
private const val DROPPED_FRAME_CHECK_MS = 250L

/** Distance from each edge of the overlay to the video, negative where the video extends past the overlay. */
internal data class LibassMargins(val top: Int, val bottom: Int, val left: Int, val right: Int)

internal fun libassMargins(
    overlayWidth: Int,
    overlayHeight: Int,
    videoLeft: Float,
    videoTop: Float,
    videoRight: Float,
    videoBottom: Float,
): LibassMargins? {
    if (overlayWidth <= 0 || overlayHeight <= 0 || videoRight <= videoLeft || videoBottom <= videoTop) return null
    return LibassMargins(
        top = videoTop.roundToInt(),
        bottom = (overlayHeight - videoBottom).roundToInt(),
        left = videoLeft.roundToInt(),
        right = (overlayWidth - videoRight).roundToInt(),
    )
}

private fun ExoPlayer.hasSelectedAssTrack(): Boolean = currentTracks.groups.any { group ->
    group.type == C.TRACK_TYPE_TEXT && (0 until group.length).any { index ->
        group.isTrackSelected(index) && group.getTrackFormat(index).isAssSubtitleFormat()
    }
}
