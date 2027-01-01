package dev.chat.feature.calls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.rust.media.matrixAvatarRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CallOverlayScreen(
    callState: ActiveCallUiState,
    callManager: TelecomCallManager,
    avatarMxc: String? = callState.avatarMxc,
    isInPictureInPictureMode: Boolean = false,
    endedStatusOverride: String? = null,
    onMinimize: () -> Unit = {},
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSelectAudioRoute: (String) -> Unit,
    onToggleVideo: () -> Unit,
    onSwitchCamera: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val remoteVideo by callManager.remoteVideoTrack.collectAsStateWithLifecycle()
    val remoteVideoTracks by callManager.remoteVideoTracks.collectAsStateWithLifecycle()
    val localVideo by callManager.localVideoTrack.collectAsStateWithLifecycle()
    val room by callManager.roomState.collectAsStateWithLifecycle()

    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var showAudioSheet by remember(callState.callId) { mutableStateOf(false) }
    var showParticipantsSheet by remember(callState.callId) { mutableStateOf(false) }
    var swapLocalPrimary by remember(callState.callId) { mutableStateOf(false) }
    var chromeVisible by remember(callState.callId) { mutableStateOf(true) }
    var chromeInteractionTick by remember(callState.callId) { mutableLongStateOf(0L) }

    LaunchedEffect(endedStatusOverride) {
        if (endedStatusOverride != null) {
            showAudioSheet = false
            showParticipantsSheet = false
        }
    }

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

    val statusSubtitle = remember(
        endedStatusOverride,
        callState.statusLabel,
        callState.connectedSinceMs,
        elapsedMs,
        callState.isOnHold,
        callState.isReconnecting,
        callState.remoteParticipantCount,
    ) {
        when {
            endedStatusOverride != null -> endedStatusOverride
            callState.isReconnecting -> "Reconnecting…"
            callState.isOnHold -> "On hold"
            callState.connectedSinceMs != null -> {
                val timer = CallAudioRoutingLogic.formatDuration(elapsedMs)
                if (callState.remoteParticipantCount > 1) {
                    "$timer · ${callState.remoteParticipantCount + 1} in call"
                } else {
                    timer
                }
            }
            else -> callState.statusLabel
        }
    }

    val resolvedAvatar = avatarMxc ?: callState.avatarMxc
    val isGroupGrid = !callState.isDirect && callState.participants.size >= 2 && room != null
    val hasPrimaryVideo = room != null && (remoteVideo != null || localVideo != null || isGroupGrid)

    // Reset local/remote swap if either video disappears
    LaunchedEffect(remoteVideo == null, localVideo == null) {
        if (remoteVideo == null || localVideo == null) {
            swapLocalPrimary = false
        }
    }

    // Auto-hide chrome during immersive 1:1 video calls after 4.5s of inactivity
    val canAutoHideChrome = !isInPictureInPictureMode &&
        !isGroupGrid &&
        remoteVideo != null &&
        !showAudioSheet &&
        !showParticipantsSheet &&
        !callState.isOnHold &&
        !callState.isReconnecting &&
        !callState.isMuted &&
        !reduced

    LaunchedEffect(canAutoHideChrome, chromeVisible, chromeInteractionTick) {
        if (!canAutoHideChrome) {
            chromeVisible = true
            return@LaunchedEffect
        }
        if (chromeVisible) {
            delay(4_500L)
            chromeVisible = false
        }
    }

    // Clean, distraction-free OS Picture-in-Picture layout
    if (isInPictureInPictureMode) {
        PictureInPictureCallView(
            callState = callState,
            room = room,
            remoteVideo = remoteVideo,
            localVideo = localVideo,
            avatarMxc = resolvedAvatar,
            statusSubtitle = statusSubtitle,
            modifier = modifier,
        )
        return
    }

    val isSpeakingNow = callState.isRemoteSpeaking || callState.isLocalSpeaking
    val speakingBoostState = animateFloatAsState(
        targetValue = if (isSpeakingNow) 1f else 0f,
        animationSpec = chatMotionSpec(ChatMotion.ease(280)),
        label = "call_speaking_boost",
    )

    // Smooth vertical swipe-down-to-minimize gesture on voice stage
    val dismissOffsetY = remember(callState.callId) { Animatable(0f) }
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    LaunchedEffect(hasPrimaryVideo) {
        if (hasPrimaryVideo && dismissOffsetY.value != 0f) {
            dismissOffsetY.snapTo(0f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val y = dismissOffsetY.value
                if (y > 0f) {
                    translationY = y * 0.65f
                    val progress = (y / (dismissThresholdPx * 3f)).coerceIn(0f, 1f)
                    val s = 1f - 0.06f * progress
                    scaleX = s
                    scaleY = s
                }
            }
            .pointerInput(hasPrimaryVideo, isGroupGrid) {
                detectTapGestures(
                    onTap = {
                        if (hasPrimaryVideo && !isGroupGrid) {
                            chromeVisible = !chromeVisible
                            chromeInteractionTick++
                        }
                    },
                )
            }
            .pointerInput(hasPrimaryVideo, reduced, onMinimize, endedStatusOverride) {
                if (!hasPrimaryVideo && endedStatusOverride == null) {
                    detectVerticalDragGestures(
                        onDragCancel = {
                            scope.launch {
                                if (reduced) {
                                    dismissOffsetY.snapTo(0f)
                                } else {
                                    dismissOffsetY.animateTo(0f, ChatMotion.settle())
                                }
                            }
                        },
                        onDragEnd = {
                            if (dismissOffsetY.value >= dismissThresholdPx) {
                                scope.launch { dismissOffsetY.snapTo(0f) }
                                onMinimize()
                            } else {
                                scope.launch {
                                    if (reduced) {
                                        dismissOffsetY.snapTo(0f)
                                    } else {
                                        dismissOffsetY.animateTo(0f, ChatMotion.settle())
                                    }
                                }
                            }
                        },
                        onVerticalDrag = { _, dragAmount ->
                            scope.launch {
                                val next = (dismissOffsetY.value + dragAmount).coerceAtLeast(0f)
                                dismissOffsetY.snapTo(next)
                            }
                        },
                    )
                }
            },
    ) {
        // 1. Warm espresso cinema backdrop (skip expensive 58dp blur when full-screen video covers stage)
        if (hasPrimaryVideo && !isGroupGrid) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CallStageTokens.StageDeep),
            )
        } else {
            CallAmbientBackdrop(
                seedKey = callState.roomId,
                speakingBoost = speakingBoostState.value,
                avatarMxc = resolvedAvatar,
            )
        }

        val activeRoom = room
        val activeRemoteVideo = remoteVideo
        val activeLocalVideo = localVideo

        // 2. Video layer (adaptive group grid OR 1:1 full-bleed stage with swappable focus)
        when {
            isGroupGrid && activeRoom != null -> {
                GroupCallVideoGrid(
                    room = activeRoom,
                    participants = callState.participants,
                    remoteVideoTracks = remoteVideoTracks,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(top = 68.dp, bottom = 128.dp),
                )
            }

            activeRoom != null && (activeRemoteVideo != null || activeLocalVideo != null) -> {
                val primaryTrack = if (swapLocalPrimary && activeLocalVideo != null) {
                    activeLocalVideo
                } else {
                    activeRemoteVideo ?: activeLocalVideo
                }
                val primaryIsLocal = primaryTrack === activeLocalVideo
                if (primaryTrack != null) {
                    LiveKitVideoView(
                        room = activeRoom,
                        videoTrack = primaryTrack,
                        mirror = primaryIsLocal && callState.isFrontCamera,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // 3. Soft edge scrims over video so chrome stays crisp over bright frames
        if (hasPrimaryVideo && !isGroupGrid) {
            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(if (reduced) snap() else ChatMotion.ease(200)),
                exit = fadeOut(if (reduced) snap() else ChatMotion.ease(220)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(170.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.68f), Color.Transparent),
                                ),
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(210.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.74f)),
                                ),
                            ),
                    )
                }
            }
        }

        // 4. Voice-call centered centerpiece (avatar + live speaking aura + name + tabular timer)
        if (!hasPrimaryVideo) {
            VoiceCallCenterpiece(
                callState = callState,
                avatarMxc = resolvedAvatar,
                statusSubtitle = statusSubtitle,
                isSpeaking = isSpeakingNow,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 52.dp, start = 24.dp, end = 24.dp),
            )
        }

        // 5. Draggable corner-snapping self-view PiP when both tracks exist (or in group call with local video)
        val pipTrack = when {
            activeRoom == null -> null
            isGroupGrid && activeLocalVideo != null -> activeLocalVideo
            activeRemoteVideo != null && activeLocalVideo != null -> {
                if (swapLocalPrimary) activeRemoteVideo else activeLocalVideo
            }
            else -> null
        }
        val pipIsLocal = pipTrack === activeLocalVideo
        val primaryRemotePeer = remember(callState.participants, remoteVideoTracks) {
            CallLayoutLogic.selectPrimaryRemoteParticipant(
                remoteParticipants = callState.participants,
                remoteVideoIds = remoteVideoTracks.keys,
            )
        }
        if (pipTrack != null && activeRoom != null) {
            DraggableSelfPreviewPip(
                room = activeRoom,
                videoTrack = pipTrack,
                mirror = pipIsLocal && callState.isFrontCamera,
                pipLabel = if (pipIsLocal) "You" else (primaryRemotePeer?.displayName ?: callState.roomTitle),
                isSpeaking = if (pipIsLocal) callState.isLocalSpeaking else callState.isRemoteSpeaking,
                isMuted = if (pipIsLocal) callState.isMuted else (primaryRemotePeer?.isMuted == true),
                showFlipButton = pipIsLocal && callState.isVideo,
                topClearance = if (chromeVisible) 112.dp else 44.dp,
                bottomClearance = if (chromeVisible) 142.dp else 32.dp,
                onTapSwap = {
                    if (!isGroupGrid && activeRemoteVideo != null && activeLocalVideo != null) {
                        swapLocalPrimary = !swapLocalPrimary
                    }
                    chromeInteractionTick++
                },
                onFlipCamera = {
                    if (callState.isVideo) onSwitchCamera()
                    chromeInteractionTick++
                },
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            )
        }

        // 6. Top bar (and compact video-call identity header; hidden cleanly during ended beat)
        val showParticipantsChip = !callState.isDirect || callState.remoteParticipantCount > 1
        // Show top-right camera flip only when local video is full-screen without a self-PiP button
        val showTopBarCameraFlip = callState.isVideo && !showParticipantsChip && !(pipTrack != null && pipIsLocal)
        AnimatedVisibility(
            visible = endedStatusOverride == null && (chromeVisible || isGroupGrid),
            enter = fadeIn(if (reduced) snap() else ChatMotion.ease(200)) +
                slideInVertically(if (reduced) snap() else ChatMotion.ease(220)) { -it / 3 },
            exit = fadeOut(if (reduced) snap() else ChatMotion.ease(180)) +
                slideOutVertically(if (reduced) snap() else ChatMotion.ease(180)) { -it / 3 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CallTopBar(
                    callState = callState,
                    showCameraFlip = showTopBarCameraFlip,
                    showParticipantsChip = showParticipantsChip,
                    onMinimize = onMinimize,
                    onSwitchCamera = {
                        chromeInteractionTick++
                        onSwitchCamera()
                    },
                    onOpenParticipants = {
                        chromeInteractionTick++
                        showParticipantsSheet = true
                    },
                )

                // Compact title + timer under top bar when video occupies the stage
                if (hasPrimaryVideo) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = callState.roomTitle,
                        color = CallStageTokens.WarmIvory,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isSpeakingNow) {
                            VoiceActivityBars(active = true, tint = CallStageTokens.Sage)
                        }
                        Text(
                            text = statusSubtitle,
                            color = CallStageTokens.WarmSand,
                            style = MaterialTheme.typography.bodySmall.tabular(),
                        )
                    }
                }
            }
        }

        // 7. Floating Call Controls Dock (hidden cleanly during brief "Call ended" beat)
        AnimatedVisibility(
            visible = endedStatusOverride == null && (chromeVisible || isGroupGrid),
            enter = fadeIn(if (reduced) snap() else ChatMotion.ease(200)) +
                slideInVertically(if (reduced) snap() else ChatMotion.ease(240)) { it / 2 },
            exit = fadeOut(if (reduced) snap() else ChatMotion.ease(180)) +
                slideOutVertically(if (reduced) snap() else ChatMotion.ease(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 22.dp),
        ) {
            CallControlsDock(
                callState = callState,
                onToggleMute = {
                    chromeInteractionTick++
                    onToggleMute()
                },
                onAudioRoutePrimaryClick = {
                    chromeInteractionTick++
                    if (callState.availableAudioRoutes.size > 2) {
                        showAudioSheet = true
                    } else {
                        onToggleSpeaker()
                    }
                },
                onOpenAudioRouteSheet = {
                    chromeInteractionTick++
                    showAudioSheet = true
                },
                onToggleVideo = {
                    chromeInteractionTick++
                    onToggleVideo()
                },
                onHangUp = onHangUp,
            )
        }
    }

    if (showAudioSheet && callState.availableAudioRoutes.isNotEmpty()) {
        CallAudioRouteSheet(
            routes = callState.availableAudioRoutes,
            activeRouteId = callState.activeAudioRoute?.id,
            onSelectRoute = onSelectAudioRoute,
            onDismiss = { showAudioSheet = false },
        )
    }

    if (showParticipantsSheet) {
        CallParticipantsSheet(
            callState = callState,
            onDismiss = { showParticipantsSheet = false },
        )
    }
}

