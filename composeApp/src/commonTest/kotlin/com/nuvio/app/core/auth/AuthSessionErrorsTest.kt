package com.nuvio.app.core.auth

import kotlin.test.Test
import kotlin.test.assertEquals

class AuthSessionErrorsTest {
    @Test
    fun aRefusedRefreshTokenEndsTheSession() {
        listOf(
            400 to "refresh_token_not_found Invalid Refresh Token: Refresh Token Not Found",
            400 to "invalid_grant Invalid Refresh Token",
            401 to "session_not_found Session from session_id claim in JWT does not exist",
            403 to "user_not_found User from sub claim in JWT does not exist",
            404 to "User not found",
        ).forEach { (status, message) ->
            assertEquals(SessionRefreshOutcome.Rejected, failedRefreshOutcome(status, message), message)
        }
    }

    @Test
    fun beingOfflineKeepsTheSession() {
        assertEquals(SessionRefreshOutcome.Unavailable, failedRefreshOutcome(statusCode = null, message = "Unable to resolve host"))
        assertEquals(SessionRefreshOutcome.Unavailable, IllegalStateException("No refresh token found in current session").toFailedRefreshOutcome())
    }

    @Test
    fun serverTroubleKeepsTheSessionWhateverTheMessage() {
        listOf(408, 429, 500, 502, 503, 504, 521).forEach { status ->
            assertEquals(SessionRefreshOutcome.Unavailable, failedRefreshOutcome(status, "invalid refresh token"), "$status")
        }
    }

    @Test
    fun anUnclearRefusalKeepsTheSession() {
        assertEquals(SessionRefreshOutcome.Unavailable, failedRefreshOutcome(401, "Invalid API key"))
        assertEquals(SessionRefreshOutcome.Unavailable, failedRefreshOutcome(403, null))
        assertEquals(SessionRefreshOutcome.Unavailable, failedRefreshOutcome(400, "Bad Request"))
    }
}
