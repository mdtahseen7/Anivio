package com.nuvio.app.features.details

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.nuvio.app.core.deeplink.buildMetaShareUrl
import com.nuvio.app.core.share.rememberShareTextAction
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.isIos
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_share_episode_text
import nuvio.composeapp.generated.resources.details_share_link_copied
import nuvio.composeapp.generated.resources.details_share_season_episode_text
import org.jetbrains.compose.resources.getString

/** The share glyph each platform's users expect. */
internal val DetailShareIcon: ImageVector
    get() = if (isIos) Icons.Rounded.IosShare else Icons.Default.Share

/**
 * Remembers the details screen's Share action: it shares a title, or one of its episodes when one
 * is given, as its name plus an anivio.eu.cc link that opens it in the app. When no share sheet
 * can be shown the text is copied to the clipboard instead.
 */
@Composable
internal fun rememberDetailShareAction(): (meta: MetaDetails, episode: MetaVideo?) -> Unit {
    val shareText = rememberShareTextAction()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    return remember(shareText, clipboard, scope) {
        val action: (MetaDetails, MetaVideo?) -> Unit = { meta, episode ->
            scope.launch {
                val text = detailShareText(meta, episode)
                if (!shareText(text, meta.name)) {
                    clipboard.setText(AnnotatedString(text))
                    NuvioToastController.show(getString(Res.string.details_share_link_copied))
                }
            }
        }
        action
    }
}

private suspend fun detailShareText(meta: MetaDetails, episode: MetaVideo?): String {
    val episodeNumber = episode?.episode
    val link = buildMetaShareUrl(
        type = meta.type,
        id = meta.id,
        season = episode?.season,
        episode = episodeNumber,
        title = meta.name,
    )
    val displaySeason = episode?.seasonForDisplay?.takeIf { it > 0 }
    val label = when {
        episodeNumber == null -> meta.name
        displaySeason != null && meta.hasMultipleNumberedSeasons() -> getString(
            Res.string.details_share_season_episode_text,
            meta.name,
            displaySeason,
            episodeNumber,
        )
        else -> getString(Res.string.details_share_episode_text, meta.name, episodeNumber)
    }
    return "$label\n$link"
}

/** "Episode 5" alone is ambiguous only when the title spans more than one numbered season. */
private fun MetaDetails.hasMultipleNumberedSeasons(): Boolean =
    videos.mapNotNullTo(mutableSetOf()) { video -> video.seasonForDisplay?.takeIf { it > 0 } }.size > 1
