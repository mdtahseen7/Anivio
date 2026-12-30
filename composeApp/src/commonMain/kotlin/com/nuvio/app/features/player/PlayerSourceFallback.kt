package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.streamServerKey

/** Further sources tried by themselves for one episode before the error is shown. */
internal const val MAX_FALLBACK_SOURCES = 3

/** How a source stopped working. */
internal enum class PlaybackFailure {
    /** The engine gave up. */
    Error,

    /** The connection stayed away for as long as the engine keeps retrying. */
    ConnectionLost,

    /** Nothing has played yet, and nothing has failed either. */
    SlowStart,
}

internal enum class PlaybackFailureStep {
    SwitchEngine,
    NextSource,
    ShowError,

    /** Leave the source alone: it may still start. */
    KeepWaiting,
}

internal data class PlaybackFailureInput(
    val failure: PlaybackFailure,
    /** The device has no connection, so no other source would play either. */
    val isOffline: Boolean,
    val isDownload: Boolean,
    /** The other engine hasn't had this source yet and the user didn't choose this one. */
    val canSwitchEngine: Boolean,
    val fallbackEnabled: Boolean,
    /** Anivio picked this source. One the user picked is never replaced. */
    val sourceAutoSelected: Boolean,
    val fallbackCount: Int,
)

internal fun nextPlaybackFailureStep(input: PlaybackFailureInput): PlaybackFailureStep {
    val canUseNextSource = input.fallbackEnabled && input.sourceAutoSelected && !input.isDownload &&
        !input.isOffline && input.fallbackCount < MAX_FALLBACK_SOURCES
    val canSwitchEngine = input.canSwitchEngine && (input.isDownload || !input.isOffline)
    return when (input.failure) {
        PlaybackFailure.Error -> when {
            canSwitchEngine -> PlaybackFailureStep.SwitchEngine
            canUseNextSource -> PlaybackFailureStep.NextSource
            else -> PlaybackFailureStep.ShowError
        }
        // The other engine would run into the same connection.
        PlaybackFailure.ConnectionLost ->
            if (canUseNextSource) PlaybackFailureStep.NextSource else PlaybackFailureStep.ShowError
        PlaybackFailure.SlowStart ->
            if (canUseNextSource) PlaybackFailureStep.NextSource else PlaybackFailureStep.KeepWaiting
    }
}

/** A source that has already been played or resolved for this episode. */
internal data class TriedSource(
    val url: String?,
    val identityKey: String?,
    val serverKey: String?,
    val subtitle: String?,
)

internal fun StreamItem.asTriedSource() = TriedSource(
    url = playableDirectUrl,
    identityKey = playerSourceIdentityKey(),
    serverKey = streamServerKey(addonId, streamLabel),
    subtitle = streamSubtitle,
)

/**
 * The sources tried for one episode, and how many of them were fallbacks. A tried source never comes
 * back by itself, so a fallback always ends.
 */
internal class SourceFallbackHistory {
    private val tried = mutableListOf<TriedSource>()
    var fallbackCount = 0

    fun add(source: TriedSource) {
        tried += source
    }

    fun reset() {
        tried.clear()
        fallbackCount = 0
    }

    /**
     * [streams] without the ones tried. A search can return a tried source under a new link; then the
     * first one with the same server and description is taken for it.
     */
    fun untried(streams: List<StreamItem>): List<StreamItem> {
        val candidates = streams.map { it.asTriedSource() }
        val excluded = mutableSetOf<Int>()
        for (source in tried) {
            val exact = candidates.indices.filter { candidates[it].isSameLinkAs(source) }
            if (exact.isNotEmpty()) {
                excluded += exact
            } else {
                candidates.indices
                    .firstOrNull { it !in excluded && candidates[it].isSameServerAs(source) }
                    ?.let(excluded::add)
            }
        }
        return streams.filterIndexed { index, _ -> index !in excluded }
    }

    private fun TriedSource.isSameLinkAs(other: TriedSource): Boolean =
        (url != null && url == other.url) || (identityKey != null && identityKey == other.identityKey)

