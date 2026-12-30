package com.nuvio.app.features.settings

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_top_bar_style_buttons
import nuvio.composeapp.generated.resources.home_top_bar_style_title
import org.jetbrains.compose.resources.StringResource

/** What sits above Home. */
enum class HomeTopBarStyle(
    val key: String,
    val labelRes: StringResource,
) {
    /** The bell, the Anime and Manga switch, and search. */
    BUTTONS("buttons", Res.string.home_top_bar_style_buttons),

    /** Only the word Anime or Manga, which opens to the other one. */
    TITLE("title", Res.string.home_top_bar_style_title),
    ;

    companion object {
        fun fromKey(key: String?): HomeTopBarStyle =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BUTTONS
    }
}
