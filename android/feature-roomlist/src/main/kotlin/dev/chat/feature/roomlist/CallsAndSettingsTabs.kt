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
import androidx.compose.runtime.remember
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
import dev.chat.core.design.components.IconMedallion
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
    val recentCalls = remember(callHistory) { callHistory.take(15) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(top = 14.dp, bottom = 116.dp),
    ) {
        item(key = "calls_title") {
            Text(
                text = "Calls",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }

        if (callHistory.isNotEmpty()) {
            item(key = "recent_calls_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Recent",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.secondaryText,
                    )
                    TextButton(
                        onClick = onClearCallHistory,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accentContent,
                        )
                    }
                }
            }

            itemsIndexed(
                items = recentCalls,
                key = { idx, entry -> "recent_${idx}_${entry.id}" },
                contentType = { _, _ -> "call_history" },
            ) { index, entry ->
                val targetRoom = roomById[entry.roomId]
                Column(modifier = Modifier.fillMaxWidth()) {
                    CallHistoryRowItem(
                        entry = entry,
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
                    if (index < recentCalls.lastIndex) {
                        HorizontalDivider(
                            color = palette.divider.copy(alpha = 0.72f),
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(start = 78.dp, end = 18.dp),
                        )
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
                        visualSize = 56.dp,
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
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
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
                            .padding(start = 18.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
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
                            Text(
                                text = if (room.activeCallParticipants > 0) {
                                    "${room.activeCallParticipants} in call now"
                                } else if (room.isDirect) {
                                    "Direct chat"
                                } else {
                                    "Group chat"
                                },
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = if (room.activeCallParticipants > 0) {
                                    palette.onlineGreen
                                } else {
                                    palette.secondaryText
                                },
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .tactileClickable(
                                    onClick = { onStartVoiceCall(room) },
                                    pressedScale = 0.88f,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = PhosphorIcons.Fill.Phone,
                                contentDescription = "Voice call ${room.displayName}",
                                tint = palette.onlineGreen,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .tactileClickable(
                                    onClick = { onStartVideoCall(room) },
                                    pressedScale = 0.88f,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = PhosphorIcons.Fill.VideoCamera,
                                contentDescription = "Video call ${room.displayName}",
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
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

@Composable
private fun CallHistoryRowItem(
    entry: CallHistoryEntryUi,
    avatarMxc: String?,
    canCall: Boolean,
    onRedial: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    val (dirIcon, dirTint, dirLabel) = when (entry.direction) {
        CallHistoryDirection.Outgoing -> Triple(PhosphorIcons.Bold.ArrowUpRight, palette.onlineGreen, "Outgoing")
        CallHistoryDirection.Incoming -> Triple(PhosphorIcons.Bold.ArrowDownLeft, palette.onlineGreen, "Incoming")
        CallHistoryDirection.Missed -> Triple(PhosphorIcons.Fill.PhoneDisconnect, palette.destructive, "Missed")
    }
    val durationText = formatCallDurationShort(entry.durationMs)
    val timeText = remember(entry.timestampMs, context) {
        if (entry.timestampMs > 0L) {
            DateUtils.formatDateTime(
                context,
                entry.timestampMs,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
            )
        } else {
            ""
        }
    }
    val subtitle = buildString {
        append(dirLabel)
        if (durationText != null) {
            append(" · ")
            append(durationText)
        }
        if (timeText.isNotEmpty()) {
            append(" · ")
            append(timeText)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canCall) {
                    Modifier.tactileClickable(onClick = onRedial, pressedScale = 0.985f)
                } else {
                    Modifier
                },
            )
            .padding(start = 18.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TactileAvatar(
            seedKey = entry.roomId,
            displayName = entry.roomName,
            avatarModel = matrixAvatarRequest(avatarMxc),
            size = 48.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.roomName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (entry.direction == CallHistoryDirection.Missed) FontWeight.Bold else FontWeight.SemiBold,
                color = if (entry.direction == CallHistoryDirection.Missed) {
                    palette.destructive
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .tactileClickable(onClick = onRedial, pressedScale = 0.88f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (entry.isVideo) PhosphorIcons.Fill.VideoCamera else PhosphorIcons.Fill.Phone,
                    contentDescription = "Call ${entry.roomName} again",
                    tint = palette.onlineGreen,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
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
