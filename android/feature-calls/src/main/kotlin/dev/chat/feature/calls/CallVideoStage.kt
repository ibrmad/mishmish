package dev.chat.feature.calls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.fill.MicrophoneSlash
import com.adamglin.phosphoricons.regular.CameraRotate
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.rust.media.matrixAvatarRequest
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch
import livekit.org.webrtc.RendererCommon
import kotlin.math.roundToInt

/**
 * Hardware-accelerated LiveKit video renderer with clean lifecycle management and dynamic mirror control.
 */
@Composable
internal fun LiveKitVideoView(
    room: Room,
    videoTrack: VideoTrack,
    mirror: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Key on room so AndroidView always mounts a fresh TextureViewRenderer if the room instance changes,
    // and declare release BEFORE addRenderer so LIFO disposal detaches the track before releasing EGL.
    key(room) {
        val renderer = remember(room) {
            TextureViewRenderer(context).apply {
                room.initVideoRenderer(this)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setMirror(mirror)
            }
        }

        DisposableEffect(renderer) {
            onDispose {
                renderer.release()
            }
        }

        LaunchedEffect(renderer, mirror) {
            renderer.setMirror(mirror)
        }

        DisposableEffect(videoTrack, renderer) {
            videoTrack.addRenderer(renderer)
            onDispose {
                videoTrack.removeRenderer(renderer)
                renderer.clearImage()
            }
        }

        AndroidView(
            factory = { renderer },
            modifier = modifier,
        )
    }
}

/**
 * Spring-physics draggable self-view PiP card that snaps cleanly to any of the four safe screen corners.
 * Tap to swap primary focus with remote video; double-tap to flip front/rear camera.
 */
