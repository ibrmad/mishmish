package dev.chat.feature.calls

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.fill.Bluetooth
import com.adamglin.phosphoricons.fill.Check
import com.adamglin.phosphoricons.fill.Headphones
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.Microphone
import com.adamglin.phosphoricons.fill.MicrophoneSlash
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PhoneDisconnect
import com.adamglin.phosphoricons.fill.SpeakerHigh
import com.adamglin.phosphoricons.fill.VideoCamera
import com.adamglin.phosphoricons.fill.VideoCameraSlash
import com.adamglin.phosphoricons.regular.CameraRotate
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import livekit.org.webrtc.RendererCommon

private val CallStageTop = Color(0xFF1F1A17)
private val CallStageBottom = Color(0xFF13100E)
private val CallDockSurface = Color(0xFF26211D)
private val CallDockBorder = Color(0xFF3A322C)
private val CallWarmWhite = Color(0xFFF7F3EC)
private val CallWarmMuted = Color(0xFFB7ADA3)
private val CallSage = Color(0xFF52B788)
private val CallEndCrimson = Color(0xFFC43627)

@Composable
fun CallOverlayScreen(
    callState: ActiveCallUiState,
    callManager: TelecomCallManager,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSelectAudioRoute: (String) -> Unit,
    onToggleVideo: () -> Unit,
    onSwitchCamera: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val remoteVideo by callManager.remoteVideoTrack.collectAsStateWithLifecycle()
    val localVideo by callManager.localVideoTrack.collectAsStateWithLifecycle()
    val room by callManager.roomState.collectAsStateWithLifecycle()
    var showAudioPicker by remember { mutableStateOf(false) }

    var elapsedMs by remember(callState.callId, callState.connectedSinceMs) {
        mutableLongStateOf(
            callState.connectedSinceMs?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) } ?: 0L,
        )
    }
    LaunchedEffect(callState.callId, callState.connectedSinceMs) {
        val startedAt = callState.connectedSinceMs ?: return@LaunchedEffect
        while (true) {
            elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    val statusSubtitle = remember(callState.statusLabel, callState.connectedSinceMs, elapsedMs, callState.isOnHold) {
        when {
            callState.isOnHold -> "On hold"
            callState.connectedSinceMs != null -> {
                val timer = CallAudioRoutingLogic.formatDuration(elapsedMs)
                if (callState.remoteParticipantCount > 1) {
                    "$timer · ${callState.remoteParticipantCount} in call"
                } else {
                    timer
                }
            }
            else -> callState.statusLabel
        }
    }

    val activeRoute = callState.activeAudioRoute
    val hasMultipleRoutes = callState.availableAudioRoutes.size > 2
    val audioIcon = if (hasMultipleRoutes) {
        when (activeRoute?.type) {
            CallAudioRouteType.Bluetooth -> PhosphorIcons.Fill.Bluetooth
            CallAudioRouteType.WiredHeadset -> PhosphorIcons.Fill.Headphones
            CallAudioRouteType.Earpiece -> PhosphorIcons.Fill.Phone
            else -> PhosphorIcons.Fill.SpeakerHigh
        }
    } else {
        PhosphorIcons.Fill.SpeakerHigh
    }
    val audioLabel = if (hasMultipleRoutes) {
        when (activeRoute?.type) {
            CallAudioRouteType.Bluetooth -> activeRoute.label.take(10)
            CallAudioRouteType.WiredHeadset -> "Headset"
            CallAudioRouteType.Speaker -> "Speaker"
            CallAudioRouteType.Earpiece -> "Phone"
            else -> "Audio"
        }
    } else {
        "Speaker"
    }
    val audioButtonActive = if (hasMultipleRoutes) {
        activeRoute?.type != CallAudioRouteType.Earpiece
    } else {
        callState.isSpeakerOn
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(CallStageTop, CallStageBottom))),
    ) {
        val activeRoom = room
        val activeRemoteVideo = remoteVideo
        val activeLocalVideo = localVideo

        if (activeRemoteVideo != null && activeRoom != null) {
            LiveKitVideoView(
                room = activeRoom,
                videoTrack = activeRemoteVideo,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (activeLocalVideo != null && activeRoom != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 64.dp, end = 16.dp)
                    .size(width = 112.dp, height = 162.dp),
                shape = RoundedCornerShape(20.dp),
                color = Color.Black,
                border = BorderStroke(1.dp, CallDockBorder),
            ) {
                LiveKitVideoView(
                    room = activeRoom,
                    videoTrack = activeLocalVideo,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = CallDockSurface.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, CallDockBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.Lock,
                        contentDescription = "Encrypted",
                        tint = CallSage,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (callState.e2eeSFrameActive) "Private call" else "Voice & video call",
                        color = CallWarmWhite,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            if (remoteVideo == null) {
                Box(
                    modifier = Modifier
                        .size(134.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f)),
                    contentAlignment = Alignment.Center,
                ) {
                    TactileAvatar(
                        seedKey = callState.roomId,
                        displayName = callState.roomTitle,
                        size = 112.dp,
                    )
                }
                Spacer(Modifier.height(20.dp))
            }

            Text(
                text = callState.roomTitle,
                color = CallWarmWhite,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = statusSubtitle,
                color = CallWarmMuted,
                style = MaterialTheme.typography.bodyMedium.tabular(),
            )

            Spacer(Modifier.weight(1.1f))

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = CallDockSurface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, CallDockBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CallControlButton(
                        icon = if (callState.isMuted) PhosphorIcons.Fill.MicrophoneSlash else PhosphorIcons.Fill.Microphone,
                        label = if (callState.isMuted) "Unmute" else "Mute",
                        active = callState.isMuted,
                        onClick = onToggleMute,
                    )
                    Box {
                        CallControlButton(
                            icon = audioIcon,
                            label = audioLabel,
                            active = audioButtonActive,
                            onClick = {
                                if (callState.availableAudioRoutes.size > 2) {
                                    showAudioPicker = true
                                } else {
                                    onToggleSpeaker()
                                }
                            },
                        )
                        DropdownMenu(
                            expanded = showAudioPicker,
                            onDismissRequest = { showAudioPicker = false },
                            containerColor = CallDockSurface,
                        ) {
                            callState.availableAudioRoutes.forEach { route ->
                                val isSelected = route.id == activeRoute?.id
                                val routeIcon = when (route.type) {
                                    CallAudioRouteType.Bluetooth -> PhosphorIcons.Fill.Bluetooth
                                    CallAudioRouteType.WiredHeadset -> PhosphorIcons.Fill.Headphones
                                    CallAudioRouteType.Speaker -> PhosphorIcons.Fill.SpeakerHigh
                                    else -> PhosphorIcons.Fill.Phone
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = route.label,
                                            color = CallWarmWhite,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = routeIcon,
                                            contentDescription = null,
                                            tint = if (isSelected) CallSage else CallWarmMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    trailingIcon = if (isSelected) {
                                        {
                                            Icon(
                                                imageVector = PhosphorIcons.Fill.Check,
                                                contentDescription = "Selected",
                                                tint = CallSage,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        showAudioPicker = false
                                        onSelectAudioRoute(route.id)
                                    },
                                )
                            }
                        }
                    }
                    CallControlButton(
                        icon = if (callState.isVideo) PhosphorIcons.Fill.VideoCamera else PhosphorIcons.Fill.VideoCameraSlash,
                        label = "Video",
                        active = callState.isVideo,
                        onClick = onToggleVideo,
                    )
                    if (callState.isVideo) {
                        CallControlButton(
                            icon = PhosphorIcons.Regular.CameraRotate,
                            label = "Flip",
                            active = false,
                            onClick = onSwitchCamera,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(CallEndCrimson)
                                .tactileClickable(
                                    onClick = onHangUp,
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.91f,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = PhosphorIcons.Fill.PhoneDisconnect,
                                contentDescription = "End call",
                                tint = Color.White,
                                modifier = Modifier.size(25.dp),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "End",
                            color = CallWarmMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveKitVideoView(
    room: Room,
    videoTrack: VideoTrack,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val renderer = remember(room) {
        TextureViewRenderer(context).apply {
            room.initVideoRenderer(this)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
            setEnableHardwareScaler(true)
        }
    }

    DisposableEffect(videoTrack, renderer) {
        videoTrack.addRenderer(renderer)
        onDispose {
            videoTrack.removeRenderer(renderer)
        }
    }

    DisposableEffect(renderer) {
        onDispose {
            renderer.release()
        }
    }

    AndroidView(
        factory = { renderer },
        modifier = modifier,
    )
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(if (active) CallWarmWhite else Color.White.copy(alpha = 0.12f))
                .tactileClickable(onClick = onClick, pressedScale = 0.91f),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) Color(0xFF1F1A17) else CallWarmWhite,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            color = CallWarmMuted,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
