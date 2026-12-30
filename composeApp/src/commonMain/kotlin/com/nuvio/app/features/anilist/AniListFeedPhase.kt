package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.AniListRateLimitedException
import com.nuvio.app.core.anilist.AniListSignInRejectedException
import com.nuvio.app.core.anilist.AniListUnavailableException

/**
 * What a screen that needs the signed-in AniList account should show.
 *
 * Being connected is known locally before anything loads, so only [NOT_CONNECTED] may ask the user
 * to connect. A slow or failed request is never a reason to.
 */
enum class AniListFeedPhase { NOT_CONNECTED, LOADING, FAILED, READY }

internal fun aniListFeedPhase(
    isConnected: Boolean,
    isLoading: Boolean,
    isLoaded: Boolean,
    hasItems: Boolean,
    hasError: Boolean,
): AniListFeedPhase = when {
    !isConnected -> AniListFeedPhase.NOT_CONNECTED
    hasItems -> AniListFeedPhase.READY
    isLoading -> AniListFeedPhase.LOADING
    hasError -> AniListFeedPhase.FAILED
    isLoaded -> AniListFeedPhase.READY
    else -> AniListFeedPhase.LOADING
}

/** A readable reason for a failed AniList request, without leaking status codes or host names. */
internal fun Throwable.aniListFeedErrorMessage(): String = when (this) {
    is AniListSignInRejectedException ->
        "AniList no longer accepts your sign-in. Reconnect it in Settings → Tracking."
    is AniListRateLimitedException -> "AniList is busy right now. Try again in a minute."
    is AniListUnavailableException -> "AniList is down right now. Try again later."
    is IllegalStateException -> "AniList couldn't answer that. Try again."
    else -> "Couldn't reach AniList. Check your connection and try again."
}
