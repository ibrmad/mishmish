package dev.chat.feature.timeline.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowBendUpLeft
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.Microphone
import com.adamglin.phosphoricons.fill.PaperPlaneTilt
import com.adamglin.phosphoricons.fill.VideoCamera
import com.adamglin.phosphoricons.regular.ChartBar
import com.adamglin.phosphoricons.regular.Keyboard
import com.adamglin.phosphoricons.regular.Paperclip
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.Smiley
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.core.rust.model.StickerUi
import dev.chrisbanes.haze.HazeState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

private data class IntegratedContextData(
    val isEdit: Boolean,
    val title: String,
    val snippet: String,
    val onCancel: () -> Unit,
)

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
    recordingWaveform: ImmutableList<Int> = persistentListOf(),
    recordingAmplitudeFlow: StateFlow<Float>? = null,
    recordingWaveformFlow: StateFlow<ImmutableList<Int>>? = null,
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
    hazeState: HazeState? = null,
    showStickerToggle: Boolean = true,
    showVoiceAction: Boolean = true,
    showVideoNoteQuickToggle: Boolean = false,
    placeholderText: String = "Message",
    pollOnlyAttach: Boolean = false,
    onCapsuleHeightChanged: ((Int) -> Unit)? = null,
    onFloatingOverlayActiveChanged: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val view = LocalView.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = rememberReducedMotion()

    var showAttachDeck by remember { mutableStateOf(false) }
    var isMultiLine by remember { mutableStateOf(false) }
    var captureMode by rememberSaveable { mutableStateOf(ComposerCaptureMode.Voice) }
    var modeHintText by remember { mutableStateOf<String?>(null) }
    var modeHintNonce by remember { mutableIntStateOf(0) }
    val effectiveCaptureMode = if (showVideoNoteQuickToggle) captureMode else ComposerCaptureMode.Voice
    val latestShowAttachDeck by rememberUpdatedState(showAttachDeck)

    BackHandler(enabled = showAttachDeck && !isRecording && !pollOnlyAttach) {
        showAttachDeck = false
    }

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
    val latestOnRecordVideoNote by rememberUpdatedState(onRecordVideoNote)
    val latestOnCapsuleHeightChanged by rememberUpdatedState(onCapsuleHeightChanged)
    val latestOnFloatingOverlayActiveChanged by rememberUpdatedState(onFloatingOverlayActiveChanged)
    val latestEffectiveCaptureMode by rememberUpdatedState(effectiveCaptureMode)
    val latestShowVideoNoteQuickToggle by rememberUpdatedState(showVideoNoteQuickToggle)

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
        if (draft.isEmpty()) {
            isMultiLine = false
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
        if (isFocused) {
            showAttachDeck = false
            latestOnComposerFocused()
        }
    }

    val hasDraft = draft.isNotBlank()
    LaunchedEffect(hasDraft, stickerDrawerOpen, isRecording) {
        if (hasDraft || stickerDrawerOpen || isRecording) {
            showAttachDeck = false
            modeHintText = null
        }
    }

    LaunchedEffect(modeHintNonce) {
        if (modeHintNonce > 0 && modeHintText != null) {
            delay(1_800L)
            modeHintText = null
        }
    }

    val hasTextSelection by remember(draftState) {
        derivedStateOf { !draftState.selection.collapsed && draftState.text.isNotEmpty() }
    }
    val hasFloatingOverlay = (!isRecording && showAttachDeck && !pollOnlyAttach) ||
        (!isRecording && !hasDraft && modeHintText != null) ||
        (!isRecording && suggestedStickers.isNotEmpty() && !showAttachDeck) ||
        (!isRecording && mentionSuggestions.isNotEmpty()) ||
        (!isRecording && hasTextSelection && mentionSuggestions.isEmpty())
    LaunchedEffect(hasFloatingOverlay) {
        latestOnFloatingOverlayActiveChanged?.invoke(hasFloatingOverlay)
    }

    val contextData = when {
        isRecording -> null
        editingPreview != null -> IntegratedContextData(
            isEdit = true,
            title = "Editing message",
            snippet = editingPreview,
            onCancel = onCancelEdit,
        )
        replyTarget != null -> IntegratedContextData(
            isEdit = false,
            title = "Reply to ${replyTarget.senderName}",
            snippet = replyTarget.snippet,
            onCancel = onClearReply,
        )
        else -> null
    }
    val hasIntegratedContext = contextData != null

    val capsuleCornerRadius by animateDpAsState(
        targetValue = ComposerMetrics.capsuleCornerRadiusDp(
            isExpandedShape = (isMultiLine && !isRecording) || hasIntegratedContext,
        ).dp,
        animationSpec = chatMotionSpec(ChatMotion.ease(200)),
        label = "composer_capsule_radius",
    )
    val capsuleShape = RoundedCornerShape(capsuleCornerRadius)

    val stripEnter = remember(reduced) {
        if (reduced) {
            fadeIn(tween(1))
        } else {
            expandVertically(tween(200, easing = ChatMotion.EaseOutQuint)) +
                slideInVertically(tween(200, easing = ChatMotion.EaseOutQuint)) { it / 3 } +
                fadeIn(tween(160))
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
    val deckTransformOrigin = TransformOrigin(if (isRtl) 0.15f else 0.85f, 1f)
    val deckEnter = remember(reduced, isRtl) {
        if (reduced) {
            fadeIn(tween(1))
        } else {
            scaleIn(
                initialScale = 0.92f,
                transformOrigin = deckTransformOrigin,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 480f),
            ) + slideInVertically(tween(180, easing = ChatMotion.EaseOutQuint)) { it / 4 } +
                fadeIn(tween(150))
        }
    }
    val deckExit = remember(reduced, isRtl) {
        if (reduced) {
            fadeOut(tween(1))
        } else {
            scaleOut(
                targetScale = 0.94f,
                transformOrigin = deckTransformOrigin,
                animationSpec = tween(130, easing = ChatMotion.EaseOutQuint),
            ) + fadeOut(tween(110))
        }
    }

    // Transparent floating root so the timeline scrolls continuously behind the glass capsule.
    Column(modifier = modifier.fillMaxWidth()) {
        // Floating @mention autocomplete card
        AnimatedVisibility(
            visible = !isRecording && mentionSuggestions.isNotEmpty(),
            enter = stripEnter,
            exit = stripExit,
        ) {
            MentionAutocompleteBar(
                members = mentionSuggestions,
                onSelect = onSelectMention,
                hazeState = hazeState,
            )
        }

        // Floating Markdown & Spoiler format pill
        AnimatedVisibility(
            visible = !isRecording && hasTextSelection && mentionSuggestions.isEmpty(),
            enter = stripEnter,
            exit = stripExit,
        ) {
            MarkdownFormatBar(
                hazeState = hazeState,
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

        // Floating emoji -> sticker suggestion chips
        AnimatedVisibility(
            visible = !isRecording && suggestedStickers.isNotEmpty() && !showAttachDeck,
            enter = stripEnter,
            exit = stripExit,
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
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
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .composerGlass(
                                hazeState = hazeState,
                                shape = RoundedCornerShape(18.dp),
                                focused = false,
                                animateRim = false,
                            )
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

        // Floating frosted-glass attachment deck
        AnimatedVisibility(
            visible = !isRecording && showAttachDeck && !pollOnlyAttach,
            enter = deckEnter,
            exit = deckExit,
        ) {
            ComposerAttachmentDeck(
                hazeState = hazeState,
                isOpen = showAttachDeck,
                onPickMedia = onPickMedia,
                onTakePhoto = onTakePhoto,
                onRecordVideo = onRecordVideo,
                onRecordVideoNote = onRecordVideoNote,
                onPickFile = onPickFile,
                onCreatePoll = onCreatePoll,
                onDismiss = { showAttachDeck = false },
            )
        }

        // Subtle auto-dismissing capture mode hint pill
        AnimatedVisibility(
            visible = !isRecording && !hasDraft && modeHintText != null && !showAttachDeck,
            enter = if (reduced) {
                fadeIn(tween(1))
            } else {
                fadeIn(tween(150)) + slideInVertically(tween(170, easing = ChatMotion.EaseOutQuint)) { it / 2 }
            },
            exit = if (reduced) {
                fadeOut(tween(1))
            } else {
                fadeOut(tween(130)) + slideOutVertically(tween(140)) { it / 3 }
            },
            modifier = Modifier
                .align(Alignment.End)
                .padding(end = 14.dp, bottom = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .composerGlass(
                        hazeState = hazeState,
                        shape = CircleShape,
                        focused = false,
                        animateRim = false,
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = modeHintText.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }

        // Bottom floating capsule anchor (excludes IME from nav bar inset to avoid double padding)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { size ->
                    latestOnCapsuleHeightChanged?.invoke(size.height)
                }
                .then(
                    if (stickerDrawerOpen) {
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    } else {
                        Modifier
                            .windowInsetsPadding(
                                WindowInsets.navigationBars
                                    .only(WindowInsetsSides.Bottom)
                                    .exclude(WindowInsets.ime),
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    },
                ),
        ) {
            // Floating frosted-glass slide-up-to-lock track above the right capture orb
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
                    .padding(end = 4.dp)
                    .offset(y = (-68).dp)
                    .zIndex(2f),
            ) {
                RecordingLockTrackPill(
                    hazeState = hazeState,
                    lockArmed = lockArmed,
                    holdLockDragPx = { holdLockDragPx.floatValue },
                    lockThresholdPx = lockThresholdPx,
                    reducedMotion = reduced,
                )
            }

            // Unified floating frosted-glass capsule
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .composerGlass(
                        hazeState = hazeState,
                        shape = capsuleShape,
                        focused = isFocused || showAttachDeck,
                        recording = isRecording,
                    )
                    .animateContentSize(
                        animationSpec = if (reduced) {
                            snap()
                        } else {
                            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 460f)
                        },
                    ),
            ) {
                // Integrated morphing Reply / Edit context header docked inside the capsule
                AnimatedVisibility(
                    visible = hasIntegratedContext,
                    enter = stripEnter,
                    exit = stripExit,
                ) {
                    contextData?.let { ctx ->
                        AnimatedContent(
                            targetState = ctx,
                            contentKey = { "${it.isEdit}:${it.title}:${it.snippet}" },
                            transitionSpec = {
                                if (reduced) {
                                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                } else {
                                    fadeIn(tween(150)) togetherWith fadeOut(tween(110))
                                }
                            },
                            label = "composer_context_header",
                        ) { activeCtx ->
                            IntegratedContextHeader(
                                icon = if (activeCtx.isEdit) {
                                    PhosphorIcons.Regular.PencilSimple
                                } else {
                                    PhosphorIcons.Bold.ArrowBendUpLeft
                                },
                                title = activeCtx.title,
                                snippet = activeCtx.snippet,
                                onCancel = activeCtx.onCancel,
                            )
                        }
                    }
                }

                // Main input / recording row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                    verticalAlignment = if (isMultiLine && !isRecording) {
                        Alignment.Bottom
                    } else {
                        Alignment.CenterVertically
                    },
                ) {
                    if (isRecording) {
                        val liveAmp = if (recordingAmplitudeFlow != null) {
                            recordingAmplitudeFlow.collectAsStateWithLifecycle().value
                        } else {
                            recordingAmplitude
                        }
                        val liveWave = if (recordingWaveformFlow != null) {
                            recordingWaveformFlow.collectAsStateWithLifecycle().value
                        } else {
                            recordingWaveform
                        }
                        ComposerRecordingBar(
                            isLocked = isRecordingLocked,
                            recordingSeconds = recordingSeconds,
                            recordingAmplitude = liveAmp,
                            recordingWaveform = liveWave,
                            cancelArmed = cancelArmed,
                            holdCancelDragPx = { holdCancelDragPx.floatValue },
                            cancelThresholdPx = cancelThresholdPx,
                            reducedMotion = reduced,
                            onCancelRecording = onCancelRecording,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        if (showStickerToggle) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .tactileClickable(
                                        onClick = {
                                            showAttachDeck = false
                                            onToggleStickerDrawer()
                                        },
                                        feedback = TactileFeedback.Tap,
                                        pressedScale = 0.88f,
                                    ),
                                contentAlignment = Alignment.Center,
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
                            onTextLayout = { getResult ->
                                val lines = getResult()?.lineCount ?: 1
                                isMultiLine = draftState.text.isNotEmpty() && lines > 1
                            },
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
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (draft.isEmpty()) {
                                        Text(
                                            text = placeholderText,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = palette.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        AnimatedVisibility(
                            visible = !hasDraft && (!pollOnlyAttach || onCreatePoll != null),
                            enter = if (reduced) {
                                fadeIn(tween(1))
                            } else {
                                fadeIn(tween(140)) + scaleIn(initialScale = 0.78f) + expandHorizontally(tween(160, easing = ChatMotion.EaseOutQuint))
                            },
                            exit = if (reduced) {
                                fadeOut(tween(1))
                            } else {
                                fadeOut(tween(110)) + scaleOut(targetScale = 0.78f) + shrinkHorizontally(tween(130, easing = ChatMotion.EaseOutQuint))
                            },
                        ) {
                            if (pollOnlyAttach && onCreatePoll != null) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .tactileClickable(
                                            onClick = onCreatePoll,
                                            feedback = TactileFeedback.Tap,
                                            pressedScale = 0.88f,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Regular.ChartBar,
                                        contentDescription = "Create poll",
                                        tint = palette.secondaryText,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .tactileClickable(
                                            onClick = {
                                                val opening = !showAttachDeck
                                                if (opening) {
                                                    focusManager.clearFocus(force = true)
                                                    keyboardController?.hide()
                                                }
                                                showAttachDeck = opening
                                            },
                                            feedback = TactileFeedback.Tap,
                                            pressedScale = 0.88f,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AnimatedContent(
                                        targetState = showAttachDeck,
                                        transitionSpec = {
                                            if (reduced) {
                                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                            } else {
                                                (scaleIn(initialScale = 0.72f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(140)))
                                                    .togetherWith(scaleOut(targetScale = 0.72f, animationSpec = tween(110)) + fadeOut(tween(100)))
                                            }
                                        },
                                        label = "composer_attach_toggle_icon",
                                    ) { deckOpen ->
                                        if (deckOpen) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(palette.accentSoft),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = PhosphorIcons.Bold.X,
                                                    contentDescription = "Close attachment options",
                                                    tint = palette.accentContent,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        } else {
                                            Icon(
                                                imageVector = PhosphorIcons.Regular.Paperclip,
                                                contentDescription = "Attach photo, video, file, or poll",
                                                tint = palette.secondaryText,
                                                modifier = Modifier.size(21.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Persistent right action slot: only morphs when showSendButton flips so the
                    // Hold-to-Record pointerInput remains mounted across idle -> recording transitions.
                    val showSendButton = (isRecording && isRecordingLocked) ||
                        (hasDraft && !isRecording) ||
                        !showVoiceAction
                    AnimatedContent(
                        targetState = showSendButton,
                        transitionSpec = {
                            val transform = if (reduced) {
                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                            } else {
                                (scaleIn(initialScale = 0.76f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(140)))
                                    .togetherWith(scaleOut(targetScale = 0.76f, animationSpec = tween(110)) + fadeOut(tween(100)))
                            }
                            transform.apply {
                                targetContentZIndex = if (targetState) 1f else 0f
                            } using SizeTransform(clip = false)
                        },
                        label = "composer_right_action_morph",
                    ) { renderSend ->
                        if (renderSend) {
                            val isVoiceSend = isRecording && isRecordingLocked
                            val sendEnabled = isVoiceSend || hasDraft
                            // Keep exiting Send button visually coral during its brief fade-out after submit
                            val visualSendEnabled = if (showVoiceAction) true else sendEnabled
                            val sendBg by animateColorAsState(
                                targetValue = if (visualSendEnabled) palette.accent else palette.subtleSurface,
                                animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                                label = "composer_send_bg",
                            )
                            val sendInk by animateColorAsState(
                                targetValue = if (visualSendEnabled) {
                                    Color.White
                                } else {
                                    palette.secondaryText.copy(alpha = 0.55f)
                                },
                                animationSpec = chatMotionSpec(ChatMotion.ease(160)),
                                label = "composer_send_ink",
                            )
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
                                        .size(40.dp)
                                        .then(
                                            if (visualSendEnabled) {
                                                Modifier.coralGlow(CircleShape, strength = 0.72f, radius = 12.dp)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clip(CircleShape)
                                        .background(sendBg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = PhosphorIcons.Fill.PaperPlaneTilt,
                                        contentDescription = if (isVoiceSend) "Send voice note" else "Send",
                                        tint = sendInk,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else {
                            val orbScaleState = animateFloatAsState(
                                targetValue = if (isRecording && !reduced) 1.05f else 1f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f),
                                label = "voice_orb_scale",
                            )
                            val activeOrbAmplitude = if (isRecording && recordingAmplitudeFlow != null) {
                                recordingAmplitudeFlow.collectAsStateWithLifecycle().value
                            } else {
                                recordingAmplitude
                            }
                            val ampHaloScaleState = animateFloatAsState(
                                targetValue = if (isRecording && !reduced) {
                                    1.04f + activeOrbAmplitude * 0.24f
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
                                        contentDescription = when {
                                            isRecording -> "Recording voice note. Slide to cancel or slide up to lock"
                                            effectiveCaptureMode == ComposerCaptureMode.VideoNote ->
                                                "Hold to record video note. Tap to switch to voice note"
                                            showVideoNoteQuickToggle ->
                                                "Hold to record voice note. Tap to switch to video note"
                                            else -> "Hold to record voice note"
                                        }
                                        onClick(
                                            label = if (effectiveCaptureMode == ComposerCaptureMode.VideoNote) {
                                                "Record video note"
                                            } else {
                                                "Record voice note"
                                            },
                                        ) {
                                            if (latestEffectiveCaptureMode == ComposerCaptureMode.VideoNote) {
                                                latestOnRecordVideoNote()
                                            } else if (latestHasAudioPermission) {
                                                if (latestOnStartRecording()) {
                                                    latestOnLockRecording()
                                                }
                                            } else {
                                                latestOnRequestAudioPermission()
                                            }
                                            true
                                        }
                                        if (showVideoNoteQuickToggle && !isRecording) {
                                            customActions = listOf(
                                                CustomAccessibilityAction(
                                                    if (effectiveCaptureMode == ComposerCaptureMode.Voice) {
                                                        "Switch to video note"
                                                    } else {
                                                        "Switch to voice note"
                                                    },
                                                ) {
                                                    val next = ComposerMetrics.toggleCaptureMode(captureMode)
                                                    captureMode = next
                                                    modeHintText = if (next == ComposerCaptureMode.VideoNote) {
                                                        "Hold for video note"
                                                    } else {
                                                        "Hold for voice note"
                                                    }
                                                    modeHintNonce++
                                                    true
                                                },
                                            )
                                        }
                                    }
                                    .pointerInput(isRtl, cancelThresholdPx, lockThresholdPx, showVideoNoteQuickToggle) {
                                        val touchSlop = viewConfiguration.touchSlop
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            val pointerId = down.id
                                            val startPos = down.position

                                            // If the attachment deck is open, dismiss it cleanly on tap without toggling/recording.
                                            if (latestShowAttachDeck) {
                                                showAttachDeck = false
                                                while (true) {
                                                    val drain = awaitPointerEvent()
                                                    val c = drain.changes.firstOrNull { it.id == pointerId }
                                                    if (c == null || !c.pressed) break
                                                }
                                                return@awaitEachGesture
                                            }

                                            // Distinguish short tap (toggle Voice/Video Note) vs full hold (record)
                                            var liftedEarly = false
                                            var abortedEarly = false
                                            val waitResult = withTimeoutOrNull(ComposerMetrics.HOLD_TO_RECORD_DELAY_MS) {
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                                    if (change == null || change.isConsumed) {
                                                        abortedEarly = true
                                                        break
                                                    }
                                                    if (!change.pressed) {
                                                        liftedEarly = true
                                                        break
                                                    }
                                                    val dx = change.position.x - startPos.x
                                                    val dy = change.position.y - startPos.y
                                                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                                                        abortedEarly = true
                                                        break
                                                    }
                                                }
                                            }
                                            if (abortedEarly) {
                                                while (true) {
                                                    val drain = awaitPointerEvent()
                                                    val c = drain.changes.firstOrNull { it.id == pointerId }
                                                    if (c == null || !c.pressed) break
                                                }
                                                return@awaitEachGesture
                                            }
                                            if (liftedEarly) {
                                                if (latestShowVideoNoteQuickToggle) {
                                                    val next = ComposerMetrics.toggleCaptureMode(latestEffectiveCaptureMode)
                                                    captureMode = next
                                                    ChatHaptics.tap(view)
                                                    modeHintText = if (next == ComposerCaptureMode.VideoNote) {
                                                        "Hold for video note"
                                                    } else {
                                                        "Hold for voice note"
                                                    }
                                                    modeHintNonce++
                                                }
                                                return@awaitEachGesture
                                            }

                                            // Only start capture when the full hold delay elapsed while still pressed
                                            if (waitResult != null) return@awaitEachGesture

                                            if (latestEffectiveCaptureMode == ComposerCaptureMode.VideoNote) {
                                                ChatHaptics.confirm(view)
                                                latestOnRecordVideoNote()
                                                while (true) {
                                                    val drain = awaitPointerEvent()
                                                    val c = drain.changes.firstOrNull { it.id == pointerId }
                                                    if (c == null || !c.pressed) break
                                                }
                                                return@awaitEachGesture
                                            }

                                            if (!latestHasAudioPermission) {
                                                latestOnRequestAudioPermission()
                                                while (true) {
                                                    val drain = awaitPointerEvent()
                                                    val c = drain.changes.firstOrNull { it.id == pointerId }
                                                    if (c == null || !c.pressed) break
                                                }
                                                return@awaitEachGesture
                                            }

                                            val started = latestOnStartRecording()
                                            if (!started) {
                                                while (true) {
                                                    val drain = awaitPointerEvent()
                                                    val c = drain.changes.firstOrNull { it.id == pointerId }
                                                    if (c == null || !c.pressed) break
                                                }
                                                return@awaitEachGesture
                                            }
                                            ChatHaptics.confirm(view)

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
                                                val halo = ampHaloScaleState.value
                                                scaleX = halo
                                                scaleY = halo
                                                alpha = if (reduced) 0.30f else 0.24f + activeOrbAmplitude * 0.24f
                                            }
                                            .clip(CircleShape)
                                            .background(palette.accent),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(if (isRecording) 36.dp else 40.dp)
                                        .graphicsLayer {
                                            val s = orbScaleState.value
                                            scaleX = s
                                            scaleY = s
                                        }
                                        .clip(CircleShape)
                                        .background(if (isRecording) palette.accent else Color.Transparent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AnimatedContent(
                                        targetState = if (isRecording) {
                                            ComposerCaptureMode.Voice
                                        } else {
                                            effectiveCaptureMode
                                        },
                                        transitionSpec = {
                                            if (reduced) {
                                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                            } else {
                                                (scaleIn(initialScale = 0.72f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(140)))
                                                    .togetherWith(scaleOut(targetScale = 0.72f, animationSpec = tween(110)) + fadeOut(tween(100)))
                                            }
                                        },
                                        label = "composer_capture_mode_icon",
                                    ) { mode ->
                                        Icon(
                                            imageVector = if (mode == ComposerCaptureMode.VideoNote) {
                                                PhosphorIcons.Fill.VideoCamera
                                            } else {
                                                PhosphorIcons.Fill.Microphone
                                            },
                                            contentDescription = null,
                                            tint = if (isRecording) {
                                                Color.White
                                            } else if (mode == ComposerCaptureMode.VideoNote) {
                                                palette.accentContent
                                            } else {
                                                palette.secondaryText
                                            },
                                            modifier = Modifier.size(if (isRecording) 19.dp else 21.dp),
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
}

@Composable
private fun IntegratedContextHeader(
    icon: ImageVector,
    title: String,
    snippet: String,
    onCancel: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = palette.accentContent,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accentContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .tactileClickable(
                        onClick = onCancel,
                        feedback = TactileFeedback.Tap,
                        pressedScale = 0.88f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PhosphorIcons.Bold.X,
                    contentDescription = "Cancel",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        HorizontalDivider(
            color = palette.divider.copy(alpha = 0.72f),
            thickness = 0.5.dp,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
    }
}
