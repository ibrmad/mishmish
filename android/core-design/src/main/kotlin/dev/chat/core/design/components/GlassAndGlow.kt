package dev.chat.core.design.components

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import dev.chat.core.design.theme.LocalChatPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

val LocalRootHaze = staticCompositionLocalOf<HazeState?> { null }

val FloatingDockHeight = 60.dp
val MishmishSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@Composable
fun MishmishSheetDragHandle(modifier: Modifier = Modifier) {
    val palette = LocalChatPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(palette.cardBorder),
        )
    }
}

/**
 * Subtle warm canvas scrim seated beneath the floating bottom dock so scrolling cards
 * dissolve cleanly into the edge instead of colliding harshly behind the pill.
 */
@Composable
fun BottomDockScrim(modifier: Modifier = Modifier) {
    val palette = LocalChatPalette.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(navBarBottom + 96.dp)
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to palette.canvasBackground.copy(alpha = 0f),
                        0.45f to palette.canvasBackground.copy(alpha = 0.72f),
                        1.0f to palette.canvasBackground.copy(alpha = 0.96f),
                    ),
                ),
            ),
    )
}

/**
 * Warm translucent glass for floating chrome only (dock, frosted top bar, floating buttons).
 * Content cards stay opaque alabaster/hearth; only floating chrome takes glass.
 */
@Composable
fun Modifier.warmGlass(
    state: HazeState?,
    shape: Shape,
    tintAlpha: Float = 0.72f,
    shadow: Boolean = true,
    rim: Boolean = true,
): Modifier {
    val palette = LocalChatPalette.current
    val dark = palette.isDark
    val base = palette.cardSurface
    val solid = palette.cardSurface.copy(alpha = 0.96f)
    val rimBrush = remember(dark, palette.cardBorder) {
        Brush.verticalGradient(
            if (dark) {
                listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f))
            } else {
                listOf(Color.White.copy(alpha = 0.92f), palette.cardBorder.copy(alpha = 0.65f))
            },
        )
    }
    return this
        .then(
            if (shadow) {
                Modifier.dropShadow(
                    shape,
                    Shadow(
                        radius = 22.dp,
                        color = if (dark) Color.Black.copy(alpha = 0.45f) else Color(0xFF2B2219).copy(alpha = 0.10f),
                        offset = DpOffset(0.dp, 8.dp),
                    ),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .then(
            if (state != null) {
                Modifier.hazeEffect(
                    state,
                    HazeStyle(
                        backgroundColor = palette.canvasBackground,
                        tint = HazeTint(base.copy(alpha = if (dark) (tintAlpha + 0.08f).coerceAtMost(0.92f) else tintAlpha)),
                        blurRadius = 22.dp,
                        noiseFactor = 0.03f,
                        fallbackTint = HazeTint(solid),
                    ),
                )
            } else {
                Modifier.background(solid)
            },
        )
        .then(if (rim) Modifier.border(1.dp, rimBrush, shape) else Modifier)
}

/**
 * Warm persimmon-coral glow under primary actions (FAB, Send, Join, Sign in).
 * Casts a soft colored offset glow on light sandstone and a restrained ambient halo on dark basalt.
 */
@Composable
fun Modifier.coralGlow(
    shape: Shape,
    strength: Float = 1f,
    radius: Dp = 16.dp,
): Modifier {
    val palette = LocalChatPalette.current
    return if (palette.isDark) {
        this.dropShadow(
            shape,
            Shadow(
                radius = radius * 0.85f,
                color = palette.accentContent.copy(alpha = 0.22f * strength),
                offset = DpOffset(0.dp, 4.dp),
            ),
        )
    } else {
        this
            .dropShadow(
                shape,
                Shadow(
                    radius = radius,
                    color = palette.accent.copy(alpha = 0.36f * strength),
                    offset = DpOffset(0.dp, 6.dp),
                ),
            )
            .dropShadow(
                shape,
                Shadow(
                    radius = 5.dp,
                    color = Color(0xFF2B1A12).copy(alpha = 0.10f * strength),
                    offset = DpOffset(0.dp, 2.dp),
                ),
            )
    }
}

/**
 * Soft focus-lifting well container: rests on warm sand, lifts -1.5dp into alabaster/hearth
 * with a coral edge and subtle focus glow when active.
 */
@Composable
fun FocusLiftWell(
    focused: Boolean,
    shape: Shape = RoundedCornerShape(22.dp),
    restingColor: Color = LocalChatPalette.current.subtleSurface,
    focusedColor: Color = LocalChatPalette.current.cardSurface,
    showRestingBorder: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = LocalChatPalette.current
    val fill by animateColorAsState(
        targetValue = if (focused) focusedColor else restingColor,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "well_fill",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            focused -> palette.accent.copy(alpha = 0.85f)
            showRestingBorder -> palette.cardBorder.copy(alpha = 0.7f)
            else -> Color.Transparent
        },
        animationSpec = chatMotionSpec(ChatMotion.ease(160)),
        label = "well_border",
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(if (focused) 1.25.dp else 1.dp, borderColor, shape),
        contentAlignment = Alignment.CenterStart,
    ) {
        content()
    }
}

/**
 * Warm-sand circular medallion for icons inside cards and top-bar actions (48dp touch target when clickable).
 */
@Composable
fun IconMedallion(
    icon: ImageVector,
    contentDescription: String?,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = LocalChatPalette.current.subtleSurface,
    visualSize: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    iconModifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val base = modifier.size(if (onClick != null) 48.dp else visualSize)
    Box(
        modifier = if (onClick != null) {
            base
                .clip(CircleShape)
                .tactileClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                    pressedScale = 0.90f,
                )
        } else {
            base
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(visualSize)
                .clip(CircleShape)
                .background(containerColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = iconModifier.size(iconSize),
            )
        }
    }
}

