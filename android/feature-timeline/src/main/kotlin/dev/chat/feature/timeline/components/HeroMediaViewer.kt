package dev.chat.feature.timeline.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.regular.DownloadSimple
import com.adamglin.phosphoricons.regular.ShareNetwork
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.rust.media.MatrixMediaRequest
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

@Immutable
data class HeroPhotoPayload(
    val mxcUri: String,
    val encryptedFileJson: String?,
    val senderName: String,
    val timeLabel: String,
    val caption: String? = null,
    val eventId: String? = null,
)

/**
 * Full-screen swipeable photo gallery with spring scale-in transition, double-tap & pinch zoom,
 * clamped zoomed pan, vertical swipe-to-dismiss with live backdrop fade, and per-photo actions.
 */
@Composable
fun HeroMediaViewer(
    photos: List<HeroPhotoPayload>,
    initialIndex: Int,
    onSave: (HeroPhotoPayload) -> Unit = {},
    onShare: (HeroPhotoPayload) -> Unit = {},
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (photos.isEmpty()) return

    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 130.dp.toPx() }
    val safeInitial = initialIndex.coerceIn(0, photos.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { photos.size })

    val entrance = remember { Animatable(if (reduced) 1f else 0f) }
    val dragOffsetY = remember { Animatable(0f) }
    var isCurrentPageZoomed by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var isDismissing by remember { mutableStateOf(false) }
    val chromeAlphaState = animateFloatAsState(
        targetValue = if (chromeVisible) 1f else 0f,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "viewer_chrome_alpha",
    )

    LaunchedEffect(Unit) {
        if (!reduced) {
            entrance.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = 440f,
                ),
            )
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentPageZoomed = false
        if (dragOffsetY.value != 0f) {
            dragOffsetY.snapTo(0f)
        }
    }

    fun dismissSmoothly() {
        if (isDismissing) return
        isDismissing = true
        if (reduced) {
            onDismiss()
            return
        }
        scope.launch {
            entrance.animateTo(0f, tween(180, easing = ChatMotion.EaseOutQuint))
            onDismiss()
        }
    }

    BackHandler(onBack = ::dismissSmoothly)

    val currentPhoto = photos[pagerState.currentPage.coerceIn(0, photos.lastIndex)]
    val dragNormDenominator = dismissThresholdPx * 2.2f

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val dragFraction = (abs(dragOffsetY.value) / dragNormDenominator).coerceIn(0f, 1f)
                val backdropAlpha = (0.96f * entrance.value * (1f - dragFraction * 0.72f)).coerceIn(0f, 1f)
                drawRect(Color(0xFF120F0D).copy(alpha = backdropAlpha))
            },
    ) {
        HorizontalPager(
            state = pagerState,
            key = { index -> "${photos[index].eventId ?: photos[index].mxcUri}#$index" },
            userScrollEnabled = !isCurrentPageZoomed,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { pageIndex ->
            val pagePhoto = photos[pageIndex]
            val isCurrentPage = pagerState.currentPage == pageIndex
            HeroPhotoPage(
                pageIndex = pageIndex,
                photo = pagePhoto,
                isCurrentPage = isCurrentPage,
                isPagerScrolling = pagerState.isScrollInProgress,
                reduced = reduced,
                entrance = entrance,
                dragOffsetY = dragOffsetY,
                dismissThresholdPx = dismissThresholdPx,
                onZoomedChange = { zoomed ->
                    if (pagerState.currentPage == pageIndex) {
                        isCurrentPageZoomed = zoomed
                    }
                },
                onToggleChrome = { chromeVisible = !chromeVisible },
                onDismissSmoothly = ::dismissSmoothly,
            )
        }

        // Translucent header bar with protective top gradient scrim (fades on single-tap or drag)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .then(
                    if (!chromeVisible) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer {
                    val dragFraction = (abs(dragOffsetY.value) / dragNormDenominator).coerceIn(0f, 1f)
                    alpha = (entrance.value * chromeAlphaState.value * (1f - dragFraction * 2f)).coerceIn(0f, 1f)
                }
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF120F0D).copy(alpha = 0.68f),
                            Color(0xFF120F0D).copy(alpha = 0.30f),
                            Color.Transparent,
                        ),
                    ),
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentPhoto.senderName,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFFAF7F2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = if (photos.size > 1) {
                    "${currentPhoto.timeLabel} · ${pagerState.currentPage + 1} of ${photos.size}"
                } else {
                    currentPhoto.timeLabel
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = Color(0xFFC8BFB6),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ViewerHeaderActionButton(
                    icon = PhosphorIcons.Regular.DownloadSimple,
                    contentDescription = "Save photo to gallery",
                    enabled = chromeVisible,
                    onClick = { onSave(currentPhoto) },
                )
                ViewerHeaderActionButton(
                    icon = PhosphorIcons.Regular.ShareNetwork,
                    contentDescription = "Share photo",
                    enabled = chromeVisible,
                    onClick = { onShare(currentPhoto) },
                )
                ViewerHeaderActionButton(
                    icon = PhosphorIcons.Bold.X,
                    contentDescription = "Close photo",
                    enabled = chromeVisible,
                    onClick = ::dismissSmoothly,
                )
            }
        }

        // Bottom caption scrim or quiet gesture hint
        val caption = currentPhoto.caption?.trim().orEmpty()
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (!chromeVisible || isCurrentPageZoomed) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer {
                    val dragFraction = (abs(dragOffsetY.value) / dragNormDenominator).coerceIn(0f, 1f)
                    val chromeAlpha = (entrance.value * chromeAlphaState.value * (1f - dragFraction * 2f)).coerceIn(0f, 1f)
                    alpha = if (isCurrentPageZoomed) 0f else chromeAlpha
                }
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color(0xFF120F0D).copy(alpha = 0.72f),
                        ),
                    ),
                )
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (caption.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF1A1512).copy(alpha = 0.78f),
                ) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFAF7F2),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            } else {
                Text(
                    text = if (photos.size > 1) {
                        "Swipe for photos · Pinch or double-tap to zoom"
                    } else {
                        "Pinch or double-tap to zoom · Swipe to close"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFE5DDD4),
                )
            }
        }
    }
}

