package com.nuvio.app.features.details

import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_MAL
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TMDB

/**
 * The site a title's score was read from.
 *
 * `imdbRating` keeps its name because addons, the home cache and library sync all use it, but it
 * holds whichever score the metadata source had. A null source means nobody recorded where the
 * score came from (one cached by an older version, say), and it is then shown without a site name.
 */
enum class RatingSource {
    IMDB,
    TMDB,
    ANILIST,
    MAL,
    KITSU,
}

/**
 * Addons put their score in a field that is itself called `imdbRating`, so it is taken at its word,
 * except for Kitsu entries: Kitsu catalogs can carry Kitsu's own average in that field.
 */
internal fun addonRatingSource(id: String): RatingSource? =
    RatingSource.IMDB.takeUnless { id.startsWith("kitsu:", ignoreCase = true) }

/**
 * The title's own score, or null when there is none or the MDBList row below already covers it:
 * either with the same site's score, or with IMDb's, which has always taken its place.
 */
internal fun MetaDetails.standaloneRating(): String? {
    val listedElsewhere = externalRatings.any { rating ->
        rating.source == PROVIDER_IMDB || rating.source == ratingSource?.mdbListProvider
    }
    return imdbRating
        ?.takeUnless { listedElsewhere }
        ?.takeIf { raw -> raw.toDoubleOrNull()?.let { it > 0.0 } == true }
}

private val RatingSource.mdbListProvider: String?
    get() = when (this) {
        RatingSource.IMDB -> PROVIDER_IMDB
        RatingSource.TMDB -> PROVIDER_TMDB
        RatingSource.MAL -> PROVIDER_MAL
        RatingSource.ANILIST, RatingSource.KITSU -> null
    }
