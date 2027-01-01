package dev.chat.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
    modifier: Modifier = Modifier,
    defaultHomeserver: String = "",
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val rtlSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    var step by rememberSaveable { mutableStateOf(AuthStep.Welcome) }
    var authMode by rememberSaveable { mutableStateOf(AuthMode.SignIn) }

    // If an auth error occurred or authentication is active, ensure we show the Credentials step
    if ((isLoading || errorMessage != null) && step == AuthStep.Welcome) {
        step = AuthStep.Credentials
    }

    BackHandler(enabled = step == AuthStep.Credentials && !isLoading) {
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
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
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
            when (currentStep) {
                AuthStep.Welcome -> AuthWelcomeStep(
                    isLoading = isLoading,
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
                    onAuthModeChange = { authMode = it },
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onBack = { step = AuthStep.Welcome },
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
                    color = palette.divider,
                    thickness = 1.dp,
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
                    color = palette.divider,
                    thickness = 1.dp,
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
                .height(54.dp)
                .coralGlow(ctaShape, strength = 0.78f, radius = 14.dp)
                .clip(ctaShape)
                .background(palette.accent)
                .tactileClickable(
                    onClick = onContinueToSignIn,
                    enabled = !isLoading,
                    feedback = TactileFeedback.Confirm,
                    pressedScale = 0.97f,
                ),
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
            border = BorderStroke(1.dp, palette.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .tactileClickable(
                    onClick = onContinueToSignUp,
                    enabled = !isLoading,
                    pressedScale = 0.98f,
                ),
        ) {
            Box(
                modifier = Modifier.padding(vertical = 14.dp),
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
    errorMessage: String?,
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
    val passwordState = rememberTextFieldState()
    val confirmPasswordState = rememberTextFieldState()
    var probeState by remember { mutableStateOf<ServerProbeState>(ServerProbeState.Idle) }
    var oidcStarting by remember { mutableStateOf(false) }
    var oidcError by remember { mutableStateOf<String?>(null) }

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
        probeState = ServerProbeState.Checking
        scope.launch {
            val res = onDiscoverServer(clean)
            probeState = res.fold(
                onSuccess = { info ->
                    homeserver = info.normalizedUrl
                    ServerProbeState.Verified(info)
                },
                onFailure = { err ->
                    val raw = err.message.orEmpty()
                        .removePrefix("reason=")
                        .removePrefix("network error: ")
                        .removePrefix("invalid input: ")
                        .trim()
                    val friendlyMessage = when {
                        raw.contains("dns error", ignoreCase = true) ||
                            raw.contains("failed to lookup address", ignoreCase = true) ||
                            raw.contains("No address associated with hostname", ignoreCase = true) ->
                            "Can't find $clean. Check the address and try again."
                        raw.contains("connection refused", ignoreCase = true) ->
                            "Server refused the connection."
                        raw.contains("timed out", ignoreCase = true) ->
                            "Timed out reaching $clean. Try again."
                        raw.isBlank() -> "Can't reach this server right now."
                        else -> raw
                    }
                    ServerProbeState.Failed(friendlyMessage)
                },
            )
        }
    }

    val isSignUp = authMode == AuthMode.CreateAccount
    val passwordText = passwordState.text.toString()
    val confirmText = confirmPasswordState.text.toString()
    val signUpValidationError = if (isSignUp) {
        when {
            passwordText.isNotEmpty() && passwordText.length < 8 -> "Password must be at least 8 characters"
            confirmText.isNotEmpty() && passwordText != confirmText -> "Passwords do not match"
            else -> null
        }
    } else {
        null
    }

    val canSubmit = !isLoading &&
        homeserver.isNotBlank() &&
        username.isNotBlank() &&
        passwordText.isNotEmpty() &&
        (!isSignUp || (passwordText.length >= 8 && passwordText == confirmText && inviteCode.isNotBlank()))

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
            .padding(horizontal = 20.dp, vertical = 14.dp),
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
                onClick = onBack,
                modifier = Modifier.mirrorInRtl(),
            )
            MishmishBrandBadge(size = 34.dp)
            Text(
                text = if (isSignUp) "Create account" else "Sign in",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Spacer(Modifier.height(18.dp))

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
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    serverPresets.forEach { (label, url) ->
                        val cleanHs = homeserver.trim().trimEnd('/').lowercase()
                        val cleanPreset = url.trim().trimEnd('/').lowercase()
                        val presetHost = cleanPreset.removePrefix("https://").removePrefix("http://")
                        val isSelected = cleanHs == cleanPreset ||
                            (!presetHost.startsWith("127.") && cleanHs.endsWith(".$presetHost"))
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .tactileClickable(
                                    onClick = {
                                        homeserver = url
                                        oidcError = null
                                        probeServer(url)
                                    },
                                    role = Role.Tab,
                                    pressedScale = 0.94f,
                                )
                                .semantics { selected = isSelected },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isSelected) {
                                    if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                                } else {
                                    palette.subtleSurface
                                },
                                border = if (isSelected) null else BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.65f)),
                                modifier = Modifier.heightIn(min = 36.dp),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isSelected) {
                                            if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                                        } else {
                                            palette.secondaryText
                                        },
                                    )
                                }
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
                            if (probeState !is ServerProbeState.Idle) probeState = ServerProbeState.Idle
                        },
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
                        border = BorderStroke(1.dp, palette.cardBorder),
                        modifier = Modifier
                            .height(48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = { probeServer(homeserver) },
                                enabled = homeserver.isNotBlank() && probeState !is ServerProbeState.Checking,
                                pressedScale = 0.93f,
                            ),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (probeState is ServerProbeState.Checking) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = palette.accent,
                                    modifier = Modifier.size(16.dp),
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

                AnimatedVisibility(
                    visible = probeState is ServerProbeState.Verified || probeState is ServerProbeState.Failed,
                    enter = if (reduced) fadeIn(tween(1)) else fadeIn(tween(180)),
                    exit = if (reduced) fadeOut(tween(1)) else fadeOut(tween(120)),
                ) {
                    when (val p = probeState) {
                        is ServerProbeState.Verified -> {
                            val caps = buildList {
                                add("Server ready")
                                if (p.info.hasRtcSupport) add("Calls supported")
                            }.joinToString(" · ")
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.onlineSoft,
                                modifier = Modifier.fillMaxWidth(),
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
                                modifier = Modifier.fillMaxWidth(),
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
                    border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            AuthMode.SignIn to "Sign in",
                            AuthMode.CreateAccount to "Create account",
                        ).forEach { (mode, label) ->
                            val selected = authMode == mode
                            val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                            val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) activeBg else Color.Transparent)
                                    .tactileClickable(
                                        onClick = {
                                            oidcError = null
                                            onAuthModeChange(mode)
                                        },
                                        enabled = !isLoading,
                                        pressedScale = 0.96f,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) activeInk else palette.secondaryText,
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
                            .height(52.dp)
                            .coralGlow(oidcShape, strength = 0.72f, radius = 14.dp)
                            .clip(oidcShape)
                            .background(palette.accent)
                            .tactileClickable(
                                onClick = {
                                    if (oidcStarting || isLoading) return@tactileClickable
                                    oidcError = null
                                    oidcStarting = true
                                    scope.launch {
                                        val res = onStartOidcLogin(homeserver.trim())
                                        oidcStarting = false
                                        res.onFailure { err ->
                                            oidcError = err.message ?: "Couldn't start browser sign-in"
                                        }
                                    }
                                },
                                enabled = !oidcStarting && !isLoading && homeserver.isNotBlank(),
                                feedback = TactileFeedback.Confirm,
                                pressedScale = 0.97f,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (oidcStarting) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp),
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
                        HorizontalDivider(color = palette.divider, modifier = Modifier.weight(1f))
                        Text(
                            text = "or with password",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                        )
                        HorizontalDivider(color = palette.divider, modifier = Modifier.weight(1f))
                    }
                }

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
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
                    label = { Text("Password") },
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                AnimatedVisibility(
                    visible = isSignUp,
                    enter = if (reduced) {
                        fadeIn(tween(1))
                    } else {
                        fadeIn(tween(180)) + expandVertically(tween(200, easing = ChatMotion.EaseOutQuint))
                    },
                    exit = if (reduced) {
                        fadeOut(tween(1))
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
                            label = { Text("Confirm password") },
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = inviteCode,
                            onValueChange = { inviteCode = it },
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
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val displayError = signUpValidationError ?: oidcError ?: errorMessage
                if (displayError != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.destructiveSoft,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = displayError,
                            color = palette.destructive,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                val buttonShape = CircleShape
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .then(
                            if (canSubmit || isLoading) {
                                Modifier.coralGlow(buttonShape, strength = 0.72f, radius = 14.dp)
                            } else {
                                Modifier
                            },
                        )
                        .clip(buttonShape)
                        .background(
                            when {
                                canSubmit -> palette.accent
                                isLoading -> palette.accent.copy(alpha = 0.85f)
                                else -> palette.subtleSurface
                            },
                        )
                        .tactileClickable(
                            onClick = {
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
                            },
                            enabled = canSubmit,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.97f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Text(
                            text = if (isSignUp) "Create account" else "Sign in",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (canSubmit) Color.White else palette.secondaryText,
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
                                onClick = {
                                    if (oidcStarting || isLoading || homeserver.isBlank()) return@tactileClickable
                                    oidcError = null
                                    oidcStarting = true
                                    scope.launch {
                                        val res = onStartOidcLogin(homeserver.trim())
                                        oidcStarting = false
                                        res.onFailure { err ->
                                            oidcError = err.message ?: "Browser sign-in isn't supported on this server"
                                        }
                                    }
                                },
                                enabled = !oidcStarting && !isLoading && homeserver.isNotBlank(),
                                pressedScale = 0.97f,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (oidcStarting) {
                            CircularProgressIndicator(
                                color = palette.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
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