@Composable
internal fun DraggableSelfPreviewPip(
    room: Room,
    videoTrack: VideoTrack,
    mirror: Boolean,
    pipLabel: String,
    isSpeaking: Boolean,
    isMuted: Boolean,
    showFlipButton: Boolean,
    topClearance: Dp,
    bottomClearance: Dp,
    onTapSwap: () -> Unit,
    onFlipCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    val pipWidth = 108.dp
    val pipHeight = 152.dp
    val edgeMargin = 16.dp
    val shape = RoundedCornerShape(20.dp)

    var anchoredCorner by remember { mutableStateOf(CallPipCorner.TopEnd) }
    val offsetAnim = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var initialized by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (isSpeaking) CallStageTokens.Sage else CallStageTokens.ChromeBorder.copy(alpha = 0.85f),
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "self_pip_border",
    )

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        val pipWidthPx = with(density) { pipWidth.toPx() }
        val pipHeightPx = with(density) { pipHeight.toPx() }
        val marginPx = with(density) { edgeMargin.toPx() }
        val minX = marginPx
        val maxX = (constraints.maxWidth - pipWidthPx - marginPx).coerceAtLeast(minX)
        val minY = with(density) { topClearance.toPx() }.coerceAtMost((constraints.maxHeight - pipHeightPx).coerceAtLeast(0f))
        val maxY = (constraints.maxHeight - pipHeightPx - with(density) { bottomClearance.toPx() }).coerceAtLeast(minY)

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
                        radius = 18.dp,
                        color = Color.Black.copy(alpha = 0.48f),
                        offset = DpOffset(0.dp, 8.dp),
                    ),
                )
                .clip(shape)
                .background(CallStageTokens.StageDeep)
                .border(if (isSpeaking) 2.dp else 1.dp, borderColor, shape)
                .semantics {
                    role = Role.Button
                    contentDescription = "$pipLabel video preview. Tap to switch view."
                    onClick(label = "Switch video view") {
                        ChatHaptics.tap(view)
                        onTapSwap()
                        true
                    }
                }
                .pointerInput(onTapSwap, onFlipCamera) {
                    detectTapGestures(
                        onTap = {
                            ChatHaptics.tap(view)
                            onTapSwap()
                        },
                        onDoubleTap = {
                            ChatHaptics.confirm(view)
                            onFlipCamera()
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
                                if (reduced) {
                                    offsetAnim.snapTo(target)
                                } else {
                                    offsetAnim.animateTo(
                                        target,
                                        spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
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
                                if (reduced) {
                                    offsetAnim.snapTo(target)
                                } else {
                                    offsetAnim.animateTo(
                                        target,
                                        spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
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

            // Bottom gradient for legible micro-badges
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)),
                        ),
                    ),
            )

            if (showFlipButton) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                        .tactileClickable(
                            onClick = onFlipCamera,
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(6.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.56f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Regular.CameraRotate,
                            contentDescription = "Switch camera",
                            tint = CallStageTokens.WarmIvory,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (isMuted) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(CallStageTokens.Crimson.copy(alpha = 0.90f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Fill.MicrophoneSlash,
                            contentDescription = "Muted",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                } else {
                    Text(
                        text = pipLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = CallStageTokens.WarmIvory.copy(alpha = 0.92f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Adaptive multi-participant video/audio grid for group calls (2+ remote participants).
 * - 2 remotes: crisp vertical 50/50 split
 * - 3 remotes: spotlight active speaker on top + 2-up row below
 * - 4 remotes: balanced 2x2 grid
 * - 5+ remotes: active speaker spotlight + scrollable thumbnail strip
 */
@Composable
internal fun GroupCallVideoGrid(
    room: Room,
    participants: ImmutableList<CallParticipantUi>,
    remoteVideoTracks: Map<String, VideoTrack>,
    modifier: Modifier = Modifier,
) {
    val ordered = remember(participants, remoteVideoTracks) {
        participants.sortedWith(
            compareByDescending<CallParticipantUi> { it.isSpeaking }
                .thenByDescending { it.identity in remoteVideoTracks }
                .thenBy { it.displayName.lowercase() },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (ordered.size) {
            0 -> Unit
            1 -> {
                key(ordered[0].identity) {
                    ParticipantStageTile(
                        room = room,
                        participant = ordered[0],
                        videoTrack = remoteVideoTracks[ordered[0].identity],
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
            }
            2 -> {
                for (p in ordered) {
                    key(p.identity) {
                        ParticipantStageTile(
                            room = room,
                            participant = p,
                            videoTrack = remoteVideoTracks[p.identity],
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        )
                    }
                }
            }
            3 -> {
                key(ordered[0].identity) {
                    ParticipantStageTile(
                        room = room,
                        participant = ordered[0],
                        videoTrack = remoteVideoTracks[ordered[0].identity],
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1.15f),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (i in 1..2) {
                        key(ordered[i].identity) {
                            ParticipantStageTile(
                                room = room,
                                participant = ordered[i],
                                videoTrack = remoteVideoTracks[ordered[i].identity],
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }
            }
            4 -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (i in 0..1) {
                        key(ordered[i].identity) {
                            ParticipantStageTile(
                                room = room,
                                participant = ordered[i],
                                videoTrack = remoteVideoTracks[ordered[i].identity],
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (i in 2..3) {
                        key(ordered[i].identity) {
                            ParticipantStageTile(
                                room = room,
                                participant = ordered[i],
                                videoTrack = remoteVideoTracks[ordered[i].identity],
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }
            }
            else -> {
                val spotlight = ordered.first()
                val rest = ordered.drop(1)
                key(spotlight.identity) {
                    ParticipantStageTile(
                        room = room,
                        participant = spotlight,
                        videoTrack = remoteVideoTracks[spotlight.identity],
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    items(
                        items = rest,
                        key = { it.identity },
                        contentType = { "group_peer_strip_tile" },
                    ) { peer ->
                        ParticipantStageTile(
                            room = room,
                            participant = peer,
                            videoTrack = remoteVideoTracks[peer.identity],
                            compact = true,
                            modifier = Modifier
                                .width(114.dp)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParticipantStageTile(
    room: Room,
    participant: CallParticipantUi,
    videoTrack: VideoTrack?,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(if (compact) 18.dp else 22.dp)
    val borderColor by animateColorAsState(
        targetValue = if (participant.isSpeaking) {
            CallStageTokens.Sage
        } else {
            CallStageTokens.ChromeBorder.copy(alpha = 0.72f)
        },
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "tile_speaker_border",
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(CallStageTokens.SurfaceChrome)
            .border(if (participant.isSpeaking) 2.dp else 1.dp, borderColor, shape),
    ) {
        if (videoTrack != null) {
            LiveKitVideoView(
                room = room,
                videoTrack = videoTrack,
                mirror = false,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                TactileAvatar(
                    seedKey = participant.identity,
                    displayName = participant.displayName,
                    size = if (compact) 54.dp else 76.dp,
                )
            }
        }

        // Bottom scrim for legibility
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(if (compact) 38.dp else 48.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f)),
                    ),
                ),
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 6.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (participant.isSpeaking) {
                VoiceActivityBars(active = true, tint = CallStageTokens.Sage)
            }
            Text(
                text = participant.displayName,
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                color = CallStageTokens.WarmIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (participant.isMuted) {
                Surface(
                    shape = CircleShape,
                    color = CallStageTokens.StageDeep.copy(alpha = 0.72f),
                    border = BorderStroke(0.5.dp, CallStageTokens.ChromeBorder),
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.MicrophoneSlash,
                        contentDescription = "${participant.displayName} muted",
                        tint = CallStageTokens.Persimmon,
                        modifier = Modifier
                            .padding(5.dp)
                            .size(12.dp),
                    )
                }
            }
        }
    }
}

/**
 * Clean, uncluttered Android OS Picture-in-Picture presentation when the activity is shrunk into
 * a system PiP window: edge-to-edge video (or warm centered avatar) with minimal name & timer.
 */
@Composable
internal fun PictureInPictureCallView(
    callState: ActiveCallUiState,
    room: Room?,
    remoteVideo: VideoTrack?,
    localVideo: VideoTrack?,
    avatarMxc: String?,
    statusSubtitle: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        CallAmbientBackdrop(seedKey = callState.roomId)

        val videoToShow = remoteVideo ?: localVideo
        val isShowingLocal = remoteVideo == null && localVideo != null
        if (videoToShow != null && room != null) {
            LiveKitVideoView(
                room = room,
                videoTrack = videoToShow,
                mirror = isShowingLocal && callState.isFrontCamera,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                TactileAvatar(
                    seedKey = callState.roomId,
                    displayName = callState.roomTitle,
                    avatarModel = matrixAvatarRequest(avatarMxc),
                    size = 64.dp,
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(54.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.76f)),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (callState.isRemoteSpeaking || callState.isLocalSpeaking) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(CallStageTokens.Sage),
                    )
                }
                Text(
                    text = callState.roomTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = CallStageTokens.WarmIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = statusSubtitle,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = CallStageTokens.WarmSand,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
