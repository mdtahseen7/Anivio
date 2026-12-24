package com.nuvio.app.features.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.fadeUnderHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.home.HomeCatalogSettingsItem
import com.nuvio.app.features.membership.ProfileBackgroundRepository
import com.nuvio.app.features.profile.ProfilePageBackdrop
import com.nuvio.app.features.profiles.ProfileBackgroundAppearanceRepository
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.settings_homescreen_collection_with_addon
import nuvio.composeapp.generated.resources.settings_homescreen_display_name
import nuvio.composeapp.generated.resources.settings_homescreen_hero_source
import nuvio.composeapp.generated.resources.settings_homescreen_hidden
import nuvio.composeapp.generated.resources.settings_homescreen_not_in_hero
import nuvio.composeapp.generated.resources.settings_homescreen_pinned
import nuvio.composeapp.generated.resources.settings_homescreen_pinned_to_top
import nuvio.composeapp.generated.resources.settings_homescreen_reorder
import nuvio.composeapp.generated.resources.settings_homescreen_visible
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableCollectionItemScope

/** Space beside a row's own content. The page adds [SettingsPageEdge] outside it. */
internal fun settingsRowPadding(isTablet: Boolean): Dp = if (isTablet) 20.dp else 16.dp

/** Outside the rows, so that a row's touch ripple reaches further than its text. */
internal val SettingsPageEdge = 4.dp

/** Above and below a row's own content, so that one row stands clear of the next. */
internal val SettingsRowSpace = 18.dp

/** Between two groups. More than a group's name has below it, so that the name stays with its own rows. */
internal val SettingsGroupSpace = 30.dp

private val SettingsIconSize = 24.dp
private val SettingsIconGap = 20.dp

/** Rows that belong together. They sit straight on the page, without a box around them. */
@Composable
internal fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), content = content)
}

/** Something on a settings page that isn't a row, lined up with the rows around it. */
@Composable
internal fun SettingsBlock(
    isTablet: Boolean,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = settingsRowPadding(isTablet), vertical = 14.dp),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

@Composable
internal fun TabletPageHeader(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Res.string.action_back),
                    tint = MaterialTheme.nuvio.colors.textPrimary,
                )
            }
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f).padding(start = if (showBack) 4.dp else settingsRowPadding(isTablet = true)),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.nuvio.colors.textPrimary,
            fontWeight = FontWeight.Bold,
        )
        if (actions != null) {
            Row(Modifier.clip(CircleShape).background(openPageFrosted).padding(horizontal = 4.dp), content = actions)
        }
    }
}

@Composable
internal fun SettingsSidebarItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val contentColor = if (selected) MaterialTheme.nuvio.colors.textPrimary else openPageDetailColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(CircleShape)
            .background(if (selected) openPageFrosted else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(SettingsIconSize), tint = contentColor)
        Spacer(Modifier.width(SettingsIconGap))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
internal fun SettingsSection(
    title: String,
    isTablet: Boolean,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = settingsRowPadding(isTablet)),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                style = MaterialTheme.nuvioTypeScale.bodySm,
                fontWeight = FontWeight.SemiBold,
                color = openPageDetailColor,
            )
            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
        content()
    }
}

@Composable
internal fun SettingsNavigationRow(
    title: String,
    description: String?,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    isTablet: Boolean,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    onClick: () -> Unit,
) {
    SettingsRow(
        title = title,
        description = description,
        icon = icon,
        enabled = enabled,
        isTablet = isTablet,
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        trailingContent = trailingContent,
    )
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    description: String? = null,
    icon: ImageVector? = null,
    checked: Boolean,
    enabled: Boolean = true,
    isTablet: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsRow(
        title = title,
        description = description,
        icon = icon,
        enabled = enabled,
        isTablet = isTablet,
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        trailingContent = { SettingsSwitch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

@Composable
private fun SettingsRow(
    title: String,
    description: String?,
    icon: ImageVector?,
    enabled: Boolean,
    isTablet: Boolean,
    modifier: Modifier,
    trailingContent: (@Composable RowScope.() -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .then(modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = settingsRowPadding(isTablet), vertical = SettingsRowSpace),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).alpha(if (enabled) NuvioTokens.Opacity.visible else tokens.opacity.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(SettingsIconSize), tint = tokens.colors.textPrimary)
                Spacer(Modifier.width(SettingsIconGap))
            }
            Column(
                Modifier.widthIn(max = if (isTablet) 560.dp else Dp.Unspecified),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!description.isNullOrBlank()) {
                    Text(text = description, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
                }
            }
        }
        if (trailingContent != null) {
            Spacer(Modifier.width(16.dp))
            trailingContent()
        }
    }
}

/** White on the blurred banner whatever the theme's accent is, so it always stands out. */
@Composable
internal fun SettingsSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    val colors = MaterialTheme.nuvio.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.background,
            checkedTrackColor = colors.textPrimary,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = colors.textPrimary,
            uncheckedTrackColor = colors.textPrimary.copy(alpha = 0.26f),
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val white = MaterialTheme.nuvio.colors.textPrimary
    val colors = SliderDefaults.colors(
        activeTrackColor = white,
        inactiveTrackColor = white.copy(alpha = 0.22f),
        disabledActiveTrackColor = white,
        disabledInactiveTrackColor = white.copy(alpha = 0.22f),
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledActiveTickColor = Color.Transparent,
        disabledInactiveTickColor = Color.Transparent,
    )
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        thumb = { Box(Modifier.size(22.dp).clip(CircleShape).background(white)) },
        track = { state ->
            SliderDefaults.Track(state, Modifier.height(5.dp), enabled = enabled, colors = colors, drawStopIndicator = null, thumbTrackGapSize = 0.dp)
        },
    )
}

