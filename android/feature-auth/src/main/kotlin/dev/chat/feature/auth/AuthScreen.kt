package dev.chat.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowLeft
import com.adamglin.phosphoricons.bold.Check
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.regular.Globe
import com.adamglin.phosphoricons.regular.WarningCircle
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.MishmishBrandBadge
import dev.chat.core.design.components.TactileCard
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.HomeserverProbeUi
import kotlinx.coroutines.launch

private enum class AuthStep { Welcome, Credentials }

private enum class AuthMode { SignIn, CreateAccount }

private sealed interface ServerProbeState {
    data object Idle : ServerProbeState
    data object Checking : ServerProbeState
    data class Verified(val info: HomeserverProbeUi) : ServerProbeState
    data class Failed(val message: String) : ServerProbeState
}

private class MutableRef<T>(var value: T)

private fun sanitizeAuthUiError(
    rawMessage: String?,
    fallback: String,
    serverLabel: String? = null,
    allowOidcUnsupported: Boolean = false,
): String {
    val raw = rawMessage
        .orEmpty()
        .removePrefix("reason=")
        .removePrefix("authentication failed: ")
        .removePrefix("matrix protocol error: ")
        .removePrefix("protocol error: ")
        .removePrefix("network error: ")
        .removePrefix("invalid URL or server address: ")
        .removePrefix("invalid input: ")
        .trim()
    val target = serverLabel?.takeIf { it.isNotBlank() } ?: "that server"
    return when {
        raw.isEmpty() -> fallback
        // Already-friendly UI messages from local checks or ChatRepository
        raw.startsWith("Incorrect username", ignoreCase = true) ||
            raw.startsWith("That username is already taken", ignoreCase = true) ||
            raw.startsWith("Use letters, numbers", ignoreCase = true) ||
            raw.startsWith("Please choose a stronger password", ignoreCase = true) ||
            raw.startsWith("This server requires an extra signup step", ignoreCase = true) ||
            raw.startsWith("That invite code", ignoreCase = true) ||
            raw.startsWith("This server isn't accepting", ignoreCase = true) ||
            raw.startsWith("Too many attempts", ignoreCase = true) ||
            raw.startsWith("Browser sign-in", ignoreCase = true) ||
            raw.startsWith("No browser app found", ignoreCase = true) ||
            raw.startsWith("Unsupported sign-in address", ignoreCase = true) ||
            raw.startsWith("Enter a valid server address", ignoreCase = true) ||
            raw.startsWith("Can't find ", ignoreCase = true) ||
            raw.startsWith("Can't reach ", ignoreCase = true) ||
            raw.startsWith("The server refused", ignoreCase = true) ||
            raw.startsWith("Timed out reaching", ignoreCase = true) ||
            raw.startsWith("Couldn't ", ignoreCase = true) ||
            raw.startsWith("Server refused", ignoreCase = true) -> raw
        raw.contains("M_USER_IN_USE", ignoreCase = true) ||
            raw.contains("already taken", ignoreCase = true) ->
            "That username is already taken."
        raw.contains("M_INVALID_USERNAME", ignoreCase = true) ||
            raw.contains("invalid or reserved characters", ignoreCase = true) ->
            "Use letters, numbers, dots, hyphens, or underscores for your username."
        raw.contains("M_WEAK_PASSWORD", ignoreCase = true) ||
            raw.contains("stronger password", ignoreCase = true) ->
            "Please choose a stronger password."
        raw.contains("extra signup step", ignoreCase = true) ->
            "This server requires an extra signup step not supported in the app."
        raw.contains("invite code", ignoreCase = true) ||
            raw.contains("registration token", ignoreCase = true) ||
            raw.contains("invite token", ignoreCase = true) ->
            "That invite code isn't valid or has expired."
        raw.contains("signups are disabled", ignoreCase = true) ->
            "This server isn't accepting new accounts."
        raw.contains("M_LIMIT_EXCEEDED", ignoreCase = true) ||
            raw.contains("too many requests", ignoreCase = true) ->
            "Too many attempts. Wait a moment and try again."
        raw.contains("M_FORBIDDEN", ignoreCase = true) ||
            raw.contains("invalid username", ignoreCase = true) ||
            raw.contains("invalid password", ignoreCase = true) ||
            raw.contains("incorrect password", ignoreCase = true) ->
            "Incorrect username or password."
        allowOidcUnsupported && (
            raw.contains("oidc", ignoreCase = true) ||
                raw.contains("oauth", ignoreCase = true) ||
                raw.contains("msc2965", ignoreCase = true) ||
                raw.contains("clientregistration", ignoreCase = true) ||
                raw.contains("browser sign-in unavailable", ignoreCase = true)
            ) ->
            "Browser sign-in isn't supported on this server."
        raw.contains("dns", ignoreCase = true) ||
            raw.contains("failed to lookup address", ignoreCase = true) ||
            raw.contains("no address associated", ignoreCase = true) ->
            "Can't find $target. Check the address and try again."
        raw.contains("connection refused", ignoreCase = true) ->
            "Server refused the connection."
        raw.contains("timed out", ignoreCase = true) ->
            "Timed out reaching $target. Try again."
        raw.contains("invalid url", ignoreCase = true) ||
            raw.contains("relative url", ignoreCase = true) ||
            raw.contains("missing host", ignoreCase = true) ->
            "Enter a valid server address."
        raw.contains("error sending request", ignoreCase = true) ||
            raw.contains("http", ignoreCase = true) ||
            raw.contains("certificate", ignoreCase = true) ||
            raw.contains("tls", ignoreCase = true) ||
            raw.contains("ssl", ignoreCase = true) ||
            raw.contains("connection", ignoreCase = true) ->
            "Can't reach $target right now. Check the address and try again."
        else -> fallback
    }
}

