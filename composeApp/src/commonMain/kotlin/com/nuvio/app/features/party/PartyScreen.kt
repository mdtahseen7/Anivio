package com.nuvio.app.features.party

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.OpenPageTabs
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.openPageDetailColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class PartyScreenMode {
    Join,
    Joined,
    Party,
}

@Composable
fun PartyScreen(
    initialCode: String,
    onBack: () -> Unit,
    onWatch: (PartyMedia) -> Unit,
) {
    // Settings is an explicit invitation/join flow. Do not discover and reattach an old
    // profile-linked companion room merely because this screen was opened.
    PartyHome(initialCode = initialCode, onBack = onBack, onWatch = onWatch)
}

@Composable
private fun PartyHome(
    initialCode: String,
    onBack: () -> Unit,
    onWatch: (PartyMedia) -> Unit,
) {
    val state by PartyRepository.state.collectAsStateWithLifecycle()
    val party = state.party
    var joined by remember { mutableStateOf<ActiveParty?>(null) }
    var pendingCode by remember {
        mutableStateOf(initialCode.takeIf { isValidPartyCode(it) && normalizePartyCode(it) != party?.code }.orEmpty())
    }
    // Opening Watch Party from Settings is an invitation flow. A stale active-party snapshot must
    // not replace the join form with an old room (and its old chat) before the user enters a code.
    var joining by remember { mutableStateOf(true) }
    val mode = when {
        joined != null -> PartyScreenMode.Joined
        party != null && !joining -> PartyScreenMode.Party
        else -> PartyScreenMode.Join
    }
    LaunchedEffect(joined) {
        val current = joined ?: return@LaunchedEffect
        delay(1600)
        onWatch(current.media)
        joined = null
    }

    AnimatedContent(
        targetState = mode == PartyScreenMode.Party,
        transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(300)) },
        modifier = Modifier.fillMaxSize().background(CinemaDark),
    ) { inParty ->
        if (inParty) {
            PartyRoom(onBack = onBack, onWatch = onWatch)
            return@AnimatedContent
        }
        var preview by remember { mutableStateOf<PartyPreview?>(null) }
        val media = joined?.media ?: preview?.media
        PartyPage(
            onBack = onBack,
            screen = PartyPageScreen(
                art = media?.screenArt,
                share = when {
                    mode == PartyScreenMode.Joined -> 0.66f
                    media != null -> 0.5f
                    else -> 0.44f
                },
            ),
            showHeader = mode != PartyScreenMode.Joined,
        ) { pageHeight, light ->
            AnimatedContent(
                targetState = mode,
                transitionSpec = { fadeIn(tween(320, delayMillis = 80)) togetherWith fadeOut(tween(160)) },
                modifier = Modifier.fillMaxSize(),
            ) { target ->
                when (target) {
                    PartyScreenMode.Join -> JoinContent(
                        initialCode = pendingCode,
                        pageHeight = pageHeight,
                        light = light,
                        preview = preview,
                        onPreview = { preview = it },
                        onJoined = { newParty ->
                            pendingCode = ""
                            joining = false
                            joined = newParty
                        },
                    )
                    PartyScreenMode.Joined -> (joined ?: party)?.let { JoinedContent(it, pageHeight, light) }
                    PartyScreenMode.Party -> Unit
                }
            }
        }
    }
}

@Composable
private fun PartyRoom(
    onBack: () -> Unit,
    onWatch: (PartyMedia) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val state by PartyRepository.state.collectAsStateWithLifecycle()
    val unread by PartyChat.unread.collectAsStateWithLifecycle()
    val party = state.party ?: return
    var showChat by rememberSaveable { mutableStateOf(unread > 0) }
    PartyPage(
        onBack = onBack,
        screen = PartyPageScreen(party.media.screenArt, share = 0.4f, dim = if (showChat) 0.72f else 0f),
    ) { pageHeight, light ->
        val chatLabel = stringResource(Res.string.party_tab_chat)
        OpenPageTabs(
            labels = listOf(stringResource(Res.string.party_tab_party), if (unread > 0) "$chatLabel  $unread" else chatLabel),
            selectedIndex = if (showChat) 1 else 0,
            onSelected = { showChat = it == 1 },
        )
        AnimatedContent(
            targetState = showChat,
            transitionSpec = { fadeIn(tween(200, delayMillis = 90)) togetherWith fadeOut(tween(90)) },
            modifier = Modifier.fillMaxSize(),
        ) { chat ->
            if (chat) {
                PartyChatContent(
                    members = party.members,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = OpenPagePadding, end = OpenPagePadding, top = 16.dp)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                )
            } else {
                PartyRoomContent(
                    party = party,
                    light = light,
                    titleSpace = pageHeight * 0.1f,
                    onWatch = onWatch,
                    onRemove = { PartyRepository.removeMember(it.id) },
                    onHostOnlyChange = PartyRepository::setHostOnly,
                    onSharingChange = PartyRepository::setSharing,
                    onLeave = PartyRepository::leave,
                    onEnd = PartyRepository::end,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = nuvioSafeBottomPadding(tokens.spacing.screenBottom)),
                )
            }
        }
    }
}

