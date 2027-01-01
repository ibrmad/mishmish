package dev.chat.feature.roomlist

import android.text.format.DateUtils
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.bold.ArrowDownLeft
import com.adamglin.phosphoricons.bold.ArrowUpRight
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PhoneDisconnect
import com.adamglin.phosphoricons.fill.VideoCamera
import dev.chat.core.design.components.CapsuleTabOption
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.LiquidCapsuleTabs
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.CallHistoryDirection
import dev.chat.core.rust.model.CallHistoryEntryUi
import dev.chat.core.rust.model.RoomSummaryUi
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun CallsDestinationContent(
    rooms: ImmutableList<RoomSummaryUi>,
    callHistory: ImmutableList<CallHistoryEntryUi>,
    onStartVoiceCall: (RoomSummaryUi) -> Unit,
    onStartVideoCall: (RoomSummaryUi) -> Unit,
    onClearCallHistory: () -> Unit,
    onNewChat: () -> Unit = {},
) {
    val palette = LocalChatPalette.current
    val joinedRooms = remember(rooms) { rooms.filterNot { it.isInvited } }
    val roomById = remember(joinedRooms) { joinedRooms.associateBy { it.roomId } }

    var selectedFilterIndex by rememberSaveable { mutableIntStateOf(0) }
    val missedCount = remember(callHistory) {
        callHistory.count { it.direction == CallHistoryDirection.Missed }
    }
    val filterOptions = remember(missedCount) {
        listOf(
            CapsuleTabOption(title = "All", id = "calls_all"),
            CapsuleTabOption(title = "Missed", badgeCount = missedCount, id = "calls_missed"),
        )
    }
    val filteredHistory = remember(callHistory, selectedFilterIndex) {
        val source = if (selectedFilterIndex == 1) {
            callHistory.filter { it.direction == CallHistoryDirection.Missed }
        } else {
            callHistory
        }
        groupConsecutiveCallHistory(source).take(20)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(top = 14.dp, bottom = 116.dp),
    ) {
        item(key = "calls_title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Calls",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (callHistory.isNotEmpty()) {
                    TextButton(
                        onClick = onClearCallHistory,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.accentContent,
                        )
                    }
                }
            }
        }

        if (callHistory.isNotEmpty()) {
            item(key = "calls_filter_tabs") {
                LiquidCapsuleTabs(
                    options = filterOptions,
                    selectedIndex = selectedFilterIndex,
                    onSelect = { selectedFilterIndex = it },
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                )
            }

            if (filteredHistory.isEmpty()) {
                item(key = "calls_missed_empty") {
                    Text(
                        text = "No missed calls",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryText,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                    )
                }
            } else {
                item(key = "recent_calls_header") {
                    Text(
                        text = if (selectedFilterIndex == 1) "Missed" else "Recent",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.secondaryText,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                    )
                }

                itemsIndexed(
                    items = filteredHistory,
                    key = { _, group -> "recent_${group.latest.id}" },
                    contentType = { _, _ -> "call_history" },
                ) { index, group ->
                    val entry = group.latest
                    val targetRoom = roomById[entry.roomId]
                    Column(modifier = Modifier.fillMaxWidth()) {
                        CallHistoryRowItem(
                            entry = entry,
                            repeatCount = group.count,
                            avatarMxc = targetRoom?.avatarMxc ?: entry.avatarMxc,
                            canCall = targetRoom != null,
                            onRedial = {
                                if (targetRoom != null) {
                                    if (entry.isVideo) {
                                        onStartVideoCall(targetRoom)
                                    } else {
                                        onStartVoiceCall(targetRoom)
                                    }
                                }
                            },
                        )
                        if (index < filteredHistory.lastIndex) {
                            HorizontalDivider(
                                color = palette.divider.copy(alpha = 0.72f),
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(start = 78.dp, end = 18.dp),
                            )
                        }
                    }
                }
            }
        }

        if (joinedRooms.isEmpty()) {
            item(key = "calls_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    IconMedallion(
                        icon = PhosphorIcons.Fill.Phone,
                        contentDescription = null,
                        tint = palette.onlineGreen,
                        containerColor = palette.onlineSoft,
                        visualSize = 58.dp,
                        iconSize = 24.dp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Start a voice or video call",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Start a conversation first, then call directly from here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryText,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .tactileClickable(
                                onClick = onNewChat,
                                feedback = TactileFeedback.Confirm,
                                pressedScale = 0.94f,
                            )
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "New chat",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                        )
                    }
                }
            }
        } else {
            item(key = "start_call_header") {
                Text(
                    text = "Start a call",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp),
                )
            }

            itemsIndexed(
                items = joinedRooms,
                key = { _, room -> "call_room_${room.roomId}" },
                contentType = { _, _ -> "call_room" },
            ) { index, room ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactileClickable(
                                onClick = { onStartVoiceCall(room) },
                                onClickLabel = "Voice call ${room.displayName}",
                                pressedScale = 0.985f,
                            )
                            .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TactileAvatar(
                            seedKey = room.roomId,
                            displayName = room.displayName,
                            avatarModel = matrixAvatarRequest(room.avatarMxc),
                            size = 48.dp,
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
                            Spacer(Modifier.height(2.dp))
                            if (room.activeCallParticipants > 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(palette.onlineGreen),
                                    )
                                    Text(
                                        text = "${room.activeCallParticipants} in call now",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.onlineGreen,
                                    )
                                }
                            } else {
                                Text(
                                    text = if (room.isDirect) "Direct chat" else "Group chat",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                )
                            }
                        }

                        IconMedallion(
                            icon = PhosphorIcons.Fill.Phone,
                            contentDescription = "Voice call ${room.displayName}",
                            tint = palette.onlineGreen,
                            containerColor = palette.onlineSoft,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                            onClick = { onStartVoiceCall(room) },
                        )
                        IconMedallion(
                            icon = PhosphorIcons.Fill.VideoCamera,
                            contentDescription = "Video call ${room.displayName}",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                            containerColor = palette.subtleSurface,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                            onClick = { onStartVideoCall(room) },
                        )
                    }
                    if (index < joinedRooms.lastIndex) {
                        HorizontalDivider(
                            color = palette.divider.copy(alpha = 0.72f),
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(start = 78.dp, end = 18.dp),
                        )
                    }
                }
            }
        }
    }
}

