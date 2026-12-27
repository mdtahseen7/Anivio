package com.nuvio.app.features.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ANIVIO_WEBSITE_URL
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.DeviceLinkAuthRepository
import com.nuvio.app.core.auth.DeviceLinkAuthState
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.AnivioMarkParts
import com.nuvio.app.core.ui.AnivioStepMark
import com.nuvio.app.core.ui.EntryArtwork
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.EntryField
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.OpenPageTabs
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.membership.rememberEntryBackdropUrl
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_auth_continue_without_account
import nuvio.composeapp.generated.resources.compose_auth_create_account
import nuvio.composeapp.generated.resources.compose_auth_email
import nuvio.composeapp.generated.resources.compose_auth_forgot_password
import nuvio.composeapp.generated.resources.compose_auth_password
import nuvio.composeapp.generated.resources.compose_auth_privacy_link
import nuvio.composeapp.generated.resources.compose_auth_sign_in
import nuvio.composeapp.generated.resources.compose_auth_sign_in_subtitle
import nuvio.composeapp.generated.resources.compose_auth_sign_up
import nuvio.composeapp.generated.resources.compose_auth_sign_up_subtitle
import nuvio.composeapp.generated.resources.compose_auth_store_locally
import nuvio.composeapp.generated.resources.compose_auth_terms_link
import nuvio.composeapp.generated.resources.compose_auth_terms_prefix
import nuvio.composeapp.generated.resources.compose_auth_welcome_back
import org.jetbrains.compose.resources.stringResource