@Composable
private fun VoiceCallCenterpiece(
    callState: ActiveCallUiState,
    avatarMxc: String?,
    statusSubtitle: String,
    isSpeaking: Boolean,
    modifier: Modifier = Modifier,
) {
    val isConnectingOrRinging = callState.connectedSinceMs == null && !callState.isOnHold
    val auraEnergy = when {
        callState.isOnHold -> 0.04f
        isSpeaking -> 0.96f
        isConnectingOrRinging -> 0.48f
        else -> 0.16f
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(268.dp),
            contentAlignment = Alignment.Center,
        ) {
            OrganicVoiceBlobAura(
                seedKey = callState.roomId,
                activeEnergy = auraEnergy,
                isRinging = isConnectingOrRinging,
                canvasSize = 268.dp,
                avatarDiameter = 132.dp,
            )

            TactileAvatar(
                seedKey = callState.roomId,
                displayName = callState.roomTitle,
                avatarModel = matrixAvatarRequest(avatarMxc),
                size = 130.dp,
                modifier = Modifier.dropShadow(
                    CircleShape,
                    Shadow(
                        radius = 22.dp,
                        color = Color.Black.copy(alpha = 0.48f),
                        offset = DpOffset(0.dp, 8.dp),
                    ),
                ),
            )
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = callState.roomTitle,
            color = CallStageTokens.WarmIvory,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isSpeaking) {
                VoiceActivityBars(active = true, tint = CallStageTokens.Sage)
            }
            Text(
                text = if (!callState.isDirect && callState.activeSpeakerName != null) {
                    "${callState.activeSpeakerName} · $statusSubtitle"
                } else {
                    statusSubtitle
                },
                color = if (isSpeaking) CallStageTokens.WarmIvory else CallStageTokens.WarmSand,
                style = MaterialTheme.typography.bodyMedium.tabular(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
