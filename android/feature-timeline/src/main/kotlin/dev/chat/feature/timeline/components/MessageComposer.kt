package dev.chat.feature.timeline.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import com.adamglin.phosphoricons.bold.CaretLeft
import com.adamglin.phosphoricons.bold.CaretRight
import com.adamglin.phosphoricons.bold.CaretUp
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.Microphone
import com.adamglin.phosphoricons.fill.PaperPlaneTilt
import com.adamglin.phosphoricons.regular.Camera
import com.adamglin.phosphoricons.regular.ChartBar
import com.adamglin.phosphoricons.regular.FileText
import com.adamglin.phosphoricons.regular.Image
import com.adamglin.phosphoricons.regular.Keyboard
import com.adamglin.phosphoricons.regular.LockSimpleOpen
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.core.rust.model.StickerUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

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
    mentionSuggestions: ImmutableList<RoomMemberUi> = persistentListOf(),
    onSelectMention: (RoomMemberUi) -> Unit = {},
    stickerDrawerOpen: Boolean,
    onToggleStickerDrawer: () -> Unit,
    onComposerFocused: () -> Unit = {},
    focusRequester: FocusRequester = remember { FocusRequester() },
    hasAudioPermission: Boolean = true,
    isRecording: Boolean,
    isRecordingLocked: Boolean = false,
    recordingSeconds: Int,
    recordingAmplitude: Float = 0f,
    onRequestAudioPermission: () -> Unit = {},
    onStartRecording: () -> Boolean,
    onLockRecording: () -> Unit = {},
    onCancelRecording: () -> Unit,
    onSendHoldRecording: () -> Unit = {},
    onSendRecording: () -> Unit,
    onSendText: () -> Unit,
    onPickMedia: () -> Unit,
    onTakePhoto: () -> Unit = {},
    onRecordVideo: () -> Unit = {},
    onRecordVideoNote: () -> Unit = {},
    onPickFile: () -> Unit = {},
    onCreatePoll: (() -> Unit)? = null,
    showStickerToggle: Boolean = true,
    showVoiceAction: Boolean = true,
    placeholderText: String = "Message",
    pollOnlyAttach: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val view = LocalView.current
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var showAttachMenu by remember { mutableStateOf(false) }
    val latestDraft by rememberUpdatedState(draft)
    val latestOnDraftChange by rememberUpdatedState(onDraftChange)
    val latestOnComposerFocused by rememberUpdatedState(onComposerFocused)
    val latestHasAudioPermission by rememberUpdatedState(hasAudioPermission)
    val latestIsRecordingLocked by rememberUpdatedState(isRecordingLocked)
    val latestOnRequestAudioPermission by rememberUpdatedState(onRequestAudioPermission)
    val latestOnStartRecording by rememberUpdatedState(onStartRecording)
    val latestOnLockRecording by rememberUpdatedState(onLockRecording)
    val latestOnCancelRecording by rememberUpdatedState(onCancelRecording)
    val latestOnSendHoldRecording by rememberUpdatedState(onSendHoldRecording)

    val cancelThresholdPx = with(density) { 80.dp.toPx() }
    val lockThresholdPx = with(density) { 64.dp.toPx() }
    val holdCancelDragPx = remember { mutableFloatStateOf(0f) }
    val holdLockDragPx = remember { mutableFloatStateOf(0f) }
    val lockArmed by remember(lockThresholdPx) {
        derivedStateOf { holdLockDragPx.floatValue >= lockThresholdPx * 0.72f }
    }
    val cancelArmed by remember(cancelThresholdPx) {
        derivedStateOf { holdCancelDragPx.floatValue >= cancelThresholdPx * 0.72f }
    }
    LaunchedEffect(isRecording, isRecordingLocked) {
        if (!isRecording || isRecordingLocked) {
            holdCancelDragPx.floatValue = 0f
            holdLockDragPx.floatValue = 0f
        }
    }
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
    val hasTextSelection by remember(draftState) {
        derivedStateOf { !draftState.selection.collapsed && draftState.text.isNotEmpty() }
    }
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
        // Group @mention Autocomplete Bar (hidden while recording)
        AnimatedVisibility(
            visible = !isRecording && mentionSuggestions.isNotEmpty(),
            enter = stripEnter,
            exit = stripExit,
        ) {
            MentionAutocompleteBar(
                members = mentionSuggestions,
                onSelect = onSelectMention,
            )
        }

        // Contextual Markdown & Spoiler Format Bar (appears when text is selected in composer)
        AnimatedVisibility(
            visible = !isRecording && hasTextSelection && mentionSuggestions.isEmpty(),
            enter = stripEnter,
            exit = stripExit,
        ) {
            MarkdownFormatBar(
                onFormat = { style ->
                    val currentText = draftState.text.toString()
                    val sel = draftState.selection
                    val result = MarkdownFormatter.toggleWrap(
                        text = currentText,
                        rawStart = sel.start,
                        rawEnd = sel.end,
                        delimiter = style.delimiter,
                    )
                    draftState.edit {
                        replace(0, length, result.text)
                        selection = TextRange(result.selectionStart, result.selectionEnd)
                    }
                    latestOnDraftChange(result.text)
                },
            )
        }

        // Emoji -> Sticker Auto-Suggest Strip (hidden while recording so floating lock pill stays unobstructed)
        AnimatedVisibility(
            visible = !isRecording && suggestedStickers.isNotEmpty(),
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
            visible = !isRecording && editingPreview != null,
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
            visible = !isRecording && replyTarget != null,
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

        // Clean Tonal Pill Composer (pixel-centered text, icons, hold-to-record + slide lock/cancel)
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
            // Floating Slide-Up-to-Lock Pill anchored above the right mic button during hold recording
            androidx.compose.animation.AnimatedVisibility(
                visible = isRecording && !isRecordingLocked,
                enter = if (reduced) {
                    fadeIn(tween(1))
                } else {
                    fadeIn(tween(140)) + slideInVertically(tween(180, easing = ChatMotion.EaseOutQuint)) { it / 2 }
                },
                exit = if (reduced) {
                    fadeOut(tween(1))
                } else {
                    fadeOut(tween(120)) + scaleOut(targetScale = 0.85f)
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 5.dp)
                    .offset(y = (-64).dp)
                    .zIndex(2f),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (lockArmed) palette.accent else palette.cardSurface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (lockArmed) palette.accent else palette.cardBorder,
                    ),
                    shadowElevation = 4.dp,
                    modifier = Modifier.graphicsLayer {
                        val dragY = holdLockDragPx.floatValue
                        val p = (dragY / lockThresholdPx).coerceIn(0f, 1f)
                        translationY = if (reduced) 0f else -dragY * 0.42f
                        val s = if (reduced) 1f else 1f + 0.1f * p
                        scaleX = s
                        scaleY = s
                    },
                ) {
                    Column(
                        modifier = Modifier
                            .width(42.dp)
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = if (lockArmed) {
                                PhosphorIcons.Fill.Lock
                            } else {
                                PhosphorIcons.Regular.LockSimpleOpen
                            },
                            contentDescription = "Slide up to lock recording",
                            tint = if (lockArmed) Color.White else palette.accentContent,
                            modifier = Modifier.size(18.dp),
                        )
                        Icon(
                            imageVector = PhosphorIcons.Bold.CaretUp,
                            contentDescription = null,
                            tint = if (lockArmed) {
                                Color.White.copy(alpha = 0.85f)
                            } else {
                                palette.secondaryText.copy(alpha = 0.7f)
                            },
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }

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
                        if (isRecordingLocked) {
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
                        } else {
                            Spacer(Modifier.width(14.dp))
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RecordingPulseDot(
                                color = palette.accent,
                                amplitude = recordingAmplitude,
                                reducedMotion = reduced,
                            )
                            Spacer(Modifier.width(10.dp))
                            val minutes = recordingSeconds / 60
                            val seconds = (recordingSeconds % 60).toString().padStart(2, '0')
                            Text(
                                text = "$minutes:$seconds",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.width(12.dp))
                            if (isRecordingLocked) {
                                Text(
                                    text = "Recording locked",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                val hintColor = if (cancelArmed) {
                                    palette.destructive
                                } else {
                                    palette.secondaryText
                                }
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .graphicsLayer {
                                            val dragX = holdCancelDragPx.floatValue
                                            val p = (dragX / cancelThresholdPx).coerceIn(0f, 1f)
                                            val shift = if (reduced) 0f else dragX * 0.5f
                                            translationX = if (isRtl) shift else -shift
                                            alpha = (1f - p * 0.35f).coerceIn(0.45f, 1f)
                                        },
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (isRtl) {
                                            PhosphorIcons.Bold.CaretRight
                                        } else {
                                            PhosphorIcons.Bold.CaretLeft
                                        },
                                        contentDescription = null,
                                        tint = hintColor,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (cancelArmed) "Release to cancel" else "Slide to cancel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = hintColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                            }
                        }
                    } else {
                        if (showStickerToggle) {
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
                        } else {
                            Spacer(Modifier.width(14.dp))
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
                                            text = placeholderText,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = palette.secondaryText,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        AnimatedVisibility(
                            visible = !hasDraft && (!pollOnlyAttach || onCreatePoll != null),
                            enter = if (reduced) fadeIn(tween(1)) else fadeIn() + scaleIn(initialScale = 0.75f),
                            exit = if (reduced) fadeOut(tween(1)) else fadeOut() + scaleOut(targetScale = 0.75f),
                        ) {
                            if (pollOnlyAttach && onCreatePoll != null) {
                                IconButton(
                                    onClick = onCreatePoll,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Regular.ChartBar,
                                        contentDescription = "Create poll",
                                        tint = palette.secondaryText,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            } else {
                                Box {
                                    IconButton(
                                        onClick = { showAttachMenu = true },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = PhosphorIcons.Regular.Paperclip,
                                            contentDescription = "Attach photo, video, file, or poll",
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
                                            text = { Text("Video note") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = PhosphorIcons.Regular.VideoCamera,
                                                    contentDescription = null,
                                                    tint = palette.accentContent,
                                                    modifier = Modifier.size(19.dp),
                                                )
                                            },
                                            onClick = {
                                                showAttachMenu = false
                                                onRecordVideoNote()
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
                                        if (onCreatePoll != null) {
                                            DropdownMenuItem(
                                                text = { Text("Poll") },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = PhosphorIcons.Regular.ChartBar,
                                                        contentDescription = null,
                                                        tint = palette.accentContent,
                                                        modifier = Modifier.size(19.dp),
                                                    )
                                                },
                                                onClick = {
                                                    showAttachMenu = false
                                                    onCreatePoll()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Persistent right action slot: keeps Hold-to-Record pointerInput mounted across
                    // idle -> recording transitions so slide-to-cancel & slide-up-to-lock never break.
                    val showSendButton = (isRecording && isRecordingLocked) || (hasDraft && !isRecording) || !showVoiceAction
                    if (showSendButton) {
                        val isVoiceSend = isRecording && isRecordingLocked
                        val sendEnabled = isVoiceSend || hasDraft
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .tactileClickable(
                                    enabled = sendEnabled,
                                    onClick = if (isVoiceSend) onSendRecording else onSendText,
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.88f,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .then(
                                        if (sendEnabled) {
                                            Modifier.coralGlow(CircleShape, strength = 0.78f, radius = 12.dp)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clip(CircleShape)
                                    .background(if (sendEnabled) palette.accent else palette.subtleSurface),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Fill.PaperPlaneTilt,
                                    contentDescription = if (isVoiceSend) "Send voice note" else "Send",
                                    tint = if (sendEnabled) Color.White else palette.secondaryText.copy(alpha = 0.55f),
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    } else {
                        val micScale by animateFloatAsState(
                            targetValue = if (isRecording && !reduced) 1.04f else 1f,
                            animationSpec = spring(dampingRatio = 0.68f, stiffness = 560f),
                            label = "voice_mic_scale",
                        )
                        val ampHaloScale by animateFloatAsState(
                            targetValue = if (isRecording && !reduced) {
                                1.02f + recordingAmplitude * 0.18f
                            } else {
                                1f
                            },
                            animationSpec = tween(90),
                            label = "voice_amp_halo",
                        )
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    role = Role.Button
                                    contentDescription = if (isRecording) {
                                        "Recording voice note. Slide to cancel or slide up to lock"
                                    } else {
                                        "Hold to record voice note"
                                    }
                                    onClick(label = "Record voice note") {
                                        if (latestHasAudioPermission) {
                                            if (latestOnStartRecording()) {
                                                latestOnLockRecording()
                                            }
                                        } else {
                                            latestOnRequestAudioPermission()
                                        }
                                        true
                                    }
                                }
                                .pointerInput(isRtl, cancelThresholdPx, lockThresholdPx) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (!latestHasAudioPermission) {
                                            val up = waitForUpOrCancellation()
                                            if (up != null) {
                                                latestOnRequestAudioPermission()
                                            }
                                            return@awaitEachGesture
                                        }

                                        val started = latestOnStartRecording()
                                        if (!started) return@awaitEachGesture
                                        down.consume()
                                        ChatHaptics.confirm(view)

                                        val pointerId = down.id
                                        val startPos = down.position
                                        var completedNormally = false
                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == pointerId }
                                                    ?: break
                                                if (!change.pressed) {
                                                    completedNormally = true
                                                    holdCancelDragPx.floatValue = 0f
                                                    holdLockDragPx.floatValue = 0f
                                                    if (change.isConsumed) {
                                                        latestOnCancelRecording()
                                                    } else {
                                                        latestOnSendHoldRecording()
                                                    }
                                                    break
                                                }
                                                if (change.isConsumed) {
                                                    completedNormally = true
                                                    holdCancelDragPx.floatValue = 0f
                                                    holdLockDragPx.floatValue = 0f
                                                    latestOnCancelRecording()
                                                    break
                                                }
                                                change.consume()
                                                val dx = change.position.x - startPos.x
                                                val dy = change.position.y - startPos.y
                                                val cancelDelta = (if (isRtl) dx else -dx).coerceAtLeast(0f)
                                                val lockDelta = (-dy).coerceAtLeast(0f)
                                                holdCancelDragPx.floatValue =
                                                    cancelDelta.coerceAtMost(cancelThresholdPx * 1.1f)
                                                holdLockDragPx.floatValue =
                                                    lockDelta.coerceAtMost(lockThresholdPx * 1.1f)

                                                if (cancelDelta >= cancelThresholdPx) {
                                                    completedNormally = true
                                                    holdCancelDragPx.floatValue = 0f
                                                    holdLockDragPx.floatValue = 0f
                                                    ChatHaptics.tap(view)
                                                    latestOnCancelRecording()
                                                    // Wait for finger lift so this touch doesn't start a second gesture
                                                    while (true) {
                                                        val drain = awaitPointerEvent()
                                                        val c = drain.changes.firstOrNull { it.id == pointerId }
                                                        if (c == null || !c.pressed) break
                                                    }
                                                    break
                                                }

                                                if (lockDelta >= lockThresholdPx) {
                                                    completedNormally = true
                                                    holdCancelDragPx.floatValue = 0f
                                                    holdLockDragPx.floatValue = 0f
                                                    ChatHaptics.confirm(view)
                                                    latestOnLockRecording()
                                                    break
                                                }
                                            }
                                        } finally {
                                            holdCancelDragPx.floatValue = 0f
                                            holdLockDragPx.floatValue = 0f
                                            if (!completedNormally && !latestIsRecordingLocked) {
                                                latestOnCancelRecording()
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isRecording) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .graphicsLayer {
                                            scaleX = ampHaloScale
                                            scaleY = ampHaloScale
                                            alpha = 0.24f + recordingAmplitude * 0.24f
                                        }
                                        .clip(CircleShape)
                                        .background(palette.accent),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(if (isRecording) 34.dp else 42.dp)
                                    .graphicsLayer {
                                        scaleX = micScale
                                        scaleY = micScale
                                    }
                                    .clip(CircleShape)
                                    .background(if (isRecording) palette.accent else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Fill.Microphone,
                                    contentDescription = null,
                                    tint = if (isRecording) Color.White else palette.secondaryText,
                                    modifier = Modifier.size(if (isRecording) 20.dp else 21.dp),
                                )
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
    amplitude: Float,
    reducedMotion: Boolean,
) {
    val progressState = if (reducedMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "recording_pulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1050, easing = ChatMotion.EaseOutQuint),
                repeatMode = RepeatMode.Restart,
            ),
            label = "recording_pulse_progress",
        )
    }
    Box(
        modifier = Modifier.size(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (progressState != null) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        val progress = progressState.value
                        val haloScale = 1f + (0.85f + amplitude * 0.65f) * progress
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = ((1f - progress) * (0.36f + amplitude * 0.24f)).coerceIn(0f, 1f)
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
