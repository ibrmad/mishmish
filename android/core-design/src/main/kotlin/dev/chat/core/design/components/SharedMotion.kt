@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.chat.core.design.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Shared transition scope provided at the app navigation root for fluid hero choreography. */
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** Active AnimatedContent visibility scope for pairing sharedElement / sharedBounds modifiers. */
val LocalAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

private val HeroSpringBoundsTransform = BoundsTransform { _, _ ->
    spring(dampingRatio = 0.88f, stiffness = 560f)
}

/**
 * Marks a composable (such as a room avatar) as a shared hero element flying cleanly between
 * RoomList and Timeline. No-op in two-pane mode or when reduced motion is enabled.
 */
@Composable
fun Modifier.chatSharedElement(key: String): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val visibilityScope = LocalAnimatedVisibilityScope.current
    val reduced = rememberReducedMotion()
    return if (sharedScope == null || visibilityScope == null || reduced) {
        this
    } else {
        with(sharedScope) {
            this@chatSharedElement.sharedElement(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = visibilityScope,
                boundsTransform = HeroSpringBoundsTransform,
            )
        }
    }
}

/**
 * Marks a text/container (such as a room title) to smoothly morph bounds between screens.
 */
@Composable
fun Modifier.chatSharedBounds(key: String): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val visibilityScope = LocalAnimatedVisibilityScope.current
    val reduced = rememberReducedMotion()
    return if (sharedScope == null || visibilityScope == null || reduced) {
        this
    } else {
        with(sharedScope) {
            this@chatSharedBounds.sharedBounds(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = visibilityScope,
                boundsTransform = HeroSpringBoundsTransform,
            )
        }
    }
}