@Composable
fun AuthScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onLogin: (homeserverUrl: String, username: String, password: String) -> Unit,
    onContinueOfflineDemo: () -> Unit,
    onRegister: (homeserverUrl: String, username: String, password: String, inviteCode: String) -> Unit = { _, _, _, _ -> },
    onStartOidcLogin: suspend (homeserverUrl: String) -> Result<Unit> = {
        Result.failure(IllegalStateException("Browser sign-in unavailable"))
    },
    onDiscoverServer: suspend (String) -> Result<HomeserverProbeUi> = {
        Result.failure(IllegalStateException("Server check unavailable"))
    },
    onClearError: () -> Unit = {},
    modifier: Modifier = Modifier,
    defaultHomeserver: String = "",
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val rtlSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    var step by rememberSaveable { mutableStateOf(AuthStep.Welcome) }
    var authMode by rememberSaveable { mutableStateOf(AuthMode.SignIn) }
    var oidcStarting by remember { mutableStateOf(false) }

    // If an auth error occurred or authentication is active, ensure we show the Credentials step
    LaunchedEffect(isLoading, errorMessage) {
        if ((isLoading || errorMessage != null) && step == AuthStep.Welcome) {
            step = AuthStep.Credentials
        }
    }

    BackHandler(enabled = step == AuthStep.Credentials && !isLoading && !oidcStarting) {
        onClearError()
        step = AuthStep.Welcome
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground),
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                if (reduced) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val forward = targetState == AuthStep.Credentials
                    val dir = (if (forward) 1 else -1) * rtlSign
                    (fadeIn(tween(220, easing = ChatMotion.EaseOutQuint)) +
                        slideInHorizontally(tween(240, easing = ChatMotion.EaseOutQuint)) { dir * (it / 8) })
                        .togetherWith(
                            fadeOut(tween(160)) +
                                slideOutHorizontally(tween(180, easing = ChatMotion.EaseOutQuint)) { -dir * (it / 10) },
                        )
                }
            },
            label = "mishmish_auth_step",
            modifier = Modifier.fillMaxSize(),
        ) { currentStep ->
            val stepInteractive = currentStep == step
            when (currentStep) {
                AuthStep.Welcome -> AuthWelcomeStep(
                    isLoading = isLoading || !stepInteractive,
                    onContinueToSignIn = {
                        authMode = AuthMode.SignIn
                        step = AuthStep.Credentials
                    },
                    onContinueToSignUp = {
                        authMode = AuthMode.CreateAccount
                        step = AuthStep.Credentials
                    },
                    onContinueOfflineDemo = onContinueOfflineDemo,
                )

                AuthStep.Credentials -> AuthSignInStep(
                    defaultHomeserver = defaultHomeserver,
                    authMode = authMode,
                    onAuthModeChange = {
                        onClearError()
                        authMode = it
                    },
                    isLoading = isLoading,
                    oidcStarting = oidcStarting,
                    onOidcStartingChange = { oidcStarting = it },
                    interactive = stepInteractive,
                    errorMessage = errorMessage,
                    onClearError = onClearError,
                    onBack = {
                        onClearError()
                        step = AuthStep.Welcome
                    },
                    onDiscoverServer = onDiscoverServer,
                    onLogin = onLogin,
                    onRegister = onRegister,
                    onStartOidcLogin = onStartOidcLogin,
                )
            }
        }
    }
}

