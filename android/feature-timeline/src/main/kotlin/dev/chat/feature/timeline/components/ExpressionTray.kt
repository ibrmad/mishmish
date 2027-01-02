package dev.chat.feature.timeline.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.regular.SlidersHorizontal
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.GifSearchConfigUi
import dev.chat.core.rust.model.RemoteGifUi
import dev.chat.core.rust.model.SavedGifUi
import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerShape
import dev.chat.core.rust.model.StickerUi
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

internal enum class ExpressionTab(val label: String) {
    Stickers("Stickers"),
    Gifs("GIFs"),
}

private val TraySheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/**
 * Unified expandable Stickers & GIFs sheet anchored beneath the chat composer.
 * Uses a single layout-phase [Animatable] tracked in root screen coordinates with velocity-aware
 * spring physics for zero-jitter, zero-recomposition 120fps resizing, paired with Mishmish's
 * signature floating Persimmon dock overlay.
 */
@Composable
internal fun ExpressionTray(
    packs: ImmutableList<StickerPackUi>,
    recentStickers: ImmutableList<StickerUi>,
    favoriteStickers: ImmutableList<StickerUi>,
    savedGifs: ImmutableList<SavedGifUi>,
    gifSearchConfig: GifSearchConfigUi,
    collapsedHeight: Dp,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    onSelectSticker: (StickerUi, String) -> Unit,
    onAddCustomSticker: (packId: String, packName: String, emoji: String, label: String, uri: Uri, shape: StickerShape) -> Unit,
    onCreateCustomPack: (displayName: String, iconEmoji: String) -> String,
    onSendSavedGif: (SavedGifUi) -> Unit,
    onSendDeviceGifUri: (Uri) -> Unit,
    onSearchRemoteGifs: suspend (String) -> Result<List<RemoteGifUi>>,
    sendingRemoteGifId: String?,
    onSendRemoteGif: (RemoteGifUi) -> Unit,
    onConfigureGifSearch: (enabled: Boolean, endpointUrl: String, apiKey: String, clearApiKey: Boolean) -> Unit,
    onRequestPreview: (ExpressionPreviewItem) -> Unit,
    resolveLottieStickerJson: (suspend (MatrixMediaRequest) -> String?)?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val density = LocalDensity.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
    val imeHeightDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val navBarHeightDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    val imeVisible = imeHeightDp > navBarHeightDp + 24.dp
    // Extend sheet seamlessly behind the gesture navigation bar when IME is hidden;
    // only lift the sheet above the IME when typing in tray search.
    val externalBottomInsetDp = if (imeVisible) imeHeightDp else 0.dp
    val internalNavInsetDp = if (imeVisible) 0.dp else navBarHeightDp
    val tabBottomPaddingDp = if (imeVisible) 12.dp else internalNavInsetDp + 56.dp

    var activeTab by rememberSaveable { mutableStateOf(ExpressionTab.Stickers) }
    var pendingStudioUri by remember { mutableStateOf<Uri?>(null) }
    var studioTargetPackId by remember { mutableStateOf("my_stickers") }
    var studioTargetPackName by remember { mutableStateOf("My Stickers") }
    var showGifSearchSetup by remember { mutableStateOf(false) }

    val stickerImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) pendingStudioUri = uri
    }

    val deviceGifPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) onSendDeviceGifUri(uri)
    }

    fun launchStudio(packId: String, packName: String) {
        studioTargetPackId = packId
        studioTargetPackName = packName
        stickerImagePicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    // Compact viewport-safe collapsed & expanded bounds (includes internal gesture bar inset when IME is closed)
    val viewportCap = (screenHeightDp - 116.dp).coerceAtLeast(120.dp)
    val baseMinHeight = (collapsedHeight.coerceIn(256.dp, 310.dp) + internalNavInsetDp)
        .coerceAtMost(viewportCap)
    val baseMaxHeight = (screenHeightDp * 0.70f + internalNavInsetDp)
        .coerceAtLeast(baseMinHeight + 120.dp)
        .coerceAtMost(viewportCap)
    val effectiveMaxHeight = if (imeVisible) {
        val maxAboveIme = (screenHeightDp - imeHeightDp).coerceAtLeast(0.dp)
        (screenHeightDp - imeHeightDp - 150.dp)
            .coerceAtLeast(120.dp.coerceAtMost(maxAboveIme))
            .coerceAtMost(baseMaxHeight)
    } else {
        baseMaxHeight
    }
    val effectiveMinHeight = baseMinHeight.coerceAtMost(effectiveMaxHeight)

    val minHeightPx = with(density) { effectiveMinHeight.toPx() }
    val maxHeightPx = with(density) { effectiveMaxHeight.toPx() }
    val overscrollMaxPx = with(density) { (effectiveMaxHeight + 16.dp).toPx() }
    val dismissThresholdPx = with(density) { 84.dp.toPx() }
    val expandSnapThresholdPx = with(density) { 48.dp.toPx() }

    val heightPx = remember { Animatable(if (expanded) maxHeightPx else minHeightPx) }
    var isDragging by remember { mutableStateOf(false) }
    var isClosing by remember { mutableStateOf(false) }
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val latestExpanded by rememberUpdatedState(expanded)
    val latestMinPx by rememberUpdatedState(minHeightPx)
    val latestMaxPx by rememberUpdatedState(maxHeightPx)
    val latestOverscrollMaxPx by rememberUpdatedState(overscrollMaxPx)
    val latestReduced by rememberUpdatedState(reduced)
    val latestOnExpandedChange by rememberUpdatedState(onExpandedChange)
    val latestOnClose by rememberUpdatedState(onClose)

    // Settle smoothly whenever `expanded` or viewport bounds change externally (IME, Back, Search tap)
    LaunchedEffect(expanded, minHeightPx, maxHeightPx) {
        if (isDragging || isClosing) return@LaunchedEffect
        val target = if (expanded) maxHeightPx else minHeightPx
        if (heightPx.isRunning && abs(heightPx.targetValue - target) <= 1f) return@LaunchedEffect
        if (abs(heightPx.value - target) > 1f) {
            if (reduced) {
                heightPx.snapTo(target)
            } else {
                heightPx.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 460f),
                )
            }
        }
    }

    val handlePillWidth by animateDpAsState(
        targetValue = if (isDragging) 52.dp else 38.dp,
        animationSpec = chatMotionSpec(ChatMotion.ease(150)),
        label = "tray_handle_width",
    )
    val handlePillColor by animateColorAsState(
        targetValue = if (isDragging) {
            palette.accent.copy(alpha = 0.82f)
        } else {
            palette.secondaryText.copy(alpha = 0.34f)
        },
        animationSpec = chatMotionSpec(ChatMotion.ease(150)),
        label = "tray_handle_color",
    )

    val customPacks = remember(packs) { packs.filter { it.isCustom } }
    val topBorderColor = palette.cardBorder.copy(alpha = 0.65f)

    Surface(
        shape = TraySheetShape,
        color = palette.chromeSurface,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = externalBottomInsetDp)
            .drawWithCache {
                val strokePx = 0.75.dp.toPx()
                val stroke = Stroke(width = strokePx)
                val r = 24.dp.toPx().coerceAtMost(size.height).coerceAtMost(size.width * 0.5f)
                val halfStroke = strokePx * 0.5f
                val borderPath = if (r > halfStroke && size.width > r * 2f) {
                    Path().apply {
                        moveTo(halfStroke, r)
                        arcTo(
                            rect = Rect(halfStroke, halfStroke, r * 2f - halfStroke, r * 2f - halfStroke),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                        lineTo(size.width - r, halfStroke)
                        arcTo(
                            rect = Rect(
                                size.width - r * 2f + halfStroke,
                                halfStroke,
                                size.width - halfStroke,
                                r * 2f - halfStroke,
                            ),
                            startAngleDegrees = 270f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                } else {
                    null
                }
                onDrawWithContent {
                    drawContent()
                    if (borderPath != null) {
                        drawPath(path = borderPath, color = topBorderColor, style = stroke)
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // Layout-phase height binding: 0 recompositions per frame while dragging or springing!
                .layout { measurable, constraints ->
                    val h = heightPx.value.roundToInt().coerceIn(0, constraints.maxHeight)
                    val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                    layout(placeable.width, h) {
                        placeable.place(0, 0)
                    }
                },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Compact root-coordinate drag handle: 1:1 finger-locked, velocity-aware
                // Exposes TalkBack custom action without creating an undersized clickable button.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .semantics {
                            val trayLabel = if (activeTab == ExpressionTab.Stickers) "sticker tray" else "GIF tray"
                            contentDescription = if (expanded) "Expanded $trayLabel" else "Collapsed $trayLabel"
                            customActions = listOf(
                                CustomAccessibilityAction(if (expanded) "Collapse $trayLabel" else "Expand $trayLabel") {
                                    onExpandedChange(!expanded)
                                    true
                                },
                            )
                        }
                        .onGloballyPositioned { coords ->
                            handleCoords = coords
                        }
                        .pointerInput(isClosing) {
                            if (isClosing) return@pointerInput
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val pointerId = down.id
                                fun toRootY(localPos: Offset): Float =
                                    handleCoords?.takeIf { it.isAttached }?.localToRoot(localPos)?.y ?: localPos.y

                                val startRootY = toRootY(down.position)
                                var lastRootY = startRootY
                                var crossedSlop = false
                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, Offset(0f, startRootY))

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break

                                        if (!change.pressed) {
                                            break
                                        }

                                        val currentRootY = toRootY(change.position)
                                        val totalDelta = currentRootY - startRootY
                                        if (!crossedSlop && abs(totalDelta) > touchSlop) {
                                            crossedSlop = true
                                            isDragging = true
                                            lastRootY = currentRootY
                                        }

                                        if (crossedSlop) {
                                            val deltaY = currentRootY - lastRootY
                                            lastRootY = currentRootY
                                            velocityTracker.addPosition(change.uptimeMillis, Offset(0f, currentRootY))
                                            change.consume()
                                            val cur = heightPx.value
                                            val dampedDelta = when {
                                                // Soft rubber-band resistance above maxHeight
                                                cur >= latestMaxPx && deltaY < 0f -> deltaY * 0.24f
                                                // Gentle resistance below minHeight before dismiss
                                                cur <= latestMinPx && deltaY > 0f -> deltaY * 0.72f
                                                else -> deltaY
                                            }
                                            val nextH = (cur - dampedDelta).coerceIn(0f, latestOverscrollMaxPx)
                                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                heightPx.snapTo(nextH)
                                            }
                                        }
                                    }
                                } catch (ce: CancellationException) {
                                    isDragging = false
                                    if (crossedSlop && !isClosing) {
                                        val fallbackTarget = if (latestExpanded) latestMaxPx else latestMinPx
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            if (latestReduced) {
                                                heightPx.snapTo(fallbackTarget)
                                            } else {
                                                heightPx.animateTo(
                                                    targetValue = fallbackTarget,
                                                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 460f),
                                                )
                                            }
                                        }
                                    }
                                    throw ce
                                } finally {
                                    isDragging = false
                                }

                                if (isClosing || !crossedSlop) return@awaitEachGesture

                                val vy = velocityTracker.calculateVelocity().y
                                val cur = heightPx.value
                                val minPx = latestMinPx
                                val maxPx = latestMaxPx
                                val midpoint = (minPx + maxPx) * 0.5f
                                val wasExpanded = latestExpanded

                                val shouldDismiss = (vy > 1100f && cur <= minPx + expandSnapThresholdPx) ||
                                    (cur < minPx - dismissThresholdPx && vy >= -250f)

                                val shouldExpand = !shouldDismiss && when {
                                    vy < -550f -> true
                                    vy > 550f -> false
                                    !wasExpanded -> cur > minPx + expandSnapThresholdPx || cur > midpoint
                                    else -> cur >= maxPx - expandSnapThresholdPx && cur >= midpoint
                                }

                                if (shouldDismiss) {
                                    isClosing = true
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    ChatHaptics.tap(view)
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        try {
                                            if (latestReduced) {
                                                heightPx.snapTo(0f)
                                            } else {
                                                heightPx.animateTo(
                                                    targetValue = 0f,
                                                    initialVelocity = (-vy).coerceIn(-4000f, 0f),
                                                    animationSpec = tween(150, easing = ChatMotion.EaseOutQuint),
                                                )
                                            }
                                        } finally {
                                            latestOnClose()
                                        }
                                    }
                                } else {
                                    val target = if (shouldExpand) maxPx else minPx
                                    if (shouldExpand != wasExpanded) {
                                        ChatHaptics.tap(view)
                                        latestOnExpandedChange(shouldExpand)
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        if (latestReduced) {
                                            heightPx.snapTo(target)
                                        } else {
                                            heightPx.animateTo(
                                                targetValue = target,
                                                initialVelocity = (-vy).coerceIn(-3600f, 3600f),
                                                animationSpec = spring(
                                                    dampingRatio = 0.86f,
                                                    stiffness = 460f,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(handlePillWidth)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(handlePillColor),
                    )
                }

                // Main Content Area + Floating Bottom Pill Overlay
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    AnimatedContent(
                        targetState = activeTab,
                        transitionSpec = {
                            if (reduced) {
                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                            } else {
                                fadeIn(tween(150, easing = ChatMotion.EaseOutQuint))
                                    .togetherWith(fadeOut(tween(100)))
                            }
                        },
                        label = "expression_tab_content",
                        modifier = Modifier.fillMaxSize(),
                    ) { tab ->
                        when (tab) {
                            ExpressionTab.Stickers -> StickersTabContent(
                                packs = packs,
                                recentStickers = recentStickers,
                                favoriteStickers = favoriteStickers,
                                resolveLottieStickerJson = resolveLottieStickerJson,
                                bottomContentPadding = tabBottomPaddingDp,
                                onRequestExpand = { onExpandedChange(true) },
                                onSelectSticker = onSelectSticker,
                                onPreviewSticker = onRequestPreview,
                                onLaunchStudioForPack = ::launchStudio,
                            )

                            ExpressionTab.Gifs -> GifsTabContent(
                                savedGifs = savedGifs,
                                gifSearchConfig = gifSearchConfig,
                                sendingRemoteGifId = sendingRemoteGifId,
                                bottomContentPadding = tabBottomPaddingDp,
                                onRequestExpand = { onExpandedChange(true) },
                                onPickDeviceGif = { deviceGifPicker.launch("image/gif") },
                                onOpenGifSearchSetup = { showGifSearchSetup = true },
                                onSearchRemoteGifs = onSearchRemoteGifs,
                                onSendSavedGif = onSendSavedGif,
                                onSendRemoteGif = onSendRemoteGif,
                                onPreviewSavedGif = { gif -> onRequestPreview(ExpressionPreviewItem.SavedGif(gif)) },
                                onPreviewRemoteGif = { gif -> onRequestPreview(ExpressionPreviewItem.RemoteGif(gif)) },
                            )
                        }
                    }

                    // Hide floating dock while IME is visible so compact/landscape search results stay clear
                    if (!imeVisible) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(52.dp + internalNavInsetDp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            palette.chromeSurface.copy(alpha = 0.86f),
                                            palette.chromeSurface,
                                        ),
                                    ),
                                ),
                        )

                        // Compact, edge-to-edge floating switcher + companion action button
                        // Single elevation declaration: soft shadow in light, crisp hairline rim in dark.
                        val activeCapsuleBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                        val activeCapsuleInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                        val dockSurfaceColor = if (palette.isDark) Color(0xFF241F1B) else Color(0xFFFFFFFF)
                        val dockBorder = if (palette.isDark) {
                            BorderStroke(0.75.dp, Color(0xFF3A322B))
                        } else {
                            null
                        }
                        val dockElevation = if (palette.isDark) 1.dp else 3.dp

                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 14.dp)
                                .padding(bottom = internalNavInsetDp + 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = dockSurfaceColor,
                                    border = dockBorder,
                                    shadowElevation = dockElevation,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .padding(vertical = 6.dp),
                                ) {}

                                Row(
                                    modifier = Modifier
                                        .selectableGroup()
                                        .padding(horizontal = 3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ExpressionTab.entries.forEach { tab ->
                                        val isSelected = tab == activeTab
                                        val pillColor by animateColorAsState(
                                            targetValue = if (isSelected) activeCapsuleBg else Color.Transparent,
                                            animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                            label = "expression_tab_pill",
                                        )
                                        val textColor by animateColorAsState(
                                            targetValue = if (isSelected) activeCapsuleInk else palette.secondaryText,
                                            animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                            label = "expression_tab_text",
                                        )
                                        Box(
                                            modifier = Modifier
                                                .widthIn(min = 72.dp, max = 112.dp)
                                                .heightIn(min = 48.dp)
                                                .tactileClickable(
                                                    onClick = {
                                                        if (activeTab != tab) {
                                                            focusManager.clearFocus(force = true)
                                                            keyboardController?.hide()
                                                            activeTab = tab
                                                        }
                                                    },
                                                    role = Role.Tab,
                                                    feedback = TactileFeedback.Tap,
                                                    pressedScale = 0.94f,
                                                )
                                                .semantics { selected = isSelected },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .heightIn(min = 30.dp)
                                                    .clip(CircleShape)
                                                    .background(pillColor)
                                                    .padding(horizontal = 13.dp, vertical = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = tab.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = textColor,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            AnimatedContent(
                                targetState = activeTab,
                                transitionSpec = {
                                    val transform = if (reduced) {
                                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                    } else {
                                        (scaleIn(initialScale = 0.80f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(140)))
                                            .togetherWith(scaleOut(targetScale = 0.80f, animationSpec = tween(100)) + fadeOut(tween(100)))
                                    }
                                    transform using SizeTransform(clip = false)
                                },
                                label = "expression_companion_action",
                            ) { tab ->
                                if (tab == ExpressionTab.Stickers) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .tactileClickable(
                                                enabled = tab == activeTab,
                                                onClick = {
                                                    val firstCustom = customPacks.firstOrNull()
                                                    launchStudio(
                                                        firstCustom?.packId ?: "my_stickers",
                                                        firstCustom?.displayName ?: "My Stickers",
                                                    )
                                                },
                                                role = Role.Button,
                                                feedback = TactileFeedback.Confirm,
                                                pressedScale = 0.90f,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = dockSurfaceColor,
                                            border = dockBorder,
                                            shadowElevation = dockElevation,
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = PhosphorIcons.Bold.Plus,
                                                    contentDescription = "Create sticker from photo",
                                                    tint = palette.accentContent,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .tactileClickable(
                                                enabled = tab == activeTab,
                                                onClick = { showGifSearchSetup = true },
                                                role = Role.Button,
                                                feedback = TactileFeedback.Tap,
                                                pressedScale = 0.90f,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (gifSearchConfig.enabled) palette.accentSoft else dockSurfaceColor,
                                            border = if (gifSearchConfig.enabled) {
                                                BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.35f))
                                            } else {
                                                dockBorder
                                            },
                                            shadowElevation = dockElevation,
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = PhosphorIcons.Regular.SlidersHorizontal,
                                                    contentDescription = "GIF search settings",
                                                    tint = if (gifSearchConfig.enabled) palette.accentContent else palette.secondaryText,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingStudioUri?.let { uri ->
        StickerStudioSheet(
            imageUri = uri,
            customPacks = customPacks,
            initialPackId = studioTargetPackId,
            initialPackName = studioTargetPackName,
            onSaveSticker = onAddCustomSticker,
            onCreatePack = onCreateCustomPack,
            onDismiss = { pendingStudioUri = null },
        )
    }

    if (showGifSearchSetup) {
        GifSearchSetupSheet(
            config = gifSearchConfig,
            onSave = onConfigureGifSearch,
            onDismiss = { showGifSearchSetup = false },
        )
    }
}