@Composable
fun AuthScreen(
    modifier: Modifier = Modifier,
) {
    val authError by AuthRepository.error.collectAsStateWithLifecycle()
    val deviceLinkAuthState by DeviceLinkAuthRepository.state.collectAsStateWithLifecycle()
    val serverConnectionState by ServerConnectionController.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var isSignUp by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var isLoading by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf<AuthNotice?>(null) }
    var emailFieldBounds by remember { mutableStateOf<Rect?>(null) }
    var passwordFieldBounds by remember { mutableStateOf<Rect?>(null) }
    var showServerSheet by rememberSaveable { mutableStateOf(false) }
    var showOfficialServerDialog by rememberSaveable { mutableStateOf(false) }

    fun submitAuth() {
        if (isLoading) return
        notice = authFormProblem(email, password, isSignUp)
        if (notice != null) return
        DeviceLinkAuthRepository.cancel()
        isLoading = true
        focusManager.clearFocus(force = true)
        scope.launch {
            if (isSignUp) AuthRepository.signUpWithEmail(email, password)
            else AuthRepository.signInWithEmail(email, password)
            isLoading = false
        }
    }

    fun sendPasswordReset() {
        if (isLoading) return
        AuthRepository.clearError()
        if (email.isBlank()) {
            notice = AuthNotice.ResetEmailMissing
            return
        }
        notice = null
        isLoading = true
        focusManager.clearFocus(force = true)
        scope.launch {
            if (AuthRepository.sendPasswordReset(email).isSuccess) notice = AuthNotice.ResetSent
            isLoading = false
        }
    }

    fun toggleAuthMode() {
        DeviceLinkAuthRepository.cancel()
        isSignUp = !isSignUp
        notice = null
        AuthRepository.clearError()
    }

    fun startDeviceLink() {
        if (isLoading) return
        focusManager.clearFocus(force = true)
        AuthRepository.clearError()
        DeviceLinkAuthRepository.start()
    }


    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    LaunchedEffect(serverConnectionState.activeServer.backendUrl) {
        DeviceLinkAuthRepository.cancel()
        if (!serverConnectionState.activeServer.isCustom) {
            showOfficialServerDialog = false
        }
    }

    DisposableEffect(Unit) {
        onDispose(DeviceLinkAuthRepository::cancel)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(emailFieldBounds, passwordFieldBounds) {
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    val tappedTextField = listOfNotNull(emailFieldBounds, passwordFieldBounds)
                        .any { bounds -> bounds.contains(down.position) }
                    if (!tappedTextField) {
                        focusManager.clearFocus(force = true)
                    }
                }
            },
    ) {
        val linkWaiting = deviceLinkAuthState as? DeviceLinkAuthState.Waiting
        EntryArtwork(url = rememberEntryBackdropUrl(), open = false)
        AnimatedContent(
            targetState = linkWaiting,
            contentKey = { it != null },
            transitionSpec = { fadeIn(tween(240, delayMillis = 90)) togetherWith fadeOut(tween(120)) },
            label = "auth_page",
        ) { waiting ->
            if (waiting != null) {
                DeviceLinkPage(
                    state = waiting,
                    enabled = !isLoading,
                    onCancel = DeviceLinkAuthRepository::cancel,
                )
            } else {
                AuthPage(
                    form = {
                        AuthHeading(isSignUp)
                        AuthModeTabs(isSignUp = isSignUp, onToggleAuthMode = ::toggleAuthMode)
                        AuthForm(
                            isSignUp = isSignUp,
                            email = email,
                            password = password,
                            passwordVisible = passwordVisible,
                            isLoading = isLoading,
                            authError = authError,
                            notice = notice,
                            // The reset link opens Anivio's website, which only knows Anivio's own accounts.
                            onForgotPassword = if (isSignUp || serverConnectionState.activeServer.isCustom) null
                            else ::sendPasswordReset,
                            onEmailChange = {
                                email = it
                                notice = null
                                AuthRepository.clearError()
                            },
                            onPasswordChange = {
                                password = it
                                notice = null
                                AuthRepository.clearError()
                            },
                            onPasswordVisibilityToggle = { passwordVisible = !passwordVisible },
                            onSubmit = ::submitAuth,
                            onEmailBoundsChange = { emailFieldBounds = it },
                            onPasswordBoundsChange = { passwordFieldBounds = it },
                        )
                    },
                    otherWays = {
                        if (!isSignUp && serverConnectionState.activeServer.capabilities.tvLogin) {
                            DeviceLinkAuthSection(
                                state = deviceLinkAuthState,
                                enabled = !isLoading,
                                onStart = ::startDeviceLink,
                            )
                        }
                        ContinueWithoutAccount(
                            enabled = !isLoading,
                            onClick = {
                                focusManager.clearFocus(force = true)
                                DeviceLinkAuthRepository.cancel()
                                AuthRepository.signInAnonymously()
                            },
                        )
                    },
                )
            }
        }

        if (AppFeaturePolicy.customServerConnectionsEnabled && linkWaiting == null) {
            ServerConnectionMenu(
                activeServer = serverConnectionState.activeServer,
                onUseOfficial = {
                    ServerConnectionController.resetDiscovery()
                    showOfficialServerDialog = true
                },
                onConnectCustom = {
                    ServerConnectionController.resetDiscovery()
                    showServerSheet = true
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 8.dp, top = statusBarTop + 4.dp),
            )
        }
    }

    if (
        AppFeaturePolicy.customServerConnectionsEnabled &&
        showServerSheet &&
        serverConnectionState.discoveredServer == null
    ) {
        ServerConnectionSheet(
            state = serverConnectionState,
            onDiscover = ServerConnectionController::discover,
            onDismiss = {
                showServerSheet = false
                ServerConnectionController.resetDiscovery()
            },
        )
    }

    serverConnectionState.discoveredServer?.let { server ->
        if (AppFeaturePolicy.customServerConnectionsEnabled) {
            ServerTrustDialog(
                server = server,
                isSwitching = serverConnectionState.isSwitching,
                switchFailure = serverConnectionState.switchFailure,
                onConfirm = ServerConnectionController::connectDiscovered,
                onDismiss = {
                    showServerSheet = false
                    ServerConnectionController.resetDiscovery()
                },
            )
        }
    }

    if (AppFeaturePolicy.customServerConnectionsEnabled && showOfficialServerDialog) {
        OfficialServerDialog(
            isSwitching = serverConnectionState.isSwitching,
            switchFailure = serverConnectionState.switchFailure,
            onConfirm = ServerConnectionController::useOfficial,
            onDismiss = {
                showOfficialServerDialog = false
                ServerConnectionController.resetDiscovery()
            },
        )
    }
}

/** The form at the top, the other ways in at the bottom, and a scroll when both don't fit. */
@Composable
internal fun AuthPage(form: @Composable ColumnScope.() -> Unit, otherWays: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val pageHeight = maxHeight
        val picture = ((pageHeight - 500.dp) * 0.55f).coerceIn(56.dp, 260.dp)
        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = pageHeight).padding(horizontal = 22.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.fillMaxWidth().padding(top = picture), content = form)
            Column(
                Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = otherWays,
            )
        }
    }
}

