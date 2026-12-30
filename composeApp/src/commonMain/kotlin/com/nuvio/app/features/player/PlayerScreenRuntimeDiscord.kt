package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.nuvio.app.core.time.daysUntilEpisodeRelease
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.discord.DiscordLineFacts
import com.nuvio.app.features.discord.DiscordMoment
import com.nuvio.app.features.discord.EpisodeRun
import com.nuvio.app.features.discord.discordStatusLine
import com.nuvio.app.features.discord.discordTimes
import com.nuvio.app.features.discord.isLastEpisode
import com.nuvio.app.features.party.ActiveParty
import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.isWatchProgressComplete
import kotlinx.coroutines.delay
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

private const val DISCORD_CHECK_MS = 2_000L

/** Kept for as long as the app runs, because the player is closed between two episodes. */
private val episodeRun = EpisodeRun()

/**
 * Calls [onChange] when the Discord profile has to change: something in [shown], play and pause, a
 * jump in the video, another speed, a new line, or a change in the watch party.
 *
 * @param shown what the caller puts on the profile itself, like the title and the episode.
 */
@Composable
internal fun PlayerScreenRuntime.FollowForDiscord(shown: List<Any?>, onChange: (DiscordMoment) -> Unit) {
    val currentOnChange by rememberUpdatedState(onChange)
    val partyState by PartyRepository.state.collectAsState()
    val party = partyState.party?.takeIf { it.media.key == partyKey }
    val seenBefore = remember(parentMetaId, activeSeasonNumber, activeEpisodeNumber) {
        WatchedRepository.isWatched(parentMetaId, parentMetaType, activeSeasonNumber, activeEpisodeNumber)
    }
    val lastEpisode = remember(playerMetaVideos, parentMetaId, activeSeasonNumber, activeEpisodeNumber) {
        val meta = playingSeason ?: MetaDetailsRepository.peek(parentMetaType, parentMetaId)
        isLastEpisode(meta?.status, playerMetaVideos, activeSeasonNumber, activeEpisodeNumber)
    }
    val video = shown + listOf(parentMetaId, activeSeasonNumber, activeEpisodeNumber, playbackSnapshot.isPlaying)
    val sent = remember(video) { mutableStateOf<DiscordMoment?>(null) }

    LaunchedEffect(
        video,
        playbackSnapshot.isLoading,
        playbackSnapshot.isEnded,
        party?.members?.size,
        party?.discordInviteLink,
        lastEpisode,
    ) {
        if (playbackSnapshot.isLoading || playbackSnapshot.isEnded) return@LaunchedEffect
        while (true) {
            val moment = discordMoment(party, seenBefore, lastEpisode)
            if (sent.value?.looksLike(moment) != true) {
                sent.value = moment
                currentOnChange(moment)
            }
            if (!playbackSnapshot.isPlaying) break
            delay(DISCORD_CHECK_MS)
        }
    }
}

private fun PlayerScreenRuntime.discordMoment(
    party: ActiveParty?,
    seenBefore: Boolean,
    lastEpisode: Boolean,
): DiscordMoment {
    val invite = party?.discordInviteLink
    if (!playbackSnapshot.isPlaying) return DiscordMoment(inviteUrl = invite)
    val nowMs = WatchProgressClock.nowEpochMs()
    val positionMs = currentPlaybackPositionMs()
    val durationMs = playbackSnapshot.durationMs
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber
    val released = playerMetaVideos.firstOrNull { it.season == season && it.episode == episode }?.released

    val line = discordStatusLine(
        DiscordLineFacts(
            hour = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(TimeZone.currentSystemDefault()).hour,
            episodeNumber = episode,
            isMovie = episode == null && parentMetaType == "movie",
            isFirstEpisode = episode == 1 && (season ?: 1) == 1,
            isLastEpisode = lastEpisode,
            cameOutToday = episode != null &&
                daysUntilEpisodeRelease(CurrentDateProvider.todayIsoDate(), released) == 0,
            seenBefore = seenBefore,
            episodesInARow = if (episode == null) {
                1
            } else {
                episodeRun.playing(
                    episodeKey = "$parentMetaId|$season|$episode",
                    isFinished = isWatchProgressComplete(positionMs, durationMs, isEnded = false),
                    nowMs = nowMs,
                )
            },
            partySize = party?.members?.size ?: 0,
            openSeats = if (party != null && invite != null) party.maxMembers - party.members.size else 0,
        ),
    )
    return DiscordMoment(
        line = line,
        times = discordTimes(nowMs, positionMs, durationMs, playbackSnapshot.playbackSpeed),
        inviteUrl = invite,
    )
}