@Composable
private fun AuthWelcomeStep(
    isLoading: Boolean,
    onContinueToSignIn: () -> Unit,
    onContinueToSignUp: () -> Unit,
    onContinueOfflineDemo: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(16.dp))

        MishmishBrandBadge(size = 86.dp)

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Mishmish",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Private messaging on your own server.",
            style = MaterialTheme.typography.bodyLarge,
            color = palette.secondaryText,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(30.dp))

        TactileCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                WelcomeFeatureRow(
                    icon = PhosphorIcons.Fill.Lock,
                    tint = palette.accentContent,
                    bg = palette.accentSoft,
                    title = "Private chats",
                    subtitle = "Messages, photos, and calls stay encrypted.",
                )
                HorizontalDivider(
                    color = palette.divider.copy(alpha = 0.72f),
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(start = 54.dp),
                )
                WelcomeFeatureRow(
                    icon = PhosphorIcons.Fill.Phone,
                    tint = palette.onlineGreen,
                    bg = palette.onlineSoft,
                    title = "Voice and video calls",
                    subtitle = "Direct and group calls built right in.",
                )
                HorizontalDivider(
                    color = palette.divider.copy(alpha = 0.72f),
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(start = 54.dp),
                )
                WelcomeFeatureRow(
                    icon = PhosphorIcons.Regular.Globe,
                    tint = MaterialTheme.colorScheme.onSurface,
                    bg = palette.subtleSurface,
                    title = "Open Matrix servers",
                    subtitle = "Use mishmi.sh or connect to any Matrix server.",
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        val ctaShape = CircleShape
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .coralGlow(ctaShape, strength = 0.78f, radius = 14.dp)
                .clip(ctaShape)
                .background(palette.accent)
                .tactileClickable(
                    onClick = onContinueToSignIn,
                    enabled = !isLoading,
                    role = Role.Button,
                    feedback = TactileFeedback.Confirm,
                    pressedScale = 0.97f,
                )
                .padding(horizontal = 20.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Sign in",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
            )
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            shape = CircleShape,
            color = palette.cardSurface,
            border = BorderStroke(0.75.dp, palette.cardBorder.copy(alpha = 0.85f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .tactileClickable(
                    onClick = onContinueToSignUp,
                    enabled = !isLoading,
                    role = Role.Button,
                    pressedScale = 0.98f,
                ),
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Create account",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .tactileClickable(
                    onClick = onContinueOfflineDemo,
                    enabled = !isLoading,
                    role = Role.Button,
                    pressedScale = 0.96f,
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Try offline preview",
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondaryText,
            )
        }

        Spacer(Modifier.height(18.dp))

        Text(
            text = "mishmi.sh",
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryText,
        )
    }
}