@Composable
internal fun AuthTitle(title: String, detail: String) {
    AnivioStepMark(parts = AnivioMarkParts, modifier = Modifier.height(52.dp))
    Text(
        text = title,
        modifier = Modifier.padding(top = 14.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.nuvio.colors.textPrimary,
    )
    Text(
        text = detail,
        modifier = Modifier.padding(top = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = openPageDetailColor,
    )
}

@Composable
private fun AuthHeading(isSignUp: Boolean) {
    AuthTitle(
        title = if (isSignUp) stringResource(Res.string.compose_auth_create_account)
        else stringResource(Res.string.compose_auth_welcome_back),
        detail = if (isSignUp) stringResource(Res.string.compose_auth_sign_up_subtitle)
        else stringResource(Res.string.compose_auth_sign_in_subtitle),
    )
}

@Composable
private fun AuthModeTabs(isSignUp: Boolean, onToggleAuthMode: () -> Unit) {
    // The row brings its own page margin, which this page already has.
    Box(Modifier.layout { measurable, constraints ->
        val margin = OpenPagePadding.roundToPx()
        val row = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + margin * 2))
        layout(constraints.maxWidth, row.height) { row.place(-margin, 0) }
    }.padding(vertical = 16.dp)) {
        OpenPageTabs(
            labels = listOf(stringResource(Res.string.compose_auth_sign_in), stringResource(Res.string.compose_auth_sign_up)),
            selectedIndex = if (isSignUp) 1 else 0,
            onSelected = { index -> if ((index == 1) != isSignUp) onToggleAuthMode() },
        )
    }
}

@Composable
private fun AuthForm(
    isSignUp: Boolean,
    email: String,
    password: String,
    passwordVisible: Boolean,
    isLoading: Boolean,
    authError: String?,
    notice: AuthNotice?,
    onForgotPassword: (() -> Unit)?,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPasswordVisibilityToggle: () -> Unit,
    onSubmit: () -> Unit,
    onEmailBoundsChange: (Rect) -> Unit,
    onPasswordBoundsChange: (Rect) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val colors = MaterialTheme.nuvio.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EntryField(
            value = email,
            onValueChange = onEmailChange,
            placeholder = stringResource(Res.string.compose_auth_email),
            modifier = Modifier.onGloballyPositioned { onEmailBoundsChange(it.boundsInRoot()) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        EntryField(
            value = password,
            onValueChange = onPasswordChange,
            placeholder = stringResource(Res.string.compose_auth_password),
            modifier = Modifier.onGloballyPositioned { onPasswordBoundsChange(it.boundsInRoot()) },
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            trailing = {
                IconButton(onClick = onPasswordVisibilityToggle) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(21.dp),
                        tint = openPageDetailColor,
                    )
                }
            },
        )
        authError?.let { AuthErrorText(it) }
        notice?.let { AuthNoticeText(it) }
        onForgotPassword?.let { onClick ->
            Text(
                text = stringResource(Res.string.compose_auth_forgot_password),
                modifier = Modifier.align(Alignment.End).clip(CircleShape)
                    .clickable(enabled = !isLoading, role = Role.Button, onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
        }
        if (isSignUp) {
            FlowRow(
                Modifier.padding(start = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.compose_auth_terms_prefix),
                    style = MaterialTheme.typography.bodyMedium,
                    color = openPageDetailColor,
                )
                listOf(
                    Res.string.compose_auth_terms_link to "/terms",
                    Res.string.compose_auth_privacy_link to "/privacy-policy",
                ).forEachIndexed { index, (label, path) ->
                    if (index > 0) {
                        Text(text = "·", style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
                    }
                    Text(
                        text = stringResource(label),
                        modifier = Modifier.clickable { uriHandler.openUri("$ANIVIO_WEBSITE_URL$path") }
                            .padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                }
            }
        }
        EntryButton(
            text = if (isSignUp) stringResource(Res.string.compose_auth_create_account)
            else stringResource(Res.string.compose_auth_sign_in),
            modifier = Modifier.padding(top = 4.dp),
            busy = isLoading,
            onClick = onSubmit,
        )
    }
}

@Composable
private fun AuthNoticeText(notice: AuthNotice) {
    if (notice != AuthNotice.ResetSent) {
        AuthErrorText(stringResource(notice.text, MIN_NEW_PASSWORD_LENGTH))
        return
    }
    Text(
        text = stringResource(notice.text),
        modifier = Modifier.padding(horizontal = 22.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textPrimary,
    )
}

@Composable
internal fun AuthErrorText(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 22.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun ContinueWithoutAccount(enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(Res.string.compose_auth_continue_without_account),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
        Text(
            text = stringResource(Res.string.compose_auth_store_locally),
            style = MaterialTheme.typography.bodyMedium,
            color = openPageDetailColor,
        )
    }
}

private fun LayoutCoordinates.boundsInRoot(): Rect {
    val position = positionInRoot()
    return Rect(
        left = position.x,
        top = position.y,
        right = position.x + size.width,
        bottom = position.y + size.height,
    )
}
