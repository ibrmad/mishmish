package dev.chat.feature.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.fill.Play
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.MediaAlbumItemUi
import dev.chat.feature.timeline.components.rememberAnimatedImageRequest
import kotlinx.collections.immutable.ImmutableList
import java.io.File

/**
 * Renders Telegram-style photo/video mosaic albums using pre-computed normalized `AlbumSlotUi`
 * coordinates emitted by Rust's `album_reducer`, Coil 3 E2EE photo decryption, and disk-cached
 * video thumbnail frames loaded via Coil 3's hardware bitmap memory cache (120fps).
 */
@Composable
fun MediaAlbumMosaic(
    items: ImmutableList<MediaAlbumItemUi>,
    aspectRatio: Float,
    onItemClick: (MediaAlbumItemUi) -> Unit,
    resolveVideoThumbnailFile: (suspend (MatrixMediaRequest) -> File?)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio.coerceIn(0.75f, 1.5f)),
    ) {
        val totalW = maxWidth
        val totalH = maxHeight
        val gap = if (items.size > 1) 2.dp else 0.dp

        items.forEach { item ->
            val slot = item.slot
            val w = (totalW * slot.width - gap).coerceAtLeast(1.dp)
            val h = (totalH * slot.height - gap).coerceAtLeast(1.dp)
            val x = totalW * slot.x
            val y = totalH * slot.y
            val request = remember(item.mxcUri, item.encryptedFileJson, item.isGif, item.isVideo) {
                if (item.mxcUri.startsWith("mxc://")) {
                    val useThumb = !item.isVideo && !item.isGif && item.encryptedFileJson == null
                    MatrixMediaRequest(
                        mxcUri = item.mxcUri,
                        encryptedFileJson = item.encryptedFileJson,
                        widthPx = if (useThumb) 720 else null,
                        heightPx = if (useThumb) 720 else null,
                        isThumbnail = useThumb,
                    )
                } else {
                    null
                }
            }
            var videoThumbFile by remember(item.mxcUri) { mutableStateOf<File?>(null) }
            LaunchedEffect(item.mxcUri, item.isVideo, resolveVideoThumbnailFile) {
                if (item.isVideo && request != null && resolveVideoThumbnailFile != null) {
                    videoThumbFile = resolveVideoThumbnailFile(request)
                }
            }

            Box(
                modifier = Modifier
                    .offset(x = x, y = y)
                    .size(width = w, height = h)
                    .clip(RoundedCornerShape(if (items.size > 1) 4.dp else 0.dp))
                    .background(palette.subtleSurface)
                    .clickable { onItemClick(item) },
                contentAlignment = Alignment.Center,
            ) {
                val model: Any? = if (item.isVideo) videoThumbFile else request
                val imageModel = rememberAnimatedImageRequest(data = model, reducedMotion = reduced)
                if (imageModel != null) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = when {
                            item.isVideo -> "Video preview"
                            item.isGif -> "Animated GIF"
                            else -> "Photo"
                        },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (item.isVideo) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.56f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Fill.Play,
                            contentDescription = "Play video",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else if (item.isGif) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF1A1613).copy(alpha = 0.68f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "GIF",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFAF7F2),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}
