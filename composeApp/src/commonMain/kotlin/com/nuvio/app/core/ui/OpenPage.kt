package com.nuvio.app.core.ui

import com.nuvio.app.isDesktop
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.navigation.LocalNativeNavigationBarHidden
import com.nuvio.app.navigation.LocalUseNativeNavigation
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import org.jetbrains.compose.resources.stringResource

internal val OpenPagePadding = 20.dp
private val OpenPageMaxWidth = 720.dp

/** The frosted grey of every control on an open page. It takes on the artwork behind it. */
internal val openPageFrosted: Color
    @Composable get() = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.13f)

internal val openPageDetailColor: Color
    @Composable get() = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.72f)

/** A page with its rows straight on the blurred artwork, under a header that stays in place. */
@Composable
internal fun OpenPage(
    artwork: String?,
    listState: LazyListState,
    header: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val backdrop = rememberArtworkBackdrop(artwork)
    val veil = remember(backdrop) { backdrop?.let(::textVeilFor) ?: 0f }
    Box(Modifier.fillMaxSize().wheelScrolls(listState)) {
        ArtworkBackdrop(image = backdrop, veil = { veil })
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = OpenPageMaxWidth).fillMaxSize()) {
            header()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().fadeUnderHeader(listState),
                contentPadding = PaddingValues(top = 12.dp, bottom = nuvioSafeBottomPadding(24.dp)),
                content = content,
            )
        }
        OpenPageScrollbar(listState)
    }
}

/** On a PC the page is wider than its rows, so the mouse wheel has to work beside them too. */
internal fun Modifier.wheelScrolls(state: ScrollableState): Modifier =
    if (isDesktop) scrollable(state, Orientation.Vertical, reverseDirection = true) else this

/** The scroll bar that the other PC pages have. It draws nothing on a phone. */
@Composable
internal fun BoxScope.OpenPageScrollbar(state: LazyListState) {
    NuvioDesktopVerticalScrollbar(
        state = state,
        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 8.dp, horizontal = 4.dp),
    )
}

/** Rows fade out below the header instead of being cut off by a line. */
internal fun Modifier.fadeUnderHeader(listState: LazyListState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (listState.canScrollBackward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = 24.dp.toPx()),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
internal fun OpenPageHeader(
    title: String,
    onBack: () -> Unit,
    /** True on a page the system's own navigation bar knows nothing about, so it can't offer a way back. */
    alwaysShowBack: Boolean = false,
    titleMaxLines: Int = 1,
    /** Where the header starts, for a page that isn't right under the status bar. */
    topPadding: Dp? = null,
    /** Room to leave at the end, for a page that something floats over. */
    endPadding: Dp = OpenPagePadding,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    val nativeHeader = LocalUseNativeNavigation.current && !LocalNativeNavigationBarHidden.current
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(
                when {
                    topPadding != null -> Modifier.padding(top = topPadding)
                    nativeHeader -> Modifier
                    else -> Modifier.statusBarsPadding()
                },
            )
            .padding(start = 8.dp, end = endPadding, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!nativeHeader || alwaysShowBack) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.action_back), tint = colors.textPrimary)
            }
        }
        Text(
            if (nativeHeader) "" else title,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = titleMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (actions != null) {
            Row(Modifier.clip(CircleShape).background(openPageFrosted).padding(horizontal = 4.dp), content = actions)
        }
        FullscreenActionButton(Modifier.padding(start = 8.dp), buttonSize = 48.dp, contentColor = colors.textPrimary)
    }
}

@Composable
internal fun OpenPageTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    trailing: String? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val selected = selectedIndex == index
            Box(
                Modifier.clip(CircleShape)
                    .background(if (selected) colors.textPrimary else openPageFrosted)
                    .selectable(selected = selected, role = Role.Tab) { onSelected(index) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) colors.background else colors.textPrimary,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor)
    }
}

@Composable
internal fun OpenPagePill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.clip(CircleShape).background(openPageFrosted).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.nuvioTypeScale.bodySm, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.nuvio.colors.textPrimary, maxLines = 1,
        )
    }
}
