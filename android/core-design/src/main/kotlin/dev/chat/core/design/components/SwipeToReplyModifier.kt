package dev.chat.core.design.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.ArrowBendUpLeft
import dev.chat.core.design.theme.LocalChatPalette
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Telegram-inspired swipe-to-reply row container with an emerging pop-coral reply medallion,
 * rubber-band drag resistance, RTL-correct drag direction, GPU-only transforms (0 recompositions
 * during drag), haptic threshold snap, and calm settle rebound honoring [LocalReducedMotion].
 */
@Composable
fun SwipeToReplyBox(
    onTriggerReply: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentAlignment: Alignment = Alignment.CenterStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalChatPalette.current
    val density = LocalDensity.current
    val view = LocalView.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    val latestOnTriggerReply by rememberUpdatedState(onTriggerReply)
    val latestReduced by rememberUpdatedState(reduced)

    val maxDragPx = with(density) { 74.dp.toPx() }
    val thresholdPx = with(density) { 46.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var hapticFired by remember { mutableStateOf(false) }

    val showMedallion by remember(thresholdPx) {
        derivedStateOf { abs(offsetX.value) > thresholdPx * 0.05f }
    }
    val reached by remember(thresholdPx) {
        derivedStateOf { abs(offsetX.value) >= thresholdPx }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (enabled) {
                    Modifier.pointerInput(isRtl, maxDragPx, thresholdPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { hapticFired = false },
                            onDragEnd = {
                                val triggered = abs(offsetX.value) >= thresholdPx
                                if (triggered) {
                                    latestOnTriggerReply()
                                }
                                scope.launch {
                                    if (latestReduced) {
                                        offsetX.snapTo(0f)
                                    } else {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = ChatMotion.settle(),
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    if (latestReduced) {
                                        offsetX.snapTo(0f)
                                    } else {
                                        offsetX.animateTo(0f, ChatMotion.settle())
                                    }
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                val nextRaw = if (isRtl) {
                                    (offsetX.value + dragAmount * 0.56f).coerceIn(0f, maxDragPx)
                                } else {
                                    (offsetX.value + dragAmount * 0.56f).coerceIn(-maxDragPx, 0f)
                                }
                                val draggingTowardReply = if (isRtl) nextRaw > 0f else nextRaw < 0f
                                if (draggingTowardReply) {
                                    change.consume()
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        offsetX.snapTo(nextRaw)
                                    }
                                    if (!hapticFired && abs(nextRaw) >= thresholdPx) {
                                        hapticFired = true
                                        ChatHaptics.confirm(view)
                                    }
                                }
                            },
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        if (showMedallion) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(34.dp)
                    .graphicsLayer {
                        val progress = (abs(offsetX.value) / thresholdPx).coerceIn(0f, 1.15f)
                        val isReached = abs(offsetX.value) >= thresholdPx
                        val popScale = if (isReached) 1.08f else (0.55f + 0.45f * progress)
                        scaleX = popScale
                        scaleY = popScale
                        alpha = (progress * 1.2f).coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(if (reached) palette.accent else palette.subtleSurface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Bold.ArrowBendUpLeft,
                    contentDescription = null,
                    tint = if (reached) Color.White else palette.secondaryText,
                    modifier = Modifier
                        .size(17.dp)
                        .mirrorInRtl(),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offsetX.value },
            contentAlignment = contentAlignment,
            content = content,
        )
    }
}

/** Legacy modifier overload preserved for compatibility. */
@Composable
fun Modifier.swipeToReply(
    enabled: Boolean = true,
    onTriggerReply: () -> Unit,
): Modifier {
    if (!enabled) return this

    val density = LocalDensity.current
    val view = LocalView.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val latestOnTriggerReply by rememberUpdatedState(onTriggerReply)
    val latestReduced by rememberUpdatedState(reduced)

    val maxDragPx = with(density) { 72.dp.toPx() }
    val thresholdPx = with(density) { 48.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var hapticFired by remember { mutableStateOf(false) }

    return this
        .pointerInput(isRtl, maxDragPx, thresholdPx) {
            detectHorizontalDragGestures(
                onDragStart = { hapticFired = false },
                onDragEnd = {
                    val triggered = abs(offsetX.value) >= thresholdPx
                    if (triggered) {
                        latestOnTriggerReply()
                    }
                    scope.launch {
                        if (latestReduced) {
                            offsetX.snapTo(0f)
                        } else {
                            offsetX.animateTo(0f, ChatMotion.settle())
                        }
                    }
                },
                onDragCancel = {
                    scope.launch {
                        if (latestReduced) {
                            offsetX.snapTo(0f)
                        } else {
                            offsetX.animateTo(0f, ChatMotion.settle())
                        }
                    }
                },
                onHorizontalDrag = { change, dragAmount ->
                    val nextRaw = if (isRtl) {
                        (offsetX.value + dragAmount * 0.55f).coerceIn(0f, maxDragPx)
                    } else {
                        (offsetX.value + dragAmount * 0.55f).coerceIn(-maxDragPx, 0f)
                    }
                    val draggingTowardReply = if (isRtl) nextRaw > 0f else nextRaw < 0f
                    if (draggingTowardReply) {
                        change.consume()
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            offsetX.snapTo(nextRaw)
                        }
                        if (!hapticFired && abs(nextRaw) >= thresholdPx) {
                            hapticFired = true
                            ChatHaptics.confirm(view)
                        }
                    }
                },
            )
        }
        .graphicsLayer { translationX = offsetX.value }
}
