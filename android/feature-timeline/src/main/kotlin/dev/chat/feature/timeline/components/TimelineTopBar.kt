package dev.chat.feature.timeline.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.bold.ArrowBendUpRight
import com.adamglin.phosphoricons.bold.ArrowLeft
import com.adamglin.phosphoricons.bold.CaretDown
import com.adamglin.phosphoricons.bold.CaretUp
import com.adamglin.phosphoricons.bold.X
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PushPin
import com.adamglin.phosphoricons.fill.VideoCamera
import com.adamglin.phosphoricons.regular.Copy
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import com.adamglin.phosphoricons.regular.Trash
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.FocusLiftWell
import dev.chat.core.design.components.SyncStatusBanner
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.TypingIndicatorLabel
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.coralGlow
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SyncStatusUi

internal val TimelinePinnedBannerHeight = 52.dp

private enum class TimelineHeaderMode { Normal, Search, Selection }

@Composable
internal fun TimelineTopBar(
    room: RoomSummaryUi,
    headerHeight: Dp,
    headerBg: Color,
    headerElevated: Boolean = true,
    showBackButton: Boolean,
    typingNames: List<String>,
    syncStatus: SyncStatusUi,
    selectedCount: Int = 0,
    canCopySelected: Boolean = false,
    canForwardSelected: Boolean = false,
    canDeleteSelected: Boolean = false,
    onClearSelection: () -> Unit = {},
    onCopySelected: () -> Unit = {},
    onForwardSelected: () -> Unit = {},
    onDeleteSelected: () -> Unit = {},
    isSearchOpen: Boolean,
    inChatQuery: String,
    matchCount: Int,
    activeMatchCursor: Int,
    onQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onOpenSearch: () -> Unit,
    onOlderMatch: () -> Unit,
    onNewerMatch: () -> Unit,
    pinnedCount: Int = 0,
    activePinnedPosition: Int = 1,
    pinnedSnippet: String = "",
    onTapPinnedBanner: () -> Unit = {},
    onUnpinActiveBanner: () -> Unit = {},
    onBack: () -> Unit,
    onOpenRoomInfo: () -> Unit,
    onStartVoiceCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    onRetrySync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val headerMode = when {
        selectedCount > 0 -> TimelineHeaderMode.Selection
        isSearchOpen -> TimelineHeaderMode.Search
        else -> TimelineHeaderMode.Normal
    }
    val dividerAlpha = animateFloatAsState(
        targetValue = if (headerElevated || headerMode != TimelineHeaderMode.Normal) 0.72f else 0f,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "timeline_header_divider_alpha",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(headerBg),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            AnimatedContent(
                targetState = headerMode,
                transitionSpec = {
                    if (reduced) {
                        fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                    } else {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    }
                },
                label = "timeline_header_mode",
            ) { mode ->
                when (mode) {
                    TimelineHeaderMode.Selection -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = headerHeight)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TopBarActionIcon(
                                icon = PhosphorIcons.Bold.X,
                                contentDescription = "Cancel selection",
                                tint = MaterialTheme.colorScheme.onSurface,
                                onClick = onClearSelection,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "$selectedCount selected",
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (canCopySelected) {
                                TopBarActionIcon(
                                    icon = PhosphorIcons.Regular.Copy,
                                    contentDescription = "Copy selected",
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                    onClick = onCopySelected,
                                )
                            }
                            if (canForwardSelected) {
                                TopBarActionIcon(
                                    icon = PhosphorIcons.Bold.ArrowBendUpRight,
                                    contentDescription = "Forward selected",
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                    onClick = onForwardSelected,
                                )
                            }
                            if (canDeleteSelected) {
                                TopBarActionIcon(
                                    icon = PhosphorIcons.Regular.Trash,
                                    contentDescription = "Delete selected",
                                    tint = palette.destructive,
                                    onClick = onDeleteSelected,
                                )
                            }
                        }
                    }

                    TimelineHeaderMode.Search -> {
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
                    }

                    TimelineHeaderMode.Normal -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = headerHeight)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (showBackButton) {
                                TopBarActionIcon(
                                    icon = PhosphorIcons.Bold.ArrowLeft,
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    onClick = onBack,
                                    iconModifier = Modifier.mirrorInRtl(),
                                )
                            } else {
                                Spacer(Modifier.width(12.dp))
                            }

                            val roomAvatarModel = remember(room.avatarMxc) { matrixAvatarRequest(room.avatarMxc) }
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
                                    avatarModel = roomAvatarModel,
                                    size = 40.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = room.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    AnimatedContent(
                                        targetState = typingNames.takeIf { it.isNotEmpty() },
                                        contentKey = { it != null },
                                        transitionSpec = {
                                            if (reduced) {
                                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                                            } else {
                                                fadeIn(tween(180, easing = ChatMotion.EaseOutQuint))
                                                    .togetherWith(fadeOut(tween(130)))
                                            }
                                        },
                                        label = "timeline_subtitle_typing",
                                    ) { activeTypingNames ->
                                        if (activeTypingNames != null) {
                                            TypingIndicatorLabel(
                                                typingNames = activeTypingNames,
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
                            }
                            TopBarActionIcon(
                                icon = PhosphorIcons.Regular.MagnifyingGlass,
                                contentDescription = "Search in chat",
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                onClick = onOpenSearch,
                            )
                            TopBarActionIcon(
                                icon = PhosphorIcons.Fill.Phone,
                                contentDescription = "Voice call",
                                tint = palette.onlineGreen,
                                onClick = onStartVoiceCall,
                            )
                            TopBarActionIcon(
                                icon = PhosphorIcons.Fill.VideoCamera,
                                contentDescription = "Video call",
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                onClick = onStartVideoCall,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(
                color = palette.divider,
                thickness = 0.5.dp,
                modifier = Modifier.graphicsLayer { alpha = dividerAlpha.value },
            )
        }

        AnimatedVisibility(
            visible = pinnedCount > 0 && headerMode == TimelineHeaderMode.Normal,
            enter = if (reduced) {
                fadeIn(tween(1))
            } else {
                expandVertically(
                    animationSpec = tween(200, easing = ChatMotion.EaseOutQuint),
                    expandFrom = Alignment.Top,
                ) + fadeIn(tween(160))
            },
            exit = if (reduced) {
                fadeOut(tween(1))
            } else {
                shrinkVertically(
                    animationSpec = tween(160, easing = ChatMotion.EaseOutQuint),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(tween(120))
            },
        ) {
            PinnedMessageBanner(
                pinnedCount = pinnedCount,
                activePosition = activePinnedPosition,
                snippet = pinnedSnippet,
                onTap = onTapPinnedBanner,
                onUnpin = onUnpinActiveBanner,
            )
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
                        color = palette.positiveFill,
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
private fun TopBarActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    iconSize: Dp = 21.dp,
    iconModifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .tactileClickable(onClick = onClick, pressedScale = 0.88f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = iconModifier.size(iconSize),
        )
    }
}

@Composable
private fun PinnedMessageBanner(
    pinnedCount: Int,
    activePosition: Int,
    snippet: String,
    onTap: () -> Unit,
    onUnpin: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val safeCount = pinnedCount.coerceAtLeast(1)
    val safePos = activePosition.coerceIn(1, safeCount)
    val segmentCount = safeCount.coerceAtMost(4)
    val activeSegment = ((safePos - 1) % segmentCount).coerceIn(0, segmentCount - 1)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = TimelinePinnedBannerHeight)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = TimelinePinnedBannerHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .tactileClickable(
                        onClick = onTap,
                        feedback = TactileFeedback.Tap,
                        pressedScale = 0.99f,
                    )
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .width(3.dp)
                        .height(30.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    repeat(segmentCount) { idx ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(CircleShape)
                                .background(
                                    if (idx == activeSegment) {
                                        palette.accent
                                    } else {
                                        palette.accent.copy(alpha = 0.25f)
                                    },
                                ),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Fill.PushPin,
                            contentDescription = null,
                            tint = palette.accentContent,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (safeCount == 1) {
                                "Pinned message"
                            } else {
                                "Pinned $safePos of $safeCount"
                            },
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accentContent,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = snippet.ifBlank { "Tap to view pinned message" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TopBarActionIcon(
                icon = PhosphorIcons.Bold.X,
                contentDescription = "Unpin message",
                tint = palette.secondaryText,
                iconSize = 15.dp,
                onClick = onUnpin,
            )
        }
        HorizontalDivider(
            color = palette.divider.copy(alpha = 0.72f),
            thickness = 0.5.dp,
        )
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
    val latestQuery by rememberUpdatedState(query)
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    val searchFieldState = rememberTextFieldState(initialText = query)
    LaunchedEffect(query) {
        if (searchFieldState.text.toString() != query) {
            searchFieldState.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }.collect { next ->
            if (next != latestQuery) latestOnQueryChange(next)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(headerHeight)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        TopBarActionIcon(
            icon = PhosphorIcons.Bold.ArrowLeft,
            contentDescription = "Close search",
            tint = MaterialTheme.colorScheme.onSurface,
            iconModifier = Modifier.mirrorInRtl(),
            onClick = onCloseSearch,
        )
        FocusLiftWell(
            focused = true,
            shape = CircleShape,
            restingColor = palette.subtleSurface,
            focusedColor = palette.cardSurface,
            modifier = Modifier
                .weight(1f)
                .height(48.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    state = searchFieldState,
                    lineLimits = TextFieldLineLimits.SingleLine,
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
                                    text = "Find in chat…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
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
        TopBarActionIcon(
            icon = PhosphorIcons.Bold.CaretUp,
            contentDescription = "Older match",
            tint = if (matchCount > 0) {
                MaterialTheme.colorScheme.onSurface
            } else {
                palette.secondaryText.copy(alpha = 0.42f)
            },
            iconSize = 18.dp,
            onClick = onOlderMatch,
        )
        TopBarActionIcon(
            icon = PhosphorIcons.Bold.CaretDown,
            contentDescription = "Newer match",
            tint = if (matchCount > 0) {
                MaterialTheme.colorScheme.onSurface
            } else {
                palette.secondaryText.copy(alpha = 0.42f)
            },
            iconSize = 18.dp,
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
    val reduced = rememberReducedMotion()
    AnimatedVisibility(
        visible = visible,
        enter = if (reduced) {
            fadeIn(tween(1))
        } else {
            scaleIn(
                initialScale = 0.75f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
            ) + fadeIn()
        },
        exit = if (reduced) {
            fadeOut(tween(1))
        } else {
            scaleOut(targetScale = 0.75f) + fadeOut()
        },
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            Surface(
                shape = CircleShape,
                color = palette.cardSurface,
                border = if (palette.isDark) BorderStroke(0.75.dp, palette.cardBorder) else null,
                shadowElevation = if (palette.isDark) 2.dp else 4.dp,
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
                val badgeText = if (unseenNewCount > 99) "99+" else unseenNewCount.toString()
                AnimatedContent(
                    targetState = badgeText,
                    transitionSpec = {
                        val transform = if (reduced) {
                            fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                        } else {
                            (scaleIn(initialScale = 0.78f, animationSpec = tween(160, easing = ChatMotion.EaseOutQuint)) + fadeIn(tween(140)))
                                .togetherWith(scaleOut(targetScale = 0.78f, animationSpec = tween(110)) + fadeOut(tween(110)))
                        }
                        transform using SizeTransform(clip = false)
                    },
                    label = "jump_latest_badge",
                    modifier = Modifier.offset(y = (-2).dp),
                ) { displayCount ->
                    Box(
                        modifier = Modifier
                            .widthIn(min = 22.dp)
                            .heightIn(min = 22.dp)
                            .coralGlow(CircleShape, strength = 0.65f, radius = 8.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = displayCount,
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
