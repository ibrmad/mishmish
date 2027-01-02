package dev.chat.feature.timeline.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.PaperPlaneTilt
import com.adamglin.phosphoricons.fill.Play
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Preview sheet before sending one or more picked photos/videos, letting the user inspect
 * selected items, remove strays, and attach an optional caption.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaSendPreviewSheet(
    uris: ImmutableList<Uri>,
    onRemoveAt: (Int) -> Unit,
    onSend: (uris: List<Uri>, caption: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    var caption by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.canvasBackground,
        shape = MishmishSheetShape,
        dragHandle = { MishmishSheetDragHandle() },
        scrimColor = Color.Black.copy(alpha = 0.14f),
    ) {
        BlurBehindWindow()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (uris.size == 1) "Send media" else "Send ${uris.size} items",
                    style = MaterialTheme.typography.headlineSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconMedallion(
                    icon = PhosphorIcons.Bold.X,
                    contentDescription = "Close",
                    tint = palette.secondaryText,
                    containerColor = palette.subtleSurface,
                    visualSize = 36.dp,
                    iconSize = 16.dp,
                    onClick = onDismiss,
                )
            }

            if (uris.size == 1) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = palette.subtleSurface,
                    border = BorderStroke(0.5.dp, palette.cardBorder.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                ) {
                    PreviewMediaTile(
                        uri = uris.first(),
                        contentDescription = "Selected media preview",
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                val keyedUris = remember(uris) {
                    val seen = HashMap<String, Int>()
                    uris.map { uri ->
                        val raw = uri.toString()
                        val occurrence = seen.getOrDefault(raw, 0)
                        seen[raw] = occurrence + 1
                        "$raw#$occurrence" to uri
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(keyedUris, key = { _, (stableKey, _) -> stableKey }) { index, (_, uri) ->
                        Box(
                            modifier = Modifier
                                .then(
                                    if (reduced) {
                                        Modifier
                                    } else {
                                        Modifier.animateItem(
                                            fadeInSpec = tween(160, easing = ChatMotion.EaseOutQuint),
                                            placementSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
                                            fadeOutSpec = tween(120),
                                        )
                                    },
                                )
                                .size(124.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.subtleSurface),
                        ) {
                            PreviewMediaTile(
                                uri = uri,
                                contentDescription = "Selected item ${index + 1}",
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(48.dp)
                                    .tactileClickable(
                                        onClick = { onRemoveAt(index) },
                                        feedback = TactileFeedback.Tap,
                                        pressedScale = 0.88f,
                                    ),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(6.dp)
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.62f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Bold.X,
                                        contentDescription = "Remove item ${index + 1}",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = caption,
                onValueChange = { if (it.length <= 500) caption = it },
                placeholder = { Text("Add a caption") },
                maxLines = 3,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.cardBorder,
                    focusedContainerColor = palette.cardSurface,
                    unfocusedContainerColor = palette.cardSurface,
                    cursorColor = palette.accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                enabled = uris.isNotEmpty() && !sending,
                onClick = {
                    if (sending) return@Button
                    sending = true
                    onSend(uris, caption.trim().takeIf { it.isNotEmpty() })
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .then(
                        if (uris.isNotEmpty() && !sending) {
                            Modifier.coralGlow(CircleShape, strength = 0.72f, radius = 12.dp)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Icon(
                    imageVector = PhosphorIcons.Fill.PaperPlaneTilt,
                    contentDescription = null,
                    modifier = Modifier
                        .mirrorInRtl()
                        .size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (uris.size == 1) "Send" else "Send ${uris.size} items",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PreviewMediaTile(
    uri: Uri,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uriKey = uri.toString()
    val looksLikeVideoByPath = remember(uriKey) {
        val lower = uriKey.lowercase()
        lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".mkv")
    }
    var isVideo by remember(uriKey) { mutableStateOf<Boolean?>(if (looksLikeVideoByPath) true else null) }
    LaunchedEffect(uriKey) {
        if (isVideo == null) {
            val mime = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
            }
            isVideo = mime.startsWith("video/", ignoreCase = true)
        }
    }

    when (isVideo) {
        null -> {
            Box(modifier = modifier)
            return
        }
        false -> {
            AsyncImage(
                model = uri,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = modifier,
            )
            return
        }
        true -> Unit
    }

    var videoFrame by remember(uriKey) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uriKey) {
        videoFrame = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    640,
                    640,
                )
            } catch (_: Exception) {
                null
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val frame = videoFrame
        if (frame != null) {
            Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = "$contentDescription (video)",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.56f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = PhosphorIcons.Fill.Play,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
