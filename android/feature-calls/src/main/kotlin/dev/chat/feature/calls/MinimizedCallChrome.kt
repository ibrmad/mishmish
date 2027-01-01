package dev.chat.feature.calls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.bold.CornersOut
import com.adamglin.phosphoricons.fill.Microphone
import com.adamglin.phosphoricons.fill.MicrophoneSlash
import com.adamglin.phosphoricons.fill.PhoneDisconnect
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.rust.media.matrixAvatarRequest
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Slim, docked ongoing voice-call strip placed above the app navigation content so it pushes
 * screen headers smoothly down instead of covering Back arrows or top-bar buttons.
 */
@Composable
fun DockedVoiceCallBanner(
    callState: ActiveCallUiState,
    avatarMxc: String? = callState.avatarMxc,
    onExpand: () -> Unit,
    onToggleMute: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusText = rememberLiveCallStatus(callState)
    val reduced = rememberReducedMotion()
    val pulseAlphaState = if (!reduced && !callState.isOnHold) {
        val transition = rememberInfiniteTransition(label = "docked_call_live_dot")
        transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(950, easing = ChatMotion.EaseOutQuint),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "docked_call_dot_alpha",
        )
    } else {
        null
    }

    val dotColor = when {
        callState.isReconnecting || callState.isOnHold -> CallStageTokens.Amber
        else -> CallStageTokens.Sage
    }
    val resolvedAvatarModel = remember(avatarMxc, callState.avatarMxc) {
        matrixAvatarRequest(avatarMxc ?: callState.avatarMxc)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CallStageTokens.SurfaceChrome)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .tactileClickable(
                    onClick = onExpand,
                    onClickLabel = "Return to call with ${callState.roomTitle}",
                    pressedScale = 0.99f,
                )
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                TactileAvatar(
                    seedKey = callState.roomId,
                    displayName = callState.roomTitle,
                    avatarModel = resolvedAvatarModel,
                    size = 30.dp,
                )
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .graphicsLayer { alpha = pulseAlphaState?.value ?: 1f }
                        .clip(CircleShape)
                        .background(dotColor)
                        .border(1.5.dp, CallStageTokens.SurfaceChrome, CircleShape),
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = callState.roomTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = CallStageTokens.WarmIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (callState.isRemoteSpeaking || callState.isLocalSpeaking) {
                        VoiceActivityBars(active = true, tint = CallStageTokens.Sage)
                    }
                    Text(
                        text = if (callState.isMuted) "$statusText · Muted" else "Tap to return · $statusText",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = if (callState.isReconnecting || callState.isOnHold) {
                            CallStageTokens.Amber
                        } else {
                            CallStageTokens.Sage
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Inline Mute toggle (48dp touch target)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .tactileClickable(
                        onClick = onToggleMute,
                        pressedScale = 0.88f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            if (callState.isMuted) CallStageTokens.WarmIvory else Color.White.copy(alpha = 0.10f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (callState.isMuted) PhosphorIcons.Fill.MicrophoneSlash else PhosphorIcons.Fill.Microphone,
                        contentDescription = if (callState.isMuted) "Unmute" else "Mute",
                        tint = if (callState.isMuted) CallStageTokens.Crimson else CallStageTokens.WarmIvory,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Inline End Call button (48dp touch target)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .tactileClickable(
                        onClick = onHangUp,
                        feedback = TactileFeedback.Confirm,
                        pressedScale = 0.88f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(CallStageTokens.Crimson),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.PhoneDisconnect,
                        contentDescription = "End call",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        HorizontalDivider(
            color = CallStageTokens.Sage.copy(alpha = 0.28f),
            thickness = 0.75.dp,
        )
    }
}

/**
 * Draggable, inertial corner-snapping floating video PiP shown over chats when a video call is minimized.
 */
@Composable
fun MinimizedVideoCallPipOverlay(
    callState: ActiveCallUiState,
    callManager: TelecomCallManager,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val remoteVideo by callManager.remoteVideoTrack.collectAsStateWithLifecycle()
    val localVideo by callManager.localVideoTrack.collectAsStateWithLifecycle()
    val room by callManager.roomState.collectAsStateWithLifecycle()
    val statusText = rememberLiveCallStatus(callState)

    val activeVideo = remoteVideo ?: localVideo
    val activeRoom = room
    if (activeVideo != null && activeRoom != null) {
        MinimizedVideoCallPip(
            callState = callState,
            room = activeRoom,
            videoTrack = activeVideo,
            mirror = remoteVideo == null && callState.isFrontCamera,
            statusText = statusText,
            onExpand = onExpand,
            modifier = modifier,
        )
    }
}

@Composable
private fun rememberLiveCallStatus(callState: ActiveCallUiState): String {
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
    return remember(
        callState.statusLabel,
        callState.connectedSinceMs,
        elapsedMs,
        callState.isOnHold,
        callState.isReconnecting,
    ) {
        when {
            callState.isReconnecting -> "Reconnecting…"
            callState.isOnHold -> "On hold"
            callState.connectedSinceMs != null -> CallAudioRoutingLogic.formatDuration(elapsedMs)
            else -> callState.statusLabel
        }
    }
}

@Composable
private fun MinimizedVideoCallPip(
    callState: ActiveCallUiState,
    room: Room,
    videoTrack: VideoTrack,
    mirror: Boolean,
    statusText: String,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    val pipWidth = 116.dp
    val pipHeight = 166.dp
    val edgeMargin = 14.dp
    val shape = RoundedCornerShape(22.dp)

    var anchoredCorner by remember { mutableStateOf(CallPipCorner.TopEnd) }
    val offsetAnim = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var initialized by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (callState.isRemoteSpeaking || callState.isLocalSpeaking) {
            CallStageTokens.Sage
        } else {
            CallStageTokens.ChromeBorder.copy(alpha = 0.90f)
        },
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "floating_pip_border",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        val pipWidthPx = with(density) { pipWidth.toPx() }
        val pipHeightPx = with(density) { pipHeight.toPx() }
        val marginPx = with(density) { edgeMargin.toPx() }
        val topMinPx = with(density) { 12.dp.toPx() }
        val bottomPadPx = with(density) { 96.dp.toPx() }

        val minX = marginPx
        val maxX = (constraints.maxWidth - pipWidthPx - marginPx).coerceAtLeast(minX)
        val minY = topMinPx.coerceAtMost((constraints.maxHeight - pipHeightPx).coerceAtLeast(0f))
        val maxY = (constraints.maxHeight - pipHeightPx - bottomPadPx).coerceAtLeast(minY)

        fun cornerOffset(corner: CallPipCorner): Offset = when (corner) {
            CallPipCorner.TopStart -> Offset(minX, minY)
            CallPipCorner.TopEnd -> Offset(maxX, minY)
            CallPipCorner.BottomStart -> Offset(minX, maxY)
            CallPipCorner.BottomEnd -> Offset(maxX, maxY)
        }

        LaunchedEffect(anchoredCorner, minX, maxX, minY, maxY) {
            val target = cornerOffset(anchoredCorner)
            if (!initialized || reduced) {
                offsetAnim.snapTo(target)
                initialized = true
            } else {
                offsetAnim.animateTo(
                    targetValue = target,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
        }

        Box(
            modifier = Modifier
                .absoluteOffset { IntOffset(offsetAnim.value.x.roundToInt(), offsetAnim.value.y.roundToInt()) }
                .size(width = pipWidth, height = pipHeight)
                .dropShadow(
                    shape,
                    Shadow(
                        radius = 20.dp,
                        color = Color.Black.copy(alpha = 0.45f),
                        offset = DpOffset(0.dp, 8.dp),
                    ),
                )
                .clip(shape)
                .background(CallStageTokens.StageDeep)
                .border(2.dp, borderColor, shape)
                .semantics {
                    role = Role.Button
                    contentDescription = "Ongoing video call with ${callState.roomTitle}. Tap to return to call."
                    onClick(label = "Return to call") {
                        ChatHaptics.tap(view)
                        onExpand()
                        true
                    }
                }
                .pointerInput(onExpand) {
                    detectTapGestures(
                        onTap = {
                            ChatHaptics.tap(view)
                            onExpand()
                        },
                    )
                }
                .pointerInput(minX, maxX, minY, maxY, reduced) {
                    val tracker = VelocityTracker()
                    detectDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            ChatHaptics.grip(view)
                        },
                        onDragCancel = {
                            val target = cornerOffset(anchoredCorner)
                            scope.launch {
                                if (reduced) offsetAnim.snapTo(target)
                                else offsetAnim.animateTo(target, spring(0.78f, Spring.StiffnessMediumLow))
                            }
                        },
                        onDragEnd = {
                            val velocity = tracker.calculateVelocity()
                            val center = offsetAnim.value + Offset(pipWidthPx / 2f, pipHeightPx / 2f)
                            val nextCorner = CallLayoutLogic.nearestCorner(
                                centerX = center.x,
                                centerY = center.y,
                                boundsWidth = constraints.maxWidth.toFloat(),
                                boundsHeight = constraints.maxHeight.toFloat(),
                                velocityX = velocity.x,
                                velocityY = velocity.y,
                            )
                            anchoredCorner = nextCorner
                            val target = cornerOffset(nextCorner)
                            scope.launch {
                                if (reduced) offsetAnim.snapTo(target)
                                else offsetAnim.animateTo(target, spring(0.76f, Spring.StiffnessMediumLow))
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val next = Offset(
                                x = (offsetAnim.value.x + dragAmount.x).coerceIn(minX, maxX),
                                y = (offsetAnim.value.y + dragAmount.y).coerceIn(minY, maxY),
                            )
                            tracker.addPosition(change.uptimeMillis, next)
                            scope.launch {
                                offsetAnim.snapTo(next)
                            }
                        },
                    )
                },
        ) {
            LiveKitVideoView(
                room = room,
                videoTrack = videoTrack,
                mirror = mirror,
                modifier = Modifier.fillMaxSize(),
            )

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.50f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Bold.CornersOut,
                    contentDescription = "Expand call",
                    tint = CallStageTokens.WarmIvory,
                    modifier = Modifier.size(13.dp),
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                        ),
                    ),
            )

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = CallStageTokens.WarmIvory,
                    maxLines = 1,
                )
                if (callState.isMuted) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(CallStageTokens.Crimson),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Fill.MicrophoneSlash,
                            contentDescription = "Muted",
                            tint = Color.White,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
        }
    }
}