    private fun TriedSource.isSameServerAs(other: TriedSource): Boolean =
        serverKey == other.serverKey && (other.subtitle == null || subtitle == other.subtitle)
}

internal enum class StreamAudioKind { Sub, Dub, Both, Unknown }

private val multiSubRegex = Regex("""\bmulti[ ._-]?sub(s|titles?|bed)?\b""", RegexOption.IGNORE_CASE)
private val bothAudioRegex = Regex("""\b(dual|multi)([ ._-]?audio)?\b""", RegexOption.IGNORE_CASE)
private val dubRegex = Regex("""\bdub(s|bed)?\b""", RegexOption.IGNORE_CASE)
private val subRegex = Regex("""\b(soft|hard|h)?[ .-]?sub(s|bed)?\b""", RegexOption.IGNORE_CASE)

/** Whether a source's text says it is subbed, dubbed or both. */
internal fun streamAudioKind(sourceText: String): StreamAudioKind {
    val text = sourceText.withWordBreaks()
    val hasMultiSub = multiSubRegex.containsMatchIn(text)
    val rest = multiSubRegex.replace(text, " ")
    val dub = dubRegex.containsMatchIn(rest)
    val sub = hasMultiSub || subRegex.containsMatchIn(rest)
    return when {
        bothAudioRegex.containsMatchIn(rest) || (dub && sub) -> StreamAudioKind.Both
        dub -> StreamAudioKind.Dub
        sub -> StreamAudioKind.Sub
        else -> StreamAudioKind.Unknown
    }
}

// The p, i or width is needed: a bare 720 or 1080 is as likely an episode number.
private val resolutionRegex =
    Regex("""\b(?:\d{3,4}x)?(2160|1440|1080|720|576|480|360)[pi]\b|\b\d{3,4}x(2160|1440|1080|720|576|480|360)\b""", RegexOption.IGNORE_CASE)
private val fourKRegex = Regex("""\b(4k|uhd)\b""", RegexOption.IGNORE_CASE)

/** The height a source's text gives, or null when it gives none. */
internal fun streamResolution(sourceText: String): Int? {
    val text = sourceText.withWordBreaks()
    return resolutionRegex.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toInt()
        ?: if (fourKRegex.containsMatchIn(text)) 2160 else null
}

/** File names use underscores between words, which a regex counts as letters. */
internal fun String.withWordBreaks(): String = replace('_', ' ')

internal data class SourceProfile(
    val audio: StreamAudioKind,
    val resolution: Int?,
    val bingeGroup: String?,
)

internal fun sourceProfile(bingeGroup: String?, vararg texts: String?): SourceProfile {
    val text = texts.filterNotNull().joinToString("\n")
    return SourceProfile(streamAudioKind(text), streamResolution(text), bingeGroup)
}

internal fun StreamItem.profile() = sourceProfile(
    behaviorHints.bingeGroup,
    streamLabel,
    streamSubtitle,
    description,
    behaviorHints.filename,
)

/**
 * [streams] with the closest to the [failed] source first: the same audio (sub or dub), then the same
 * resolution, then the same release group. Otherwise their order stays.
 */
internal fun rankFallbackSources(streams: List<StreamItem>, failed: SourceProfile): List<StreamItem> =
    streams
        .map { it to it.profile() }
        .sortedWith(
            compareBy(
                { (_, profile) -> audioDistance(profile.audio, failed.audio) },
                { (_, profile) -> failed.resolution != null && profile.resolution != failed.resolution },
                { (_, profile) -> failed.bingeGroup != null && profile.bingeGroup != failed.bingeGroup },
            ),
        )
        .map { (stream, _) -> stream }

private fun audioDistance(candidate: StreamAudioKind, failed: StreamAudioKind): Int = when {
    failed == StreamAudioKind.Unknown || candidate == failed -> 0
    candidate == StreamAudioKind.Both || candidate == StreamAudioKind.Unknown -> 1
    failed == StreamAudioKind.Both -> 1
    else -> 2
}
