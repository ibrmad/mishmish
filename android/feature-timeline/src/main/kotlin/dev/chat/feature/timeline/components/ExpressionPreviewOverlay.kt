package dev.chat.feature.timeline.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.gif.repeatCount
import coil3.request.ImageRequest
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.fill.PaperPlaneTilt
import com.adamglin.phosphoricons.fill.Star
import com.adamglin.phosphoricons.regular.Star
import com.adamglin.phosphoricons.regular.Trash
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.media.RemoteGifPreviewRequest
import dev.chat.core.rust.model.RemoteGifUi
import dev.chat.core.rust.model.SavedGifUi
import dev.chat.core.rust.model.StickerUi

@Composable
internal fun rememberAnimatedImageRequest(
    data: Any?,
    reducedMotion: Boolean,
): ImageRequest? {
    val context = LocalContext.current
    return remember(context, data, reducedMotion) {
        data?.let { model ->
            ImageRequest.Builder(context)
                .data(model)
                .apply {
                    if (reducedMotion) {
                        repeatCount(0)
                    }
                }
                .build()
        }
    }
}

internal fun savedGifImageData(gif: SavedGifUi): Any? = when {
    gif.mxcUri.startsWith("file://") -> gif.mxcUri
    gif.mxcUri.startsWith("mxc://") && !gif.mxcUri.startsWith("mxc://local/") ->
        MatrixMediaRequest(
            mxcUri = gif.mxcUri,
            encryptedFileJson = gif.encryptedFileJson,
            isThumbnail = false,
        )
    else -> null
}

internal fun stickerImageData(sticker: StickerUi): Any? = when {
    sticker.mxcUri.startsWith("mxc://") && !sticker.mxcUri.startsWith("mxc://local/") ->
        MatrixMediaRequest(
            mxcUri = sticker.mxcUri,
            encryptedFileJson = sticker.encryptedFileJson,
            isThumbnail = false,
        )
    sticker.mxcUri.startsWith("file://") || sticker.mxcUri.startsWith("content://") ->
        sticker.mxcUri
    else -> null
}

@Immutable
internal sealed interface ExpressionPreviewItem {
    @Immutable
    data class Sticker(
        val sticker: StickerUi,
        val packId: String?,
        val packName: String,
        val isCustomPack: Boolean,
        val isFavorite: Boolean,
    ) : ExpressionPreviewItem

    @Immutable
    data class SavedGif(
        val gif: SavedGifUi,
    ) : ExpressionPreviewItem

    @Immutable
    data class RemoteGif(
        val gif: RemoteGifUi,
    ) : ExpressionPreviewItem
}

/**
 * Full-screen animated preview overlay triggered on long-press of any sticker or GIF in the tray.
 * Keeps primary Send, Favorite, and optional Remove actions within easy thumb reach.
 */