/** What the cinema's screen shows behind a page, and the [share] of the page's height it takes. */
internal data class PartyPageScreen(val art: String?, val share: Float, val dim: Float = 0f)

/** A page in the dark of the cinema. Its content gets the page's height and the light the [screen] gives off. */
@Composable
internal fun PartyPage(
    onBack: () -> Unit,
    screen: PartyPageScreen? = null,
    showHeader: Boolean = true,
    content: @Composable ColumnScope.(pageHeight: Dp, light: Color) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(CinemaDark).cinemaFrontRow()) {
        val pageHeight = maxHeight
        if (screen != null) {
            val height by animateDpAsState((pageHeight * screen.share).coerceAtLeast(260.dp), tween(600), label = "cinema_height")
            CinemaScreen(screen.art, Modifier.fillMaxWidth().height(height), dim = screen.dim)
        }
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(showHeader, enter = fadeIn(), exit = fadeOut()) {
                OpenPageHeader(title = stringResource(Res.string.party_title), onBack = onBack)
            }
            Column(
                Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth().align(Alignment.CenterHorizontally),
            ) { content(pageHeight, rememberScreenLight(screen?.art)) }
        }
    }
}

@Composable
private fun JoinContent(
    initialCode: String,
    pageHeight: Dp,
    light: Color,
    preview: PartyPreview?,
    onPreview: (PartyPreview?) -> Unit,
    onJoined: (ActiveParty) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val state by PartyRepository.state.collectAsStateWithLifecycle()
    val available by PartyRepository.available.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val shake = remember { Animatable(0f) }
    val prefilled = remember { isValidPartyCode(initialCode) }
    var code by remember {
        mutableStateOf(if (prefilled) "" else normalizePartyCode(initialCode).take(PARTY_CODE_LENGTH))
    }
    var error by remember { mutableStateOf<PartyError?>(null) }
    var previewing by remember { mutableStateOf(false) }
    var previewJob by remember { mutableStateOf<Job?>(null) }
    val blockedError = when {
        !available -> PartyError.Unavailable
        !PartyRepository.canUse -> PartyError.SignInRequired
        else -> null
    }
    val shownError = blockedError ?: error

    suspend fun reject(result: PartyError) {
        haptic.performHapticFeedback(HapticFeedbackType.Reject)
        error = result
        shake.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = 420
                -14f at 60
                12f at 120
                -8f at 180
                6f at 240
                -3f at 300
            },
        )
    }

    fun submit() {
        if (!isValidPartyCode(code) || state.busy || blockedError != null) return
        scope.launch {
            error = null
            val result = PartyRepository.join(code)
            val party = PartyRepository.state.value.party
            if (result == null && party != null) {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                onJoined(party)
            } else {
                reject(result ?: PartyError.Network)
            }
        }
    }

    fun lookUp(target: String) {
        previewJob?.cancel()
        previewing = true
        previewJob = scope.launch {
            val result = PartyRepository.preview(target)
            previewing = false
            val failure = partyErrorOf(result.error)
            when {
                failure == null && result.media != null -> {
                    onPreview(result)
                    if (result.isFull) error = PartyError.Full
                }
                failure != null && failure != PartyError.Network -> reject(failure)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (blockedError != null) return@LaunchedEffect
        if (prefilled) {
            val target = normalizePartyCode(initialCode).take(PARTY_CODE_LENGTH)
            delay(250)
            target.indices.forEach { index ->
                delay(60)
                code = target.take(index + 1)
            }
            lookUp(target)
        } else {
            delay(650)
            runCatching { focusRequester.requestFocus() }
            delay(550)
            runCatching { focusRequester.requestFocus() }
        }
    }

    val found = preview != null
    val lit by animateFloatAsState(if (found) 1f else 0f, tween(700), label = "party_lit")
    val profile = rememberProfileAvatar()
    val self = stringResource(Res.string.party_you)
    val seats = if (preview == null) {
        List(3) { index ->
            CinemaSeat(
                key = "open$index",
                guest = PartyMember("self", profile.name.ifBlank { self }, profile.imageUrl, profile.color).takeIf { index == 0 },
            )
        }
    } else {
        // Before joining, only the host's picture is known.
        List(preview.maxMembers.coerceIn(1, 12)) { index ->
            CinemaSeat(
                key = "found$index",
                guest = preview.host.takeIf { index == 0 },
                unknown = index < preview.members && (index > 0 || preview.host == null),
            )
        }
    }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        CinemaJoinLayout(
            moved = lit,
            modifier = Modifier.fillMaxWidth(),
            title = {
                AnimatedContent(
                    targetState = preview,
                    contentKey = { it != null },
                    transitionSpec = { fadeIn(tween(420, delayMillis = 120)) togetherWith fadeOut(tween(140)) },
                    contentAlignment = Alignment.BottomCenter,
                ) { current ->
                    if (current != null) FoundTitle(current, Modifier.heightIn(min = pageHeight * 0.31f)) else JoinTitle()
                }
            },
            code = {
                CodeField(
                    code = code,
                    onCodeChange = { value ->
                        if (state.busy) return@CodeField
                        if (value.length > code.length) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        code = value
                        error = null
                        onPreview(null)
                        previewJob?.cancel()
                        previewing = false
                        if (isValidPartyCode(value)) lookUp(value)
                    },
                    onDone = ::submit,
                    focusRequester = focusRequester,
                    enabled = blockedError == null,
                    modifier = Modifier
                        .padding(horizontal = 36.dp)
                        .graphicsLayer {
                            translationX = shake.value.dp.toPx()
                            scaleX = lerp(1f, 0.8f, lit)
                            scaleY = lerp(1f, 0.8f, lit)
                        },
                )
            },
            seats = { CinemaSeats(seats, light, lit = 0.5f + 0.5f * lit) },
            below = {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding).padding(bottom = nuvioSafeBottomPadding(24.dp)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AnimatedContent(
                        targetState = shownError,
                        transitionSpec = {
                            (fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 2 }) togetherWith fadeOut(tween(120))
                        },
                    ) { current ->
                        if (current != null) {
                            Text(
                                text = stringResource(current.messageRes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.colors.danger,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    EntryButton(
                        text = stringResource(Res.string.party_join_action),
                        onClick = ::submit,
                        enabled = isValidPartyCode(code) && blockedError == null &&
                            error !in setOf(PartyError.NotFound, PartyError.Removed, PartyError.RateLimited),
                        filled = isValidPartyCode(code),
                        busy = state.busy || previewing,
                    )
                    if (!found) {
                        Text(
                            text = stringResource(Res.string.party_host_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = openPageDetailColor,
                            textAlign = TextAlign.Center,
                        )
                    }
                    ExperimentalNote(textAlign = TextAlign.Center)
                }
            },
        )
    }
}

/**
 * Puts the code on the blank screen, above the seats, and moves it below them as [moved] goes to 1 and the
 * show takes the screen. The field stays in place in the composition, so it keeps the keyboard.
 */
@Composable
private fun CinemaJoinLayout(
    moved: Float,
    title: @Composable () -> Unit,
    code: @Composable () -> Unit,
    seats: @Composable () -> Unit,
    below: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(title, code, seats, below), modifier = modifier) { slots, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val (top, field, chairs, rest) = slots.map { slot -> slot.first().measure(loose) }
        val afterTitle = top.height
        val onScreen = afterTitle + 28.dp.roundToPx()
        val seatsBelowField = onScreen + field.height + 44.dp.roundToPx()
        val seatsFirst = afterTitle + 28.dp.roundToPx()
        val underSeats = seatsFirst + chairs.height + 14.dp.roundToPx()
        val fieldY = lerp(onScreen, underSeats, moved)
        val seatsY = lerp(seatsBelowField, seatsFirst, moved)
        val restY = lerp(seatsBelowField + chairs.height + 20.dp.roundToPx(), underSeats + field.height + 18.dp.roundToPx(), moved)
        fun centered(width: Int) = (constraints.maxWidth - width) / 2
        layout(constraints.maxWidth, restY + rest.height) {
            top.place(centered(top.width), 0)
            chairs.place(centered(chairs.width), seatsY)
            field.place(centered(field.width), fieldY)
            rest.place(centered(rest.width), restY)
        }
    }
}

@Composable
private fun JoinTitle() {
    Column(
        Modifier.fillMaxWidth().padding(start = OpenPagePadding, end = OpenPagePadding, top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(Res.string.party_join_title),
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 24.sp),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.nuvio.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(Res.string.party_join_description),
            style = MaterialTheme.typography.bodyMedium,
            color = openPageDetailColor,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FoundTitle(preview: PartyPreview, modifier: Modifier = Modifier) {
    val media = preview.media ?: return
    Column(
        modifier.fillMaxWidth().padding(horizontal = OpenPagePadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
    ) {
        MediaTitle(media, centered = true)
        val seats = stringResource(Res.string.party_seats, preview.members, preview.maxMembers)
        Text(
            text = preview.host?.let { stringResource(Res.string.party_hosted_seats, it.displayName, seats) } ?: seats,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.9f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MediaTitle(media: PartyMedia, centered: Boolean) {
    val tokens = MaterialTheme.nuvio
    var logoFailed by remember(media.logo) { mutableStateOf(false) }
    val logo = media.logo?.takeIf { it.isNotBlank() && !logoFailed }
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (logo != null) {
            AsyncImage(
                model = logo,
                contentDescription = media.title,
                contentScale = ContentScale.Fit,
                alignment = if (centered) Alignment.Center else Alignment.CenterStart,
                onError = { logoFailed = true },
                modifier = Modifier
                    .fillMaxWidth(0.7f)
                    .height(80.dp),
            )
        } else if (media.title.isNotBlank()) {
            Text(
                text = media.title,
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, lineHeight = 34.sp),
                fontWeight = FontWeight.Bold,
                color = tokens.colors.textPrimary,
                textAlign = textAlign,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        media.episodeLabel()?.let { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.textPrimary,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun JoinedContent(party: ActiveParty, pageHeight: Dp, light: Color) {
    val tokens = MaterialTheme.nuvio
    val host = party.member(party.hostMemberId)?.displayName
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = pageHeight * 0.52f, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(Res.string.party_joined_title),
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp, lineHeight = 50.sp),
            fontWeight = FontWeight.Bold,
            color = tokens.colors.textPrimary,
        )
        CinemaSeats(partySeats(party), light, lit = 1f, Modifier.padding(top = 12.dp, bottom = 28.dp))
        Text(
            text = party.media.displayTitle(),
            Modifier.padding(horizontal = OpenPagePadding),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = tokens.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (host != null) {
            Text(
                text = stringResource(Res.string.party_hosted_by, host),
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = openPageDetailColor,
            )
        }
    }
}

/** Everyone in their seat and the free ones after them, without names. */
private fun partySeats(party: ActiveParty): List<CinemaSeat> =
    party.members.map { CinemaSeat(key = it.id, guest = it) } +
        List((party.maxMembers - party.members.size).coerceAtLeast(0)) { CinemaSeat(key = "free$it") }

@Composable
internal fun PartyRoomContent(
    party: ActiveParty,
    light: Color,
    titleSpace: Dp,
    onWatch: (PartyMedia) -> Unit,
    onRemove: (PartyMember) -> Unit,
    onHostOnlyChange: (Boolean) -> Unit,
    onSharingChange: (Boolean) -> Unit,
    onLeave: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding).heightIn(min = titleSpace + 40.dp),
            contentAlignment = Alignment.BottomStart,
        ) { MediaTitle(party.media, centered = false) }
        PartyRoomSeats(party, light, onRemove)
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
            if (party.isHost) {
                HostSettings(party = party, onHostOnlyChange = onHostOnlyChange, onSharingChange = onSharingChange)
            } else if (party.hostOnly) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { HostOnlyNote() }
            }
        }
        Column(Modifier.padding(horizontal = OpenPagePadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EntryButton(text = stringResource(Res.string.party_watch_with_party), onClick = { onWatch(party.media) })
            PartyRoomActions(party = party, onLeave = onLeave, onEnd = onEnd)
        }
    }
}