/** Frosted instead of filled, so the page's artwork still shows through a field. */
@Composable
internal fun settingsTextFieldColors(): TextFieldColors {
    val colors = MaterialTheme.nuvio.colors
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
        focusedContainerColor = openPageFrosted,
        unfocusedContainerColor = openPageFrosted,
        disabledContainerColor = openPageFrosted,
        errorContainerColor = openPageFrosted,
        focusedBorderColor = colors.textPrimary.copy(alpha = 0.72f),
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        focusedLabelColor = colors.textPrimary,
        unfocusedLabelColor = openPageDetailColor,
        focusedPlaceholderColor = openPageDetailColor,
        unfocusedPlaceholderColor = openPageDetailColor,
        focusedTrailingIconColor = openPageDetailColor,
        unfocusedTrailingIconColor = openPageDetailColor,
        cursorColor = colors.textPrimary,
    )
}

/** The blurred profile banner behind every settings page. */
@Composable
internal fun SettingsBackdrop() {
    val profile = ProfileRepository.state.collectAsStateWithLifecycle().value.activeProfile
    LaunchedEffect(Unit) { ProfileBackgroundRepository.ensureLoaded() }
    LaunchedEffect(profile?.profileIndex) {
        profile?.profileIndex?.let(ProfileBackgroundAppearanceRepository::ensureLoaded)
    }
    ProfilePageBackdrop()
}

/** The rows of a settings page under a [header] that stays in place. The page's caller draws the backdrop. */
@Composable
internal fun SettingsPageList(
    listState: LazyListState,
    header: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.nuvio.colors.textPrimary) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize()) {
                header()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().fadeUnderHeader(listState),
                    contentPadding = PaddingValues(
                        start = SettingsPageEdge, end = SettingsPageEdge, top = 12.dp, bottom = nuvioSafeBottomPadding(24.dp),
                    ),
                    verticalArrangement = Arrangement.spacedBy(SettingsGroupSpace),
                    content = content,
                )
            }
        }
    }
}

/** A settings page that opens on its own rather than inside [SettingsScreen]. */
@Composable
internal fun SettingsFullScreenPage(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxSize()) {
        SettingsBackdrop()
        SettingsPageList(
            listState = rememberLazyListState(),
            header = { OpenPageHeader(title = title, onBack = onBack, titleMaxLines = 2) },
            content = content,
        )
    }
}

@Composable
internal fun HomescreenCatalogRow(
    item: HomeCatalogSettingsItem,
    isTablet: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onTitleChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    dragHandleScope: ReorderableCollectionItemScope,
    onPinnedDragAttempt: () -> Unit = {},
) {
    val tokens = MaterialTheme.nuvio
    val horizontalPadding = settingsRowPadding(isTablet)
    val verticalPadding = SettingsRowSpace
    val hapticFeedback = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onExpandedChange(!expanded) }
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
                    .then(if (isTablet) Modifier.widthIn(max = 560.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (item.isCollection) {
                        stringResource(Res.string.settings_homescreen_collection_with_addon, item.addonName)
                    } else {
                        item.addonName
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = openPageDetailColor,
                )
                Text(
                    text = buildString {
                        append(
                            if (item.enabled) {
                                stringResource(Res.string.settings_homescreen_visible)
                            } else {
                                stringResource(Res.string.settings_homescreen_hidden)
                            },
                        )
                        if (item.isCollection) {
                            if (item.isPinnedToTop) {
                                append(" • ")
                                append(stringResource(Res.string.settings_homescreen_pinned_to_top))
                            }
                        } else if (!item.isDiscoverySection) {
                            append(" • ")
                            append(
                                if (item.heroSourceEnabled) {
                                    stringResource(Res.string.settings_homescreen_hero_source)
                                } else {
                                    stringResource(Res.string.settings_homescreen_not_in_hero)
                                },
                            )
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = openPageDetailColor,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsSwitch(checked = item.enabled, onCheckedChange = onEnabledChange)
                if (item.isPinnedToTop) {
                    IconButton(
                        onClick = onPinnedDragAttempt,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = stringResource(Res.string.settings_homescreen_pinned),
                            tint = openPageDetailColor.copy(alpha = tokens.opacity.medium),
                        )
                    }
                } else {
                    IconButton(
                        modifier = with(dragHandleScope) {
                            Modifier.draggableHandle(
                                onDragStarted = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragStopped = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                            )
                        },
                        onClick = {},
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = stringResource(Res.string.settings_homescreen_reorder),
                            tint = openPageDetailColor,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = expanded && !item.isCollection) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextField(
                    value = item.customTitle,
                    onValueChange = onTitleChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(Res.string.settings_homescreen_display_name)) },
                    placeholder = { Text(item.defaultTitle) },
                    shape = tokens.shapes.compactCard,
                    colors = settingsTextFieldColors(),
                )
            }
        }
    }
}
