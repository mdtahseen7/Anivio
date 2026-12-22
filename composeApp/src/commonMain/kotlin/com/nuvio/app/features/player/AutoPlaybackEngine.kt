package com.nuvio.app.features.player

private val hdrRegex = Regex("""\b(hdr(10)?\+?|dv|dovi|dolby[ ._-]?vision)(?!\w)""", RegexOption.IGNORE_CASE)
private val tenBitRegex = Regex("""\b(hi10p?|high[ ._-]?10|10[ ._-]?bits?)\b""", RegexOption.IGNORE_CASE)
private val hi10Regex = Regex("""\b(hi10p?|high[ ._-]?10)\b""", RegexOption.IGNORE_CASE)
private val h264Regex = Regex("""\b(x264|h[ ._-]?264|avc)\b""", RegexOption.IGNORE_CASE)
private val oldContainerRegex = Regex("""\.(wmv|asf|rm|rmvb|ogm|divx)(?=$|[?#\s])""", RegexOption.IGNORE_CASE)

/**
 * The engine Auto starts a source with. ExoPlayer has the wider feature set in Anivio (video
 * enhancement, quality picker, data saver, reconnecting), so libmpv only gets what Android's decoders
 * and ExoPlayer can't read: 10-bit H.264, common in older anime releases, and a few old containers.
 * HDR and Dolby Vision stay on ExoPlayer, since libmpv would show them in SDR.
 *
 * It goes by what the source says about itself; a wrong guess is put right by the switch on error.
 */
internal fun resolveAutoPlaybackEngine(vararg sourceTexts: String?): AndroidPlaybackEngine {
    val text = sourceTexts.filterNotNull().joinToString("\n").withWordBreaks()
    return when {
        hdrRegex.containsMatchIn(text) -> AndroidPlaybackEngine.ExoPlayer
        hi10Regex.containsMatchIn(text) -> AndroidPlaybackEngine.Libmpv
        tenBitRegex.containsMatchIn(text) && h264Regex.containsMatchIn(text) -> AndroidPlaybackEngine.Libmpv
        oldContainerRegex.containsMatchIn(text) -> AndroidPlaybackEngine.Libmpv
        else -> AndroidPlaybackEngine.ExoPlayer
    }
}
