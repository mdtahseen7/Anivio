package com.nuvio.app.features.player

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalOnBackdrop
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.shimmer
import com.nuvio.app.features.streams.ProviderFilterRow
import com.nuvio.app.features.streams.StreamsUiState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.collections_tab_all
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageFrosted

/** What the video fades into behind a side panel. */
internal val PlayerPanelShade = Color(0xFF040408)

/** How far over the video the fade reaches before the panel's own content starts. */
private val FadeReach = 230.dp
private val DockedFadeReach = 72.dp
private val SlideDistance = 48.dp

/**
 * A panel with no edge of its own: the video fades to black towards one side, and the content sits on that.
 * The shade stays strong enough behind the content for white text over a white scene.
 */
@Composable
internal fun PlayerSidePanel(
    visible: Boolean,
    onDismiss: () -> Unit,
    width: Dp = 432.dp,
    /** False when the video has moved aside for the panel and stays in use. */
    modal: Boolean = true,
    /** For lists that take more reading: hardly any of the video shows through behind the content. */
    dark: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backgroundInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val slide = with(LocalDensity.current) { SlideDistance.roundToPx() } * direction

    PlatformBackHandler(enabled = visible, onBack = onDismiss)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(250)),
        exit = fadeOut(tween(200)),
        modifier = modifier,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (modal) {
                        Modifier.clickable(
                            interactionSource = backgroundInteraction,
                            indication = null,
                            onClick = onDismiss,
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            val resolvedWidth = minOf(maxWidth, width)
            Box(Modifier.fillMaxSize().sideFade(resolvedWidth, if (modal) FadeReach else DockedFadeReach, opaque = !modal, dark))
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .animateEnterExit(
                        enter = slideInHorizontally(tween(250)) { slide },
                        exit = slideOutHorizontally(tween(200)) { slide },
                    )
                    .width(resolvedWidth)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = panelInteraction,
                        indication = null,
                        onClick = {},
                    ),
            ) {
                CompositionLocalProvider(LocalOnBackdrop provides true) { content() }
            }
        }
    }
}

private fun Modifier.sideFade(panelWidth: Dp, reach: Dp, opaque: Boolean, dark: Boolean): Modifier = drawWithCache {
    val reachPx = reach.toPx()
    val span = panelWidth.toPx() + reachPx
    val edge = reachPx / span
    val (atEdge, atEnd) = when {
        opaque -> 1f to 1f
        dark -> 0.94f to 0.97f
        else -> 0.80f to 0.90f
    }
    // Eased, so the fade has no visible line where it begins.
    val ramp = (0..RampSteps).map { step ->
        val t = step / RampSteps.toFloat()
        edge * t to PlayerPanelShade.copy(alpha = atEdge * t * t * (3 - 2 * t))
    }
    val stops = (ramp + (1f to PlayerPanelShade.copy(alpha = atEnd))).toTypedArray()
    val start = size.width - span
    val brush = if (layoutDirection == LayoutDirection.Ltr) {
        Brush.horizontalGradient(*stops, startX = start, endX = size.width)
    } else {
        Brush.horizontalGradient(*stops, startX = span, endX = 0f)
    }
    onDrawBehind { drawRect(brush) }
}

private const val RampSteps = 8

@Composable
internal fun PlayerPanelHeader(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            color = MaterialTheme.nuvio.colors.textPrimary,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
internal fun PlayerPanelIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = openPageFrosted,
            contentColor = MaterialTheme.nuvio.colors.textPrimary,
        ),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun PlayerDialogButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tokens = MaterialTheme.nuvio

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else tokens.opacity.disabled)
            .clip(CircleShape)
            .background(openPageFrosted)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = tokens.colors.textPrimary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PlayerModalLoading(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(24.dp),
        )
    }
}

/** The panel's title and its choices in one: a row of big words, with the chosen one bright. */
@Composable
internal fun PlayerPanelWords(
    words: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.nuvio.colors
    val listState = rememberLazyListState()
    var positioned by remember { mutableStateOf(false) }
    LaunchedEffect(selectedIndex) {
        if (selectedIndex !in words.indices) return@LaunchedEffect
        if (positioned) listState.animateScrollToItem(selectedIndex) else listState.scrollToItem(selectedIndex)
        positioned = true
    }
    LazyRow(
        state = listState,
        modifier = modifier.selectableGroup().fadeAtSides(listState),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(words) { index, word ->
            val selected = index == selectedIndex
            val color = colors.textPrimary.copy(alpha = if (selected) 1f else 0.62f)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .selectable(selected = selected, role = Role.Tab) { onSelected(index) }
                    .heightIn(min = 44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(word, color = color, style = MaterialTheme.nuvioTypeScale.titleMd, maxLines = 1)
            }
        }
    }
}

internal fun Modifier.fadeAtSides(listState: LazyListState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val fade = 28.dp.toPx()
        val ltr = layoutDirection == LayoutDirection.Ltr
        val moreOnLeft = if (ltr) listState.canScrollBackward else listState.canScrollForward
        val moreOnRight = if (ltr) listState.canScrollForward else listState.canScrollBackward
        if (moreOnLeft) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = fade), blendMode = BlendMode.DstIn)
        }
        if (moreOnRight) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width),
                blendMode = BlendMode.DstIn,
            )
        }
    }
