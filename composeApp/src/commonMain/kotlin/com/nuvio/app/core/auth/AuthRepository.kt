package com.nuvio.app.core.auth

import co.touchlab.kermit.Logger
import com.nuvio.app.core.ANIVIO_WEBSITE_URL
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.core.storage.LocalAccountDataCleaner
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

object AuthRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("AuthRepository")

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var initialized = false
    private var sessionStatusJob: Job? = null
    private var validatedRemoteUserId: String? = null
    private val refreshMutex = Mutex()

    fun initialize() {
        if (initialized) return
        initialized = true

        val savedAnonId = AuthStorage.loadAnonymousUserId()
        if (savedAnonId != null) {
            _state.value = AuthState.Authenticated(
                userId = savedAnonId,
                email = null,
                isAnonymous = true,
            )
        }

        sessionStatusJob = scope.launch {
            SupabaseProvider.client.auth.sessionStatus.collect { status ->
                if (AuthStorage.loadAnonymousUserId() != null) return@collect
                when (status) {
                    is SessionStatus.Authenticated -> {
                        val user = status.session.user
                        val userId = user?.id.orEmpty()
                        if (!validateRemoteSession(userId)) return@collect
                        _state.value = AuthState.Authenticated(
                            userId = userId,
                            email = user?.email,
                            isAnonymous = false,
                        )
                    }
                    is SessionStatus.NotAuthenticated -> {
                        _state.value = AuthState.Unauthenticated
                    }
                    is SessionStatus.Initializing -> {
                        if (AuthStorage.loadAnonymousUserId() == null) {
                            _state.value = AuthState.Loading
                        }
                    }
                    is SessionStatus.RefreshFailure -> keepSignedInWhileRefreshFails()
                }
            }
        }
    }

    /**
     * The session couldn't be refreshed because the server is out of reach, and Supabase keeps retrying.
     * The account stays signed in meanwhile. After a cold start nothing is signed in yet, so the stored
     * session says who it is.
     */
    private suspend fun keepSignedInWhileRefreshFails() {
        if (_state.value is AuthState.Authenticated) return
        val user = runCatching { SupabaseProvider.client.auth.sessionManager.loadSession()?.user }
            .onFailure { error -> log.w(error) { "Unable to read the stored session" } }
            .getOrNull()
        _state.value = if (user == null) {
            AuthState.Unauthenticated
        } else {
            AuthState.Authenticated(userId = user.id, email = user.email, isAnonymous = false)
        }
    }

    private suspend fun validateRemoteSession(userId: String): Boolean {
        if (userId.isBlank() || validatedRemoteUserId == userId) return true

        return runCatching {
            SupabaseProvider.client.auth.retrieveUserForCurrentSession(false)
            validatedRemoteUserId = userId
            true
        }.getOrElse { e ->
            if (!isInvalidRemoteSessionError(e)) {
                log.w(e) { "Unable to validate stored Supabase session; keeping cached auth state" }
                return true
            }
            // A 401 here usually means the access token expired and the auto-refresher lost the
            // race with the first sync call — the refresh token is still fine. Wiping everything
            // at this point destroyed the user's logins and local data for no reason, so attempt
            // a refresh-and-retry first and only wipe when the refresh token itself is rejected.
            when (refreshSessionAfterRejection(source = "Session validation")) {
                SessionRefreshOutcome.Refreshed -> Unit
                SessionRefreshOutcome.Unavailable -> return true
                SessionRefreshOutcome.Rejected -> {
                    log.w(e) { "Stored Supabase session no longer belongs to an active account; clearing local auth" }
                    clearLocalSessionAfterRemoteInvalidation()
                    return false
                }
            }
            runCatching {
                SupabaseProvider.client.auth.retrieveUserForCurrentSession(false)
                validatedRemoteUserId = userId
                true
            }.getOrElse { retryError ->
                if (isInvalidRemoteSessionError(retryError)) {
                    log.w(retryError) { "Session rejected even after refresh; clearing local auth" }
                    clearLocalSessionAfterRemoteInvalidation()
                    false
                } else {
                    log.w(retryError) { "Session validation retry failed non-fatally; keeping cached auth state" }
                    true
                }
            }
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    fun signInAnonymously() {
        _error.value = null
        val userId = Uuid.random().toString()
        AuthStorage.saveAnonymousUserId(userId)
        _state.value = AuthState.Authenticated(
            userId = userId,
            email = null,
            isAnonymous = true,
        )
    }

    suspend fun signUpWithEmail(email: String, password: String): Result<Unit> = runCatching {
        _error.value = null
        SupabaseProvider.client.auth.signUpWith(Email) {
            this.email = email
            this.password = password
        }
        Unit
    }.onFailure { e ->
        log.e(e) { "Email sign-up failed" }
        _error.value = e.safeAuthErrorDescription()
            ?: getString(Res.string.auth_sign_up_failed)
    }

    suspend fun signInWithEmail(email: String, password: String): Result<Unit> = runCatching {
        _error.value = null
        SupabaseProvider.client.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }.onFailure { e ->
        log.e(e) { "Email sign-in failed" }
        _error.value = e.safeAuthErrorDescription()
            ?: getString(Res.string.auth_sign_in_failed)
    }

    /** Emails a link to the website's page for choosing a new password. */
    suspend fun sendPasswordReset(email: String): Result<Unit> = runCatching {
        _error.value = null
        SupabaseProvider.client.auth.resetPasswordForEmail(
            email = email.trim(),
            redirectUrl = "$ANIVIO_WEBSITE_URL/account/recovery",
        )
    }.onFailure { e ->
        log.e(e) { "Password reset request failed" }
        _error.value = e.safeAuthErrorDescription()
            ?: getString(Res.string.compose_auth_reset_failed)
    }

    suspend fun signOut(): Result<Unit> {
        _error.value = null
        val anonymousRead = runCatching { AuthStorage.loadAnonymousUserId() }
        val wasAnonymous = anonymousRead.getOrNull() != null
        val anonymousClear = runCatching { AuthStorage.clearAnonymousUserId() }
        validatedRemoteUserId = null
        val remoteSignOut = if (wasAnonymous) {
            Result.success(Unit)
        } else {
            runCatching { SupabaseProvider.client.auth.signOut() }
        }

        val fallbackSessionClear = if (remoteSignOut.isFailure) {
            runCatching { SupabaseProvider.client.auth.clearSession() }
                .onFailure { error -> log.w(error) { "Failed to clear Supabase session after sign-out failure" } }
        } else {
            Result.success(Unit)
        }
        val localCleanup = runCatching { LocalAccountDataCleaner.wipe() }
        _state.value = AuthState.Unauthenticated

        val failure = anonymousRead.exceptionOrNull()
            ?: anonymousClear.exceptionOrNull()
            ?: remoteSignOut.exceptionOrNull()
            ?: fallbackSessionClear.exceptionOrNull()
            ?: localCleanup.exceptionOrNull()
        val cancellation = remoteSignOut.exceptionOrNull() as? CancellationException
            ?: fallbackSessionClear.exceptionOrNull() as? CancellationException
        if (cancellation != null) throw cancellation
        return if (failure == null) {
            Result.success(Unit)
        } else {
            log.e(failure) { "Sign-out did not complete cleanly; all local cleanup steps were attempted" }
            _error.value = failure.message ?: runCatching {
                getString(Res.string.auth_sign_out_failed)
            }.getOrDefault("Sign out failed")
            Result.failure(failure)
        }
    }

    suspend fun prepareForServerSwitch(): Result<Unit> {
        _error.value = null
        val anonymousClear = runCatching { AuthStorage.clearAnonymousUserId() }
        validatedRemoteUserId = null
        val sessionClear = runCatching { SupabaseProvider.client.auth.clearSession() }
        _state.value = AuthState.Unauthenticated
        val failure = anonymousClear.exceptionOrNull() ?: sessionClear.exceptionOrNull()
        val cancellation = sessionClear.exceptionOrNull() as? CancellationException
        if (cancellation != null) throw cancellation
        return if (failure == null) Result.success(Unit) else Result.failure(failure)
    }

    fun reinitialize() {
        sessionStatusJob?.cancel()
        sessionStatusJob = null
        initialized = false
        validatedRemoteUserId = null
        _state.value = AuthState.Loading
        initialize()
    }

    suspend fun signOutIfSessionInvalid(error: Throwable, source: String): Boolean {
        if (!isInvalidRemoteSessionError(error)) return false

        // Same protection as validateRemoteSession: an expired access token reaching a sync call
        // before the auto-refresher produces a 401 even though the refresh token is still valid.
        // Try to recover the session first; only wipe when the server refuses the refresh token. A
        // refresh that fails because the server is out of reach says nothing about the account.
        when (refreshSessionAfterRejection(source)) {
            SessionRefreshOutcome.Refreshed -> {
                log.i { "$source failed with an auth rejection but the session recovered via refresh; keeping local data" }
                return false
            }
            SessionRefreshOutcome.Unavailable -> return false
            SessionRefreshOutcome.Rejected -> Unit
        }

        log.w(error) { "$source failed because the current Supabase account/session is no longer valid; clearing local auth" }
        clearLocalSessionAfterRemoteInvalidation()
        return true
    }

    private suspend fun refreshSessionAfterRejection(source: String): SessionRefreshOutcome = refreshMutex.withLock {
        val auth = SupabaseProvider.client.auth
        val refreshToken = auth.currentSessionOrNull()?.refreshToken
        try {
            auth.refreshCurrentSession()
            SessionRefreshOutcome.Refreshed
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w(error) { "$source: session refresh after auth rejection failed" }
            // Supabase's own refresh may have used the same token first; then the session is fine.
            val currentToken = auth.currentSessionOrNull()?.refreshToken
            if (currentToken != null && currentToken != refreshToken) {
                SessionRefreshOutcome.Refreshed
            } else {
                error.toFailedRefreshOutcome()
            }
        }
    }

    private suspend fun clearLocalSessionAfterRemoteInvalidation() {
        _error.value = null
        AuthStorage.clearAnonymousUserId()
        validatedRemoteUserId = null
        runCatching {
            SupabaseProvider.client.auth.clearSession()
        }.onFailure { e ->
            log.w(e) { "Failed to clear Supabase session after remote invalidation; continuing local reset" }
        }
        val localCleanup = runCatching { LocalAccountDataCleaner.wipe() }
        _state.value = AuthState.Unauthenticated
        localCleanup.onFailure { error ->
            log.e(error) { "Local account cleanup failed after remote session invalidation" }
        }
    }

    suspend fun deleteAccount(): Result<Unit> = runCatching {
        _error.value = null
        SupabaseProvider.client.functions.invoke("delete-account")
        // The account is gone now, so its session can fail to sign out. That must not read as a failed deletion.
        runCatching { SupabaseProvider.client.auth.clearSession() }
            .onFailure { error -> log.w(error) { "Failed to clear the session of a deleted account" } }
        validatedRemoteUserId = null
        try {
            LocalAccountDataCleaner.wipe()
        } finally {
            _state.value = AuthState.Unauthenticated
        }
    }.onFailure { e ->
        log.e(e) { "Account deletion failed" }
        _error.value = e.message ?: getString(Res.string.auth_account_deletion_failed)
    }

    fun clearError() {
        _error.value = null
    }

    private fun isInvalidRemoteSessionError(error: Throwable): Boolean {
        val restError = error.findCause<RestException>()
        if (restError?.statusCode == 401 || restError?.statusCode == 403) return true

        val message = buildString {
            append(error.message.orEmpty())
            if (restError != null) {
                append(' ')
                append(restError.error)
                append(' ')
                append(restError.description)
            }
        }.lowercase()

        return (
            "jwt" in message &&
                ("invalid" in message || "expired" in message || "malformed" in message)
            ) || (
            "user" in message &&
                ("does not exist" in message || "not found" in message || "deleted" in message)
            ) || (
            "foreign key" in message &&
                ("auth.users" in message || "user_id" in message)
            )
    }

    private fun Throwable.safeAuthErrorDescription(): String? =
        findCause<AuthRestException>()
            ?.errorDescription
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: findCause<RestException>()
                ?.description
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
}
