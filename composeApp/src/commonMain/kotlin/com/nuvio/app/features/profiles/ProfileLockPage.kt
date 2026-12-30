package com.nuvio.app.features.profiles

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Holds [content] and, over all of it, the lock page that [LocalProfileLock] opens. */
@Composable
internal fun ProfileLockHost(content: @Composable () -> Unit) {
    val state = remember { ProfileLockGate() }
    CompositionLocalProvider(LocalProfileLock provides state) {
        Box(Modifier.fillMaxSize()) {
            content()
            AnimatedContent(
                targetState = state.request,
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(260)) },
                modifier = Modifier.fillMaxSize(),
                label = "profile_lock",
            ) { request ->
                if (request != null) ProfileLockPage(request, state)
            }
        }
    }
}

@Composable
private fun ProfileLockPage(request: ProfileLockRequest, state: ProfileLockGate) {
    val profile = request.profile
    val fingerprint = ProfileRepository.fingerprint
    val haptic = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var refusals by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    var pinToSeal by remember { mutableStateOf<String?>(null) }
    var canUseFingerprint by remember {
        mutableStateOf(request is ProfileLockRequest.Unlock && fingerprint.canUnlock(profile))
    }

    fun refuse(text: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        message = text
        refusals++
        pin = ""
    }

    suspend fun finish(then: () -> Unit = {}) {
        opened = true
        delay(RING_CLOSE_MILLIS.toLong())
        if (state.close(request)) then()
    }

    suspend fun turnOnFingerprint(accepted: String) {
        val current = ProfileRepository.state.value.profiles
            .find { it.profileIndex == profile.profileIndex && it.pinEnabled }
        if (current == null) {
            state.close(request)
            return
        }
        val result = fingerprint.turnOn(
            profile = current,
            pin = accepted,
            prompt = FingerprintPrompt(
                title = getString(Res.string.profile_fingerprint_prompt_turn_on, profile.name),
                cancel = getString(Res.string.action_cancel),
            ),
        )
        when (result) {
            is FingerprintResult.Done, FingerprintResult.Dismissed -> finish()
            is FingerprintResult.Failed ->
                refuse(result.message ?: getString(Res.string.profile_fingerprint_failed))
            FingerprintResult.KeyLost -> refuse(getString(Res.string.profile_fingerprint_failed))
        }
    }

    suspend fun submit(entered: String) {
        val result = when (request) {
            is ProfileLockRequest.Unlock,
            is ProfileLockRequest.TurnOnFingerprint,
            -> ProfileRepository.verifyPin(profile.profileIndex, entered)
            is ProfileLockRequest.SetPin -> ProfileRepository.setPin(profile.profileIndex, entered)
            is ProfileLockRequest.RemovePin -> ProfileRepository.clearPin(profile.profileIndex, entered)
        }
        if (!result.unlocked) {
            refuse(result.refusal())
            return
        }
        when (request) {
            is ProfileLockRequest.Unlock -> finish(request.onUnlocked)
            is ProfileLockRequest.TurnOnFingerprint -> turnOnFingerprint(entered)
            is ProfileLockRequest.RemovePin -> finish()
            is ProfileLockRequest.SetPin ->
                if (fingerprint.support() == FingerprintSupport.Ready) pinToSeal = entered else finish()
        }
    }

    suspend fun unlockWithFingerprint(unlock: ProfileLockRequest.Unlock) {
        val outcome = fingerprint.unlock(
            profile = profile,
            prompt = FingerprintPrompt(
                title = getString(Res.string.profile_fingerprint_prompt_unlock, profile.name),
                cancel = getString(Res.string.profile_fingerprint_use_pin),
            ),
        )
        when (outcome) {
            is FingerprintUnlock.Checked ->
                if (outcome.result.unlocked) finish(unlock.onUnlocked) else refuse(outcome.result.refusal())
            FingerprintUnlock.Dismissed -> Unit
            FingerprintUnlock.PinChanged -> refuse(getString(Res.string.profile_fingerprint_pin_changed))
            FingerprintUnlock.PhoneChanged -> refuse(getString(Res.string.profile_fingerprint_phone_changed))
            is FingerprintUnlock.Failed ->
                refuse(outcome.message ?: getString(Res.string.profile_fingerprint_failed))
        }
        canUseFingerprint = fingerprint.canUnlock(profile)
    }

    fun run(step: suspend () -> Unit) {
        if (busy || opened || state.request !== request) return
        busy = true
        scope.launch {
            try {
                step()
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { focus.clearFocus(force = true) }
    LaunchedEffect(Unit) {
        if (canUseFingerprint && request is ProfileLockRequest.Unlock) {
            delay(320)
            run { unlockWithFingerprint(request) }
        }
    }
    PlatformBackHandler(enabled = state.request === request) { state.close(request) }

    val sealing = pinToSeal
    ProfileLockContent(
        profile = profile,
        title = stringResource(
            when {
                sealing != null -> Res.string.profile_fingerprint_offer
                request is ProfileLockRequest.SetPin -> Res.string.profile_enter_new_pin
                request is ProfileLockRequest.RemovePin -> Res.string.profile_remove_pin_lock
                request is ProfileLockRequest.TurnOnFingerprint -> Res.string.profile_enter_current_pin
                else -> Res.string.pin_enter
            },
        ),
        message = message,
        refusals = refusals,
        digits = if (opened || sealing != null) PROFILE_PIN_LENGTH else pin.length,
        busy = busy && pin.length == PROFILE_PIN_LENGTH && sealing == null,
        opened = opened || sealing != null,
        onDigit = { digit ->
            if (!busy && !opened && pin.length < PROFILE_PIN_LENGTH) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                message = null
                pin += digit
                if (pin.length == PROFILE_PIN_LENGTH) {
                    val entered = pin
                    run { submit(entered) }
                }
            }
        },
        onBackspace = {
            if (!busy && pin.isNotEmpty()) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                message = null
                pin = pin.dropLast(1)
            }
        },
        onFingerprint = if (canUseFingerprint && request is ProfileLockRequest.Unlock) {
            { run { unlockWithFingerprint(request) } }
        } else {
            null
        },
        offer = if (sealing != null) {
            FingerprintOffer(
                onTurnOn = { run { turnOnFingerprint(sealing) } },
                onNotNow = { state.close(request) },
            )
        } else {
            null
        },
        onBack = { state.close(request) },
    )
}

internal class FingerprintOffer(val onTurnOn: () -> Unit, val onNotNow: () -> Unit)

@Composable
internal fun ProfileLockContent(
    profile: NuvioProfile,
    title: String,
    message: String?,
    refusals: Int,
    digits: Int,
    busy: Boolean,
    opened: Boolean,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onFingerprint: (() -> Unit)?,
    offer: FingerprintOffer?,
    onBack: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Nothing under the page may be tapped through it.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
    ) {
        ProfileBackgroundBackdrop(profile = profile, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(lockVeil))
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp),
        ) {
            val sideBySide = maxWidth > maxHeight && maxHeight < 560.dp
            val headerHeight = if (sideBySide) 0.dp else HEADER_HEIGHT
            val keySize = ((maxHeight - headerHeight - KEY_GAP * 5) / 4).coerceIn(44.dp, 76.dp)
            val header: @Composable () -> Unit = {
                LockHeader(profile, title, message, refusals, digits, busy, opened)
            }
            val controls: @Composable () -> Unit = {
                AnimatedContent(
                    targetState = offer,
                    contentKey = { it != null },
                    transitionSpec = { fadeIn(tween(240, delayMillis = 90)) togetherWith fadeOut(tween(120)) },
                    // As tall as the keypad in both states, so the picture above stays where it is.
                    modifier = Modifier.heightIn(min = keySize * 4 + KEY_GAP * 3),
                    contentAlignment = Alignment.Center,
                    label = "lock_controls",
                ) { current ->
                    if (current != null) {
                        FingerprintOfferControls(current)
                    } else {
                        LockKeypad(keySize, digits, onDigit, onBackspace, onFingerprint)
                    }
                }
            }
            if (sideBySide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(56.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.widthIn(max = 300.dp)) { header() }
                    controls()
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(top = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    header()
                    Spacer(Modifier.height(KEY_GAP))
                    controls()
                }
            }
            LockIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                description = stringResource(Res.string.action_back),
                onClick = onBack,
                size = 48.dp,
                modifier = Modifier.align(Alignment.TopStart).padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun LockHeader(
    profile: NuvioProfile,
    title: String,
    message: String?,
    refusals: Int,
    digits: Int,
    busy: Boolean,
    opened: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val shake = remember { Animatable(0f) }
    val pop = remember { Animatable(1f) }
    val red = remember { Animatable(0f) }
    val showsMessage by rememberUpdatedState(message != null)
    LaunchedEffect(refusals) {
        if (refusals == 0 || !showsMessage) return@LaunchedEffect
        red.snapTo(1f)
        launch { red.animateTo(0f, tween(900, delayMillis = 500)) }
        shake.animateTo(
            0f,
            keyframes {
                durationMillis = 380
                -14f at 50
                12f at 130
                -8f at 210
                5f at 290
            },
        )
    }
    LaunchedEffect(digits) {
        if (digits > 0) {
            pop.snapTo(1.035f)
            pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
        }
    }
    val waiting = rememberInfiniteTransition(label = "lock_waiting")
    val pulse by waiting.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "lock_pulse",
    )
    val closed by animateFloatAsState(
        targetValue = if (opened) 1f else 0f,
        animationSpec = tween(RING_CLOSE_MILLIS, easing = FastOutSlowInEasing),
        label = "lock_closed",
    )
    val pieces = List(PROFILE_PIN_LENGTH) { piece ->
        animateFloatAsState(
            targetValue = if (piece < digits) 1f else 0f,
            animationSpec = tween(if (piece < digits) 90 else 240),
            label = "lock_piece",
        )
    }
    val digitsText = stringResource(Res.string.profile_pin_digits, digits)

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .size(136.dp)
                .graphicsLayer {
                    translationX = shake.value.dp.toPx()
                    scaleX = pop.value
                    scaleY = pop.value
                }
                .semantics { contentDescription = digitsText },
            contentAlignment = Alignment.Center,
        ) {
            ProfileAvatarImage(profile, size = 112.dp)
            val idle = 0.32f + 0.5f * red.value
            ProfileLockRing(
                brush = SolidColor(if (red.value > 0f) tokens.colors.danger else Color.White),
                stroke = 4.5.dp,
                modifier = Modifier.fillMaxSize(),
                closed = { closed },
                pieceAlpha = { piece ->
                    val lit = pieces[piece].value * if (busy && !opened) pulse else 1f
                    idle + (1f - idle) * lit
                },
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = profile.name.ifBlank { stringResource(Res.string.profile_label_number, profile.profileIndex) },
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 28.sp, lineHeight = 34.sp),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier.heightIn(min = 62.dp).widthIn(max = 320.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                text = message ?: title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (message != null) lockMessageColor else Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun LockKeypad(
    keySize: Dp,
    digits: Int,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onFingerprint: (() -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KEY_GAP)) {
        for (row in 0..2) {
            Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP + 8.dp)) {
                for (column in 1..3) DigitKey(row * 3 + column, keySize, onDigit)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP + 8.dp)) {
            if (onFingerprint != null) {
                LockIconButton(
                    icon = Icons.Rounded.Fingerprint,
                    description = stringResource(Res.string.profile_fingerprint),
                    onClick = onFingerprint,
                    size = keySize,
                    iconSize = 34.dp,
                )
            } else {
                Spacer(Modifier.size(keySize))
            }
            DigitKey(0, keySize, onDigit)
            val erase by animateFloatAsState(if (digits > 0) 1f else 0f, tween(140), label = "lock_erase")
            LockIconButton(
                icon = Icons.AutoMirrored.Rounded.Backspace,
                description = stringResource(Res.string.pin_backspace),
                onClick = onBackspace,
                size = keySize,
                iconSize = 26.dp,
                enabled = digits > 0,
                modifier = Modifier.graphicsLayer { alpha = erase },
            )
        }
    }
}

