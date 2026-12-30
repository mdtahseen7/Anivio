package com.nuvio.app.features.discordrpc

import co.touchlab.kermit.Logger
import com.nuvio.app.core.ui.AppPresenceState
import com.nuvio.app.core.ui.PresenceSnapshot
import com.nuvio.app.features.settings.DiscordRichPresenceRepository
import com.nuvio.app.features.settings.IncognitoModeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private class DiscordDisconnected : Exception()

private const val ReconnectDelayMs = 15_000L

// Discord activity type: 0 = Playing, 2 = Listening, 3 = Watching, 5 = Competing.
// Nuvio is a media app, so every presence it publishes is a Watching one -- including the menus,
// where Discord renders "Watching Nuvio" instead of the default "Playing Nuvio" (a game).
private const val WatchingActivityType = 3

internal object DiscordPresenceManager {
    private val log = Logger.withTag("DiscordPresenceManager")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = DiscordIpcClient(DiscordConfig.CLIENT_ID)
    private val _connected = MutableStateFlow(false)
    val connected = _connected.asStateFlow()
    private var settingsJob: Job? = null
    private var syncJob: Job? = null
    private var lastActivity: DiscordActivity? = null

    fun start() {
        if (DiscordConfig.CLIENT_ID.isBlank() || settingsJob?.isActive == true) return
        DiscordRichPresenceRepository.ensureLoaded()
        IncognitoModeRepository.isEnabled()
        settingsJob = scope.launch {
            combine(DiscordRichPresenceRepository.enabled, IncognitoModeRepository.enabled) { enabled, incognito ->
                enabled && !incognito
            }.distinctUntilChanged().collectLatest { publish ->
                if (publish) startSync() else stopSync()
            }
        }
    }

    fun shutdown() {
        settingsJob?.cancel()
        settingsJob = null
        runBlocking { stopSync() }
    }

    private suspend fun startSync() {
        syncJob?.cancel()
        syncJob = scope.launch {
            while (isActive) {
                val connected = client.connect()
                if (connected) {
                    lastActivity = null
                    try {
                        AppPresenceState.current.collect { snapshot ->
                            val activity = snapshot?.toDiscordActivity() ?: IdleActivity
                            if (activity == lastActivity) return@collect
                            if (client.setActivity(activity)) {
                                _connected.value = true
                                lastActivity = activity
                            } else {
                                throw DiscordDisconnected()
                            }
                        }
                    } catch (e: DiscordDisconnected) {
                        _connected.value = false
                        log.d { "Discord IPC disconnected, retrying" }
                    }
                }
                delay(ReconnectDelayMs)
            }
        }
    }

    private suspend fun stopSync() {
        syncJob?.cancel()
        syncJob = null
        if (lastActivity != null) client.setActivity(null)
        delay(300L)
        lastActivity = null
        _connected.value = false
        client.disconnect()
    }
}

// Shown when nothing has been published yet, so the profile still reads "Watching Nuvio".
private val IdleActivity = DiscordActivity(
    type = WatchingActivityType,
    details = "Browsing Anivio",
)

private fun String.toDiscordEpisodeLabel(withTitle: Boolean): String {
    val match = Regex("""S(\d+)E(\d+)(?:\s*-\s*(.*))?""").matchEntire(trim())
        ?: return this
    val season = match.groupValues[1]
    val episode = match.groupValues[2]
    val title = match.groupValues.getOrNull(3).orEmpty().trim()
    return if (title.isBlank() || !withTitle) "S$season, E$episode" else "S$season, E$episode: $title"
}


internal fun PresenceSnapshot.toDiscordActivity(): DiscordActivity = when (this) {
    is PresenceSnapshot.Tab -> DiscordActivity(type = WatchingActivityType, details = "Browsing ${tab.name}")
    is PresenceSnapshot.Details -> DiscordActivity(type = WatchingActivityType, details = "Viewing $title")
    is PresenceSnapshot.Player -> {
        val line = if (isPlaying) moment.line else "Paused"
        // The line takes the place of the episode's title, because Discord cuts long text.
        val episode = episodeLabel?.toDiscordEpisodeLabel(withTitle = !isPlaying || line == null)
        DiscordActivity(
            type = WatchingActivityType,
            name = title, // Show the media title under the pseudo when the client honors it.
            details = title, // Always keep the title here as a fallback for clients that ignore `name`.
            state = listOfNotNull(episode, line).joinToString(" • ").ifEmpty { null },
            // start + end -> Discord renders a live progress bar with time remaining.
            // It expects Unix timestamps in seconds here, not milliseconds.
            timestamps = moment.times?.takeIf { isPlaying }?.let { times ->
                DiscordActivityTimestamps(
                    start = times.startEpochMs / 1_000L,
                    end = times.endEpochMs?.let { it / 1_000L },
                )
            },
            buttons = moment.inviteUrl?.let { listOf(DiscordActivityButton("Watch with me", it)) },
            assets = posterUrl?.let {
                DiscordActivityAssets(
                    largeImage = it,
                    largeText = title,
                    smallImage = DiscordBadgeUrl,
                    smallText = "Anivio",
                )
            },
        )
    }
}
