package dev.chat.feature.timeline.components

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.bold.X
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileCard
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.GifSearchConfigUi
import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerShape

private val QuickTriggerEmojis = listOf("⭐", "😂", "❤️", "🔥", "👍", "🎉", "😎", "🙏")

/**
 * Single-sheet inline custom sticker studio: live photo cutout preview (`Original`, `Die-cut`,
 * `Circle`), quick emoji trigger chips, label input, and inline pack selector / creator.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerStudioSheet(
    imageUri: Uri,
    customPacks: List<StickerPackUi>,
    initialPackId: String,
    initialPackName: String,
    onSaveSticker: (packId: String, packName: String, emoji: String, label: String, uri: Uri, shape: StickerShape) -> Unit,
    onCreatePack: (displayName: String, iconEmoji: String) -> String,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    var selectedShape by remember { mutableStateOf(StickerShape.RoundedDieCut) }
    var selectedEmoji by remember { mutableStateOf("⭐") }
    var label by remember { mutableStateOf("") }
    var selectedPackId by remember(initialPackId) { mutableStateOf(initialPackId) }
    var selectedPackName by remember(initialPackName) { mutableStateOf(initialPackName) }
    var showNewPackRow by remember { mutableStateOf(false) }
    var newPackName by remember { mutableStateOf("") }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.cardBorder,
        focusedLabelColor = palette.accentContent,
        unfocusedLabelColor = palette.secondaryText,
        focusedContainerColor = palette.cardSurface,
        unfocusedContainerColor = palette.cardSurface,
        cursorColor = palette.accent,
    )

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
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "New sticker",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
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

            // Live Cutout Preview Card
            TactileCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val previewCorner by animateDpAsState(
                        targetValue = when (selectedShape) {
                            StickerShape.Original -> 16.dp
                            StickerShape.RoundedDieCut -> 26.dp
                            StickerShape.Circle -> 58.dp
                        },
                        animationSpec = chatMotionSpec(ChatMotion.ease(200)),
                        label = "sticker_preview_corner",
                    )
                    val hasDieCut = selectedShape != StickerShape.Original
                    val cutoutPadding by animateDpAsState(
                        targetValue = if (hasDieCut) 4.dp else 0.dp,
                        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                        label = "sticker_cutout_padding",
                    )
                    val cutoutFill by animateColorAsState(
                        targetValue = if (hasDieCut) Color.White else Color.Transparent,
                        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                        label = "sticker_cutout_fill",
                    )
                    val previewShape = RoundedCornerShape(previewCorner)
                    Box(
                        modifier = Modifier
                            .size(136.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(palette.subtleSurface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = previewShape,
                            color = cutoutFill,
                            modifier = Modifier.size(116.dp),
                        ) {
                            AsyncImage(
                                model = imageUri,
                                contentDescription = "Sticker preview",
                                contentScale = if (hasDieCut) ContentScale.Crop else ContentScale.Fit,
                                modifier = Modifier
                                    .padding(cutoutPadding)
                                    .clip(previewShape),
                            )
                        }
                    }

                    // Unified 48dp Shape Segmented Switcher
                    Surface(
                        shape = CircleShape,
                        color = palette.subtleSurface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectableGroup()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StickerShape.entries.forEach { shapeOption ->
                                val isSelected = shapeOption == selectedShape
                                val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                                val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                                val segBg by animateColorAsState(
                                    targetValue = if (isSelected) activeBg else Color.Transparent,
                                    animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                    label = "studio_shape_bg",
                                )
                                val segInk by animateColorAsState(
                                    targetValue = if (isSelected) activeInk else palette.secondaryText,
                                    animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                                    label = "studio_shape_ink",
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(segBg)
                                        .tactileClickable(
                                            onClick = { selectedShape = shapeOption },
                                            role = Role.Tab,
                                            pressedScale = 0.95f,
                                        )
                                        .semantics { selected = isSelected },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = shapeOption.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = segInk,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Quick Emoji Trigger Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Trigger emoji",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(start = 4.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickTriggerEmojis.forEach { emoji ->
                        val isSelected = selectedEmoji == emoji
                        val emojiBg by animateColorAsState(
                            targetValue = if (isSelected) palette.accentSoft else palette.cardSurface,
                            animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                            label = "studio_emoji_bg",
                        )
                        val emojiBorder by animateColorAsState(
                            targetValue = if (isSelected) palette.accent else palette.cardBorder.copy(alpha = 0.7f),
                            animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                            label = "studio_emoji_border",
                        )
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(emojiBg)
                                .tactileClickable(
                                    onClick = { selectedEmoji = emoji },
                                    role = Role.RadioButton,
                                    pressedScale = 0.88f,
                                )
                                .semantics {
                                    selected = isSelected
                                    contentDescription = "Trigger emoji $emoji"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                border = BorderStroke(
                                    width = if (isSelected) 1.25.dp else 0.75.dp,
                                    color = emojiBorder,
                                ),
                                modifier = Modifier.size(44.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = emoji,
                                        fontSize = 20.sp,
                                        modifier = Modifier.clearAndSetSemantics {},
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = label,
                onValueChange = { if (it.length <= 40) label = it },
                label = { Text("Sticker label (optional)") },
                placeholder = { Text("e.g. Happy cat") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            // Pack Selector Row + Inline Pack Creator
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Save to pack",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(start = 4.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val packChoices = remember(customPacks) {
                        if (customPacks.isEmpty()) {
                            listOf("my_stickers" to "My Stickers")
                        } else {
                            customPacks.map { it.packId to it.displayName }
                        }
                    }
                    Row(
                        modifier = Modifier.selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        packChoices.forEach { (id, name) ->
                            val isSelected = selectedPackId == id
                            val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                            val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                            val chipBg by animateColorAsState(
                                targetValue = if (isSelected) activeBg else palette.subtleSurface.copy(alpha = 0.85f),
                                animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                                label = "studio_pack_bg",
                            )
                            val chipInk by animateColorAsState(
                                targetValue = if (isSelected) activeInk else palette.secondaryText,
                                animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                                label = "studio_pack_ink",
                            )
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .tactileClickable(
                                        onClick = {
                                            selectedPackId = id
                                            selectedPackName = name
                                        },
                                        role = Role.RadioButton,
                                        pressedScale = 0.94f,
                                    )
                                    .semantics { selected = isSelected },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(chipBg)
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = chipInk,
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .tactileClickable(
                                onClick = { showNewPackRow = !showNewPackRow },
                                role = Role.Button,
                                pressedScale = 0.94f,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = palette.accentSoft,
                            border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.3f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Bold.Plus,
                                    contentDescription = null,
                                    tint = palette.accentContent,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "New pack",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accentContent,
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showNewPackRow,
                    enter = if (reduced) {
                        fadeIn(tween(1))
                    } else {
                        expandVertically(tween(200, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(160))
                    },
                    exit = if (reduced) {
                        fadeOut(tween(1))
                    } else {
                        shrinkVertically(tween(150, easing = ChatMotion.EaseOutQuint)) + fadeOut(tween(120))
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = newPackName,
                            onValueChange = { if (it.length <= 32) newPackName = it },
                            placeholder = { Text("Pack name") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (newPackName.isNotBlank()) palette.accent else palette.subtleSurface,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .tactileClickable(
                                    enabled = newPackName.isNotBlank(),
                                    onClick = {
                                        val clean = newPackName.trim()
                                        if (clean.isNotEmpty()) {
                                            val createdId = onCreatePack(clean, selectedEmoji)
                                            selectedPackId = createdId
                                            selectedPackName = clean
                                            newPackName = ""
                                            showNewPackRow = false
                                        }
                                    },
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.94f,
                                ),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Create",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (newPackName.isNotBlank()) Color.White else palette.secondaryText,
                                )
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .coralGlow(CircleShape, strength = 0.72f, radius = 12.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .tactileClickable(
                        onClick = {
                            onSaveSticker(
                                selectedPackId,
                                selectedPackName,
                                selectedEmoji,
                                label.trim().ifEmpty { "Sticker" },
                                imageUri,
                                selectedShape,
                            )
                            onDismiss()
                        },
                        feedback = TactileFeedback.Confirm,
                        pressedScale = 0.96f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Save sticker",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }
    }
}

/**
 * Privacy-first opt-in sheet for configuring external GIF search (KLIPY, Tenor, or a self-hosted
 * HTTPS proxy). Disabled by default so zero third-party requests happen without explicit consent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GifSearchSetupSheet(
    config: GifSearchConfigUi,
    onSave: (enabled: Boolean, endpointUrl: String, apiKey: String, clearApiKey: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    var enabled by remember(config.enabled) { mutableStateOf(config.enabled) }
    var endpointUrl by remember(config.endpointUrl) { mutableStateOf(config.endpointUrl) }
    var clearSavedKey by remember(config) { mutableStateOf(false) }
    val apiKeyState = rememberTextFieldState()
    val endpointMatchesConfig = endpointUrl.trim().equals(config.endpointUrl.trim(), ignoreCase = true)
    val keepingSavedKey = config.hasApiKey && endpointMatchesConfig && !clearSavedKey

    val presets = remember {
        listOf(
            "KLIPY" to GifSearchConfigUi.DEFAULT_GIF_SEARCH_ENDPOINT,
            "Tenor" to GifSearchConfigUi.TENOR_V2_ENDPOINT,
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.cardBorder,
        focusedLabelColor = palette.accentContent,
        unfocusedLabelColor = palette.secondaryText,
        focusedContainerColor = palette.cardSurface,
        unfocusedContainerColor = palette.cardSurface,
        cursorColor = palette.accent,
    )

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
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Live GIF search",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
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

            TactileCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = enabled,
                            role = Role.Switch,
                            onValueChange = { enabled = it },
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Enable live GIF search",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Searches an external GIF catalog. Sent GIFs are downloaded and uploaded privately to your chat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = palette.accent,
                        ),
                    )
                }
            }

            AnimatedVisibility(
                visible = enabled,
                enter = if (reduced) {
                    fadeIn(tween(1))
                } else {
                    expandVertically(tween(200, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(160))
                },
                exit = if (reduced) {
                    fadeOut(tween(1))
                } else {
                    shrinkVertically(tween(150, easing = ChatMotion.EaseOutQuint)) + fadeOut(tween(120))
                },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presets.forEach { (label, url) ->
                            val isSelected = endpointUrl.trim().equals(url, ignoreCase = true)
                            val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                            val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                            Box(
                                modifier = Modifier
                                    .widthIn(min = 48.dp)
                                    .heightIn(min = 48.dp)
                                    .tactileClickable(
                                        onClick = { endpointUrl = url },
                                        role = Role.RadioButton,
                                        pressedScale = 0.94f,
                                    )
                                    .semantics { selected = isSelected },
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (isSelected) activeBg else palette.cardSurface,
                                    border = if (isSelected) null else BorderStroke(1.dp, palette.cardBorder),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isSelected) activeInk else palette.secondaryText,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = endpointUrl,
                        onValueChange = { endpointUrl = it },
                        label = { Text("Catalog or proxy URL") },
                        placeholder = { Text("https://api.klipy.com or https://mishmi.sh/api/gif") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedSecureTextField(
                        state = apiKeyState,
                        label = {
                            Text(
                                if (keepingSavedKey) {
                                    "API key (saved, leave blank to keep)"
                                } else {
                                    "API key (optional for proxy)"
                                },
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (keepingSavedKey) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(palette.destructiveSoft)
                                .tactileClickable(
                                    onClick = {
                                        clearSavedKey = true
                                        apiKeyState.setTextAndPlaceCursorAtEnd("")
                                    },
                                    feedback = TactileFeedback.Tap,
                                    pressedScale = 0.94f,
                                )
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Clear saved key",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = palette.destructive,
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .coralGlow(CircleShape, strength = 0.72f, radius = 12.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
                    .tactileClickable(
                        onClick = {
                            onSave(
                                enabled,
                                endpointUrl.trim(),
                                apiKeyState.text.toString().trim(),
                                clearSavedKey,
                            )
                            onDismiss()
                        },
                        feedback = TactileFeedback.Confirm,
                        pressedScale = 0.96f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Save",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }
    }
}
