package dev.chat.feature.timeline.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.regular.DownloadSimple
import com.adamglin.phosphoricons.regular.ShareNetwork
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.rust.media.MatrixMediaRequest
import kotlinx.coroutines.launch
import kotlin.math.abs

@Immutable
data class HeroPhotoPayload(
    val mxcUri: String,
    val encryptedFileJson: String?,
    val senderName: String,
    val timeLabel: String,
)

/**
 * Full-screen Telegram-style hero photo viewer with spring scale-in transition,
 * double-tap & pinch zoom, and vertical swipe-to-dismiss with live backdrop fade.
 */
@Composable
fun HeroMediaViewer(
    photo: HeroPhotoPayload,
    onSave: () -> Unit = {},
    onShare: () -> Unit = {},
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 130.dp.toPx() }

    val entrance = remember { Animatable(if (reduced) 1f else 0f) }
    val dragOffsetY = remember { Animatable(0f) }
    val zoomScale = remember { Animatable(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(photo) {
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

    fun dismissSmoothly() {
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

    val dragFraction = (abs(dragOffsetY.value) / (dismissThresholdPx * 2.2f)).coerceIn(0f, 1f)
    val backdropAlpha = (0.96f * entrance.value * (1f - dragFraction * 0.72f)).coerceIn(0f, 1f)
    val heroScale = (0.84f + 0.16f * entrance.value) * (1f - dragFraction * 0.18f) * zoomScale.value

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF120F0D).copy(alpha = backdropAlpha)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            scope.launch {
                                if (zoomScale.value > 1.2f) {
                                    panX = 0f
                                    panY = 0f
                                    zoomScale.animateTo(1f, ChatMotion.settle())
                                } else {
                                    zoomScale.animateTo(2.4f, ChatMotion.settle())
                                }
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val targetZoom = (zoomScale.value * zoom).coerceIn(1f, 4f)
                        scope.launch { zoomScale.snapTo(targetZoom) }
                        if (targetZoom > 1.05f) {
                            panX += pan.x
                            panY += pan.y
                        } else {
                            panX = 0f
                            panY = 0f
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (zoomScale.value <= 1.05f && abs(dragOffsetY.value) >= dismissThresholdPx) {
                                dismissSmoothly()
                            } else {
                                scope.launch {
                                    dragOffsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = ChatMotion.settle(),
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffsetY.animateTo(0f, ChatMotion.settle()) }
                        },
                        onVerticalDrag = { _, dragAmount ->
                            if (zoomScale.value <= 1.05f) {
                                scope.launch { dragOffsetY.snapTo(dragOffsetY.value + dragAmount) }
                            }
                        },
                    )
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
                        scaleX = heroScale
                        scaleY = heroScale
                        translationX = panX
                        translationY = panY + dragOffsetY.value
                        alpha = entrance.value.coerceIn(0f, 1f)
                    },
            )
        }

        // Clean translucent header bar fading out during drag-to-dismiss
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .graphicsLayer {
                    alpha = (entrance.value * (1f - dragFraction * 2f)).coerceIn(0f, 1f)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = photo.senderName,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFFAF7F2),
                )
                Text(
                    text = photo.timeLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = Color(0xFFC8BFB6),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ViewerHeaderActionButton(
                    icon = PhosphorIcons.Regular.DownloadSimple,
                    contentDescription = "Save photo to gallery",
                    onClick = onSave,
                )
                ViewerHeaderActionButton(
                    icon = PhosphorIcons.Regular.ShareNetwork,
                    contentDescription = "Share photo",
                    onClick = onShare,
                )
                ViewerHeaderActionButton(
                    icon = PhosphorIcons.Bold.X,
                    contentDescription = "Close photo",
                    onClick = ::dismissSmoothly,
                )
            }
        }

        // Quiet bottom gesture hint fading out once zoomed or dragged
        Text(
            text = "Pinch or double-tap to zoom · Swipe to close",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFC8BFB6).copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
                .graphicsLayer {
                    alpha = if (zoomScale.value > 1.05f) 0f else (entrance.value * (1f - dragFraction * 2f)).coerceIn(0f, 1f)
                },
        )
    }
}

@Composable
internal fun ViewerHeaderActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .tactileClickable(onClick = onClick, pressedScale = 0.88f),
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