@Immutable
data class DockTabItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0,
)

/**
 * Material You / M3 Expressive tonal floating navigation dock: compact (`256dp × 60dp`)
 * warm tonal container with a stepped tonal active capsule (no stark white pill, no loud glow)
 * and crisp unread badge support on destination icons.
 */
@Composable
fun GlassBottomDock(
    tabs: List<DockTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = LocalRootHaze.current,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val widthPx = remember { mutableIntStateOf(0) }
    val count = tabs.size
    val shown by rememberUpdatedState(selectedIndex.coerceIn(0, (count - 1).coerceAtLeast(0)))
    val visualShown by rememberUpdatedState(if (isRtl) (count - 1 - shown).coerceAtLeast(0) else shown)
    val edges = rememberLiquidEdges {
        val w = widthPx.intValue
        if (w == 0 || count == 0) {
            null
        } else {
            val slot = w.toFloat() / count
            slot * visualShown to slot * (visualShown + 1)
        }
    }
    // Single elevation declaration: soft directional shadow in light, crisp hairline rim in dark
    val dockSurface = if (palette.isDark) Color(0xFF241F1B) else Color(0xFFFFFFFF)
    val dockBorder = if (palette.isDark) Color(0xFF3A322B) else Color.Transparent
    val activeCapsuleColor = palette.accent
    val activeInkColor = Color.White
    val inactiveInkColor = palette.secondaryText
    @Suppress("UNUSED_EXPRESSION")
    hazeState

    Row(
        modifier = modifier
            .heightIn(min = FloatingDockHeight)
            .dropShadow(
                CircleShape,
                Shadow(
                    radius = 18.dp,
                    color = if (palette.isDark) {
                        Color.Black.copy(alpha = 0.42f)
                    } else {
                        Color(0xFF241F1C).copy(alpha = 0.12f)
                    },
                    offset = DpOffset(0.dp, 6.dp),
                ),
            )
            .clip(CircleShape)
            .background(dockSurface)
            .then(
                if (palette.isDark) {
                    Modifier.border(0.75.dp, dockBorder, CircleShape)
                } else {
                    Modifier
                },
            )
            .selectableGroup()
            .padding(4.dp)
            .onSizeChanged { if (widthPx.intValue != it.width) widthPx.intValue = it.width }
            .drawBehind {
                val slot = if (count == 0) 0f else size.width / count
                if (slot == 0f) return@drawBehind
                val pad = 2.dp.toPx()
                val placed = edges.placed
                val start = if (placed) edges.start else slot * visualShown
                val squash = if (placed) (edges.stretch(slot) * 0.16f).coerceAtMost(0.14f) else 0f
                val h = size.height * (1f - squash)
                val w = if (placed) edges.end - edges.start else slot
                val top = (size.height - h) / 2f
                val capsuleLeft = start + pad * 0.25f
                val capsuleWidth = (w - pad * 0.5f).coerceAtLeast(1f)
                drawRoundRect(
                    color = activeCapsuleColor,
                    topLeft = Offset(capsuleLeft, top),
                    size = Size(capsuleWidth, h),
                    cornerRadius = CornerRadius(h / 2f),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, tab ->
            val isSelected = index == selectedIndex
            val ink by animateColorAsState(
                targetValue = if (isSelected) activeInkColor else inactiveInkColor,
                animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                label = "dock_tab_ink",
            )
            var wasSelected by remember(index) { mutableStateOf(isSelected) }
            val iconPop = remember(index) { Animatable(1f) }
            LaunchedEffect(isSelected, reduced) {
                if (isSelected && !wasSelected && !reduced) {
                    iconPop.snapTo(0.86f)
                    iconPop.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
                    )
                } else {
                    iconPop.snapTo(1f)
                }
                wasSelected = isSelected
            }
            val tabA11yLabel = if (tab.badgeCount > 0) {
                "${tab.label}, ${tab.badgeCount} unread"
            } else {
                tab.label
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .clip(CircleShape)
                    .tactileClickable(
                        onClick = { onSelect(index) },
                        role = Role.Tab,
                        pressedScale = 0.92f,
                    )
                    .semantics(mergeDescendants = true) {
                        selected = isSelected
                        contentDescription = tabA11yLabel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .clearAndSetSemantics {}
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier.size(22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = null,
                            tint = ink,
                            modifier = Modifier
                                .size(21.dp)
                                .graphicsLayer {
                                    val s = iconPop.value
                                    scaleX = s
                                    scaleY = s
                                },
                        )
                        if (tab.badgeCount > 0) {
                            val badgeBg = if (isSelected) Color.White else palette.accent
                            val badgeInk = if (isSelected) palette.accent else Color.White
                            val badgeRing = if (isSelected) activeCapsuleColor else dockSurface
                            AnimatedContent(
                                targetState = if (tab.badgeCount > 99) "99+" else tab.badgeCount.toString(),
                                transitionSpec = {
                                    val transform = if (reduced) {
                                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                    } else {
                                        (scaleIn(initialScale = 0.78f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(140)))
                                            .togetherWith(scaleOut(targetScale = 0.78f, animationSpec = tween(110)) + fadeOut(tween(110)))
                                    }
                                    transform using SizeTransform(clip = false)
                                },
                                label = "dock_badge_count",
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .wrapContentSize(align = Alignment.Center, unbounded = true)
                                    .offset(x = 8.dp, y = (-3).dp),
                            ) { badgeText ->
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 17.dp)
                                        .heightIn(min = 17.dp)
                                        .clip(CircleShape)
                                        .background(badgeBg)
                                        .border(1.5.dp, badgeRing, CircleShape)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = badgeText,
                                        style = MaterialTheme.typography.labelSmall.tabular().copy(
                                            fontSize = 9.5.sp,
                                            lineHeight = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = badgeInk,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = ink,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Immutable
data class CapsuleTabOption(
    val title: String,
    val badgeCount: Int = 0,
    val id: String = title,
    val badgeUnit: String = "unread",
)

/**
 * Clean, airy, unboxed filter chips (All, Direct, Groups, Unread, and joined Matrix Spaces)
 * with crisp warm-espresso active state and automatic horizontal centering on selection.
 */
@Composable
fun LiquidCapsuleTabs(
    options: List<CapsuleTabOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val palette = LocalChatPalette.current
    val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
    val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
    val inactiveBg = palette.subtleSurface.copy(alpha = 0.85f)

    val safeSelected = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState()
    val reduced = rememberReducedMotion()

    LaunchedEffect(safeSelected, options.size) {
        if (options.isEmpty()) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val targetInfo = visible.find { it.index == safeSelected }
        val fullyVisible = targetInfo != null &&
            targetInfo.offset >= listState.layoutInfo.viewportStartOffset &&
            targetInfo.offset + targetInfo.size <= listState.layoutInfo.viewportEndOffset
        if (!fullyVisible) {
            if (reduced) {
                listState.scrollToItem(safeSelected)
            } else {
                listState.animateScrollToItem(safeSelected)
            }
        }
    }

    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        contentPadding = contentPadding,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(
            items = options,
            key = { _, option -> option.id },
            contentType = { _, _ -> "capsule_tab" },
        ) { index, option ->
            val isSelected = index == safeSelected
            val chipBg by animateColorAsState(
                targetValue = if (isSelected) activeBg else inactiveBg,
                animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                label = "filter_chip_bg",
            )
            val ink by animateColorAsState(
                targetValue = if (isSelected) activeInk else palette.secondaryText,
                animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                label = "filter_chip_ink",
            )
            // Keep "All" uncluttered; show quiet inline numerals on specific filter chips
            val showInlineCount = option.badgeCount > 0 && index > 0
            val chipA11yLabel = when {
                !showInlineCount -> option.title
                option.badgeUnit.isBlank() -> "${option.title}, ${option.badgeCount}"
                else -> "${option.title}, ${option.badgeCount} ${option.badgeUnit}"
            }
            Box(
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .heightIn(min = 48.dp)
                    .tactileClickable(
                        onClick = { onSelect(index) },
                        role = Role.Tab,
                        pressedScale = 0.94f,
                    )
                    .semantics(mergeDescendants = true) {
                        selected = isSelected
                        contentDescription = chipA11yLabel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clearAndSetSemantics {}
                        .heightIn(min = 34.dp)
                        .clip(CircleShape)
                        .background(chipBg)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (showInlineCount) {
                        Text(
                            text = if (option.badgeCount > 99) "99+" else option.badgeCount.toString(),
                            style = MaterialTheme.typography.labelSmall.tabular().copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = if (isSelected) {
                                activeInk.copy(alpha = 0.72f)
                            } else {
                                palette.accentContent
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Android 12+ cross-window blur behind bottom sheets and dialogs; falls back cleanly to dim below API 31.
 */
@Composable
fun BlurBehindWindow(radius: Dp = 24.dp, dim: Float = 0.20f) {
    val view = LocalView.current
    val dark = LocalChatPalette.current.isDark
    DisposableEffect(view, dark) {
        val window = view.findDialogWindow()
        if (window != null) {
            window.setDimAmount(if (dark) dim + 0.16f else dim)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = (radius.value * view.resources.displayMetrics.density).toInt()
                }
            }
        }
        onDispose {}
    }
}

private fun View.findDialogWindow(): Window? {
    var current: Any? = this
    while (current is View) {
        if (current is DialogWindowProvider) return current.window
        current = current.parent
    }
    return null
}

/** Warm inverse-ink pill snackbar floating cleanly above the dock. */
@Composable
fun GlassSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data: SnackbarData ->
        Snackbar(
            snackbarData = data,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            shape = RoundedCornerShape(20.dp),
            containerColor = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.94f),
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            actionColor = MaterialTheme.colorScheme.inversePrimary,
        )
    }
}
