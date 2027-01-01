package dev.chat.core.design.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.ArrowBendUpLeft
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chat.core.design.theme.LocalChatPalette
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Telegram-inspired swipe-to-reply row container with an emerging pop-coral reply medallion,
 * rubber-band drag resistance, haptic threshold snap, and spring rebound.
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
    val scope = rememberCoroutineScope()

    val maxDragPx = with(density) { 74.dp.toPx() }
    val thresholdPx = with(density) { 46.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var hapticFired by remember { mutableStateOf(false) }

    val progress = (abs(offsetX.value) / thresholdPx).coerceIn(0f, 1.15f)
    val reached = abs(offsetX.value) >= thresholdPx

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (enabled) {
                    Modifier.pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { hapticFired = false },
                            onDragEnd = {
                                val triggered = abs(offsetX.value) >= thresholdPx
                                if (triggered) {
                                    onTriggerReply()
                                }
                                scope.launch {
                                    offsetX.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    )
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                val nextRaw = (offsetX.value + dragAmount * 0.56f).coerceIn(-maxDragPx, 0f)
                                if (nextRaw < 0f) {
                                    change.consume()
                                    scope.launch { offsetX.snapTo(nextRaw) }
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
        if (progress > 0.05f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(34.dp)
                    .graphicsLayer {
                        val popScale = if (reached) 1.08f else (0.55f + 0.45f * progress)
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
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) },
            contentAlignment = contentAlignment,
            content = content,
        )
    }
}

/** Legacy modifier overload preserved for compatibility. */
fun Modifier.swipeToReply(
    enabled: Boolean = true,
    onTriggerReply: () -> Unit,
): Modifier = composed {
    if (!enabled) return@composed this

    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val maxDragPx = with(density) { 72.dp.toPx() }
    val thresholdPx = with(density) { 48.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var hapticFired by remember { mutableStateOf(false) }

    this
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { hapticFired = false },
                onDragEnd = {
                    val triggered = abs(offsetX.value) >= thresholdPx
                    if (triggered) {
                        onTriggerReply()
                    }
                    scope.launch {
                        offsetX.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        )
                    }
                },
                onDragCancel = {
                    scope.launch {
                        offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                    }
                },
                onHorizontalDrag = { change, dragAmount ->
                    val nextRaw = (offsetX.value + dragAmount * 0.55f).coerceIn(-maxDragPx, 0f)
                    if (nextRaw < 0f) {
                        change.consume()
                        scope.launch { offsetX.snapTo(nextRaw) }
                        if (!hapticFired && abs(nextRaw) >= thresholdPx) {
                            hapticFired = true
                            ChatHaptics.confirm(view)
                        }
                    }
                },
            )
        }
        .offset { IntOffset(offsetX.value.roundToInt(), 0) }
}
