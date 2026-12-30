package com.nuvio.app.features.streams

import com.nuvio.app.features.player.StreamAudioKind
import com.nuvio.app.features.player.streamAudioKind
import com.nuvio.app.features.player.streamResolution

/** A source in the list. [height] is the picture height it states, or null when it states none. */
internal class OrderedStream(val stream: StreamItem, val height: Int?, val isDub: Boolean)

/** The height a source gives for itself, from what its add-on parsed or else from its own text. */
internal fun StreamItem.statedHeight(): Int? =
    clientResolve?.stream?.raw?.parsed?.resolution?.let(::streamResolution)
        ?: streamResolution(ownText())

/** Where a source comes from: the site inside a provider set, or else the add-on. */
internal val StreamItem.originName: String
    get() = sourceName?.takeIf { it.isNotBlank() } ?: addonName

/** Whether a source is only dubbed. Its name counts first, because its details can mention subtitles as well. */
private fun StreamItem.isDub(): Boolean {
    val named = streamAudioKind(name.orEmpty())
    return (if (named != StreamAudioKind.Unknown) named else streamAudioKind(ownText())) == StreamAudioKind.Dub
}

private fun StreamItem.ownText(): String = listOfNotNull(name, title, description, behaviorHints.filename).joinToString("\n")

/**
 * Every source in [groups]. The add-ons stay in their own order, which is also that of the filters, and each keeps its
 * sources together: best picture first, those that don't state one last, and dubs after the rest of the same picture.
 */
internal fun orderedStreams(groups: List<AddonStreamGroup>): List<OrderedStream> =
    groups.flatMap { group ->
        group.streams
            .map { OrderedStream(it, it.statedHeight(), it.isDub()) }
            .sortedWith(
                compareBy<OrderedStream> { it.stream.originName.lowercase() }
                    .thenByDescending { it.height ?: 0 }
                    .thenBy { it.isDub },
            )
    }
