package com.nuvio.app.features.discord

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Android Discord Rich Presence repository: signs in, checks the login against the REST API and
 * turns player updates into activities on the person's profile.
 *
 * "Sign in with Discord" asks for the Social SDK's presence scope and shows the activity through
 * [DiscordActivitySession]. A token entered by hand keeps using [DiscordGatewayClient].
 *
 * Ported from Luna-Native's Kizzy-style implementation (user-gateway presence, external-asset
 * registration for cover art).
 */
internal object DiscordAuthRepository : DiscordAuthController {
    private const val API_BASE = "https://discord.com/api/v9"
    private const val OAUTH_AUTHORIZE_URL = "https://discord.com/oauth2/authorize"
    private const val OAUTH_TOKEN_URL = "https://discord.com/api/oauth2/token"
    private const val OAUTH_REDIRECT_URI = "anivio://auth/discord"

    /** The last one lets the app show an activity. Discord offers it once the app's Social SDK is on. */
    private const val OAUTH_SCOPE = "identify openid sdk.social_layer_presence"
    private const val OAUTH_STATE_BYTES = 16
    private const val OAUTH_VERIFIER_BYTES = 32

    private val log = Logger.withTag("DiscordRpc")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val externalAssetCache = ConcurrentHashMap<String, String>()

    private val _uiState = MutableStateFlow(DiscordAuthUiState())
    override val uiState: StateFlow<DiscordAuthUiState> = _uiState.asStateFlow()

    private var gateway: DiscordGatewayClient? = null
    private var hasLoaded = false

    @Volatile
    private var login: DiscordLogin? = null
    private val loginLock = Mutex()
    private var activitySession: DiscordActivitySession? = null
    private var signInCheck: Job? = null
    private var watchUpdate: Job? = null

    private var pendingOAuthState: String? = null
    private var pendingCodeVerifier: String? = null
    private var pendingOAuthStartedAtMs: Long = 0L

    override fun ensureLoaded() {
        if (hasLoaded) return
        hasLoaded = true
        val storedUser = DiscordAuthStorage.loadSession()
        val storedLogin = DiscordAuthStorage.loadLogin()
        if (storedUser == null || storedLogin == null) {
            _uiState.value = DiscordAuthUiState(rpcEnabled = DiscordAuthStorage.loadRpcEnabled())
            return
        }
        login = storedLogin
        _uiState.value = DiscordAuthUiState(
            mode = DiscordConnectionMode.CONNECTED,
            rpcEnabled = DiscordAuthStorage.loadRpcEnabled(),
            user = storedUser,
        )
        if (_uiState.value.rpcEnabled) {
            connectPresence()
        }
    }

    override suspend fun refreshUser() {
        val held = login ?: return
        val current = if (held.isSignIn && held.canShowActivity) {
            (currentLogin() as? LoginCheck.Ready)?.login ?: return
        } else {
            held
        }
        rememberUser(fetchCurrentUser(current.token) ?: return)
    }

    override suspend fun connectWithToken(rawToken: String): Boolean {
        val trimmed = rawToken.trim()
        if (trimmed.isEmpty()) return false
        _uiState.value = _uiState.value.copy(isVerifying = true, error = null)
        val user = fetchCurrentUser(trimmed)
        if (user == null) {
            _uiState.value = _uiState.value.copy(isVerifying = false, error = DiscordAuthError.TOKEN_INVALID)
            return false
        }
        useLogin(DiscordLogin(trimmed), user)
        return true
    }

    private fun useLogin(newLogin: DiscordLogin, user: DiscordUser) {
        gateway?.disconnect()
        gateway = null
        activitySession?.stop()
        activitySession = null
        externalAssetCache.clear()
        DiscordAuthStorage.saveSession(newLogin, user)
        login = newLogin
        _uiState.value = DiscordAuthUiState(
            mode = DiscordConnectionMode.CONNECTED,
            rpcEnabled = _uiState.value.rpcEnabled,
            user = user,
        )
        if (_uiState.value.rpcEnabled) connectPresence()
    }

    private fun rememberUser(user: DiscordUser) {
        val held = login ?: return
        val state = _uiState.value
        if (state.mode != DiscordConnectionMode.CONNECTED || user == state.user) return
        DiscordAuthStorage.saveSession(held, user)
        _uiState.update { it.copy(user = user) }
    }

