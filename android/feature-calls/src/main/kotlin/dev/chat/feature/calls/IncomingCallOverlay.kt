package dev.chat.feature.calls

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.bold.CaretUp
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PhoneDisconnect
import com.adamglin.phosphoricons.fill.VideoCamera
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.rust.media.matrixAvatarRequest
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun IncomingCallOverlay(
    incoming: IncomingCallUiState,
    avatarMxc: String? = incoming.avatarMxc,
    onAccept: () -> Unit,
    onAcceptAudioOnly: () -> Unit = onAccept,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val resolvedAvatar = avatarMxc ?: incoming.avatarMxc
    val callTypeLabel = when {
        !incoming.isDirect && incoming.isVideo -> "Incoming group video"
        !incoming.isDirect -> "Incoming group call"
        incoming.isVideo -> "Incoming video"
        else -> "Incoming voice"
    }
    val showRoomSubtitle = !incoming.isDirect &&
        incoming.roomTitle.isNotBlank() &&
        !incoming.roomTitle.equals(incoming.callerName, ignoreCase = true)

    val entrance = remember(incoming.callId) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(incoming.callId, reduced) {
        if (reduced) {
            entrance.snapTo(1f)
        } else {
            entrance.animateTo(1f, ChatMotion.ease(360))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures {} },
    ) {
        // Editorial blurred portrait backdrop + warm espresso vignette
        CallAmbientBackdrop(
            seedKey = incoming.roomId,
            speakingBoost = 0.72f,
            avatarMxc = resolvedAvatar,
            editorialPosterMode = true,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Single non-redundant call-type pill at top
            Surface(
                shape = CircleShape,
                color = CallStageTokens.SurfaceChrome.copy(alpha = 0.68f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.Lock,
                        contentDescription = "Private call",
                        tint = CallStageTokens.Sage,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = callTypeLabel,
                        color = CallStageTokens.WarmIvory,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            Spacer(Modifier.weight(0.75f))

            // Organic liquid blob + luminous wave aura directly behind the portrait (zero double-ring!)
            Box(
                modifier = Modifier
                    .size(286.dp)
                    .graphicsLayer {
                        val p = entrance.value
                        val s = 0.90f + 0.10f * p
                        scaleX = s
                        scaleY = s
                        alpha = p
                    },
                contentAlignment = Alignment.Center,
            ) {
                OrganicVoiceBlobAura(
                    seedKey = incoming.roomId,
                    activeEnergy = 0.95f,
                    isRinging = true,
                    canvasSize = 286.dp,
                    avatarDiameter = 140.dp,
                )

                TactileAvatar(
                    seedKey = incoming.roomId,
                    displayName = incoming.callerName,
                    avatarModel = matrixAvatarRequest(resolvedAvatar),
                    size = 138.dp,
                    modifier = Modifier.dropShadow(
                        CircleShape,
                        Shadow(
                            radius = 24.dp,
                            color = Color.Black.copy(alpha = 0.52f),
                            offset = DpOffset(0.dp, 8.dp),
                        ),
                    ),
                )
            }

            Spacer(Modifier.height(6.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    val p = entrance.value
                    translationY = (1f - p) * 18f
                    alpha = p
                },
            ) {
                Text(
                    text = incoming.callerName,
                    color = CallStageTokens.WarmIvory,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (showRoomSubtitle) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "in ${incoming.roomTitle}",
                        color = CallStageTokens.WarmSand,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.weight(1.15f))

            // Hero Action Arc:
            // - Video call: Decline (left) | Levitating Answer Orb (center, raised) | Audio only (right)
            // - Voice call: Decline (left) | Levitating Answer Orb (right)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
                    .graphicsLayer {
                        val p = entrance.value
                        translationY = (1f - p) * 28f
                        alpha = p
                    },
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
            ) {
                FlankingIncomingAction(
                    icon = PhosphorIcons.Fill.PhoneDisconnect,
                    label = "Decline",
                    containerColor = CallStageTokens.Crimson.copy(alpha = 0.24f),
                    borderColor = CallStageTokens.Crimson.copy(alpha = 0.52f),
                    iconTint = CallStageTokens.Persimmon,
                    onClick = onDecline,
                )

                LevitatingAnswerOrb(
                    callId = incoming.callId,
                    isVideo = incoming.isVideo,
                    onAccept = onAccept,
                    modifier = Modifier.offset(y = if (incoming.isVideo) (-10).dp else 0.dp),
                )

                if (incoming.isVideo) {
                    FlankingIncomingAction(
                        icon = PhosphorIcons.Fill.Phone,
                        label = "Audio only",
                        containerColor = CallStageTokens.SurfaceChrome.copy(alpha = 0.80f),
                        borderColor = Color.White.copy(alpha = 0.14f),
                        iconTint = CallStageTokens.WarmIvory,
                        onClick = onAcceptAudioOnly,
                    )
                }
            }
        }
    }
}

@Composable
private fun FlankingIncomingAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    borderColor: Color,
    iconTint: Color,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.widthIn(min = 84.dp),
    ) {
        Box(
            modifier = Modifier
                .size(62.dp)
                .dropShadow(
                    CircleShape,
                    Shadow(
                        radius = 18.dp,
                        color = Color.Black.copy(alpha = 0.36f),
                        offset = DpOffset(0.dp, 6.dp),
                    ),
                )
                .clip(CircleShape)
                .background(containerColor)
                .border(1.dp, borderColor, CircleShape)
                .tactileClickable(
                    onClick = onClick,
                    role = Role.Button,
                    feedback = TactileFeedback.Confirm,
                    pressedScale = 0.90f,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            color = CallStageTokens.WarmSand,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Luminous vertical swipe-up OR tap Answer orb:
 * - Gently levitates with upward kinetic chevrons so the gesture reads effortlessly in half a second.
 * - Dragging upward illuminates a trailing vertical sage beam, swells the orb, hits a confirm haptic
 *   at the commit threshold, and answers seamlessly.
 * - Tapping directly also answers immediately (zero friction & TalkBack accessible).
 */
@Composable
private fun LevitatingAnswerOrb(
    callId: String,
    isVideo: Boolean,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    val maxUpTravelPx = with(density) { 104.dp.toPx() }
    val dragOffsetY = remember(callId) { Animatable(0f) }
    var isDragging by remember(callId) { mutableStateOf(false) }
    var crossedDetent by remember(callId) { mutableStateOf(false) }
    var committed by remember(callId) { mutableStateOf(false) }

    val bobState: androidx.compose.runtime.State<Float>?
    val chevronState: androidx.compose.runtime.State<Float>?
    if (!reduced && !isDragging) {
        val transition = rememberInfiniteTransition(label = "answer_orb_motion")
        bobState = transition.animateFloat(
            initialValue = 0f,
            targetValue = -7f,
            animationSpec = infiniteRepeatable(
                animation = tween(920, easing = ChatMotion.EaseOutQuint),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "answer_orb_bob",
        )
        chevronState = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1_350, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "answer_up_phase",
        )
    } else {
        bobState = null
        chevronState = null
    }

    Column(
        modifier = modifier.widthIn(min = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Kinetic upward chevrons hinting swipe-up cleanly without clutter (draw-phase only)
        Column(
            modifier = Modifier
                .height(34.dp)
                .graphicsLayer {
                    val upProgress = ((-dragOffsetY.value) / maxUpTravelPx).coerceIn(0f, 1f)
                    alpha = (1f - upProgress * 1.8f).coerceIn(0f, 1f)
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy((-6).dp, Alignment.Bottom),
        ) {
            for (i in 2 downTo 0) {
                Icon(
                    imageVector = PhosphorIcons.Bold.CaretUp,
                    contentDescription = null,
                    tint = CallStageTokens.Sage,
                    modifier = Modifier
                        .size(14.dp)
                        .graphicsLayer {
                            val phase = chevronState?.value
                            alpha = if (phase == null) {
                                0.45f
                            } else {
                                val d = (phase - i * 0.24f + 1f) % 1f
                                (1f - abs(d - 0.5f) * 2f).coerceIn(0.14f, 0.88f)
                            }
                        },
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Vertical energy trail + luminous sage Answer orb
        Box(
            modifier = Modifier
                .size(76.dp)
                .drawBehind {
                    val dragY = dragOffsetY.value
                    val upwardProgress = ((-dragY) / maxUpTravelPx).coerceIn(0f, 1f)
                    if (upwardProgress > 0.02f) {
                        val trailH = abs(dragY) + size.height * 0.6f
                        val trailW = size.width * (0.82f - 0.14f * upwardProgress)
                        val left = (size.width - trailW) * 0.5f
                        val top = dragY + size.height * 0.25f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    CallStageTokens.Sage.copy(alpha = 0.48f * upwardProgress),
                                    CallStageTokens.SageDeep.copy(alpha = 0.08f * upwardProgress),
                                ),
                                startY = top,
                                endY = top + trailH,
                            ),
                            topLeft = Offset(left, top),
                            size = Size(trailW, trailH),
                            cornerRadius = CornerRadius(trailW * 0.5f, trailW * 0.5f),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val dragY = dragOffsetY.value
                        val upwardProgress = ((-dragY) / maxUpTravelPx).coerceIn(0f, 1f)
                        val bobDp = bobState?.value ?: 0f
                        translationY = dragY + with(density) { bobDp.dp.toPx() }
                        val s = 1f + 0.10f * upwardProgress
                        scaleX = s
                        scaleY = s
                    }
                    .size(74.dp)
                    .dropShadow(
                        CircleShape,
                        Shadow(
                            radius = 22.dp,
                            color = CallStageTokens.Sage.copy(alpha = 0.48f),
                            offset = DpOffset(0.dp, 6.dp),
                        ),
                    )
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                CallStageTokens.Sage,
                                CallStageTokens.SageDeep,
                            ),
                        ),
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = if (isVideo) {
                            "Accept video call. Tap or swipe up."
                        } else {
                            "Accept call. Tap or swipe up."
                        }
                        onClick(label = if (isVideo) "Accept video call" else "Accept call") {
                            if (!committed) {
                                committed = true
                                ChatHaptics.confirm(view)
                                onAccept()
                            }
                            true
                        }
                    }
                    .pointerInput(callId, onAccept) {
                        detectTapGestures(
                            onTap = {
                                if (!committed) {
                                    committed = true
                                    ChatHaptics.confirm(view)
                                    onAccept()
                                }
                            },
                        )
                    }
                    .pointerInput(callId, maxUpTravelPx, reduced) {
                        val tracker = VelocityTracker()
                        detectVerticalDragGestures(
                            onDragStart = {
                                if (committed) return@detectVerticalDragGestures
                                isDragging = true
                                crossedDetent = false
                                tracker.resetTracking()
                                ChatHaptics.grip(view)
                            },
                            onDragCancel = {
                                isDragging = false
                                crossedDetent = false
                                scope.launch {
                                    if (reduced) dragOffsetY.snapTo(0f)
                                    else dragOffsetY.animateTo(0f, ChatMotion.settle())
                                }
                            },
                            onDragEnd = {
                                isDragging = false
                                if (committed) return@detectVerticalDragGestures
                                val velocityY = tracker.calculateVelocity().y
                                val progress = ((-dragOffsetY.value) / maxUpTravelPx).coerceIn(0f, 1f)
                                if (CallLayoutLogic.shouldCommitVerticalAnswer(progress, velocityY)) {
                                    committed = true
                                    ChatHaptics.confirm(view)
                                    scope.launch {
                                        if (!reduced) {
                                            dragOffsetY.animateTo(-maxUpTravelPx, ChatMotion.ease(130))
                                        }
                                        onAccept()
                                    }
                                } else {
                                    crossedDetent = false
                                    scope.launch {
                                        if (reduced) dragOffsetY.snapTo(0f)
                                        else dragOffsetY.animateTo(0f, ChatMotion.settle())
                                    }
                                }
                            },
                            onVerticalDrag = { change, dragAmount ->
                                if (committed) return@detectVerticalDragGestures
                                change.consume()
                                val next = (dragOffsetY.value + dragAmount).coerceIn(-maxUpTravelPx, 12f)
                                tracker.addPosition(change.uptimeMillis, Offset(0f, next))
                                val progress = ((-next) / maxUpTravelPx).coerceIn(0f, 1f)
                                if (progress >= 0.62f && !crossedDetent) {
                                    crossedDetent = true
                                    ChatHaptics.confirm(view)
                                } else if (progress < 0.50f && crossedDetent) {
                                    crossedDetent = false
                                }
                                scope.launch { dragOffsetY.snapTo(next) }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isVideo) PhosphorIcons.Fill.VideoCamera else PhosphorIcons.Fill.Phone,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = "Accept",
            color = CallStageTokens.WarmIvory,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
