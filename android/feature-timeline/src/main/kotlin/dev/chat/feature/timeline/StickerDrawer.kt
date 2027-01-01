package dev.chat.feature.timeline

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.Plus
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerShape
import dev.chat.core.rust.model.StickerUi
import dev.chat.feature.timeline.components.LottieStickerView
import kotlinx.collections.immutable.ImmutableList

@Composable
fun StickerDrawer(
    packs: ImmutableList<StickerPackUi>,
    height: Dp,
    onSelectSticker: (StickerUi, String) -> Unit,
    onAddCustomSticker: (packId: String, packName: String, emoji: String, label: String, uri: Uri, shape: StickerShape) -> Unit = { _, _, _, _, _, _ -> },
    onCreateCustomPack: (displayName: String, iconEmoji: String) -> Unit = { _, _ -> },
    onRemoveCustomSticker: (packId: String, shortcode: String) -> Unit = { _, _ -> },
    resolveLottieStickerJson: (suspend (MatrixMediaRequest) -> String?)? = null,
    modifier: Modifier = Modifier,
) {
    var selectedPackIdx by remember { mutableIntStateOf(0) }
    val safeIdx = selectedPackIdx.coerceIn(0, (packs.size - 1).coerceAtLeast(0))
    val activePack = packs.getOrNull(safeIdx) ?: return
    val palette = LocalChatPalette.current

    var showNewPackDialog by remember { mutableStateOf(false) }
    var newPackName by remember { mutableStateOf("") }
    var newPackEmoji by remember { mutableStateOf("✨") }

    var pendingStickerUri by remember { mutableStateOf<Uri?>(null) }
    var pendingStickerLabel by remember { mutableStateOf("") }
    var pendingStickerEmoji by remember { mutableStateOf("⭐") }
    var pendingStickerShape by remember { mutableStateOf(StickerShape.RoundedDieCut) }
    var pendingTargetPackId by remember { mutableStateOf("my_stickers") }
    var pendingTargetPackName by remember { mutableStateOf("My Stickers") }

    var stickerToDelete by remember { mutableStateOf<Pair<String, StickerUi>?>(null) }

    val stickerImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            pendingStickerUri = uri
            pendingStickerLabel = ""
            pendingStickerEmoji = activePack.iconEmoji.ifBlank { "⭐" }
        }
    }

    fun launchAddStickerFor(packId: String, packName: String) {
        pendingTargetPackId = packId
        pendingTargetPackName = packName
        stickerImagePicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(palette.canvasBackground)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = palette.divider, thickness = 1.dp)

        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(packs, key = { _, p -> p.packId }) { idx, pack ->
                val selected = idx == safeIdx
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (selected) palette.accent else palette.cardSurface,
                    border = if (selected) null else BorderStroke(1.dp, palette.cardBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .tactileClickable(
                            onClick = { selectedPackIdx = idx },
                            pressedScale = 0.93f,
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(text = pack.iconEmoji, fontSize = 16.sp)
                        Text(
                            text = pack.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Quick "+ Add" button to add a custom photo/PNG sticker or create a new custom pack
            item(key = "add_custom_sticker_btn") {
                Surface(
                    shape = CircleShape,
                    color = palette.accentSoft,
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = {
                                if (activePack.isCustom) {
                                    launchAddStickerFor(activePack.packId, activePack.displayName)
                                } else {
                                    val existingCustom = packs.firstOrNull { it.isCustom }
                                    if (existingCustom != null) {
                                        launchAddStickerFor(existingCustom.packId, existingCustom.displayName)
                                    } else {
                                        launchAddStickerFor("my_stickers", "My Stickers")
                                    }
                                }
                            },
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.92f,
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Bold.Plus,
                            contentDescription = "Add custom sticker",
                            tint = palette.accentContent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Add",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accentContent,
                        )
                    }
                }
            }

            item(key = "new_pack_btn") {
                Surface(
                    shape = CircleShape,
                    color = palette.subtleSurface,
                    border = BorderStroke(1.dp, palette.cardBorder),
                    modifier = Modifier
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = { showNewPackDialog = true },
                            pressedScale = 0.92f,
                        ),
                ) {
                    Text(
                        text = "+ Pack",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.secondaryText,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    )
                }
            }
        }

        val reduced = rememberReducedMotion()
        AnimatedContent(
            targetState = activePack,
            contentKey = { it.packId },
            transitionSpec = {
                if (reduced) {
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                } else {
                    (fadeIn(tween(170, easing = ChatMotion.EaseOutQuint)) +
                        scaleIn(initialScale = 0.97f, animationSpec = tween(190, easing = ChatMotion.EaseOutQuint)))
                        .togetherWith(fadeOut(tween(110)))
                }
            },
            label = "sticker_pack_grid",
            modifier = Modifier.weight(1f),
        ) { currentPack ->
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (currentPack.isCustom) {
                    item(key = "add_tile_${currentPack.packId}") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = palette.accentSoft,
                            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .tactileClickable(
                                    onClick = { launchAddStickerFor(currentPack.packId, currentPack.displayName) },
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.88f,
                                ),
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Bold.Plus,
                                    contentDescription = "Add image sticker",
                                    tint = palette.accentContent,
                                    modifier = Modifier.size(26.dp),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Add",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accentContent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                items(
                    items = currentPack.stickers,
                    key = { it.shortcode },
                ) { sticker ->
                    val imageModel = remember(sticker.mxcUri, currentPack.isCustom) {
                        if (!currentPack.isCustom) {
                            null
                        } else if (sticker.mxcUri.startsWith("mxc://")) {
                            MatrixMediaRequest(
                                mxcUri = sticker.mxcUri,
                                isThumbnail = false,
                            )
                        } else if (sticker.mxcUri.startsWith("file://") || sticker.mxcUri.startsWith("content://")) {
                            sticker.mxcUri
                        } else {
                            null
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = palette.cardSurface,
                        border = BorderStroke(1.dp, palette.cardBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .tactileClickable(
                                onClick = { onSelectSticker(sticker, currentPack.displayName) },
                                onLongClick = if (currentPack.isCustom) {
                                    { stickerToDelete = currentPack.packId to sticker }
                                } else {
                                    null
                                },
                                feedback = TactileFeedback.Confirm,
                                pressedScale = 0.88f,
                            ),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val isLottie = sticker.mimeType.equals("application/x-tgsticker", ignoreCase = true) ||
                                sticker.mimeType.equals("application/lottie+json", ignoreCase = true)
                            if (isLottie && imageModel is MatrixMediaRequest && resolveLottieStickerJson != null) {
                                LottieStickerView(
                                    request = imageModel,
                                    fallbackEmoji = sticker.emoji,
                                    resolveLottieStickerJson = resolveLottieStickerJson,
                                    fallbackFontSize = 32.sp,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                            } else if (imageModel != null) {
                                AsyncImage(
                                    model = imageModel,
                                    contentDescription = sticker.label,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                            } else {
                                Text(text = sticker.emoji, fontSize = 32.sp)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = sticker.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    // Confirm custom sticker label & emoji after picking gallery photo
    pendingStickerUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingStickerUri = null },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "Add to $pendingTargetPackName",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val previewShape = when (pendingStickerShape) {
                        StickerShape.Original -> RoundedCornerShape(14.dp)
                        StickerShape.RoundedDieCut -> RoundedCornerShape(24.dp)
                        StickerShape.Circle -> CircleShape
                    }
                    val hasDieCutBorder = pendingStickerShape != StickerShape.Original
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(palette.subtleSurface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = previewShape,
                            color = if (hasDieCutBorder) Color.White else Color.Transparent,
                            modifier = Modifier.size(88.dp),
                        ) {
                            AsyncImage(
                                model = uri,
                                contentDescription = "Sticker preview",
                                contentScale = if (hasDieCutBorder) ContentScale.Crop else ContentScale.Fit,
                                modifier = Modifier
                                    .padding(if (hasDieCutBorder) 3.dp else 0.dp)
                                    .clip(previewShape),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StickerShape.entries.forEach { shapeOption ->
                            val selected = shapeOption == pendingStickerShape
                            Surface(
                                shape = CircleShape,
                                color = if (selected) palette.accent else palette.subtleSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .tactileClickable(
                                        onClick = { pendingStickerShape = shapeOption },
                                        pressedScale = 0.94f,
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = shapeOption.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) Color.White else palette.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = pendingStickerLabel,
                        onValueChange = { pendingStickerLabel = it },
                        label = { Text("Label") },
                        placeholder = { Text("e.g. Happy cat") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.cardBorder,
                            focusedLabelColor = palette.accentContent,
                            cursorColor = palette.accent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pendingStickerEmoji,
                        onValueChange = { pendingStickerEmoji = it.take(4) },
                        label = { Text("Trigger emoji") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.cardBorder,
                            focusedLabelColor = palette.accentContent,
                            cursorColor = palette.accent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddCustomSticker(
                            pendingTargetPackId,
                            pendingTargetPackName,
                            pendingStickerEmoji.ifBlank { "⭐" },
                            pendingStickerLabel.ifBlank { "Sticker" },
                            uri,
                            pendingStickerShape,
                        )
                        pendingStickerUri = null
                        selectedPackIdx = 0
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Save sticker", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingStickerUri = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }

    if (showNewPackDialog) {
        AlertDialog(
            onDismissRequest = { showNewPackDialog = false },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "New sticker pack",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newPackName,
                        onValueChange = { newPackName = it },
                        label = { Text("Pack name") },
                        placeholder = { Text("e.g. Reactions, Pets") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.cardBorder,
                            focusedLabelColor = palette.accentContent,
                            cursorColor = palette.accent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newPackEmoji,
                        onValueChange = { newPackEmoji = it.take(4) },
                        label = { Text("Icon emoji") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.cardBorder,
                            focusedLabelColor = palette.accentContent,
                            cursorColor = palette.accent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateCustomPack(newPackName.trim(), newPackEmoji.trim().ifEmpty { "✨" })
                        newPackName = ""
                        newPackEmoji = "✨"
                        showNewPackDialog = false
                        selectedPackIdx = 0
                    },
                    enabled = newPackName.isNotBlank(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Create pack", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showNewPackDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }

    stickerToDelete?.let { (packId, sticker) ->
        AlertDialog(
            onDismissRequest = { stickerToDelete = null },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "Remove sticker?",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Text(
                    text = "Remove \"${sticker.label}\" from this pack?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveCustomSticker(packId, sticker.shortcode)
                        stickerToDelete = null
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.destructive,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Remove", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { stickerToDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }
}