@Composable
private fun WelcomeFeatureRow(
    icon: ImageVector,
    tint: Color,
    bg: Color,
    title: String,
    subtitle: String,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconMedallion(
            icon = icon,
            contentDescription = null,
            tint = tint,
            containerColor = bg,
            visualSize = 40.dp,
            iconSize = 19.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
            )
        }
    }
}

@Composable
private fun AuthSignInStep(
    defaultHomeserver: String,
    authMode: AuthMode,
    onAuthModeChange: (AuthMode) -> Unit,
    isLoading: Boolean,
    oidcStarting: Boolean,
    onOidcStartingChange: (Boolean) -> Unit,
    interactive: Boolean,
    errorMessage: String?,
    onClearError: () -> Unit,
    onBack: () -> Unit,
    onDiscoverServer: suspend (String) -> Result<HomeserverProbeUi>,
    onLogin: (homeserverUrl: String, username: String, password: String) -> Unit,
    onRegister: (homeserverUrl: String, username: String, password: String, inviteCode: String) -> Unit,
    onStartOidcLogin: suspend (homeserverUrl: String) -> Result<Unit>,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    var homeserver by rememberSaveable { mutableStateOf(defaultHomeserver.ifBlank { "https://mishmi.sh" }) }
    var username by rememberSaveable { mutableStateOf("") }
    var inviteCode by rememberSaveable { mutableStateOf("") }
    val passwordState = remember { TextFieldState() }
    val confirmPasswordState = remember { TextFieldState() }
    var probeState by remember { mutableStateOf<ServerProbeState>(ServerProbeState.Idle) }
    var probeNonce by remember { mutableIntStateOf(0) }
    var oidcNonce by remember { mutableIntStateOf(0) }
    var oidcError by remember { mutableStateOf<String?>(null) }
    val lastProbeResultRef = remember { MutableRef<ServerProbeState?>(null) }
    val lastErrorRef = remember { MutableRef<String?>(null) }

    val serverPresets = remember(defaultHomeserver) {
        buildList {
            if (defaultHomeserver.contains("127.0.0.1") || defaultHomeserver.contains("localhost")) {
                add("Local dev" to defaultHomeserver)
            }
            add("mishmi.sh" to "https://mishmi.sh")
            add("matrix.org" to "https://matrix.org")
        }
    }

    fun probeServer(target: String) {
        val clean = target.trim()
        if (clean.isEmpty()) return
        val requestId = ++probeNonce
        probeState = ServerProbeState.Checking
        scope.launch {
            val res = onDiscoverServer(clean)
            if (requestId != probeNonce) return@launch
            probeState = res.fold(
                onSuccess = { info ->
                    homeserver = info.normalizedUrl
                    ServerProbeState.Verified(info)
                },
                onFailure = { err ->
                    val friendlyMessage = sanitizeAuthUiError(
                        rawMessage = err.message,
                        fallback = "Can't reach $clean right now. Check the address and try again.",
                        serverLabel = clean,
                    )
                    ServerProbeState.Failed(friendlyMessage)
                },
            )
        }
    }

    fun startOidcFlow(fallbackMessage: String) {
        val target = homeserver.trim()
        if (!interactive || oidcStarting || isLoading || target.isEmpty()) return
        val requestId = ++oidcNonce
        oidcError = null
        onClearError()
        onOidcStartingChange(true)
        scope.launch {
            try {
                val res = onStartOidcLogin(target)
                if (requestId != oidcNonce) return@launch
                res.onFailure { err ->
                    oidcError = sanitizeAuthUiError(
                        rawMessage = err.message,
                        fallback = fallbackMessage,
                        serverLabel = target,
                        allowOidcUnsupported = true,
                    )
                }
            } finally {
                if (requestId == oidcNonce) {
                    onOidcStartingChange(false)
                }
            }
        }
    }

    val isSignUp = authMode == AuthMode.CreateAccount
    val passwordText = passwordState.text.toString()
    val confirmText = confirmPasswordState.text.toString()
    val hasMountedPasswordsRef = remember { MutableRef(false) }
    LaunchedEffect(passwordText, confirmText) {
        if (!hasMountedPasswordsRef.value) {
            hasMountedPasswordsRef.value = true
        } else {
            oidcError = null
            onClearError()
        }
    }
    val signUpValidationError = if (isSignUp) {
        when {
            passwordText.isNotEmpty() && passwordText.length < 8 -> "Password must be at least 8 characters"
            confirmText.isNotEmpty() && passwordText != confirmText -> "Passwords do not match"
            else -> null
        }
    } else {
        null
    }

    val formEditable = interactive && !isLoading && !oidcStarting
    val formValid = homeserver.isNotBlank() &&
        username.isNotBlank() &&
        passwordText.isNotEmpty() &&
        (!isSignUp || (passwordText.length >= 8 && passwordText == confirmText && inviteCode.isNotBlank()))
    val canSubmit = formEditable && formValid

    fun submitCredentials() {
        if (!canSubmit) return
        oidcError = null
        if (isSignUp) {
            onRegister(
                homeserver.trim(),
                username.trim(),
                passwordText,
                inviteCode.trim(),
            )
        } else {
            onLogin(homeserver.trim(), username.trim(), passwordText)
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.cardBorder,
        focusedLabelColor = palette.accentContent,
        unfocusedLabelColor = palette.secondaryText,
        focusedContainerColor = palette.cardSurface,
        unfocusedContainerColor = palette.cardSurface,
        cursorColor = palette.accent,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // Top navigation bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconMedallion(
                icon = PhosphorIcons.Bold.ArrowLeft,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onSurface,
                containerColor = palette.subtleSurface,
                visualSize = 40.dp,
                iconSize = 18.dp,
                iconModifier = Modifier.mirrorInRtl(),
                enabled = formEditable,
                onClick = onBack,
            )
            MishmishBrandBadge(size = 34.dp)
            Text(
                text = if (isSignUp) "Create account" else "Sign in",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
        }

        Spacer(Modifier.height(16.dp))

        // Server selection & live verification card
        TactileCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Server",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // Quick server preset chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    serverPresets.forEach { (label, url) ->
                        val cleanHs = homeserver.trim().trimEnd('/').lowercase()
                        val cleanPreset = url.trim().trimEnd('/').lowercase()
                        val presetHost = cleanPreset.removePrefix("https://").removePrefix("http://")
                        val isSelected = cleanHs == cleanPreset ||
                            (!presetHost.startsWith("127.") && cleanHs.endsWith(".$presetHost"))
                        val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                        val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                        val chipBg by animateColorAsState(
                            targetValue = if (isSelected) activeBg else palette.subtleSurface.copy(alpha = 0.85f),
                            animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                            label = "auth_preset_bg",
                        )
                        val chipInk by animateColorAsState(
                            targetValue = if (isSelected) activeInk else palette.secondaryText,
                            animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                            label = "auth_preset_ink",
                        )
                        Box(
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .heightIn(min = 48.dp)
                                .tactileClickable(
                                    enabled = formEditable,
                                    onClick = {
                                        homeserver = url
                                        oidcError = null
                                        onClearError()
                                        probeServer(url)
                                    },
                                    role = Role.Tab,
                                    pressedScale = 0.94f,
                                )
                                .semantics { selected = isSelected },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .clip(CircleShape)
                                    .background(chipBg)
                                    .padding(horizontal = 13.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = chipInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = homeserver,
                        onValueChange = {
                            homeserver = it
                            oidcError = null
                            onClearError()
                            probeNonce++
                            if (probeState !is ServerProbeState.Idle) probeState = ServerProbeState.Idle
                        },
                        enabled = formEditable,
                        label = { Text("Server address") },
                        placeholder = { Text("https://mishmi.sh") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                        ),
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = CircleShape,
                        color = palette.subtleSurface,
                        modifier = Modifier
                            .widthIn(min = 72.dp)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = { probeServer(homeserver) },
                                enabled = formEditable && homeserver.isNotBlank() && probeState !is ServerProbeState.Checking,
                                role = Role.Button,
                                pressedScale = 0.93f,
                            ),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (probeState is ServerProbeState.Checking) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = palette.accent,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .semantics { contentDescription = "Checking server" },
                                )
                            } else {
                                Text(
                                    text = "Check",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                val isTerminalProbe = probeState is ServerProbeState.Verified || probeState is ServerProbeState.Failed
                if (isTerminalProbe) {
                    lastProbeResultRef.value = probeState
                }
                val renderedProbe = if (isTerminalProbe) probeState else lastProbeResultRef.value
                AnimatedVisibility(
                    visible = isTerminalProbe,
                    enter = if (reduced) EnterTransition.None else fadeIn(tween(180)),
                    exit = if (reduced) ExitTransition.None else fadeOut(tween(120)),
                ) {
                    when (val p = renderedProbe) {
                        is ServerProbeState.Verified -> {
                            val caps = buildList {
                                add("Server ready")
                                if (p.info.hasRtcSupport) add("Calls supported")
                            }.joinToString(" · ")
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.onlineSoft,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Bold.Check,
                                        contentDescription = null,
                                        tint = palette.onlineGreen,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = caps,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.onlineGreen,
                                    )
                                }
                            }
                        }

                        is ServerProbeState.Failed -> {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.destructiveSoft,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Regular.WarningCircle,
                                        contentDescription = null,
                                        tint = palette.destructive,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = p.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.destructive,
                                    )
                                }
                            }
                        }

                        else -> Unit
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Account credentials card
        TactileCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = palette.subtleSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .selectableGroup()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            AuthMode.SignIn to "Sign in",
                            AuthMode.CreateAccount to "Create account",
                        ).forEach { (mode, label) ->
                            val isSelected = authMode == mode
                            val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                            val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                            val segBg by animateColorAsState(
                                targetValue = if (isSelected) activeBg else Color.Transparent,
                                animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                label = "auth_mode_bg",
                            )
                            val segInk by animateColorAsState(
                                targetValue = if (isSelected) activeInk else palette.secondaryText,
                                animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                label = "auth_mode_ink",
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .background(segBg)
                                    .tactileClickable(
                                        onClick = {
                                            oidcError = null
                                            onAuthModeChange(mode)
                                        },
                                        enabled = formEditable,
                                        role = Role.Tab,
                                        pressedScale = 0.96f,
                                    )
                                    .semantics { selected = isSelected },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = segInk,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }

                val serverSupportsOidc = (probeState as? ServerProbeState.Verified)?.info?.oidcIssuer != null
                if (serverSupportsOidc && !isSignUp) {
                    val oidcShape = CircleShape
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .coralGlow(oidcShape, strength = 0.72f, radius = 14.dp)
                            .clip(oidcShape)
                            .background(palette.accent)
                            .tactileClickable(
                                onClick = { startOidcFlow("Couldn't start browser sign-in.") },
                                enabled = formEditable && homeserver.isNotBlank(),
                                role = Role.Button,
                                feedback = TactileFeedback.Confirm,
                                pressedScale = 0.97f,
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (oidcStarting) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier
                                    .size(20.dp)
                                    .semantics { contentDescription = "Opening browser sign-in" },
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Regular.Globe,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Continue in browser",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HorizontalDivider(
                            color = palette.divider,
                            thickness = 0.5.dp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "or with password",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                        )
                        HorizontalDivider(
                            color = palette.divider,
                            thickness = 0.5.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        oidcError = null
                        if (errorMessage != null) onClearError()
                    },
                    enabled = formEditable,
                    label = { Text("Username") },
                    placeholder = { Text("alice") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedSecureTextField(
                    state = passwordState,
                    enabled = formEditable,
                    label = { Text("Password") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (isSignUp) ImeAction.Next else ImeAction.Done,
                    ),
                    onKeyboardAction = if (!isSignUp) {
                        { submitCredentials() }
                    } else {
                        null
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                AnimatedVisibility(
                    visible = isSignUp,
                    enter = if (reduced) {
                        EnterTransition.None
                    } else {
                        fadeIn(tween(180)) + expandVertically(tween(200, easing = ChatMotion.EaseOutQuint))
                    },
                    exit = if (reduced) {
                        ExitTransition.None
                    } else {
                        fadeOut(tween(120)) + shrinkVertically(tween(160, easing = ChatMotion.EaseOutQuint))
                    },
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        OutlinedSecureTextField(
                            state = confirmPasswordState,
                            enabled = formEditable,
                            label = { Text("Confirm password") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next,
                            ),
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = inviteCode,
                            onValueChange = {
                                inviteCode = it
                                oidcError = null
                                if (errorMessage != null) onClearError()
                            },
                            enabled = formEditable,
                            label = { Text("Invite code") },
                            placeholder = { Text("Enter server invite code") },
                            supportingText = {
                                Text(
                                    text = "Ask the server owner for a registration invite code.",
                                    color = palette.secondaryText,
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submitCredentials() }),
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val sanitizedRepoError = errorMessage?.let {
                    sanitizeAuthUiError(
                        rawMessage = it,
                        fallback = if (isSignUp) {
                            "Couldn't create account. Check your details and try again."
                        } else {
                            "Couldn't sign in. Check your username and password."
                        },
                        serverLabel = homeserver.trim(),
                    )
                }
                val displayError = signUpValidationError ?: oidcError ?: sanitizedRepoError
                if (displayError != null) {
                    lastErrorRef.value = displayError
                }
                val renderedError = displayError ?: lastErrorRef.value
                AnimatedVisibility(
                    visible = displayError != null,
                    enter = if (reduced) {
                        EnterTransition.None
                    } else {
                        expandVertically(tween(180, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(160))
                    },
                    exit = if (reduced) {
                        ExitTransition.None
                    } else {
                        shrinkVertically(tween(140, easing = ChatMotion.EaseOutQuint)) + fadeOut(tween(110))
                    },
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.destructiveSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = PhosphorIcons.Regular.WarningCircle,
                                contentDescription = null,
                                tint = palette.destructive,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = renderedError.orEmpty(),
                                color = palette.destructive,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))

                val buttonShape = CircleShape
                val submitVisuallyActive = formValid || isLoading
                val submitBg by animateColorAsState(
                    targetValue = when {
                        formValid && !isLoading -> palette.accent
                        isLoading -> palette.accent.copy(alpha = 0.85f)
                        else -> palette.subtleSurface
                    },
                    animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                    label = "auth_submit_bg",
                )
                val submitInk by animateColorAsState(
                    targetValue = if (formValid) Color.White else palette.secondaryText,
                    animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                    label = "auth_submit_ink",
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .then(
                            if (submitVisuallyActive) {
                                Modifier.coralGlow(buttonShape, strength = 0.72f, radius = 14.dp)
                            } else {
                                Modifier
                            },
                        )
                        .clip(buttonShape)
                        .background(submitBg)
                        .tactileClickable(
                            onClick = ::submitCredentials,
                            enabled = canSubmit,
                            role = Role.Button,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.97f,
                        )
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier
                                .size(22.dp)
                                .semantics {
                                    contentDescription = if (isSignUp) "Creating account" else "Signing in"
                                },
                        )
                    } else {
                        Text(
                            text = if (isSignUp) "Create account" else "Sign in",
                            style = MaterialTheme.typography.labelLarge,
                            color = submitInk,
                        )
                    }
                }

                if (!serverSupportsOidc && !isSignUp) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = { startOidcFlow("Browser sign-in isn't supported on this server.") },
                                enabled = formEditable && homeserver.isNotBlank(),
                                role = Role.Button,
                                pressedScale = 0.97f,
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (oidcStarting) {
                            CircularProgressIndicator(
                                color = palette.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier
                                    .size(18.dp)
                                    .semantics { contentDescription = "Opening browser sign-in" },
                            )
                        } else {
                            Text(
                                text = "Sign in with browser",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.secondaryText,
                            )
                        }
                    }
                }
            }
        }
    }
}
