package com.nuvio.app.features.details.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.nuvio.app.features.anime.AnimeSeason
import com.nuvio.app.features.anime.AnimeSeasons
import com.nuvio.app.features.details.MetaDetails

/** The season tabs of an info page. [meta] is the title whose episodes stand under them, null when it didn't load. */
internal class AnimeSeasonsUi(
    val seasons: List<AnimeSeason>,
    val chosen: AnimeSeason,
    val meta: MetaDetails?,
    val isLoading: Boolean,
    val onSelect: (AnimeSeason) -> Unit,
)

/** Null when the title on the page has no other seasons, or is not one of them itself. */
@Composable
internal fun rememberAnimeSeasonsUi(page: MetaDetails?): AnimeSeasonsUi? {
    val seasons by produceState(
        emptyList<AnimeSeason>(),
        page?.id,
        page?.animeEpisodeIds,
        page?.franchiseRelations,
        page?.videos?.isEmpty(),
    ) {
        if (page != null) value = AnimeSeasons.of(page)
    }
    var chosenId by rememberSaveable(page?.id) { mutableStateOf<String?>(null) }
    var loaded by remember(page?.id) { mutableStateOf<MetaDetails?>(null) }
    var failedId by remember(page?.id) { mutableStateOf<String?>(null) }
    var attempt by remember(page?.id) { mutableIntStateOf(0) }

    val own = seasons.firstOrNull { it.id == page?.id }
    val chosen = seasons.firstOrNull { it.id == chosenId } ?: own
    val other = chosen?.takeIf { it != own }
    LaunchedEffect(page?.type, other, attempt) {
        if (page == null || other == null || loaded?.id == other.id) return@LaunchedEffect
        failedId = null
        // Only now is another season asked for: nothing is loaded for tabs that nobody opens.
        val meta = AnimeSeasons.load(page.type, other)
        if (meta != null) loaded = meta else failedId = other.id
    }

    if (page == null || own == null || chosen == null || seasons.size < 2) return null
    val otherMeta = loaded?.takeIf { it.id == other?.id }
    return AnimeSeasonsUi(
        seasons = seasons,
        chosen = chosen,
        meta = if (other == null) page else otherMeta,
        isLoading = other != null && otherMeta == null && failedId != other.id,
        onSelect = { season ->
            if (season.id == failedId) attempt++
            chosenId = season.id
        },
    )
}
