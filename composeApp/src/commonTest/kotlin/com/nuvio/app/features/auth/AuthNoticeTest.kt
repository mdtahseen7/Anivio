package com.nuvio.app.features.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AuthNoticeTest {
    @Test
    fun missingFieldsAreNamed() {
        assertEquals(AuthNotice.EmailMissing, authFormProblem(" ", "password", isSignUp = false))
        assertEquals(AuthNotice.PasswordMissing, authFormProblem("a@example.test", "", isSignUp = false))
    }

    @Test
    fun onlyANewPasswordHasToBeLongEnough() {
        assertEquals(AuthNotice.PasswordTooShort, authFormProblem("a@example.test", "1234567", isSignUp = true))
        assertNull(authFormProblem("a@example.test", "12345678", isSignUp = true))
        assertNull(authFormProblem("a@example.test", "123456", isSignUp = false))
    }
}