@Composable
private fun HeroPhotoPage(
    pageIndex: Int,
    photo: HeroPhotoPayload,
    isCurrentPage: Boolean,
    isPagerScrolling: Boolean,
    reduced: Boolean,
    entrance: Animatable<Float, *>,
    dragOffsetY: Animatable<Float, *>,
    dismissThresholdPx: Float,
    onZoomedChange: (Boolean) -> Unit,
    onToggleChrome: () -> Unit,
    onDismissSmoothly: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val zoomScale = remember(pageIndex, photo.mxcUri) { Animatable(1f) }
    var panX by remember(pageIndex, photo.mxcUri) { mutableFloatStateOf(0f) }
    var panY by remember(pageIndex, photo.mxcUri) { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val latestIsPagerScrolling by rememberUpdatedState(isPagerScrolling)
    val latestReduced by rememberUpdatedState(reduced)
    val latestOnZoomedChange by rememberUpdatedState(onZoomedChange)
    val latestOnToggleChrome by rememberUpdatedState(onToggleChrome)
    val latestOnDismissSmoothly by rememberUpdatedState(onDismissSmoothly)

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && (zoomScale.value > 1f || panX != 0f || panY != 0f)) {
            zoomScale.snapTo(1f)
            panX = 0f
            panY = 0f
        }
    }

    fun clampPan(rawX: Float, rawY: Float, scale: Float): Pair<Float, Float> {
        if (scale <= 1.02f || containerSize.width <= 0 || containerSize.height <= 0) {
            return 0f to 0f
        }
        val maxX = containerSize.width * (scale - 1f) * 0.5f
        val maxY = containerSize.height * (scale - 1f) * 0.5f
        return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
    }

    val request = remember(photo.mxcUri, photo.encryptedFileJson) {
        MatrixMediaRequest(
            mxcUri = photo.mxcUri,
            encryptedFileJson = photo.encryptedFileJson,
            isThumbnail = false,
        )
    }
    val imageModel = rememberAnimatedImageRequest(
        data = request,
        reducedMotion = reduced,
    )
    val dragNormDenominator = dismissThresholdPx * 2.2f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(pageIndex, photo.mxcUri) {
                detectTapGestures(
                    onTap = {
                        if (!latestIsPagerScrolling) {
                            latestOnToggleChrome()
                        }
                    },
                    onDoubleTap = {
                        if (latestIsPagerScrolling) return@detectTapGestures
                        scope.launch {
                            if (zoomScale.value > 1.2f) {
                                panX = 0f
                                panY = 0f
                                latestOnZoomedChange(false)
                                if (latestReduced) {
                                    zoomScale.snapTo(1f)
                                } else {
                                    zoomScale.animateTo(1f, ChatMotion.settle())
                                }
                            } else {
                                latestOnZoomedChange(true)
                                if (latestReduced) {
                                    zoomScale.snapTo(2.4f)
                                } else {
                                    zoomScale.animateTo(2.4f, ChatMotion.settle())
                                }
                            }
                        }
                    },
                )
            }
            .pointerInput(pageIndex, photo.mxcUri, dismissThresholdPx) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var verticalDismissActive = false
                    var horizontalPassThrough = false
                    var zoomPanActive = false
                    var totalDx = 0f
                    var totalDy = 0f
                    var usedMultiTouch = false
                    var currentZoom = zoomScale.value
                    var currentDragY = dragOffsetY.value
                    var completedNormally = false

                    try {
                        do {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount == 0) break

                            if (pressedCount >= 2 && !latestIsPagerScrolling) {
                                usedMultiTouch = true
                                zoomPanActive = true
                                if (verticalDismissActive || currentDragY != 0f) {
                                    verticalDismissActive = false
                                    currentDragY = 0f
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dragOffsetY.snapTo(0f)
                                    }
                                }
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val nextZoom = (currentZoom * zoomChange).coerceIn(1f, 4f)
                                currentZoom = nextZoom
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    zoomScale.snapTo(nextZoom)
                                }
                                val (clampedX, clampedY) = clampPan(
                                    panX + panChange.x,
                                    panY + panChange.y,
                                    nextZoom,
                                )
                                panX = clampedX
                                panY = clampedY
                                latestOnZoomedChange(nextZoom > 1.05f)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (currentZoom > 1.05f) {
                                val panChange = event.calculatePan()
                                if (!zoomPanActive) {
                                    totalDx += panChange.x
                                    totalDy += panChange.y
                                    if (hypot(totalDx, totalDy) > touchSlop) {
                                        zoomPanActive = true
                                    }
                                }
                                if (zoomPanActive || usedMultiTouch) {
                                    val (clampedX, clampedY) = clampPan(
                                        panX + panChange.x,
                                        panY + panChange.y,
                                        currentZoom,
                                    )
                                    panX = clampedX
                                    panY = clampedY
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } else if (!usedMultiTouch && !horizontalPassThrough && !latestIsPagerScrolling) {
                                val panChange = event.calculatePan()
                                totalDx += panChange.x
                                totalDy += panChange.y
                                if (!verticalDismissActive) {
                                    if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.35f) {
                                        verticalDismissActive = true
                                    } else if (abs(totalDx) > touchSlop && abs(totalDx) >= abs(totalDy)) {
                                        horizontalPassThrough = true
                                    }
                                }
                                if (verticalDismissActive) {
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    currentDragY += panChange.y
                                    val snappedY = currentDragY
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dragOffsetY.snapTo(snappedY)
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        completedNormally = true
                    } finally {
                        if (!completedNormally && currentDragY != 0f) {
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                dragOffsetY.snapTo(0f)
                            }
                        }
                    }

                    if (currentZoom <= 1.05f && (currentZoom != 1f || panX != 0f || panY != 0f)) {
                        panX = 0f
                        panY = 0f
                        latestOnZoomedChange(false)
                        scope.launch {
                            if (latestReduced) {
                                zoomScale.snapTo(1f)
                            } else {
                                zoomScale.animateTo(1f, ChatMotion.settle())
                            }
                        }
                    }

                    if (verticalDismissActive) {
                        if (abs(currentDragY) >= dismissThresholdPx) {
                            latestOnDismissSmoothly()
                        } else {
                            scope.launch {
                                if (latestReduced) {
                                    dragOffsetY.snapTo(0f)
                                } else {
                                    dragOffsetY.animateTo(0f, ChatMotion.settle())
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = imageModel,
            contentDescription = "Photo from ${photo.senderName}",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val entranceProgress = entrance.value
                    val dragY = if (isCurrentPage) dragOffsetY.value else 0f
                    val dragFraction = (abs(dragY) / dragNormDenominator).coerceIn(0f, 1f)
                    val heroScale = (0.84f + 0.16f * entranceProgress) *
                        (1f - dragFraction * 0.18f) *
                        zoomScale.value
                    scaleX = heroScale
                    scaleY = heroScale
                    translationX = panX
                    translationY = panY + dragY
                    alpha = entranceProgress.coerceIn(0f, 1f)
                },
        )
    }
}

@Composable
internal fun ViewerHeaderActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .tactileClickable(enabled = enabled, onClick = onClick, pressedScale = 0.88f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color(0xFFFAF7F2),
                modifier = Modifier.size(19.dp),
            )
        }
    }
}
