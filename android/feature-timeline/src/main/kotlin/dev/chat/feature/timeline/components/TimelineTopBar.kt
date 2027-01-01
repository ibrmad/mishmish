package dev.chat.feature.timeline.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowLeft
import com.adamglin.phosphoricons.bold.CaretDown
import com.adamglin.phosphoricons.bold.CaretUp
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.VideoCamera
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.SyncStatusBanner
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.TypingIndicatorLabel
import dev.chat.core.design.components.chatSharedBounds
import dev.chat.core.design.components.chatSharedElement
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SyncStatusUi

@Composable
internal fun TimelineTopBar(
    room: RoomSummaryUi,
    headerHeight: Dp,
    headerBg: Color,
    showBackButton: Boolean,
    typingNames: List<String>,
    syncStatus: SyncStatusUi,
    isSearchOpen: Boolean,
    inChatQuery: String,
    matchCount: Int,
    activeMatchCursor: Int,
    onQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onOpenSearch: () -> Unit,
    onOlderMatch: () -> Unit,
    onNewerMatch: () -> Unit,
    onBack: () -> Unit,
    onOpenRoomInfo: () -> Unit,
    onStartVoiceCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    onRetrySync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(headerBg),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            AnimatedContent(
                targetState = isSearchOpen,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "timeline_header_search_mode",
            ) { searching ->
                if (searching) {
                    TimelineSearchHeaderRow(
                        headerHeight = headerHeight,
                        query = inChatQuery,
                        matchCount = matchCount,
                        activeMatchCursor = activeMatchCursor,
                        onQueryChange = onQueryChange,
                        onCloseSearch = onCloseSearch,
                        onOlderMatch = onOlderMatch,
                        onNewerMatch = onNewerMatch,
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(headerHeight)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showBackButton) {
                            IconMedallion(
                                icon = PhosphorIcons.Bold.ArrowLeft,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = palette.subtleSurface,
                                visualSize = 40.dp,
                                iconSize = 19.dp,
                                onClick = onBack,
                            )
                            Spacer(Modifier.width(4.dp))
                        } else {
                            Spacer(Modifier.width(8.dp))
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .tactileClickable(
                                    onClick = onOpenRoomInfo,
                                    pressedScale = 0.97f,
                                )
                                .padding(vertical = 4.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TactileAvatar(
                                seedKey = room.roomId,
                                displayName = room.displayName,
                                avatarModel = matrixAvatarRequest(room.avatarMxc),
                                size = 40.dp,
                                modifier = Modifier.chatSharedElement("room_avatar_${room.roomId}"),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = room.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.chatSharedBounds("room_name_${room.roomId}"),
                                )
                                if (typingNames.isNotEmpty()) {
                                    TypingIndicatorLabel(
                                        typingNames = typingNames,
                                        isDirect = room.isDirect,
                                    )
                                } else {
                                    Text(
                                        text = if (room.isDirect) "Direct chat" else "Group chat",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        IconMedallion(
                            icon = PhosphorIcons.Regular.MagnifyingGlass,
                            contentDescription = "Search in chat",
                            tint = MaterialTheme.colorScheme.onSurface,
                            containerColor = palette.subtleSurface,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                            onClick = onOpenSearch,
                        )
                        IconMedallion(
                            icon = PhosphorIcons.Fill.Phone,
                            contentDescription = "Voice call",
                            tint = palette.onlineGreen,
                            containerColor = palette.onlineSoft,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                            onClick = onStartVoiceCall,
                        )
                        IconMedallion(
                            icon = PhosphorIcons.Fill.VideoCamera,
                            contentDescription = "Video call",
                            tint = MaterialTheme.colorScheme.onSurface,
                            containerColor = palette.subtleSurface,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                            onClick = onStartVideoCall,
                        )
                    }
                }
            }
            HorizontalDivider(color = palette.divider, thickness = 1.dp)
        }

        when (val status = syncStatus) {
            SyncStatusUi.Offline -> SyncStatusBanner(
                message = "Offline, reconnecting…",
                onRetry = onRetrySync,
            )

            is SyncStatusUi.Error -> SyncStatusBanner(
                message = "Connection paused: ${status.reason}",
                onRetry = onRetrySync,
            )

            SyncStatusUi.Idle, SyncStatusUi.Connected -> Unit
        }

        if (room.activeCallParticipants > 0) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                shape = RoundedCornerShape(18.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.cardBorder),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactileClickable(onClick = onStartVoiceCall, pressedScale = 0.985f)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.Phone,
                        contentDescription = null,
                        tint = palette.onlineGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${room.activeCallParticipants} in call now",
                        style = MaterialTheme.typography.labelLarge.tabular(),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = CircleShape,
                        color = palette.onlineGreen,
                    ) {
                        Text(
                            text = "Join",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineSearchHeaderRow(
    headerHeight: Dp,
    query: String,
    matchCount: Int,
    activeMatchCursor: Int,
    onQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onOlderMatch: () -> Unit,
    onNewerMatch: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val searchFieldState = rememberTextFieldState(initialText = query)
    LaunchedEffect(query) {
        if (searchFieldState.text.toString() != query) {
            searchFieldState.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }.collect { next ->
            if (next != query) onQueryChange(next)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(headerHeight)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconMedallion(
            icon = PhosphorIcons.Bold.ArrowLeft,
            contentDescription = "Close search",
            tint = MaterialTheme.colorScheme.onSurface,
            containerColor = palette.subtleSurface,
            visualSize = 38.dp,
            iconSize = 18.dp,
            onClick = onCloseSearch,
        )
        FocusLiftWell(
            focused = true,
            shape = CircleShape,
            restingColor = palette.cardSurface,
            focusedColor = palette.cardSurface,
            modifier = Modifier
                .weight(1f)
                .height(42.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Find in chat…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        state = searchFieldState,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotBlank()) {
                    val pos = if (matchCount == 0) 0 else (activeMatchCursor.coerceIn(0, matchCount - 1) + 1)
                    Text(
                        text = "$pos/$matchCount",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = if (matchCount > 0) palette.accentContent else palette.secondaryText,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        IconMedallion(
            icon = PhosphorIcons.Bold.CaretUp,
            contentDescription = "Older match",
            tint = if (matchCount > 0) {
                MaterialTheme.colorScheme.onSurface
            } else {
                palette.secondaryText.copy(alpha = 0.45f)
            },
            containerColor = palette.subtleSurface,
            visualSize = 36.dp,
            iconSize = 16.dp,
            onClick = onOlderMatch,
        )
        IconMedallion(
            icon = PhosphorIcons.Bold.CaretDown,
            contentDescription = "Newer match",
            tint = if (matchCount > 0) {
                MaterialTheme.colorScheme.onSurface
            } else {
                palette.secondaryText.copy(alpha = 0.45f)
            },
            containerColor = palette.subtleSurface,
            visualSize = 36.dp,
            iconSize = 16.dp,
            onClick = onNewerMatch,
        )
    }
}

@Composable
internal fun TimelineJumpToLatestPill(
    visible: Boolean,
    unseenNewCount: Int,
    onJumpToLatest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(
            initialScale = 0.75f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        ) + fadeIn(),
        exit = scaleOut(targetScale = 0.75f) + fadeOut(),
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            Surface(
                shape = CircleShape,
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.cardBorder),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .padding(top = if (unseenNewCount > 0) 10.dp else 0.dp)
                    .size(48.dp)
                    .tactileClickable(
                        onClick = onJumpToLatest,
                        feedback = TactileFeedback.Tap,
                        pressedScale = 0.88f,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = PhosphorIcons.Bold.CaretDown,
                        contentDescription = "Jump to latest messages",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (unseenNewCount > 0) {
                Box(
                    modifier = Modifier
                        .offset(y = (-2).dp)
                        .widthIn(min = 22.dp)
                        .height(22.dp)
                        .coralGlow(CircleShape, strength = 0.7f, radius = 8.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (unseenNewCount > 99) "99+" else unseenNewCount.toString(),
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}
