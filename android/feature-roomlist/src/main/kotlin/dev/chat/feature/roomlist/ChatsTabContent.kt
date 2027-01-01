package dev.chat.feature.roomlist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.BellSlash
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PushPin
import com.adamglin.phosphoricons.regular.ChatCircleText
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import dev.chat.core.design.components.CapsuleTabOption
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.LiquidCapsuleTabs
import dev.chat.core.design.components.SyncStatusBanner
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileCard
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.TypingIndicatorLabel
import dev.chat.core.design.components.chatSharedBounds
import dev.chat.core.design.components.chatSharedElement
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.FolderId
import dev.chat.core.rust.model.FolderTabUi
import dev.chat.core.rust.model.MessageSearchHitUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SyncStatusUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch

@Composable
internal fun ChatsDestinationContent(
    folders: ImmutableList<FolderTabUi>,
    allRooms: ImmutableList<RoomSummaryUi>,
    typingByRoom: Map<String, ImmutableList<String>>,
    syncStatus: SyncStatusUi,
    searchQuery: String,
    globalSearchHits: List<MessageSearchHitUi>,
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
    var quickActionRoom by remember { mutableStateOf<RoomSummaryUi?>(null) }
    val activeCallRooms = remember(allRooms) { allRooms.filter { it.activeCallParticipants > 0 } }
    val capsuleOptions = remember(folders) {
        folders.map { CapsuleTabOption(it.title, it.unreadCount) }
    }
    val totalUnread = remember(allRooms) { allRooms.sumOf { if (it.isMuted) 0 else it.unreadCount } }
    val headerAddBg = if (palette.isDark) Color(0xFFFAF7F2) else Color(0xFF241F1C)
    val headerAddInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // Clean, Playful Header with top-right + compose action button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Chats",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (totalUnread > 0) {
                    Box(
                        modifier = Modifier
                            .widthIn(min = 26.dp)
                            .height(24.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = totalUnread.toString(),
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
            }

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
                        .size(42.dp)
                        .dropShadow(
                            CircleShape,
                            Shadow(
                                radius = 10.dp,
                                color = if (palette.isDark) {
                                    Color.Black.copy(alpha = 0.40f)
                                } else {
                                    Color(0xFF241F1C).copy(alpha = 0.18f)
                                },
                                offset = DpOffset(0.dp, 4.dp),
                            ),
                        )
                        .clip(CircleShape)
                        .background(headerAddBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Bold.Plus,
                        contentDescription = "New chat",
                        tint = headerAddInk,
                        modifier = Modifier.size(20.dp),
                    )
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

        // Airy Compact Filter Chips (zero heavy outer tray)
        LiquidCapsuleTabs(
            options = capsuleOptions,
            selectedIndex = pagerState.currentPage,
            onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        // Swipeable Folder Pages
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
        ) { page ->
            val folder = folders.getOrNull(page) ?: return@HorizontalPager
            val filteredRooms = remember(allRooms, folder.id, searchQuery) {
                roomsForFolder(folder.id, searchQuery)
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (activeCallRooms.isNotEmpty() && searchQuery.isBlank()) {
                    item(key = "active_call_banner") {
                        val callRoom = activeCallRooms.first()
                        ActiveCallHighlightCard(
                            room = callRoom,
                            onJoin = { onJoinActiveCall(callRoom) },
                        )
                    }
                }

                if (filteredRooms.isEmpty() && globalSearchHits.isEmpty()) {
                    item(key = "empty_folder_${folder.title}") {
                        EmptyChatsCard(
                            isSearching = searchQuery.isNotBlank(),
                            folderTitle = folder.title,
                        )
                    }
                } else {
                    if (filteredRooms.isNotEmpty()) {
                        item(key = "grouped_rooms_${folder.title}") {
                            TactileCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                borderColor = palette.cardBorder.copy(alpha = 0.8f),
                            ) {
                                filteredRooms.forEachIndexed { index, room ->
                                    RoomRowItem(
                                        room = room,
                                        typingNames = typingByRoom[room.roomId].orEmpty(),
                                        onClick = { onRoomClick(room) },
                                        onLongPress = { if (!room.isInvited) quickActionRoom = room },
                                        onJoinCall = { onJoinActiveCall(room) },
                                    )
                                    if (index < filteredRooms.lastIndex) {
                                        HorizontalDivider(
                                            color = palette.divider,
                                            thickness = 1.dp,
                                            modifier = Modifier.padding(start = 80.dp, end = 16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (searchQuery.trim().length >= 2 && globalSearchHits.isNotEmpty()) {
                        item(key = "global_message_hits_header") {
                            Text(
                                text = "Messages (${globalSearchHits.size})",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                color = palette.secondaryText,
                                modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                            )
                        }
                        item(key = "global_message_hits_card") {
                            TactileCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                            ) {
                                globalSearchHits.forEachIndexed { idx, hit ->
                                    MessageSearchHitRow(
                                        hit = hit,
                                        onClick = { onSearchHitClick(hit) },
                                    )
                                    if (idx < globalSearchHits.lastIndex) {
                                        HorizontalDivider(
                                            color = palette.divider,
                                            thickness = 1.dp,
                                            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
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
    val textFieldState = rememberTextFieldState(initialText = query)
    LaunchedEffect(query) {
        if (textFieldState.text.toString() != query) {
            textFieldState.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.collect { current ->
            if (current != query) onQueryChange(current)
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    FocusLiftWell(
        focused = isFocused,
        shape = RoundedCornerShape(20.dp),
        restingColor = palette.cardSurface,
        focusedColor = palette.cardSurface,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = PhosphorIcons.Regular.MagnifyingGlass,
                contentDescription = null,
                tint = if (isFocused) palette.accentContent else palette.secondaryText,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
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
                BasicTextField(
                    state = textFieldState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    interactionSource = interactionSource,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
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
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveCallHighlightCard(
    room: RoomSummaryUi,
    onJoin: () -> Unit,
) {
    val palette = LocalChatPalette.current
    TactileCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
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
                    tint = palette.onlineGreen,
                    containerColor = palette.onlineSoft,
                    visualSize = 44.dp,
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
                    Text(
                        text = "${room.activeCallParticipants} active · Live call",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(palette.onlineGreen)
                    .tactileClickable(
                        onClick = onJoin,
                        feedback = TactileFeedback.Confirm,
                        pressedScale = 0.94f,
                    )
                    .padding(horizontal = 20.dp, vertical = 12.dp),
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
private fun RoomRowItem(
    room: RoomSummaryUi,
    typingNames: List<String> = emptyList(),
    onClick: () -> Unit,
    onLongPress: () -> Unit = {},
    onJoinCall: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val hasUnread = room.unreadCount > 0 && !room.isMuted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (hasUnread) {
                    Modifier.background(palette.accentSoft.copy(alpha = if (palette.isDark) 0.24f else 0.36f))
                } else {
                    Modifier
                },
            )
            .tactileClickable(
                onClick = onClick,
                pressedScale = 0.985f,
                onLongClick = if (!room.isInvited) onLongPress else null,
            )
            .padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TactileAvatar(
            seedKey = room.roomId,
            displayName = room.displayName,
            avatarModel = matrixAvatarRequest(room.avatarMxc),
            size = 52.dp,
            modifier = Modifier.chatSharedElement("room_avatar_${room.roomId}"),
        )

        Spacer(Modifier.width(13.dp))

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
                    modifier = Modifier
                        .weight(1f)
                        .chatSharedBounds("room_name_${room.roomId}"),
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
                if (typingNames.isNotEmpty()) {
                    TypingIndicatorLabel(
                        typingNames = typingNames,
                        isDirect = room.isDirect,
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
                    Surface(
                        color = palette.onlineSoft,
                        shape = CircleShape,
                        modifier = Modifier.tactileClickable(
                            onClick = onJoinCall,
                            pressedScale = 0.94f,
                        ),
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
                    AnimatedContent(
                        targetState = room.unreadCount,
                        transitionSpec = {
                            (scaleIn(
                                initialScale = 0.78f,
                                animationSpec = spring(dampingRatio = 0.80f, stiffness = 560f),
                            ) + fadeIn()) togetherWith (scaleOut(targetScale = 0.78f) + fadeOut())
                        },
                        label = "unread_badge_count",
                    ) { count ->
                        Box(
                            modifier = Modifier
                                .widthIn(min = 24.dp)
                                .height(22.dp)
                                .clip(CircleShape)
                                .background(if (room.isMuted) palette.mutedBadge else palette.unreadBadge)
                                .padding(horizontal = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = count.toString(),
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
private fun EmptyChatsCard(
    isSearching: Boolean,
    folderTitle: String,
) {
    val palette = LocalChatPalette.current
    TactileCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconMedallion(
                icon = if (isSearching) PhosphorIcons.Regular.MagnifyingGlass else PhosphorIcons.Regular.ChatCircleText,
                contentDescription = null,
                tint = palette.accentContent,
                containerColor = palette.accentSoft,
                visualSize = 54.dp,
                iconSize = 24.dp,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = when {
                    isSearching -> "No matching conversations"
                    folderTitle == "Unread" -> "All caught up"
                    else -> "No conversations yet"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    isSearching -> "Try another name or clear your search."
                    folderTitle == "Unread" -> "No unread messages."
                    else -> "Tap + above to start a chat."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondaryText,
            )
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
