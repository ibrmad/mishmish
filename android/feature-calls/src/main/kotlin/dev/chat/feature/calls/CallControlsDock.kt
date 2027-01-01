package dev.chat.feature.calls

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.CaretDown
import com.adamglin.phosphoricons.bold.WifiLow
import com.adamglin.phosphoricons.bold.WifiSlash
import com.adamglin.phosphoricons.fill.Bluetooth
import com.adamglin.phosphoricons.fill.Headphones
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.Microphone
import com.adamglin.phosphoricons.fill.MicrophoneSlash
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PhoneDisconnect
import com.adamglin.phosphoricons.fill.SpeakerHigh
import com.adamglin.phosphoricons.fill.Users
import com.adamglin.phosphoricons.fill.VideoCamera
import com.adamglin.phosphoricons.fill.VideoCameraSlash
import com.adamglin.phosphoricons.regular.CameraRotate
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import kotlinx.coroutines.delay

@Composable
internal fun CallTopBar(
    callState: ActiveCallUiState,
    showCameraFlip: Boolean,
    showParticipantsChip: Boolean,
    onMinimize: () -> Unit,
    onSwitchCamera: () -> Unit,
    onOpenParticipants: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val poorNetwork = callState.isReconnecting ||
        callState.connectionQuality == CallConnectionQuality.Poor ||
        callState.connectionQuality == CallConnectionQuality.Lost

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Minimize to chat (48dp touch target)
        CallTopActionCircle(
            icon = PhosphorIcons.Bold.CaretDown,
            contentDescription = "Minimize call",
            onClick = onMinimize,
        )

        // Centered status pill (Private call / Poor connection / Reconnecting)
        Surface(
            shape = CircleShape,
            color = CallStageTokens.SurfaceChrome.copy(alpha = 0.80f),
            border = BorderStroke(
                1.dp,
                if (poorNetwork) CallStageTokens.Amber.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.10f),
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (poorNetwork) {
                    Icon(
                        imageVector = if (callState.connectionQuality == CallConnectionQuality.Lost || callState.isReconnecting) {
                            PhosphorIcons.Bold.WifiSlash
                        } else {
                            PhosphorIcons.Bold.WifiLow
                        },
                        contentDescription = null,
                        tint = CallStageTokens.Amber,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (callState.isReconnecting) "Reconnecting…" else "Weak connection",
                        color = CallStageTokens.WarmIvory,
                        style = MaterialTheme.typography.labelMedium,
                    )
                } else {
                    Icon(
                        imageVector = PhosphorIcons.Fill.Lock,
                        contentDescription = "Private call",
                        tint = CallStageTokens.Sage,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (callState.e2eeSFrameActive) "Private call" else "Voice & video",
                        color = CallStageTokens.WarmIvory,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        // Right contextual slot: Participants chip in group calls, or Camera Flip in 1:1 video
        when {
            showParticipantsChip -> {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .tactileClickable(
                            onClick = onOpenParticipants,
                            pressedScale = 0.92f,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = CallStageTokens.SurfaceChrome.copy(alpha = 0.80f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = PhosphorIcons.Fill.Users,
                                contentDescription = "Participants",
                                tint = CallStageTokens.WarmIvory,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = (callState.remoteParticipantCount + 1).toString(),
                                color = CallStageTokens.WarmIvory,
                                style = MaterialTheme.typography.labelMedium.tabular(),
                            )
                        }
                    }
                }
            }

            showCameraFlip -> {
                CallTopActionCircle(
                    icon = PhosphorIcons.Regular.CameraRotate,
                    contentDescription = "Switch camera",
                    onClick = onSwitchCamera,
                )
            }

            else -> {
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun CallTopActionCircle(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .tactileClickable(onClick = onClick, pressedScale = 0.89f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(CallStageTokens.SurfaceChrome.copy(alpha = 0.80f))
                .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = CallStageTokens.WarmIvory,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/**
 * Sculptural, label-free floating stadium call dock:
 * compact, balanced, single-row controls with crisp active states, a subtle transient status pill
 * above the dock when toggling audio/mute/hold, and an unmistakable crimson End capsule.
 */
@Composable
internal fun CallControlsDock(
    callState: ActiveCallUiState,
    onToggleMute: () -> Unit,
    onAudioRoutePrimaryClick: () -> Unit,
    onOpenAudioRouteSheet: () -> Unit,
    onToggleVideo: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val activeRoute = callState.activeAudioRoute
    val hasMultipleRoutes = callState.availableAudioRoutes.size > 2
    val isExternalAudio = activeRoute?.type == CallAudioRouteType.Bluetooth ||
        activeRoute?.type == CallAudioRouteType.WiredHeadset
    val audioIcon = when (activeRoute?.type) {
        CallAudioRouteType.Bluetooth -> PhosphorIcons.Fill.Bluetooth
        CallAudioRouteType.WiredHeadset -> PhosphorIcons.Fill.Headphones
        CallAudioRouteType.Earpiece -> if (hasMultipleRoutes) PhosphorIcons.Fill.Phone else PhosphorIcons.Fill.SpeakerHigh
        else -> PhosphorIcons.Fill.SpeakerHigh
    }
    val audioContentDesc = when (activeRoute?.type) {
        CallAudioRouteType.Bluetooth -> "Audio output: ${activeRoute.label}. Tap to switch."
        CallAudioRouteType.WiredHeadset -> "Audio output: Headset. Tap to switch."
        CallAudioRouteType.Speaker -> "Speaker on"
        CallAudioRouteType.Earpiece -> "Speaker off"
        else -> if (callState.isSpeakerOn) "Speaker on" else "Speaker off"
    }
    val audioActive = if (hasMultipleRoutes) {
        activeRoute?.type != CallAudioRouteType.Earpiece
    } else {
        callState.isSpeakerOn
    }

    // Brief contextual feedback pill when switching speaker/audio route after initial Telecom attach
    var transientHint by remember(callState.callId) { mutableStateOf<String?>(null) }
    var lastObservedRouteKey by remember(callState.callId) { mutableStateOf<String?>(null) }
    val currentRouteKey = activeRoute?.id ?: "fallback_speaker_${callState.isSpeakerOn}"
    LaunchedEffect(currentRouteKey) {
        val prev = lastObservedRouteKey
        lastObservedRouteKey = currentRouteKey
        // Ignore the initial fallback state and the first Telecom route attach on call start
        if (prev == null || (prev.startsWith("fallback_speaker_") && activeRoute != null)) {
            return@LaunchedEffect
        }
        transientHint = when (activeRoute?.type) {
            CallAudioRouteType.Bluetooth -> activeRoute.label
            CallAudioRouteType.WiredHeadset -> "Headset"
            CallAudioRouteType.Speaker -> "Speaker on"
            CallAudioRouteType.Earpiece -> "Phone earpiece"
            null -> if (callState.isSpeakerOn) "Speaker on" else "Speaker off"
            else -> activeRoute.label
        }
        delay(1_600L)
        transientHint = null
    }

    val statusPillText = when {
        callState.isOnHold -> "Call on hold"
        callState.isReconnecting -> "Reconnecting…"
        callState.isMuted -> "Microphone muted"
        transientHint != null -> transientHint
        else -> null
    }
    val statusPillTint = when {
        callState.isOnHold || callState.isReconnecting -> CallStageTokens.Amber
        callState.isMuted -> CallStageTokens.Persimmon
        else -> CallStageTokens.WarmSand
    }

    val rimBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.16f),
                Color.White.copy(alpha = 0.04f),
            ),
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = statusPillText != null,
            enter = fadeIn(if (reduced) snap() else ChatMotion.ease(180)) +
                expandVertically(if (reduced) snap() else ChatMotion.ease(180)),
            exit = fadeOut(if (reduced) snap() else ChatMotion.ease(150)) +
                shrinkVertically(if (reduced) snap() else ChatMotion.ease(150)),
        ) {
            if (statusPillText != null) {
                Surface(
                    shape = CircleShape,
                    color = CallStageTokens.SurfaceElevated.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    Text(
                        text = statusPillText,
                        color = statusPillTint,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Sculpted floating stadium pill — crisp, minimal, balanced
        Row(
            modifier = Modifier
                .dropShadow(
                    CircleShape,
                    Shadow(
                        radius = 28.dp,
                        color = Color.Black.copy(alpha = 0.52f),
                        offset = DpOffset(0.dp, 10.dp),
                    ),
                )
                .clip(CircleShape)
                .background(CallStageTokens.SurfaceChrome.copy(alpha = 0.90f))
                .border(1.dp, rimBrush, CircleShape)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SculptedCallToggle(
                icon = audioIcon,
                contentDescription = audioContentDesc,
                active = audioActive,
                activeIconTint = if (isExternalAudio) CallStageTokens.SageDeep else CallStageTokens.DarkInk,
                showMultiRouteIndicator = hasMultipleRoutes,
                onClick = onAudioRoutePrimaryClick,
                onLongClick = if (callState.availableAudioRoutes.isNotEmpty()) onOpenAudioRouteSheet else null,
            )

            SculptedCallToggle(
                icon = if (callState.isVideo) PhosphorIcons.Fill.VideoCamera else PhosphorIcons.Fill.VideoCameraSlash,
                contentDescription = if (callState.isVideo) "Turn camera off" else "Turn camera on",
                active = callState.isVideo,
                activeIconTint = CallStageTokens.DarkInk,
                onClick = onToggleVideo,
            )

            SculptedCallToggle(
                icon = if (callState.isMuted) PhosphorIcons.Fill.MicrophoneSlash else PhosphorIcons.Fill.Microphone,
                contentDescription = if (callState.isMuted) "Unmute microphone" else "Mute microphone",
                active = callState.isMuted,
                activeIconTint = CallStageTokens.Crimson,
                onClick = onToggleMute,
            )

            // Subtle vertical hairline separating media toggles from hangup
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(26.dp)
                    .background(Color.White.copy(alpha = 0.10f)),
            )

            // Sculpted crimson End Call capsule
            Box(
                modifier = Modifier
                    .width(68.dp)
                    .height(54.dp)
                    .dropShadow(
                        CircleShape,
                        Shadow(
                            radius = 12.dp,
                            color = CallStageTokens.Crimson.copy(alpha = 0.36f),
                            offset = DpOffset(0.dp, 4.dp),
                        ),
                    )
                    .clip(CircleShape)
                    .background(CallStageTokens.Crimson)
                    .tactileClickable(
                        onClick = onHangUp,
                        role = Role.Button,
                        feedback = TactileFeedback.Confirm,
                        pressedScale = 0.90f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Fill.PhoneDisconnect,
                    contentDescription = "End call",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun SculptedCallToggle(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    activeIconTint: Color,
    showMultiRouteIndicator: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val reduced = rememberReducedMotion()
    val containerColor by animateColorAsState(
        targetValue = if (active) CallStageTokens.WarmIvory else Color.White.copy(alpha = 0.08f),
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "sculpted_btn_bg",
    )
    val iconColor by animateColorAsState(
        targetValue = if (active) activeIconTint else CallStageTokens.WarmIvory,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "sculpted_btn_fg",
    )

    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(containerColor)
            .tactileClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                pressedScale = 0.89f,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = icon,
            transitionSpec = {
                if (reduced) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    (fadeIn(ChatMotion.ease(150)) + scaleIn(ChatMotion.ease(170), initialScale = 0.82f))
                        .togetherWith(fadeOut(ChatMotion.ease(110)) + scaleOut(ChatMotion.ease(110), targetScale = 0.86f))
                }
            },
            label = "sculpted_btn_icon",
        ) { targetIcon ->
            Icon(
                imageVector = targetIcon,
                contentDescription = contentDescription,
                tint = iconColor,
                modifier = Modifier.size(23.dp),
            )
        }
        if (showMultiRouteIndicator) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(if (active) CallStageTokens.SageDeep else CallStageTokens.Sage),
            )
        }
    }
}
