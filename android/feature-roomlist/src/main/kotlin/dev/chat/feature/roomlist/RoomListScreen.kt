package dev.chat.feature.roomlist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.fill.ChatCircleText
import com.adamglin.phosphoricons.fill.GearSix
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.regular.ChatCircleText
import com.adamglin.phosphoricons.regular.GearSix
import com.adamglin.phosphoricons.regular.Phone
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.BottomDockScrim
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.DockTabItem
import dev.chat.core.design.components.GlassBottomDock
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.MessageSearchHitUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.repo.ChatRepository
import kotlinx.coroutines.delay

private enum class HomeDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    Chats("Chats", PhosphorIcons.Fill.ChatCircleText, PhosphorIcons.Regular.ChatCircleText),
    Calls("Calls", PhosphorIcons.Fill.Phone, PhosphorIcons.Regular.Phone),
    Settings("Settings", PhosphorIcons.Fill.GearSix, PhosphorIcons.Regular.GearSix),
}

@Composable
fun RoomListScreen(
    repository: ChatRepository,
    onRoomClick: (RoomSummaryUi) -> Unit,
    onSearchHitClick: (room: RoomSummaryUi, eventId: String) -> Unit = { room, _ -> onRoomClick(room) },
    onJoinActiveCall: (RoomSummaryUi) -> Unit,
    onStartVideoCall: (RoomSummaryUi) -> Unit = onJoinActiveCall,
    hasNotificationPermission: Boolean = true,
    onConfigureNotifications: () -> Unit = {},
    onSendTestNotification: () -> Unit = {},
    onToggleAppLock: (Boolean) -> Unit = {},
    useRail: Boolean? = null,
    selectedRoomId: String? = null,
    modifier: Modifier = Modifier,
) {
    val folders by repository.folders.collectAsStateWithLifecycle()
    val allRooms by repository.rooms.collectAsStateWithLifecycle()
    val typingByRoom by repository.typingByRoom.collectAsStateWithLifecycle()
    val draftsByRoom by repository.draftsByRoom.collectAsStateWithLifecycle()
    val syncStatus by repository.syncStatus.collectAsStateWithLifecycle()
    val authState by repository.authState.collectAsStateWithLifecycle()
    val callHistory by repository.callHistory.collectAsStateWithLifecycle()

    var selectedDestinationIdx by rememberSaveable { mutableIntStateOf(0) }
    val selectedDestination = HomeDestination.entries[selectedDestinationIdx]
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var globalSearchHits by remember { mutableStateOf<List<MessageSearchHitUi>>(emptyList()) }
    var showNewChatDialog by rememberSaveable { mutableStateOf(false) }
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            globalSearchHits = emptyList()
            return@LaunchedEffect
        }
        delay(160)
        globalSearchHits = repository.searchMessages(q)
    }

    val palette = LocalChatPalette.current
    val totalUnreadCount = remember(allRooms) { allRooms.sumOf { if (it.isMuted) 0 else it.unreadCount } }
    val dockTabs = remember(totalUnreadCount) {
        HomeDestination.entries.map {
            DockTabItem(
                label = it.label,
                selectedIcon = it.selectedIcon,
                unselectedIcon = it.unselectedIcon,
                badgeCount = if (it == HomeDestination.Chats) totalUnreadCount else 0,
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBackground),
    ) {
        val resolvedUseRail = useRail ?: (maxWidth >= 600.dp)

        Row(modifier = Modifier.fillMaxSize()) {
            if (resolvedUseRail) {
                Surface(
                    color = palette.chromeSurface,
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    Row(modifier = Modifier.fillMaxHeight()) {
                        NavigationRail(
                            containerColor = palette.chromeSurface,
                            modifier = Modifier
                                .statusBarsPadding()
                                .navigationBarsPadding(),
                        ) {
                            Spacer(Modifier.height(12.dp))
                            HomeDestination.entries.forEachIndexed { index, dest ->
                                val selected = index == selectedDestinationIdx
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { selectedDestinationIdx = index },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = null,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = palette.accentContent,
                                        selectedTextColor = palette.accentContent,
                                        indicatorColor = palette.accentSoft,
                                        unselectedIconColor = palette.secondaryText,
                                        unselectedTextColor = palette.secondaryText,
                                    ),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .padding(bottom = 18.dp)
                                    .size(54.dp)
                                    .coralGlow(CircleShape, strength = 0.85f, radius = 14.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                                    .tactileClickable(
                                        onClick = { showNewChatDialog = true },
                                        feedback = TactileFeedback.Confirm,
                                        pressedScale = 0.90f,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Bold.Plus,
                                    contentDescription = "New chat",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(1.dp)
                                .background(palette.divider),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                val reduced = rememberReducedMotion()
                val rtlSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
                AnimatedContent(
                    targetState = selectedDestination,
                    transitionSpec = {
                        if (reduced) {
                            fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                        } else {
                            val dir = (if (targetState.ordinal >= initialState.ordinal) 1 else -1) * rtlSign
                            (fadeIn(tween(210, easing = ChatMotion.EaseOutQuint)) +
                                slideInHorizontally(tween(220, easing = ChatMotion.EaseOutQuint)) { dir * (it / 14) })
                                .togetherWith(
                                    fadeOut(tween(150)) +
                                        slideOutHorizontally(tween(160, easing = ChatMotion.EaseOutQuint)) { -dir * (it / 18) },
                                )
                        }
                    },
                    label = "home_destination_content",
                    modifier = Modifier.fillMaxSize(),
                ) { destination ->
                    when (destination) {
                        HomeDestination.Chats -> ChatsDestinationContent(
                            folders = folders,
                            allRooms = allRooms,
                            typingByRoom = typingByRoom,
                            draftsByRoom = draftsByRoom,
                            syncStatus = syncStatus,
                            searchQuery = searchQuery,
                            globalSearchHits = globalSearchHits,
                            selectedRoomId = selectedRoomId,
                            showHeaderComposeButton = !resolvedUseRail,
                            onSearchQueryChange = { searchQuery = it },
                            roomsForFolder = repository::roomsForFolder,
                            onRetrySync = repository::ensureSyncActive,
                            onNewChat = { showNewChatDialog = true },
                            onRoomClick = onRoomClick,
                            onSearchHitClick = { hit ->
                                val room = allRooms.find { it.roomId == hit.roomId }
                                if (room != null) {
                                    onSearchHitClick(room, hit.eventId)
                                }
                            },
                            onJoinActiveCall = onJoinActiveCall,
                            onStartVideoCall = onStartVideoCall,
                            onTogglePin = { room -> repository.toggleRoomPinned(room.roomId, !room.isPinned) },
                            onToggleMute = { room -> repository.toggleRoomMuted(room.roomId) },
                            onMarkRead = { room -> repository.markRoomAsReadNow(room.roomId) },
                        )

                        HomeDestination.Calls -> CallsDestinationContent(
                            rooms = allRooms,
                            callHistory = callHistory,
                            onStartVoiceCall = onJoinActiveCall,
                            onStartVideoCall = onStartVideoCall,
                            onClearCallHistory = repository::clearCallHistory,
                            onNewChat = { showNewChatDialog = true },
                        )

                        HomeDestination.Settings -> SettingsDestinationContent(
                            repository = repository,
                            authState = authState,
                            syncStatus = syncStatus,
                            roomCount = allRooms.size,
                            mutedCount = allRooms.count { it.isMuted },
                            hasNotificationPermission = hasNotificationPermission,
                            onConfigureNotifications = onConfigureNotifications,
                            onSendTestNotification = onSendTestNotification,
                            onToggleAppLock = onToggleAppLock,
                            onRetrySync = repository::ensureSyncActive,
                            onRequestSignOut = { showSignOutDialog = true },
                        )
                    }
                }

                // Subtle warm edge scrim + Compact Material 3 Expressive Floating Bottom Dock
                if (!resolvedUseRail) {
                    BottomDockScrim(
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    GlassBottomDock(
                        tabs = dockTabs,
                        selectedIndex = selectedDestinationIdx,
                        onSelect = { selectedDestinationIdx = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 14.dp)
                            .padding(horizontal = 12.dp)
                            .widthIn(max = 256.dp)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showNewChatDialog) {
        NewChatBottomSheet(
            repository = repository,
            onDismiss = { showNewChatDialog = false },
            onStartDm = { userId ->
                repository.createDirectMessage(userId, onCreated = onRoomClick)
            },
            onCreateGroup = { name, topic, invites, encrypted ->
                repository.createGroupChat(
                    name = name,
                    topic = topic,
                    inviteUserIds = invites,
                    encrypted = encrypted,
                    onCreated = onRoomClick,
                )
            },
        )
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "Sign out of Mishmish?",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Text(
                    text = "This clears your local session and keys from this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutDialog = false
                        repository.signOut()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.destructiveFill,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Sign out", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSignOutDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.secondaryText,
                    )
                }
            },
        )
    }
}
