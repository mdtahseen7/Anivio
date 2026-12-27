package com.nuvio.app.core.anilist

import kotlinx.serialization.Serializable

/** One portrait poster that could fill the home banner. */
@Serializable
data class PosterArt(
    val url: String,
    /** Pixels across the picture at [url]. */
    val width: Int,
    /** The show's title is printed on the picture, as far as its source says. */
    val hasTitle: Boolean,
)

/** About what a phone can show; beyond it a bigger file only loads more slowly. */
internal const val FULL_POSTER_WIDTH = 1_400

/**
 * Best first: posters without a printed title, because the banner draws the logo itself, then the
 * sharpest. Between equals the given order decides, so each source passes its best-rated first.
 */
internal fun List<PosterArt>.bestPostersFirst(usefulWidth: Int = FULL_POSTER_WIDTH): List<PosterArt> =
    sortedWith(compareBy<PosterArt> { it.hasTitle }.thenByDescending { minOf(it.width, usefulWidth) })

/** All a source needs to keep: its best poster without a title and its best one with. */
internal fun List<PosterArt>.bestOfEachKind(): List<PosterArt> =
    bestPostersFirst().distinctBy { it.hasTitle }

/**
 * The picture behind a title on the home banner:
 *
 * 1. a portrait poster without the title printed on it, the sharpest one;
 * 2. another good portrait poster ([posters] with a title, then [otherPoster]);
 * 3. the wide artwork, cropped by the banner.
 *
 * Null leaves the banner with the item's own cover, which for AniList is a small one.
 */
internal fun pickHeroPoster(
    posters: List<PosterArt>,
    otherPoster: String?,
    wideArtwork: String?,
    usefulWidth: Int = FULL_POSTER_WIDTH,
): String? = posters.bestPostersFirst(usefulWidth).firstOrNull()?.url
    ?: otherPoster?.takeIf { it.isNotBlank() }
    ?: wideArtwork?.takeIf { it.isNotBlank() }
