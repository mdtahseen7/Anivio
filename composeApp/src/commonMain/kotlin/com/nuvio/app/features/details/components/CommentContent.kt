package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.features.details.CommentMedia
import com.nuvio.app.features.details.CommentMediaResult
import com.nuvio.app.features.details.CommentPart
import com.nuvio.app.features.details.commentLinkRanges
import com.nuvio.app.features.details.commentMediaResolver
import com.nuvio.app.features.details.parseCommentParts
import com.nuvio.app.features.player.PlayerSettingsRepository

/**
 * A comment's words and pictures. Only compose it once a spoiler has been revealed: composing it is
 * what starts loading the pictures.
 */
@Composable
internal fun CommentContent(
    content: String,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    val parts = remember(content) { parseCommentParts(content) }
    val playerSettings by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.forEach { part ->
            when (part) {
                is CommentPart.Text -> CommentText(part.text, style)
                is CommentPart.Media -> CommentPicture(part.media, waitForTap = playerSettings.dataSaverEnabled)
            }
        }
    }
}

@Composable
private fun CommentText(text: String, style: TextStyle) {
    val uriHandler = LocalUriHandler.current
    val linkColor = MaterialTheme.colorScheme.primary
    val linked: AnnotatedString = remember(text, linkColor, uriHandler) {
        val linkStyles = TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold))
        buildAnnotatedString {
            append(text)
            commentLinkRanges(text).forEach { (range, link) ->
                addLink(
                    LinkAnnotation.Url(link, linkStyles) { uriHandler.openSafely(link) },
                    start = range.first,
                    end = range.last + 1,
                )
            }
        }
    }
    Text(linked, style = style)
}

@Composable
private fun CommentPicture(media: CommentMedia, waitForTap: Boolean) {
    val uriHandler = LocalUriHandler.current
    var tapped by remember(media) { mutableStateOf(false) }
    var failed by remember(media) { mutableStateOf(false) }
    val mayLoad = tapped || !waitForTap

    if (!mayLoad) {
        PictureChip("Tap to load picture") { tapped = true }
        return
    }
    val result by produceState<CommentMediaResult?>(null, media) { value = commentMediaResolver.resolve(media) }
    val url = when (val current = result) {
        null -> {
            PicturePlaceholder()
            return
        }
        is CommentMediaResult.Ready -> current.url
        is CommentMediaResult.TooLarge -> {
            if (!tapped) {
                PictureChip("Tap to load picture · ${current.bytes / (1024 * 1024)} MB") { tapped = true }
                return
            }
            current.url
        }
        CommentMediaResult.Unavailable -> null
    }
    if (url == null || failed) {
        // Gone, moved or not really a picture: leave the reader the link itself.
        PictureChip("Open picture link") { uriHandler.openSafely(media.link) }
        return
    }

    // Unknown until the picture has loaded.
    var aspectRatio by remember(url) { mutableStateOf<Float?>(null) }
    Box(contentAlignment = Alignment.CenterStart) {
        if (aspectRatio == null) PicturePlaceholder()
        AsyncImage(
            model = url,
            contentDescription = "Picture in comment",
            modifier = Modifier
                .sizeIn(maxWidth = 260.dp, maxHeight = 240.dp)
                .then(aspectRatio?.let { Modifier.aspectRatio(it) } ?: Modifier.size(width = 200.dp, height = 120.dp))
                .clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Fit,
            onSuccess = { loaded ->
                val size = loaded.painter.intrinsicSize
                aspectRatio = if (size.isSpecified && size.height > 0f && size.width > 0f) size.width / size.height else 5f / 3f
            },
            onError = { failed = true },
        )
    }
}

@Composable
private fun PicturePlaceholder() {
    Box(
        modifier = Modifier
            .size(width = 200.dp, height = 120.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CommentColors.fill),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun PictureChip(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CommentColors.fill)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
    )
}

/** Opening a link throws when no installed app can handle it. */
private fun UriHandler.openSafely(link: String) {
    runCatching { openUri(link) }
}