private data class GroupedCallHistory(
    val latest: CallHistoryEntryUi,
    val count: Int,
)

private fun groupConsecutiveCallHistory(entries: List<CallHistoryEntryUi>): List<GroupedCallHistory> {
    if (entries.isEmpty()) return emptyList()
    val grouped = ArrayList<GroupedCallHistory>(entries.size)
    var current = entries.first()
    var count = 1
    for (i in 1 until entries.size) {
        val next = entries[i]
        if (next.roomId == current.roomId &&
            next.direction == current.direction &&
            next.isVideo == current.isVideo
        ) {
            count++
        } else {
            grouped.add(GroupedCallHistory(latest = current, count = count))
            current = next
            count = 1
        }
    }
    grouped.add(GroupedCallHistory(latest = current, count = count))
    return grouped
}

@Composable
private fun CallHistoryRowItem(
    entry: CallHistoryEntryUi,
    repeatCount: Int,
    avatarMxc: String?,
    canCall: Boolean,
    onRedial: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    val isMissed = entry.direction == CallHistoryDirection.Missed
    val (dirIcon, dirTint, dirLabel) = when (entry.direction) {
        CallHistoryDirection.Outgoing -> Triple(PhosphorIcons.Bold.ArrowUpRight, palette.onlineGreen, "Outgoing")
        CallHistoryDirection.Incoming -> Triple(PhosphorIcons.Bold.ArrowDownLeft, palette.onlineGreen, "Incoming")
        CallHistoryDirection.Missed -> Triple(PhosphorIcons.Fill.PhoneDisconnect, palette.destructive, "Missed")
    }
    val durationText = formatCallDurationShort(entry.durationMs)
    val timeText = remember(entry.timestampMs, context) {
        if (entry.timestampMs > 0L) {
            formatCallTimestamp(context, entry.timestampMs)
        } else {
            ""
        }
    }
    val displayTitle = if (repeatCount > 1) "${entry.roomName} ($repeatCount)" else entry.roomName
    val subtitle = buildString {
        append(dirLabel)
        if (entry.isVideo) append(" video")
        if (durationText != null) {
            append(" · ")
            append(durationText)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canCall) {
                    Modifier.tactileClickable(
                        onClick = onRedial,
                        onClickLabel = "Call ${entry.roomName} again",
                        pressedScale = 0.985f,
                    )
                } else {
                    Modifier
                },
            )
            .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val callAvatarModel = remember(avatarMxc) { matrixAvatarRequest(avatarMxc) }
        TactileAvatar(
            seedKey = entry.roomId,
            displayName = entry.roomName,
            avatarModel = callAvatarModel,
            size = 48.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = if (isMissed) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isMissed) palette.destructive else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (timeText.isNotEmpty()) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = palette.secondaryText,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = dirIcon,
                    contentDescription = null,
                    tint = dirTint,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (canCall) {
            Spacer(Modifier.width(10.dp))
            // Unified icon color semantics: sage for voice, warm neutral for video, crimson for missed
            val medallionBg = when {
                isMissed -> palette.destructiveSoft
                entry.isVideo -> palette.subtleSurface
                else -> palette.onlineSoft
            }
            val medallionTint = when {
                isMissed -> palette.destructive
                entry.isVideo -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f)
                else -> palette.onlineGreen
            }
            IconMedallion(
                icon = if (entry.isVideo) PhosphorIcons.Fill.VideoCamera else PhosphorIcons.Fill.Phone,
                contentDescription = null,
                tint = medallionTint,
                containerColor = medallionBg,
                visualSize = 38.dp,
                iconSize = 18.dp,
                onClick = null,
            )
        }
    }
}

private fun formatCallTimestamp(context: android.content.Context, timestampMs: Long): String {
    val timeOnly = DateUtils.formatDateTime(context, timestampMs, DateUtils.FORMAT_SHOW_TIME)
    return when {
        DateUtils.isToday(timestampMs) -> timeOnly
        DateUtils.isToday(timestampMs + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
        else -> DateUtils.formatDateTime(
            context,
            timestampMs,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
        )
    }
}

private fun formatCallDurationShort(durationMs: Long): String? {
    if (durationMs < 1_000L) return null
    val totalSec = durationMs / 1_000L
    val hours = totalSec / 3_600L
    val mins = (totalSec % 3_600L) / 60L
    val secs = totalSec % 60L
    return when {
        hours > 0L -> if (mins > 0L) "${hours}h ${mins}m" else "${hours}h"
        mins > 0L -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}