    override fun oAuthAuthorizeUrl(): String? {
        val clientId = DiscordConfig.APP_ID.trim()
        if (clientId.isBlank()) {
            _uiState.value = _uiState.value.copy(error = DiscordAuthError.MISSING_CLIENT_ID)
            return null
        }
        val state = generateRandomBase64Url(OAUTH_STATE_BYTES)
        val verifier = generateRandomBase64Url(OAUTH_VERIFIER_BYTES)
        val challenge = pkceChallenge(verifier) ?: return null
        pendingOAuthState = state
        pendingCodeVerifier = verifier
        pendingOAuthStartedAtMs = System.currentTimeMillis()
        _uiState.value = _uiState.value.copy(isVerifying = false, error = null)
        return buildString {
            append(OAUTH_AUTHORIZE_URL)
            append("?client_id=").append(urlEncode(clientId))
            append("&response_type=code")
            append("&redirect_uri=").append(urlEncode(OAUTH_REDIRECT_URI))
            append("&scope=").append(urlEncode(OAUTH_SCOPE))
            append("&state=").append(urlEncode(state))
            append("&code_challenge=").append(urlEncode(challenge))
            append("&code_challenge_method=S256")
        }
    }

    override fun handleAuthCallback(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith(OAUTH_REDIRECT_URI, ignoreCase = true)) return false
        val code = extractQueryParam(trimmed, "code")
        val state = extractQueryParam(trimmed, "state")
        val error = extractQueryParam(trimmed, "error")
        if (!error.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(
                error = if (error == "invalid_scope") {
                    DiscordAuthError.OAUTH_NOT_ENABLED
                } else {
                    DiscordAuthError.OAUTH_FAILED
                },
            )
            clearPendingOAuth()
            return true
        }
        if (code.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(error = DiscordAuthError.OAUTH_FAILED)
            return true
        }
        val expectedState = pendingOAuthState
        if (expectedState != null && state != expectedState) {
            _uiState.value = _uiState.value.copy(error = DiscordAuthError.OAUTH_FAILED)
            clearPendingOAuth()
            return true
        }
        if (System.currentTimeMillis() - pendingOAuthStartedAtMs > 10 * 60 * 1000L) {
            _uiState.value = _uiState.value.copy(error = DiscordAuthError.OAUTH_FAILED)
            clearPendingOAuth()
            return true
        }
        val verifier = pendingCodeVerifier
        if (verifier.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(error = DiscordAuthError.OAUTH_FAILED)
            return true
        }
        // Exchange code for token
        _uiState.value = _uiState.value.copy(isVerifying = true, error = null)
        scope.launch {
            val newLogin = readLogin(exchangeCode(code, verifier))
            clearPendingOAuth()
            if (newLogin == null) {
                _uiState.value = _uiState.value.copy(isVerifying = false, error = DiscordAuthError.OAUTH_FAILED)
                return@launch
            }
            val user = fetchCurrentUser(newLogin.token)
            if (user == null) {
                _uiState.value = _uiState.value.copy(isVerifying = false, error = DiscordAuthError.OAUTH_FAILED)
                return@launch
            }
            useLogin(newLogin, user)
        }
        return true
    }

    private fun clearPendingOAuth() {
        pendingOAuthState = null
        pendingCodeVerifier = null
        pendingOAuthStartedAtMs = 0L
    }

    private fun generateRandomBase64Url(bytes: Int): String {
        val random = java.security.SecureRandom()
        val buf = ByteArray(bytes)
        random.nextBytes(buf)
        return android.util.Base64.encodeToString(buf, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
    }

    private fun pkceChallenge(verifier: String): String? = try {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(verifier.toByteArray(Charsets.US_ASCII))
        android.util.Base64.encodeToString(hash, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
    } catch (_: Exception) {
        null
    }

    private fun urlEncode(value: String): String = try {
        java.net.URLEncoder.encode(value, "UTF-8")
    } catch (_: Exception) {
        value
    }

    private fun extractQueryParam(url: String, key: String): String? {
        val qIndex = url.indexOf('?')
        val query = if (qIndex >= 0) url.substring(qIndex + 1) else return null
        // Handle fragment vs query: Discord may return in query
        val fragmentIndex = query.indexOf('#')
        val cleanQuery = if (fragmentIndex >= 0) query.substring(0, fragmentIndex) else query
        cleanQuery.split('&').forEach { param ->
            val eq = param.indexOf('=')
            if (eq > 0) {
                val k = try { java.net.URLDecoder.decode(param.substring(0, eq), "UTF-8") } catch (_: Exception) { param.substring(0, eq) }
                if (k == key) {
                    val v = param.substring(eq + 1)
                    return try { java.net.URLDecoder.decode(v, "UTF-8") } catch (_: Exception) { v }
                }
            }
        }
        // also check fragment after #
        val hashIndex = url.indexOf('#')
        if (hashIndex >= 0) {
            val frag = url.substring(hashIndex + 1)
            frag.split('&').forEach { param ->
                val eq = param.indexOf('=')
                if (eq > 0) {
                    val k = try { java.net.URLDecoder.decode(param.substring(0, eq), "UTF-8") } catch (_: Exception) { param.substring(0, eq) }
                    if (k == key) {
                        val v = param.substring(eq + 1)
                        return try { java.net.URLDecoder.decode(v, "UTF-8") } catch (_: Exception) { v }
                    }
                }
            }
        }
        return null
    }

    private suspend fun exchangeCode(code: String, verifier: String): DiscordReply = requestToken(
        "grant_type" to "authorization_code",
        "code" to code,
        "redirect_uri" to OAUTH_REDIRECT_URI,
        "code_verifier" to verifier,
    )

    private suspend fun requestToken(vararg fields: Pair<String, String>): DiscordReply = httpReply(
        method = "POST",
        url = OAUTH_TOKEN_URL,
        headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
        body = (listOf("client_id" to DiscordConfig.APP_ID.trim()) + fields)
            .joinToString("&") { (name, value) -> "$name=${urlEncode(value)}" },
    )

    private fun readLogin(reply: DiscordReply): DiscordLogin? {
        if (!reply.isSuccess) {
            log.i { "sign-in token request answered ${reply.status}" }
            return null
        }
        return runCatching {
            val answer = json.parseToJsonElement(reply.body).jsonObject
            val lifetimeMs = (answer["expires_in"]?.jsonPrimitive?.longOrNull ?: 0L) * 1_000L
            DiscordLogin(
                token = DiscordLogin.BEARER_PREFIX +
                    answer.getValue("access_token").jsonPrimitive.content.also { require(it.isNotBlank()) },
                refreshToken = answer["refresh_token"]?.jsonPrimitive?.content.orEmpty(),
                expiresAtMs = System.currentTimeMillis() + lifetimeMs,
            )
        }.getOrNull()
    }

    private sealed interface LoginCheck {
        data class Ready(val login: DiscordLogin) : LoginCheck
        data class Failed(val reply: DiscordReply) : LoginCheck
    }

    /**
     * The login to use now, renewed when it is about to run out or when Discord just turned down
     * [rejectedToken].
     */
    private suspend fun currentLogin(rejectedToken: String? = null): LoginCheck = loginLock.withLock {
        val held = login ?: return@withLock LoginCheck.Failed(DiscordReply(status = 0))
        val rejected = held.token == rejectedToken
        val runsOut = held.expiresAtMs - System.currentTimeMillis() < LOGIN_RENEW_AHEAD_MS
        if (!held.isSignIn || (!rejected && !runsOut)) return@withLock LoginCheck.Ready(held)

        val reply = requestToken(
            "grant_type" to "refresh_token",
            "refresh_token" to held.refreshToken.orEmpty(),
        )
        val renewed = readLogin(reply)
        when {
            renewed != null -> {
                // Discord changes the refresh token too, so the new one is saved before it is used.
                val user = _uiState.value.user
                if (login === held) {
                    login = renewed
                    if (user != null && _uiState.value.mode == DiscordConnectionMode.CONNECTED) {
                        DiscordAuthStorage.saveSession(renewed, user)
                    }
                }
                LoginCheck.Ready(renewed)
            }
            reply.status in 400..499 && reply.status != HTTP_TOO_MANY_REQUESTS ->
                LoginCheck.Failed(DiscordReply(status = HTTP_UNAUTHORIZED))
            !rejected && held.expiresAtMs > System.currentTimeMillis() -> LoginCheck.Ready(held)
            else -> LoginCheck.Failed(DiscordReply(status = 0))
        }
    }

    /** One request to Discord's API as the person who signed in. */
    private suspend fun requestAsPerson(method: String, path: String, body: String): DiscordReply {
        var rejectedToken: String? = null
        while (true) {
            val current = when (val check = currentLogin(rejectedToken)) {
                is LoginCheck.Ready -> check.login
                is LoginCheck.Failed -> return check.reply
            }
            val reply = httpReply(
                method = method,
                url = "$API_BASE$path",
                headers = buildMap {
                    put("Authorization", current.token)
                    if (body.isNotEmpty()) put("Content-Type", "application/json")
                },
                body = body,
            )
            if (reply.status != HTTP_UNAUTHORIZED || rejectedToken != null) return reply
            rejectedToken = current.token
        }
    }

    private suspend fun httpReply(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String,
    ): DiscordReply {
        val response = runCatching {
            httpRequestRaw(method = method, url = url, headers = headers, body = body)
        }.getOrNull()
        currentCoroutineContext().ensureActive()
        return if (response == null) DiscordReply(status = 0) else DiscordReply(response.status, response.body)
    }

    private fun showReply(reply: DiscordReply) {
        val status = when {
            reply.isSuccess -> DiscordGatewayStatus.ONLINE
            reply.isRefused -> DiscordGatewayStatus.SIGN_IN_AGAIN
            reply.status == 0 || reply.status >= 500 -> DiscordGatewayStatus.ERROR
            else -> null
        }
        if (!reply.isSuccess) log.i { "Discord answered ${reply.status}" }
        if (status != null) showStatus(status)
    }

    private fun showStatus(status: DiscordGatewayStatus) {
        _uiState.update {
            if (it.mode == DiscordConnectionMode.CONNECTED) it.copy(gatewayStatus = status) else it
        }
    }

    override fun disconnect() {
        DiscordAuthStorage.clearSession()
        signInCheck?.cancel()
        watchUpdate?.cancel()
        gateway?.disconnect()
        gateway = null
        externalAssetCache.clear()
        val endedLogin = login
        val endedSession = activitySession
        activitySession = null
        _uiState.value = DiscordAuthUiState(rpcEnabled = _uiState.value.rpcEnabled)
        scope.launch {
            // Taking the activity down still needs the login.
            withTimeoutOrNull(SIGN_OUT_WAIT_MS) { endedSession?.close() }
            if (login === endedLogin) login = null
        }
    }

    override fun setRpcEnabled(enabled: Boolean) {
        DiscordAuthStorage.saveRpcEnabled(enabled)
        _uiState.value = _uiState.value.copy(rpcEnabled = enabled)
        if (enabled && _uiState.value.mode == DiscordConnectionMode.CONNECTED) {
            connectPresence()
        } else if (!enabled) {
            clearWatching()
        }
    }

    override fun updateWatching(activity: DiscordWatchingActivity) {
        val state = _uiState.value
        if (state.mode != DiscordConnectionMode.CONNECTED || !state.rpcEnabled) return
        val isSignIn = login?.isSignIn ?: return
        watchUpdate?.cancel()
        watchUpdate = scope.launch(Dispatchers.IO) {
            val largeImage = activity.imageUrl?.takeIf { it.isNotBlank() }?.let { url -> imageKey(url, isSignIn) }
            val badge = if (largeImage != null) imageKey(DISCORD_BADGE_URL, isSignIn) else null
            val watching = buildDiscordWatchingActivity(
                activity = activity,
                applicationId = DiscordConfig.APP_ID,
                largeImageKey = largeImage,
                startEpochMs = activity.positionMs.takeIf { it > 0L }
                    ?.let { System.currentTimeMillis() - it },
                smallImageKey = badge,
                platform = "android".takeIf { isSignIn },
            )
            ensureActive()
            if (isSignIn) {
                activitySession?.show(watching)
            } else {
                gateway?.setPresence(
                    buildJsonObject {
                        put("since", 0)
                        put("activities", JsonArray(listOf(watching)))
                        put("status", "online")
                        put("afk", false)
                    },
                )
            }
        }
    }

    override fun clearWatching() {
        watchUpdate?.cancel()
        activitySession?.clear()
        gateway?.clearPresence()
    }

    private fun connectPresence() {
        val current = login ?: return
        when {
            !current.isSignIn -> connectGateway(current.token)
            // Signed in before the app asked for enough, so Discord would only turn it down.
            !current.canShowActivity -> showStatus(DiscordGatewayStatus.SIGN_IN_AGAIN)
            else -> {
                val session = activitySession ?: DiscordActivitySession(
                    scope = scope,
                    post = { path, body -> requestAsPerson("POST", path, body.toString()) },
                    onReply = ::showReply,
                    saveSessionToken = DiscordAuthStorage::saveActivitySession,
                    leftoverSessionToken = DiscordAuthStorage.loadActivitySession(),
                ).also { activitySession = it }
                session.start()
                checkSignIn()
            }
        }
    }

    /** Asks Discord once whether the login is good, and again only while Discord can't be reached. */
    private fun checkSignIn() {
        signInCheck?.cancel()
        signInCheck = scope.launch {
            showStatus(DiscordGatewayStatus.CONNECTING)
            var waitMs = 5_000L
            while (true) {
                val reply = requestAsPerson("GET", "/users/@me", "")
                showReply(reply)
                if (reply.isSuccess) readUser(reply)?.let(::rememberUser)
                if (reply.isSuccess || reply.isRefused) return@launch
                if (reply.status in 400..499) showStatus(DiscordGatewayStatus.ERROR)
                delay(waitMs)
                waitMs = (waitMs * 2).coerceAtMost(5 * 60 * 1_000L)
            }
        }
    }

    private fun connectGateway(accountToken: String) {
        val client = synchronized(this) {
            gateway ?: DiscordGatewayClient(scope) { status ->
                showStatus(status)
            }.also { gateway = it }
        }
        client.connect(accountToken)
    }

    private suspend fun fetchCurrentUser(authorization: String): DiscordUser? = readUser(
        httpReply(
            method = "GET",
            url = "$API_BASE/users/@me",
            headers = mapOf("Authorization" to authorization),
            body = "",
        ),
    )

    private fun readUser(reply: DiscordReply): DiscordUser? {
        if (reply.status != 200) return null
        return runCatching {
            payloadAsUser(json.parseToJsonElement(reply.body).jsonObject)
        }.getOrNull()
    }

    private fun payloadAsUser(payload: JsonObject): DiscordUser {
        val id = payload["id"]?.jsonPrimitive?.content.orEmpty()
        val username = payload["username"]?.jsonPrimitive?.content.orEmpty()
        val globalName = payload["global_name"]?.jsonPrimitive?.content
        val avatarHash = payload["avatar"]?.jsonPrimitive?.content
        val avatarUrl = avatarHash?.takeIf { it.isNotBlank() }?.let { hash ->
            "https://cdn.discordapp.com/avatars/$id/$hash.png?size=128"
        }
        return DiscordUser(
            id = id,
            username = username,
            globalName = globalName,
            avatarUrl = avatarUrl,
        )
    }

    /**
     * What to send as the activity's large or small image. For someone who signed in, Discord also
     * takes the address itself and copies the picture, so that is the way out when registering fails.
     */
    private suspend fun imageKey(url: String, isSignIn: Boolean): String? =
        registerExternalAsset(url) ?: url.takeIf { isSignIn && it.length <= MAX_IMAGE_ADDRESS_LENGTH }

    /** Register a remote image so it can be shown as the activity's large or small image. */
    private suspend fun registerExternalAsset(url: String): String? {
        val appId = DiscordConfig.APP_ID
        if (appId.isBlank()) return null
        externalAssetCache[url]?.let { return it }
        val reply = requestAsPerson(
            method = "POST",
            path = "/applications/$appId/external-assets",
            body = buildJsonObject {
                put("urls", JsonArray(listOf(JsonPrimitive(url))))
            }.toString(),
        )
        if (reply.status != 200) return null
        val assetPath = runCatching {
            json.parseToJsonElement(reply.body)
                .jsonArray.firstOrNull()?.jsonObject?.get("external_asset_path")
                ?.jsonPrimitive?.content
        }.getOrNull() ?: return null
        val key = "mp:$assetPath"
        externalAssetCache[url] = key
        log.i { "registered external asset" }
        return key
    }

    private const val LOGIN_RENEW_AHEAD_MS = 60 * 60 * 1_000L
    private const val SIGN_OUT_WAIT_MS = 10_000L
    private const val MAX_IMAGE_ADDRESS_LENGTH = 300
    private const val HTTP_UNAUTHORIZED = 401
    private const val HTTP_TOO_MANY_REQUESTS = 429
}