@Composable
private fun DigitKey(digit: Int, size: Dp, onDigit: (Int) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glow by animateFloatAsState(
        targetValue = if (pressed) 0.42f else 0.15f,
        animationSpec = tween(if (pressed) 0 else 260),
        label = "lock_key",
    )
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = glow))
            .clickable(interaction, indication = null, role = Role.Button) { onDigit(digit) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = digit.toString(),
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = (size.value * 0.38f).sp,
                lineHeight = (size.value * 0.46f).sp,
                letterSpacing = 0.sp,
            ),
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun LockIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    size: Dp,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun FingerprintOfferControls(offer: FingerprintOffer) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 320.dp)) {
        Icon(
            imageVector = Icons.Rounded.Fingerprint,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(84.dp),
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = stringResource(Res.string.profile_fingerprint_description),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.78f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        LockPill(stringResource(Res.string.profile_fingerprint_turn_on), filled = true, onClick = offer.onTurnOn)
        Spacer(Modifier.height(10.dp))
        LockPill(stringResource(Res.string.profile_fingerprint_not_now), filled = false, onClick = offer.onNotNow)
    }
}

@Composable
private fun LockPill(text: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .widthIn(min = 230.dp)
            .heightIn(min = 52.dp)
            .clip(CircleShape)
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.15f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = if (filled) Color.Black else Color.White,
            fontWeight = FontWeight.Bold,
        )
    }
}

private const val RING_CLOSE_MILLIS = 200
private val HEADER_HEIGHT = 300.dp
private val KEY_GAP = 14.dp
private val lockMessageColor = Color(0xFFFF9DB4)

/** Keeps the artwork's colours at the top and gives white keys something dark to sit on. */
private val lockVeil = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.40f),
    0.42f to Color.Black.copy(alpha = 0.58f),
    1f to Color.Black.copy(alpha = 0.80f),
)
