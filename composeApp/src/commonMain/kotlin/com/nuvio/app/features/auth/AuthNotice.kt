package com.nuvio.app.features.auth

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_auth_email_required
import nuvio.composeapp.generated.resources.compose_auth_password_required
import nuvio.composeapp.generated.resources.compose_auth_password_too_short
import nuvio.composeapp.generated.resources.compose_auth_reset_email_required
import nuvio.composeapp.generated.resources.compose_auth_reset_sent
import org.jetbrains.compose.resources.StringResource

/** The same minimum as sign-up on the website. */
internal const val MIN_NEW_PASSWORD_LENGTH = 8

/** What the sign-in form itself has to say, as opposed to an error from the server. */
internal enum class AuthNotice(val text: StringResource) {
    EmailMissing(Res.string.compose_auth_email_required),
    PasswordMissing(Res.string.compose_auth_password_required),
    PasswordTooShort(Res.string.compose_auth_password_too_short),
    ResetEmailMissing(Res.string.compose_auth_reset_email_required),
    ResetSent(Res.string.compose_auth_reset_sent),
}

/** Older accounts can have a shorter password, so the length only counts for a new one. */
internal fun authFormProblem(email: String, password: String, isSignUp: Boolean): AuthNotice? = when {
    email.isBlank() -> AuthNotice.EmailMissing
    password.isEmpty() -> AuthNotice.PasswordMissing
    isSignUp && password.length < MIN_NEW_PASSWORD_LENGTH -> AuthNotice.PasswordTooShort
    else -> null
}
