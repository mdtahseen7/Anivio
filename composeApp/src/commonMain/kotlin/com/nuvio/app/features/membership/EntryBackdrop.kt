package com.nuvio.app.features.membership

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.random.Random

/** Suzume and Your Name, by their AniList ids. */
private val EntryBannerIds = listOf("anilist-banner-142770", "anilist-banner-21519")

/** Drawn once each time the app starts, so signing in and setting up happen in front of the same picture. */
private val entryBannerTurn by lazy { Random.nextInt(EntryBannerIds.size) }

/** The picture behind signing in and setting up, or null until it is known. */
@Composable
internal fun rememberEntryBackdropUrl(): String? {
    LaunchedEffect(Unit) { ProfileBackgroundRepository.ensureLoaded() }
    val catalog by ProfileBackgroundRepository.catalog.collectAsStateWithLifecycle()
    return entryBannerUrl(catalog, entryBannerTurn)
}

internal fun entryBannerUrl(catalog: List<ProfileBackgroundCatalogItem>, turn: Int): String? =
    EntryBannerIds.indices.firstNotNullOfOrNull { offset ->
        val id = EntryBannerIds[(turn + offset) % EntryBannerIds.size]
        catalog.firstOrNull { it.id == id }?.landscapeImageUrl
    }
