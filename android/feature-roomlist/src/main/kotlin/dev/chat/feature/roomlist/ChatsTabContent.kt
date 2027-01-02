package dev.chat.feature.roomlist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.Checks
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.Bell
import com.adamglin.phosphoricons.fill.BellSlash
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PushPin
import com.adamglin.phosphoricons.regular.ChatCircleText
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import dev.chat.core.design.components.CapsuleTabOption
import dev.chat.core.design.components.ChatHaptics
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.LiquidCapsuleTabs
import dev.chat.core.design.components.SyncStatusBanner
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.TypingIndicatorLabel
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.FolderId
import dev.chat.core.rust.model.FolderTabUi
import dev.chat.core.rust.model.MessageSearchHitUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SyncStatusUi
import kotlin.math.abs
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun ChatsDestinationContent(
    folders: ImmutableList<FolderTabUi>,
    allRooms: ImmutableList<RoomSummaryUi>,
    typingByRoom: ImmutableMap<String, ImmutableList<String>>,
    draftsByRoom: ImmutableMap<String, String> = persistentMapOf(),
    syncStatus: SyncStatusUi,
    searchQuery: String,
    globalSearchHits: List<MessageSearchHitUi>,
    selectedRoomId: String? = null,
    showHeaderComposeButton: Boolean = true,
    onSearchQueryChange: (String) -> Unit,
    roomsForFolder: (FolderId, String) -> List<RoomSummaryUi>,
    onRetrySync: () -> Unit,
    onNewChat: () -> Unit,
    onRoomClick: (RoomSummaryUi) -> Unit,
    onSearchHitClick: (MessageSearchHitUi) -> Unit,
    onJoinActiveCall: (RoomSummaryUi) -> Unit,
    onStartVideoCall: (RoomSummaryUi) -> Unit = onJoinActiveCall,
    onTogglePin: (RoomSummaryUi) -> Unit = {},
    onToggleMute: (RoomSummaryUi) -> Unit = {},
    onMarkRead: (RoomSummaryUi) -> Unit = {},
) {
    val palette = LocalChatPalette.current
    val pagerState = rememberPagerState(pageCount = { folders.size.coerceAtLeast(1) })
    val scope = rememberCoroutineScope()
    LaunchedEffect(folders.size) {
        val maxPage = (folders.size - 1).coerceAtLeast(0)
        if (pagerState.currentPage > maxPage) {
            pagerState.scrollToPage(maxPage)
        }
    }
    var quickActionRoom by remember { mutableStateOf<RoomSummaryUi?>(null) }
    val activeCallRooms = remember(allRooms) { allRooms.filter { it.activeCallParticipants > 0 } }
    val capsuleOptions = remember(folders) {
        folders.map { CapsuleTabOption(it.title, it.unreadCount, id = it.id.toString()) }
    }
    var settledEmpty by remember { mutableStateOf(allRooms.isNotEmpty()) }
    LaunchedEffect(allRooms.isEmpty(), syncStatus) {
        if (allRooms.isNotEmpty()) {
            settledEmpty = true
        } else if (syncStatus is SyncStatusUi.Idle) {
            settledEmpty = false
            kotlinx.coroutines.delay(450L)
            settledEmpty = true
        } else {
            settledEmpty = true
        }
    }
    var activePageScrolled by remember { mutableStateOf(false) }
    val headerDividerAlpha = animateFloatAsState(
        targetValue = if (activePageScrolled) 0.72f else 0f,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "chats_header_divider_alpha",
    )
    val headerAddBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
    val headerAddInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // Editorial header cleanly locked to the 16dp horizontal grid
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Chats",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )

            if (showHeaderComposeButton) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = onNewChat,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(headerAddBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Bold.Plus,
                            contentDescription = "New chat",
                            tint = headerAddInk,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }

        // Live Sync Status Banner
        when (val s = syncStatus) {
            SyncStatusUi.Offline -> SyncStatusBanner(
                message = "Offline, reconnecting…",
                onRetry = onRetrySync,
            )

            is SyncStatusUi.Error -> SyncStatusBanner(
                message = "Connection paused: ${s.reason}",
                onRetry = onRetrySync,
            )

            SyncStatusUi.Idle, SyncStatusUi.Connected -> Unit
        }

        // Focus-Lifting Warm Search Well
        SearchPillField(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        // Airy Compact Filter Chips scrolling edge-to-edge without hard clipping
        val reduced = rememberReducedMotion()
        LiquidCapsuleTabs(
            options = capsuleOptions,
            selectedIndex = pagerState.currentPage,
            onSelect = { index ->
                scope.launch {
                    if (reduced) {
                        pagerState.scrollToPage(index)
                    } else {
                        pagerState.animateScrollToPage(index)
                    }
                }
            },
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.padding(top = 2.dp),
        )

        HorizontalDivider(
            color = palette.divider,
            thickness = 0.5.dp,
            modifier = Modifier.graphicsLayer { alpha = headerDividerAlpha.value },
        )

        // Full-Bleed Folder Pages (tabs switch smoothly via LiquidCapsuleTabs; rows own horizontal swipe actions)
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            key = { page -> folders.getOrNull(page)?.id?.toString() ?: page },
            modifier = Modifier.weight(1f),
        ) { page ->
            val folder = folders.getOrNull(page) ?: return@HorizontalPager
            val filteredRooms = remember(allRooms, folder.id, searchQuery) {
                roomsForFolder(folder.id, searchQuery)
            }
            val listState = rememberLazyListState()
            val isScrolled by remember(listState) {
                derivedStateOf {
                    listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 6
                }
            }
            LaunchedEffect(isScrolled, pagerState.currentPage, page) {
                if (pagerState.currentPage == page) {
                    activePageScrolled = isScrolled
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 112.dp),
            ) {
                if (activeCallRooms.isNotEmpty() && searchQuery.isBlank()) {
                    item(key = "active_call_banner", contentType = "active_call_banner") {
                        val callRoom = activeCallRooms.first()
                        ActiveCallHighlightBanner(
                            room = callRoom,
                            onJoin = { onJoinActiveCall(callRoom) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }

                if (filteredRooms.isEmpty() && globalSearchHits.isEmpty()) {
                    if (!settledEmpty && searchQuery.isBlank() && folder.id == FolderId.All) {
                        item(key = "loading_skeletons", contentType = "loading_skeletons") {
                            ChatListSkeletonRows(reducedMotion = reduced)
                        }
                    } else {
                        item(key = "empty_folder_${folder.id}", contentType = "empty_folder") {
                            EmptyChatsState(
                                isSearching = searchQuery.isNotBlank(),
                                isUnreadFolder = folder.id == FolderId.Unread,
                                onNewChat = onNewChat,
                                onClearSearch = { onSearchQueryChange("") },
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        items = filteredRooms,
                        key = { _, room -> room.roomId },
                        contentType = { _, _ -> "room_row" },
                    ) { index, room ->
                        Column(
                            modifier = if (reduced) {
                                Modifier.fillMaxWidth()
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = tween(180, easing = ChatMotion.EaseOutQuint),
                                        placementSpec = spring(dampingRatio = 0.86f, stiffness = 500f),
                                        fadeOutSpec = tween(140),
                                    )
                            },
                        ) {
                            SwipeableRoomRow(
                                roomId = room.roomId,
                                enabled = !room.isInvited,
                                rightActionLabel = when {
                                    room.unreadCount > 0 -> "Read"
                                    room.isPinned -> "Unpin"
                                    else -> "Pin"
                                },
                                rightActionIcon = if (room.unreadCount > 0) {
                                    PhosphorIcons.Bold.Checks
                                } else {
                                    PhosphorIcons.Fill.PushPin
                                },
                                rightActionColor = if (room.unreadCount > 0) {
                                    Color(0xFF27724E)
                                } else {
                                    palette.accent
                                },
                                leftActionLabel = if (room.isMuted) "Unmute" else "Mute",
                                leftActionIcon = if (room.isMuted) PhosphorIcons.Fill.Bell else PhosphorIcons.Fill.BellSlash,
                                leftActionColor = Color(0xFF9E5A10),
                                onSwipeRight = {
                                    if (room.unreadCount > 0) {
                                        onMarkRead(room)
                                    } else {
                                        onTogglePin(room)
                                    }
                                },
                                onSwipeLeft = { onToggleMute(room) },
                            ) {
                                RoomRowItem(
                                    room = room,
                                    isSelected = selectedRoomId != null && room.roomId == selectedRoomId,
                                    typingNames = typingByRoom[room.roomId]
                                        ?: kotlinx.collections.immutable.persistentListOf(),
                                    draft = draftsByRoom[room.roomId],
                                    onClick = { onRoomClick(room) },
                                    onLongPress = { if (!room.isInvited) quickActionRoom = room },
                                    onJoinCall = { onJoinActiveCall(room) },
                                )
                            }
                            if (index < filteredRooms.lastIndex) {
                                HorizontalDivider(
                                    color = palette.divider.copy(alpha = 0.72f),
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(start = 84.dp, end = 16.dp),
                                )
                            }
                        }
                    }

                    if (searchQuery.trim().length >= 2 && globalSearchHits.isNotEmpty()) {
                        item(key = "global_message_hits_header", contentType = "section_header") {
                            Text(
                                text = "Messages (${globalSearchHits.size})",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                color = palette.secondaryText,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp),
                            )
                        }
                        itemsIndexed(
                            items = globalSearchHits,
                            key = { idx, hit -> "hit_${idx}_${hit.roomId}_${hit.eventId}" },
                            contentType = { _, _ -> "search_hit" },
                        ) { idx, hit ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                MessageSearchHitRow(
                                    hit = hit,
                                    onClick = { onSearchHitClick(hit) },
                                )
                                if (idx < globalSearchHits.lastIndex) {
                                    HorizontalDivider(
                                        color = palette.divider.copy(alpha = 0.72f),
                                        thickness = 0.5.dp,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val actionTarget = quickActionRoom
    if (actionTarget != null) {
        RoomQuickActionsBottomSheet(
            room = actionTarget,
            onDismiss = { quickActionRoom = null },
            onTogglePin = {
                quickActionRoom = null
                onTogglePin(actionTarget)
            },
            onToggleMute = {
                quickActionRoom = null
                onToggleMute(actionTarget)
            },
            onMarkRead = {
                quickActionRoom = null
                onMarkRead(actionTarget)
            },
            onVoiceCall = {
                quickActionRoom = null
                onJoinActiveCall(actionTarget)
            },
            onVideoCall = {
                quickActionRoom = null
                onStartVideoCall(actionTarget)
            },
        )
    }
}

@Composable
private fun SearchPillField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val latestQuery by rememberUpdatedState(query)
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    val textFieldState = rememberTextFieldState(initialText = query)
    LaunchedEffect(query) {
        if (textFieldState.text.toString() != query) {
            textFieldState.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.collect { current ->
            if (current != latestQuery) latestOnQueryChange(current)
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    FocusLiftWell(
        focused = isFocused,
        shape = CircleShape,
        restingColor = palette.subtleSurface,
        focusedColor = palette.cardSurface,
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = PhosphorIcons.Regular.MagnifyingGlass,
                contentDescription = null,
                tint = if (isFocused) palette.accentContent else palette.secondaryText,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                state = textFieldState,
                lineLimits = TextFieldLineLimits.SingleLine,
                interactionSource = interactionSource,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.weight(1f),
                decorator = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Search people or messages",
                                style = MaterialTheme.typography.bodyMedium,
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
                visible = query.isNotEmpty(),
                enter = if (reduced) fadeIn(tween(1)) else fadeIn(tween(140)) + scaleIn(initialScale = 0.8f),
                exit = if (reduced) fadeOut(tween(1)) else fadeOut(tween(100)) + scaleOut(targetScale = 0.8f),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = { onQueryChange("") },
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Bold.X,
                        contentDescription = "Clear search",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveCallHighlightBanner(
    room: RoomSummaryUi,
    onJoin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.onlineSoft,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconMedallion(
                    icon = PhosphorIcons.Fill.Phone,
                    contentDescription = null,
                    tint = Color.White,
                    containerColor = palette.positiveFill,
                    visualSize = 40.dp,
                    iconSize = 18.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = room.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LivePulseDot(color = palette.onlineGreen)
                        Text(
                            text = "${room.activeCallParticipants} active · Live call",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = palette.onlineGreen,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(palette.positiveFill)
                    .tactileClickable(
                        onClick = onJoin,
                        feedback = TactileFeedback.Confirm,
                        pressedScale = 0.94f,
                    )
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Join",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun SwipeableRoomRow(
    roomId: String,
    enabled: Boolean,
    rightActionLabel: String,
    rightActionIcon: ImageVector,
    rightActionColor: Color,
    leftActionLabel: String,
    leftActionIcon: ImageVector,
    leftActionColor: Color,
    onSwipeRight: () -> Unit,
    onSwipeLeft: () -> Unit,
    content: @Composable () -> Unit,
) {
    val palette = LocalChatPalette.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()

    val maxDragPx = with(density) { 140.dp.toPx() }
    val thresholdPx = with(density) { 96.dp.toPx() }
    val offsetX = remember(roomId) { Animatable(0f) }
    var hapticFired by remember(roomId) { mutableStateOf(false) }

    val latestOnRight by rememberUpdatedState(onSwipeRight)
    val latestOnLeft by rememberUpdatedState(onSwipeLeft)
    val latestReduced by rememberUpdatedState(reduced)

    LaunchedEffect(enabled) {
        if (!enabled && offsetX.value != 0f) {
            offsetX.snapTo(0f)
        }
    }

    val showReveal by remember(roomId) { derivedStateOf { abs(offsetX.value) > 2f } }
    val isRight by remember(roomId) { derivedStateOf { offsetX.value > 0f } }
    val reached by remember(roomId, thresholdPx) { derivedStateOf { abs(offsetX.value) >= thresholdPx } }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (enabled) {
                    Modifier.pointerInput(roomId, enabled) {
                        detectHorizontalDragGestures(
                            onDragStart = { hapticFired = false },
                            onDragEnd = {
                                val finalOffset = offsetX.value
                                if (finalOffset >= thresholdPx) {
                                    latestOnRight()
                                } else if (finalOffset <= -thresholdPx) {
                                    latestOnLeft()
                                }
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    if (latestReduced) {
                                        offsetX.snapTo(0f)
                                    } else {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.82f,
                                                stiffness = 500f,
                                            ),
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    if (latestReduced) {
                                        offsetX.snapTo(0f)
                                    } else {
                                        offsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.84f,
                                                stiffness = 500f,
                                            ),
                                        )
                                    }
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val cur = offsetX.value
                                val damped = if (abs(cur) >= thresholdPx &&
                                    ((cur > 0f && dragAmount > 0f) || (cur < 0f && dragAmount < 0f))
                                ) {
                                    dragAmount * 0.30f
                                } else {
                                    dragAmount * 0.90f
                                }
                                val next = (cur + damped).coerceIn(-maxDragPx, maxDragPx)
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    offsetX.snapTo(next)
                                }
                                val crossedNow = abs(next) >= thresholdPx
                                if (crossedNow && !hapticFired) {
                                    hapticFired = true
                                    ChatHaptics.confirm(view)
                                } else if (!crossedNow && hapticFired) {
                                    hapticFired = false
                                }
                            },
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        if (showReveal) {
            val bgColor = if (isRight) rightActionColor else leftActionColor
            val icon = if (isRight) rightActionIcon else leftActionIcon
            val label = if (isRight) rightActionLabel else leftActionLabel
            val restingAlpha = if (palette.isDark) 0.22f else 0.14f
            val laneBg by animateColorAsState(
                targetValue = if (reached) bgColor else bgColor.copy(alpha = restingAlpha),
                animationSpec = tween(if (reduced) 1 else 140),
                label = "swipe_lane_bg",
            )
            val labelColor by animateColorAsState(
                targetValue = if (reached) Color.White else MaterialTheme.colorScheme.onSurface,
                animationSpec = tween(if (reduced) 1 else 140),
                label = "swipe_label_color",
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(laneBg),
                contentAlignment = if (isRight) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .widthIn(min = 84.dp, max = 128.dp)
                        .padding(horizontal = 12.dp)
                        .graphicsLayer {
                            val p = (abs(offsetX.value) / thresholdPx).coerceIn(0f, 1.1f)
                            val s = if (reduced) {
                                1f
                            } else if (p >= 1f) {
                                1.06f
                            } else {
                                0.88f + 0.12f * p
                            }
                            scaleX = s
                            scaleY = s
                            alpha = (p * 1.4f).coerceIn(0f, 1f)
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(
                                if (reached) Color.White.copy(alpha = 0.20f) else bgColor,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offsetX.value }
                .background(palette.canvasBackground),
        ) {
            content()
        }
    }
}

@Composable
private fun RoomRowItem(
    room: RoomSummaryUi,
    isSelected: Boolean = false,
    typingNames: ImmutableList<String> = kotlinx.collections.immutable.persistentListOf(),
    draft: String? = null,
    onClick: () -> Unit,
    onLongPress: () -> Unit = {},
    onJoinCall: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val avatarModel = remember(room.avatarMxc) { matrixAvatarRequest(room.avatarMxc) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.background(palette.accentSoft.copy(alpha = 0.55f))
                } else {
                    Modifier
                },
            )
            .tactileClickable(
                onClick = onClick,
                pressedScale = 0.985f,
                onLongClick = if (!room.isInvited) onLongPress else null,
            )
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TactileAvatar(
            seedKey = room.roomId,
            displayName = room.displayName,
            avatarModel = avatarModel,
            size = 54.dp,
        )

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = room.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (room.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = room.lastMessageTimeLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = if (room.unreadCount > 0 && !room.isMuted) {
                        palette.accentContent
                    } else {
                        palette.secondaryText
                    },
                )
            }

            Spacer(Modifier.height(3.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val cleanDraft = if (!room.isInvited) {
                    draft?.trim()?.replace('\n', ' ')?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                if (typingNames.isNotEmpty()) {
                    TypingIndicatorLabel(
                        typingNames = typingNames,
                        isDirect = room.isDirect,
                        modifier = Modifier.weight(1f),
                    )
                } else if (cleanDraft != null) {
                    val draftPreview = remember(cleanDraft, palette.accentContent, palette.secondaryText) {
                        buildAnnotatedString {
                            withStyle(
                                SpanStyle(
                                    color = palette.accentContent,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            ) {
                                append("Draft: ")
                            }
                            withStyle(SpanStyle(color = palette.secondaryText)) {
                                append(cleanDraft)
                            }
                        }
                    }
                    Text(
                        text = draftPreview,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        text = room.lastMessagePreview,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (room.unreadCount > 0) FontWeight.Medium else FontWeight.Normal,
                        color = if (room.unreadCount > 0) MaterialTheme.colorScheme.onSurface else palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (room.activeCallParticipants > 0) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 48.dp)
                            .tactileClickable(
                                onClick = onJoinCall,
                                pressedScale = 0.94f,
                            ),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Surface(
                            color = palette.onlineSoft,
                            shape = CircleShape,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Fill.Phone,
                                    contentDescription = "Join active call",
                                    tint = palette.onlineGreen,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = room.activeCallParticipants.toString(),
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = palette.onlineGreen,
                                )
                            }
                        }
                    }
                }

                if (room.isInvited) {
                    Surface(
                        color = palette.accentSoft,
                        shape = CircleShape,
                    ) {
                        Text(
                            text = "Invite",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.accentContent,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }

                if (room.isMuted && room.unreadCount == 0 && !room.isInvited) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.BellSlash,
                        contentDescription = "Muted",
                        tint = palette.secondaryText.copy(alpha = 0.72f),
                        modifier = Modifier.size(14.dp),
                    )
                }

                if (room.isPinned && room.unreadCount == 0 && !room.isInvited) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.PushPin,
                        contentDescription = "Pinned",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(14.dp),
                    )
                }

                if (room.unreadCount > 0) {
                    val badgeReduced = rememberReducedMotion()
                    val clampedTarget = room.unreadCount.coerceAtMost(100)
                    AnimatedContent(
                        targetState = clampedTarget,
                        transitionSpec = {
                            if (badgeReduced) {
                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                            } else {
                                val up = targetState > initialState
                                val dir = if (up) 1 else -1
                                (slideInVertically(tween(180, easing = ChatMotion.EaseOutQuint)) { dir * (it / 2) } +
                                    scaleIn(initialScale = 0.84f, animationSpec = tween(180, easing = ChatMotion.EaseOutQuint)) +
                                    fadeIn(tween(150))) togetherWith
                                    (slideOutVertically(tween(130, easing = ChatMotion.EaseOutQuint)) { -dir * (it / 2) } +
                                        fadeOut(tween(110)))
                            }
                        },
                        label = "unread_badge_count",
                    ) { count ->
                        val countText = if (count > 99) "99+" else count.toString()
                        Box(
                            modifier = Modifier
                                .widthIn(min = 24.dp)
                                .heightIn(min = 22.dp)
                                .clip(CircleShape)
                                .background(if (room.isMuted) palette.mutedBadge else palette.unreadBadge)
                                .clearAndSetSemantics { contentDescription = "$countText unread" }
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LivePulseDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val pulseState = if (reduced) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "live_call_pulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1400, easing = ChatMotion.EaseOutQuint),
                repeatMode = RepeatMode.Restart,
            ),
            label = "live_call_pulse_progress",
        )
    }
    Box(
        modifier = modifier.size(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (pulseState != null) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .graphicsLayer {
                        val p = pulseState.value
                        val s = 1f + p * 0.9f
                        scaleX = s
                        scaleY = s
                        alpha = ((1f - p) * 0.55f).coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
    }
}

@Composable
private fun ChatListSkeletonRows(reducedMotion: Boolean) {
    val palette = LocalChatPalette.current
    val pulseAlphaState = if (reducedMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "chats_skeleton_pulse")
        transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "chats_skeleton_alpha",
        )
    }
    val widths = remember { listOf(0.46f to 0.72f, 0.38f to 0.62f, 0.52f to 0.54f, 0.42f to 0.68f) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Loading conversations" }
            .graphicsLayer { alpha = pulseAlphaState?.value ?: 0.65f },
    ) {
        widths.forEachIndexed { idx, (titleFrac, previewFrac) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(palette.subtleSurface),
                )
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(titleFrac)
                            .height(14.dp)
                            .clip(CircleShape)
                            .background(palette.subtleSurface),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(previewFrac)
                            .height(11.dp)
                            .clip(CircleShape)
                            .background(palette.subtleSurface.copy(alpha = 0.75f)),
                    )
                }
            }
            if (idx < widths.lastIndex) {
                HorizontalDivider(
                    color = palette.divider.copy(alpha = 0.55f),
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(start = 84.dp, end = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyChatsState(
    isSearching: Boolean,
    isUnreadFolder: Boolean,
    onNewChat: () -> Unit,
    onClearSearch: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconMedallion(
            icon = if (isSearching) PhosphorIcons.Regular.MagnifyingGlass else PhosphorIcons.Regular.ChatCircleText,
            contentDescription = null,
            tint = palette.accentContent,
            containerColor = palette.accentSoft,
            visualSize = 56.dp,
            iconSize = 24.dp,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = when {
                isSearching -> "No matching conversations"
                isUnreadFolder -> "All caught up"
                else -> "No conversations yet"
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                isSearching -> "Try another name or clear your search."
                isUnreadFolder -> "No unread messages right now."
                else -> "Start a direct chat or create a group."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondaryText,
        )
        if (isSearching || !isUnreadFolder) {
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(if (isSearching) palette.subtleSurface else palette.accent)
                    .tactileClickable(
                        onClick = if (isSearching) onClearSearch else onNewChat,
                        feedback = TactileFeedback.Confirm,
                        pressedScale = 0.94f,
                    )
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isSearching) "Clear search" else "Start a chat",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSearching) MaterialTheme.colorScheme.onSurface else Color.White,
                )
            }
        }
    }
}

@Composable
private fun MessageSearchHitRow(
    hit: MessageSearchHitUi,
    onClick: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(onClick = onClick, pressedScale = 0.985f)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${hit.roomName} · ${hit.senderName}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hit.timeLabel.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = hit.timeLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = palette.secondaryText,
                )
            }
        }
        Text(
            text = hit.snippet,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