@Composable
internal fun ExpressionPreviewOverlay(
    item: ExpressionPreviewItem,
    isSending: Boolean = false,
    resolveLottieStickerJson: (suspend (MatrixMediaRequest) -> String?)?,
    onSend: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onDismiss)
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val reveal = remember(item) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(item, reduced) {
        if (!reduced) {
            reveal.animateTo(1f, tween(200, easing = ChatMotion.EaseOutQuint))
        }
    }

    val dismissInteraction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(Color(0xFF14110F).copy(alpha = 0.72f * reveal.value))
            }
            .clickable(
                interactionSource = dismissInteraction,
                indication = null,
                onClick = onDismiss,
            )
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val cardInteraction = remember { MutableInteractionSource() }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .graphicsLayer {
                    val p = reveal.value
                    val s = 0.90f + 0.10f * p
                    scaleX = s
                    scaleY = s
                    alpha = p.coerceIn(0f, 1f)
                }
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {},
                ),
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (item) {
                        is ExpressionPreviewItem.Sticker -> {
                            val st = item.sticker
                            val mediaReq = remember(st.mxcUri, st.encryptedFileJson) {
                                if (st.mxcUri.startsWith("mxc://") && !st.mxcUri.startsWith("mxc://local/")) {
                                    MatrixMediaRequest(
                                        mxcUri = st.mxcUri,
                                        encryptedFileJson = st.encryptedFileJson,
                                        isThumbnail = false,
                                    )
                                } else {
                                    null
                                }
                            }
                            val imageModel = rememberAnimatedImageRequest(
                                data = stickerImageData(st),
                                reducedMotion = reduced,
                            )
                            Box(
                                modifier = Modifier
                                    .size(210.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(palette.subtleSurface.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (st.isLottieTgs && mediaReq != null && resolveLottieStickerJson != null) {
                                    LottieStickerView(
                                        request = mediaReq,
                                        fallbackEmoji = st.emoji,
                                        resolveLottieStickerJson = resolveLottieStickerJson,
                                        fallbackFontSize = 96.sp,
                                        modifier = Modifier.size(184.dp),
                                    )
                                } else if (imageModel != null) {
                                    AsyncImage(
                                        model = imageModel,
                                        contentDescription = st.label,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.size(184.dp),
                                    )
                                } else {
                                    Text(text = st.emoji, fontSize = 104.sp)
                                }
                            }
                            Text(
                                text = st.label.ifBlank { item.packName },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.packName,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        is ExpressionPreviewItem.SavedGif -> {
                            val gif = item.gif
                            val req = rememberAnimatedImageRequest(
                                data = savedGifImageData(gif),
                                reducedMotion = reduced,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(gif.aspectRatio.coerceIn(0.75f, 1.75f))
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(palette.subtleSurface),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (req != null) {
                                    AsyncImage(
                                        model = req,
                                        contentDescription = gif.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Text(
                                text = gif.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        is ExpressionPreviewItem.RemoteGif -> {
                            val gif = item.gif
                            val previewReq = rememberAnimatedImageRequest(
                                data = RemoteGifPreviewRequest(gif.previewUrl),
                                reducedMotion = reduced,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(gif.aspectRatio.coerceIn(0.75f, 1.75f))
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(palette.subtleSurface),
                                contentAlignment = Alignment.Center,
                            ) {
                                AsyncImage(
                                    model = previewReq,
                                    contentDescription = gif.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = gif.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onToggleFavorite != null) {
                    val isFav = when (item) {
                        is ExpressionPreviewItem.Sticker -> item.isFavorite
                        is ExpressionPreviewItem.SavedGif -> item.gif.isFavorite
                        is ExpressionPreviewItem.RemoteGif -> false
                    }
                    Surface(
                        shape = CircleShape,
                        color = palette.cardSurface,
                        border = BorderStroke(1.dp, palette.cardBorder),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = {
                                    onToggleFavorite()
                                    onDismiss()
                                },
                                feedback = TactileFeedback.Tap,
                                pressedScale = 0.93f,
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (isFav) PhosphorIcons.Fill.Star else PhosphorIcons.Regular.Star,
                                contentDescription = if (isFav) "Remove from favorites" else "Save to favorites",
                                tint = if (isFav) palette.accentContent else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = if (isFav) "Saved" else "Save",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                if (onRemove != null) {
                    Surface(
                        shape = CircleShape,
                        color = palette.destructiveSoft,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = {
                                    onRemove()
                                    onDismiss()
                                },
                                feedback = TactileFeedback.Confirm,
                                pressedScale = 0.90f,
                            ),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = PhosphorIcons.Regular.Trash,
                                contentDescription = "Remove",
                                tint = palette.destructive,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .coralGlow(CircleShape, strength = 0.72f, radius = 12.dp)
                        .clip(CircleShape)
                        .background(if (isSending) palette.accent.copy(alpha = 0.65f) else palette.accent)
                        .tactileClickable(
                            enabled = !isSending,
                            onClick = {
                                onSend()
                                onDismiss()
                            },
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.95f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Fill.PaperPlaneTilt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = if (isSending) "Sending…" else "Send",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}
