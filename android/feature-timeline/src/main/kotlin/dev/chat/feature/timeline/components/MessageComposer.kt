package dev.chat.feature.timeline.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowBendUpLeft
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.Microphone
import com.adamglin.phosphoricons.fill.PaperPlaneTilt
import com.adamglin.phosphoricons.regular.Camera
import com.adamglin.phosphoricons.regular.FileText
import com.adamglin.phosphoricons.regular.Image
import com.adamglin.phosphoricons.regular.Keyboard
import com.adamglin.phosphoricons.regular.Paperclip
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.Smiley
import com.adamglin.phosphoricons.regular.Trash
import com.adamglin.phosphoricons.regular.VideoCamera
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.StickerUi

@Composable
fun MessageComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    replyTarget: ReplyPreviewUi?,
    onClearReply: () -> Unit,
    editingPreview: String?,
    onCancelEdit: () -> Unit,
    suggestedStickers: List<StickerUi>,
    onSelectSuggestedSticker: (StickerUi) -> Unit,
    stickerDrawerOpen: Boolean,
    onToggleStickerDrawer: () -> Unit,
    onComposerFocused: () -> Unit = {},
    focusRequester: FocusRequester = remember { FocusRequester() },
    isRecording: Boolean,
    recordingSeconds: Int,
    onStartRecording: () -> Unit,
    onCancelRecording: () -> Unit,
    onSendRecording: () -> Unit,
    onSendText: () -> Unit,
    onPickMedia: () -> Unit,
    onTakePhoto: () -> Unit = {},
    onRecordVideo: () -> Unit = {},
    onPickFile: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    var showAttachMenu by remember { mutableStateOf(false) }
    val latestDraft by rememberUpdatedState(draft)
    val latestOnDraftChange by rememberUpdatedState(onDraftChange)
    val latestOnComposerFocused by rememberUpdatedState(onComposerFocused)
    val draftState = rememberTextFieldState(initialText = draft)
    LaunchedEffect(draft) {
        if (draftState.text.toString() != draft) {
            draftState.setTextAndPlaceCursorAtEnd(draft)
        }
    }
    LaunchedEffect(draftState) {
        snapshotFlow { draftState.text.toString() }.collect { current ->
            if (current != latestDraft) latestOnDraftChange(current)
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    LaunchedEffect(isFocused) {
        if (isFocused) latestOnComposerFocused()
    }
    val hasDraft = draft.isNotBlank()
    val reduced = rememberReducedMotion()
    val stripEnter = remember(reduced) {
        if (reduced) {
            fadeIn(tween(1))
        } else {
            expandVertically(tween(200, easing = ChatMotion.EaseOutQuint)) +
                slideInVertically(tween(200, easing = ChatMotion.EaseOutQuint)) { it / 3 } +
                fadeIn(tween(170))
        }
    }
    val stripExit = remember(reduced) {
        if (reduced) {
            fadeOut(tween(1))
        } else {
            shrinkVertically(tween(150, easing = ChatMotion.EaseOutQuint)) +
                slideOutVertically(tween(150, easing = ChatMotion.EaseOutQuint)) { it / 3 } +
                fadeOut(tween(120))
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.canvasBackground),
    ) {
        // Emoji -> Sticker Auto-Suggest Strip
        AnimatedVisibility(
            visible = suggestedStickers.isNotEmpty(),
            enter = stripEnter,
            exit = stripExit,
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(
                    items = suggestedStickers,
                    key = { idx, st -> "${idx}_${st.stableKey}" },
                ) { _, sticker ->
                    val artModel = rememberAnimatedImageRequest(
                        data = stickerImageData(sticker),
                        reducedMotion = reduced,
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.cardSurface,
                        border = BorderStroke(1.dp, palette.cardBorder),
                    ) {
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .tactileClickable(
                                    onClick = { onSelectSuggestedSticker(sticker) },
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.88f,
                                )
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (artModel != null && !sticker.isLottieTgs) {
                                AsyncImage(
                                    model = artModel,
                                    contentDescription = sticker.label,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(34.dp),
                                )
                            } else {
                                Text(text = sticker.emoji, fontSize = 26.sp)
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = editingPreview != null,
            enter = stripEnter,
            exit = stripExit,
        ) {
            editingPreview?.let { originalText ->
                ContextPreviewPill(
                    icon = PhosphorIcons.Regular.PencilSimple,
                    title = "Editing message",
                    snippet = originalText,
                    onCancel = onCancelEdit,
                )
            }
        }

        AnimatedVisibility(
            visible = replyTarget != null,
            enter = stripEnter,
            exit = stripExit,
        ) {
            replyTarget?.let { reply ->
                ContextPreviewPill(
                    icon = PhosphorIcons.Bold.ArrowBendUpLeft,
                    title = "Reply to ${reply.senderName}",
                    snippet = reply.snippet,
                    onCancel = onClearReply,
                )
            }
        }

        // Clean Tonal Pill Composer (pixel-centered text, icons, and morphing send action)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (stickerDrawerOpen) {
                        Modifier
                    } else {
                        Modifier
                            .navigationBarsPadding()
                            .imePadding()
                    },
                )
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            FocusLiftWell(
                focused = isFocused || isRecording,
                shape = RoundedCornerShape(24.dp),
                restingColor = palette.subtleSurface,
                focusedColor = palette.cardSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isRecording) {
                        IconButton(
                            onClick = onCancelRecording,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = PhosphorIcons.Regular.Trash,
                                contentDescription = "Cancel recording",
                                tint = palette.destructive,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RecordingPulseDot(
                                color = palette.accent,
                                reducedMotion = reduced,
                            )
                            Spacer(Modifier.width(10.dp))
                            val minutes = recordingSeconds / 60
                            val seconds = (recordingSeconds % 60).toString().padStart(2, '0')
                            Text(
                                text = "Recording · $minutes:$seconds",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .tactileClickable(
                                    onClick = onSendRecording,
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.88f,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .coralGlow(CircleShape, strength = 0.75f, radius = 12.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Fill.PaperPlaneTilt,
                                    contentDescription = "Send voice note",
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = onToggleStickerDrawer,
                            modifier = Modifier.size(48.dp),
                        ) {
                            AnimatedContent(
                                targetState = stickerDrawerOpen,
                                transitionSpec = {
                                    if (reduced) {
                                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                    } else {
                                        (scaleIn(initialScale = 0.78f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(150)))
                                            .togetherWith(scaleOut(targetScale = 0.78f, animationSpec = tween(110)) + fadeOut(tween(110)))
                                    }
                                },
                                label = "composer_sticker_toggle_icon",
                            ) { drawerOpen ->
                                Icon(
                                    imageVector = if (drawerOpen) {
                                        PhosphorIcons.Regular.Keyboard
                                    } else {
                                        PhosphorIcons.Regular.Smiley
                                    },
                                    contentDescription = if (drawerOpen) "Show keyboard" else "Stickers and GIFs",
                                    tint = if (drawerOpen) palette.accentContent else palette.secondaryText,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }

                        BasicTextField(
                            state = draftState,
                            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                            interactionSource = interactionSource,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            decorator = { innerTextField ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (draft.isEmpty()) {
                                        Text(
                                            text = "Message",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = palette.secondaryText,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        AnimatedVisibility(
                            visible = !hasDraft,
                            enter = if (reduced) fadeIn(tween(1)) else fadeIn() + scaleIn(initialScale = 0.75f),
                            exit = if (reduced) fadeOut(tween(1)) else fadeOut() + scaleOut(targetScale = 0.75f),
                        ) {
                            Box {
                                IconButton(
                                    onClick = { showAttachMenu = true },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Regular.Paperclip,
                                        contentDescription = "Attach photo, video, or file",
                                        tint = palette.secondaryText,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showAttachMenu,
                                    onDismissRequest = { showAttachMenu = false },
                                    containerColor = palette.cardSurface,
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Take photo") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = PhosphorIcons.Regular.Camera,
                                                contentDescription = null,
                                                tint = palette.accentContent,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            onTakePhoto()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Record video") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = PhosphorIcons.Regular.VideoCamera,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            onRecordVideo()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Photos & videos") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = PhosphorIcons.Regular.Image,
                                                contentDescription = null,
                                                tint = palette.accentContent,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            onPickMedia()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Document or file") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = PhosphorIcons.Regular.FileText,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            onPickFile()
                                        },
                                    )
                                }
                            }
                        }

                        // Morphing Mic <-> Glowing Persimmon PaperPlane Send action
                        AnimatedContent(
                            targetState = hasDraft,
                            transitionSpec = {
                                if (reduced) {
                                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                } else {
                                    (scaleIn(
                                        initialScale = 0.65f,
                                        animationSpec = spring(dampingRatio = 0.7f, stiffness = 580f),
                                    ) + fadeIn()) togetherWith (scaleOut(targetScale = 0.65f) + fadeOut())
                                }
                            },
                            label = "composer_action_morph",
                        ) { readyToSend ->
                            if (readyToSend) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .tactileClickable(
                                            onClick = onSendText,
                                            feedback = TactileFeedback.Confirm,
                                            pressedScale = 0.88f,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .coralGlow(CircleShape, strength = 0.78f, radius = 12.dp)
                                            .clip(CircleShape)
                                            .background(palette.accent),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = PhosphorIcons.Fill.PaperPlaneTilt,
                                            contentDescription = "Send",
                                            tint = Color.White,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                            } else {
                                IconButton(
                                    onClick = onStartRecording,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Fill.Microphone,
                                        contentDescription = "Record voice note",
                                        tint = palette.secondaryText,
                                        modifier = Modifier.size(21.dp),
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

@Composable
private fun ContextPreviewPill(
    icon: ImageVector,
    title: String,
    snippet: String,
    onCancel: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = palette.subtleSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = palette.accentContent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accentContent,
                )
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onCancel,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = PhosphorIcons.Bold.X,
                    contentDescription = "Cancel",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun RecordingPulseDot(
    color: Color,
    reducedMotion: Boolean,
) {
    val haloScale: Float
    val haloAlpha: Float
    if (reducedMotion) {
        haloScale = 1f
        haloAlpha = 0f
    } else {
        val transition = rememberInfiniteTransition(label = "recording_pulse")
        val progress by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1050, easing = ChatMotion.EaseOutQuint),
                repeatMode = RepeatMode.Restart,
            ),
            label = "recording_pulse_progress",
        )
        haloScale = 1f + 0.95f * progress
        haloAlpha = (1f - progress) * 0.42f
    }
    Box(
        modifier = Modifier.size(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (haloAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
    }
}
