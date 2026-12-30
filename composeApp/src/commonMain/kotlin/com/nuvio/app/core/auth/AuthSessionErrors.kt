package com.nuvio.app.core.auth

import io.github.jan.supabase.exceptions.RestException

/** What a session refresh says about the account signed in on this device. */
internal enum class SessionRefreshOutcome {
    /** The session is valid again. */
    Refreshed,

    /** The server refused the refresh token, so this session can't come back. */
    Rejected,

    /** Offline, a server error or an unclear answer. It says nothing about the session. */
    Unavailable,
}

private val rejectedRefreshMarkers = listOf(
    "invalid refresh token",
    "refresh token is not valid",
    "refresh token not found",
    "refresh_token_not_found",
    "invalid_grant",
    "session not found",
    "session_not_found",
    "session_expired",
    "invalid session",
    "user not found",
    "user_not_found",
    "user does not exist",
)

internal inline fun <reified T : Throwable> Throwable.findCause(): T? {
    var current: Throwable? = this
    while (current != null) {
        if (current is T) return current
        current = current.cause
    }
    return null
}

internal fun Throwable.toFailedRefreshOutcome(): SessionRefreshOutcome {
    val restError = findCause<RestException>() ?: return SessionRefreshOutcome.Unavailable
    return failedRefreshOutcome(
        statusCode = restError.statusCode,
        message = listOf(restError.error, restError.description, restError.message).joinToString(" "),
    )
}

/** Only a clear refusal by the server ends a session; everything else may be a passing problem. */
internal fun failedRefreshOutcome(statusCode: Int?, message: String?): SessionRefreshOutcome {
    if (statusCode !in REFUSAL_STATUS_CODES) return SessionRefreshOutcome.Unavailable
    val normalized = message.orEmpty().lowercase()
    return if (rejectedRefreshMarkers.any(normalized::contains)) {
        SessionRefreshOutcome.Rejected
    } else {
        SessionRefreshOutcome.Unavailable
    }
}

private val REFUSAL_STATUS_CODES = setOf(400, 401, 403, 404)
