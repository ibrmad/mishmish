package dev.chat.core.design.components

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Whether the system has animations disabled; refreshed automatically on app resume. */
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun rememberReducedMotion(): Boolean = LocalReducedMotion.current

private fun queryReducedMotion(context: Context): Boolean = try {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
} catch (_: Exception) {
    false
}

@Composable
fun readReducedMotion(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reduced by remember(context) { mutableStateOf(queryReducedMotion(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reduced = queryReducedMotion(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return reduced
}

/** Mirrors directional icons (e.g. back arrows, trailing chevrons) in RTL layouts. */
@Composable
fun Modifier.mirrorInRtl(): Modifier {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return if (isRtl) this.graphicsLayer { scaleX = -1f } else this
}

/** Semantic Android haptic vocabulary: tap for selection, confirm for commits, grip for long-press. */
object ChatHaptics {
    fun tap(view: View) = perform(view, HapticFeedbackConstants.KEYBOARD_TAP)

    fun confirm(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        perform(view, constant)
    }

    fun grip(view: View) = perform(view, HapticFeedbackConstants.CLOCK_TICK)

    private fun perform(view: View, constant: Int) {
        try {
            view.performHapticFeedback(constant)
        } catch (_: Throwable) {
            // Ignore devices that reject haptic feedback
        }
    }
}

/** Shared motion language: crisp touch spring, calm settle spring, exponential ease-out. */
object ChatMotion {
    val EaseOutQuint = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    fun <T> touch(): SpringSpec<T> = spring(dampingRatio = 0.62f, stiffness = 600f)

    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 400f)

    fun <T> ease(durationMillis: Int = 260, delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis, delayMillis, EaseOutQuint)
}

@Composable
fun <T> chatMotionSpec(spec: AnimationSpec<T>): AnimationSpec<T> =
    if (rememberReducedMotion()) snap() else spec

@Composable
fun animateChatSettle(target: Float, label: String): State<Float> =
    animateFloatAsState(target, chatMotionSpec(ChatMotion.settle()), label = label)

enum class TactileFeedback { Tap, Confirm, None }

/**
 * Draw-phase spring press-and-shrink with semantic haptics and zero recompositions.
 * Respects system reduced motion automatically without `Modifier.composed` subcomposition overhead.
 */
@Composable
fun Modifier.tactileClickable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    feedback: TactileFeedback = TactileFeedback.Tap,
    pressedScale: Float = 0.97f,
    onLongClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
): Modifier {
    val view = LocalView.current
    val indication = remember(pressedScale) { TactilePressIndication(pressedScale) }
    @OptIn(ExperimentalFoundationApi::class)
    return this.combinedClickable(
        interactionSource = null,
        indication = indication,
        enabled = enabled,
        role = role,
        onClickLabel = onClickLabel,
        onLongClickLabel = onLongClickLabel,
        onLongClick = onLongClick?.let { long ->
            {
                ChatHaptics.grip(view)
                long()
            }
        },
        onClick = {
            when (feedback) {
                TactileFeedback.Tap -> ChatHaptics.tap(view)
                TactileFeedback.Confirm -> ChatHaptics.confirm(view)
                TactileFeedback.None -> Unit
            }
            onClick()
        },
    )
}

private data class TactilePressIndication(val pressedScale: Float) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        TactilePressNode(interactionSource, pressedScale)
}

private class TactilePressNode(
    private val source: InteractionSource,
    private val pressedScale: Float,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val scale = Animatable(1f)

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                if (currentValueOf(LocalReducedMotion)) return@collect
                when (interaction) {
                    is PressInteraction.Press -> launch {
                        scale.animateTo(pressedScale, tween(105, easing = ChatMotion.EaseOutQuint))
                    }

                    is PressInteraction.Release, is PressInteraction.Cancel -> launch {
                        scale.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 600f))
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val s = scale.value
        if (s == 1f) drawContent() else scale(s) { this@draw.drawContent() }
    }
}

/**
 * Leading/trailing spring edges for liquid capsule indicators (bottom dock and folder tabs).
 * The leading edge races ahead while the trailing edge follows softly, stretching in transit.
 */
class LiquidEdges internal constructor() {
    internal val left = Animatable(0f)
    internal val right = Animatable(0f)
    internal var placed by mutableStateOf(false)

    val start: Float get() = left.value
    val end: Float get() = right.value

    fun stretch(restWidth: Float): Float =
        if (restWidth <= 0f) 0f else ((end - start) / restWidth - 1f).coerceAtLeast(0f)
}

@Composable
fun rememberLiquidEdges(target: () -> Pair<Float, Float>?): LiquidEdges {
    val reduced = rememberReducedMotion()
    val edges = remember { LiquidEdges() }
    val currentTarget by rememberUpdatedState(target)
    LaunchedEffect(edges, reduced) {
        snapshotFlow { currentTarget() }
            .filterNotNull()
            .distinctUntilChanged()
            .collectLatest { (start, end) ->
                if (reduced || !edges.placed) {
                    edges.left.snapTo(start)
                    edges.right.snapTo(end)
                    edges.placed = true
                    return@collectLatest
                }
                val movingForward = start > edges.left.value
                val lead = spring<Float>(dampingRatio = 0.72f, stiffness = 900f)
                val trail = spring<Float>(dampingRatio = 0.8f, stiffness = 260f)
                coroutineScope {
                    launch { edges.left.animateTo(start, if (movingForward) trail else lead) }
                    launch { edges.right.animateTo(end, if (movingForward) lead else trail) }
                }
            }
    }
    return edges
}
