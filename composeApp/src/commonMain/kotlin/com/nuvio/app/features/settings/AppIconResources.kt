package com.nuvio.app.features.settings

import nuvio.composeapp.generated.resources.app_icon_anivio_transparent
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

internal val AppIconOption.labelResource: StringResource
    get() = when (this) {
        AppIconOption.ANIVIO -> Res.string.settings_appearance_app_icon_anivio
        AppIconOption.AV -> Res.string.settings_appearance_app_icon_av
        AppIconOption.ORIGINAL -> Res.string.settings_appearance_app_icon_original
        AppIconOption.ARCTIC_BLUE -> Res.string.settings_appearance_app_icon_arctic_blue
        AppIconOption.EMERALD -> Res.string.settings_appearance_app_icon_emerald
        AppIconOption.ROSE_GOLD -> Res.string.settings_appearance_app_icon_rose_gold
        AppIconOption.COPPER -> Res.string.settings_appearance_app_icon_copper
        AppIconOption.GRAPHITE -> Res.string.settings_appearance_app_icon_graphite
    }

internal val AppIconOption.previewResource: DrawableResource
    get() = when (this) {
        AppIconOption.ANIVIO -> Res.drawable.app_icon_anivio
        AppIconOption.AV -> Res.drawable.app_icon_av
        AppIconOption.ORIGINAL -> Res.drawable.app_icon_original
        AppIconOption.ARCTIC_BLUE -> Res.drawable.app_icon_arctic_blue
        AppIconOption.EMERALD -> Res.drawable.app_icon_emerald
        AppIconOption.ROSE_GOLD -> Res.drawable.app_icon_rose_gold
        AppIconOption.COPPER -> Res.drawable.app_icon_copper
        AppIconOption.GRAPHITE -> Res.drawable.app_icon_graphite
    }
internal val AppIconOption.transparentPreviewResource: DrawableResource
    get() = when (this) {
        AppIconOption.ANIVIO -> Res.drawable.app_icon_anivio_transparent
        AppIconOption.AV -> Res.drawable.app_icon_av_transparent
        AppIconOption.ORIGINAL -> Res.drawable.app_icon_original_transparent
        AppIconOption.ARCTIC_BLUE -> Res.drawable.app_icon_arctic_blue_transparent
        AppIconOption.EMERALD -> Res.drawable.app_icon_emerald_transparent
        AppIconOption.ROSE_GOLD -> Res.drawable.app_icon_rose_gold_transparent
        AppIconOption.COPPER -> Res.drawable.app_icon_copper_transparent
        AppIconOption.GRAPHITE -> Res.drawable.app_icon_graphite_transparent
    }
