package dev.chat.feature.timeline.components

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.SpeakerHigh
import com.adamglin.phosphoricons.fill.SpeakerSlash
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import java.io.File
import kotlin.math.abs

data class HeroVideoPayload(
    val mxcUri: String,
    val encryptedFileJson: String?,
    val senderName: String,
    val timeLabel: String,
)

/**
 * Full-screen hardware-accelerated Media3 ExoPlayer overlay for decrypted Matrix videos
 * and circular video notes, with warm dark scrim and swipe-to-dismiss.
 */
@Composable
fun HeroVideoPlayer(
    video: HeroVideoPayload,
    resolveMediaFile: suspend (MatrixMediaRequest) -> File?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val palette = LocalChatPalette.current

    var localFile by remember(video.mxcUri) { mutableStateOf<File?>(null) }
    var loadError by remember(video.mxcUri) { mutableStateOf<String?>(null) }
    var isMuted by remember { mutableStateOf(false) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(video.mxcUri, video.encryptedFileJson) {
        loadError = null
        val file = resolveMediaFile(
            MatrixMediaRequest(
                mxcUri = video.mxcUri,
                encryptedFileJson = video.encryptedFileJson,
                isThumbnail = false,
            ),
        )
        if (file != null && file.exists()) {
            localFile = file
        } else {
            loadError = "Couldn't download or decrypt video"
        }
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }

    LaunchedEffect(localFile) {
        val file = localFile ?: return@LaunchedEffect
        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    val backdropAlpha = (1f - (abs(dragOffsetY) / 420f)).coerceIn(0.45f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF120F0D).copy(alpha = 0.97f * backdropAlpha))
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (abs(dragOffsetY) > 150f) {
                            onDismiss()
                        } else {
                            dragOffsetY = 0f
                        }
                    },
                    onDragCancel = { dragOffsetY = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        dragOffsetY += dragAmount
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = dragOffsetY },
            contentAlignment = Alignment.Center,
        ) {
            when {
                loadError != null -> {
                    Text(
                        text = loadError ?: "Playback error",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFAF7F2),
                    )
                }

                localFile == null -> {
                    CircularProgressIndicator(
                        color = palette.accent,
                        strokeWidth = 3.dp,
                    )
                }

                else -> {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                    )
                }
            }
        }

        // Top Bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = video.senderName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFFAF7F2),
                )
                Text(
                    text = video.timeLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = Color(0xFFC2B8AE),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .tactileClickable(
                            onClick = { isMuted = !isMuted },
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isMuted) PhosphorIcons.Fill.SpeakerSlash else PhosphorIcons.Fill.SpeakerHigh,
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .tactileClickable(
                            onClick = onDismiss,
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Bold.X,
                        contentDescription = "Close video",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}
