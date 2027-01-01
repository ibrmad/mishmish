package dev.chat.feature.roomlist

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import dev.chat.core.design.components.TactileCard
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
) {
    val palette = LocalChatPalette.current
    val joinedRooms = remember(rooms) { rooms.filterNot { it.isInvited } }
    val roomById = remember(joinedRooms) { joinedRooms.associateBy { it.roomId } }
    val recentCalls = remember(callHistory) { callHistory.take(15) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "calls_title") {
            Text(
                text = "Calls",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (callHistory.isNotEmpty()) {
            item(key = "recent_calls_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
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

            item(key = "recent_calls_card") {
                TactileCard(modifier = Modifier.fillMaxWidth()) {
                    recentCalls.forEachIndexed { index, entry ->
                        val targetRoom = roomById[entry.roomId]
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
                                color = palette.divider,
                                thickness = 1.dp,
                                modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                            )
                        }
                    }
                }
            }
        }

        if (joinedRooms.isEmpty()) {
            item(key = "calls_empty") {
                TactileCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "Start a voice or video call",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Start a conversation first, then call directly from here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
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
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }

            item(key = "start_call_rooms") {
                TactileCard(modifier = Modifier.fillMaxWidth()) {
                    joinedRooms.forEachIndexed { index, room ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TactileAvatar(
                                seedKey = room.roomId,
                                displayName = room.displayName,
                                avatarModel = matrixAvatarRequest(room.avatarMxc),
                                size = 46.dp,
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
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (room.activeCallParticipants > 0) {
                                        palette.onlineGreen
                                    } else {
                                        palette.secondaryText
                                    },
                                )
                            }
                            IconMedallion(
                                icon = PhosphorIcons.Fill.Phone,
                                contentDescription = "Voice call ${room.displayName}",
                                tint = palette.onlineGreen,
                                containerColor = palette.onlineSoft,
                                visualSize = 40.dp,
                                iconSize = 18.dp,
                                onClick = { onStartVoiceCall(room) },
                            )
                            IconMedallion(
                                icon = PhosphorIcons.Fill.VideoCamera,
                                contentDescription = "Video call ${room.displayName}",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = palette.subtleSurface,
                                visualSize = 40.dp,
                                iconSize = 18.dp,
                                onClick = { onStartVideoCall(room) },
                            )
                        }
                        if (index < joinedRooms.lastIndex) {
                            HorizontalDivider(
                                color = palette.divider,
                                thickness = 1.dp,
                                modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                            )
                        }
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TactileAvatar(
            seedKey = entry.roomId,
            displayName = entry.roomName,
            avatarModel = matrixAvatarRequest(avatarMxc),
            size = 46.dp,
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
            IconMedallion(
                icon = if (entry.isVideo) PhosphorIcons.Fill.VideoCamera else PhosphorIcons.Fill.Phone,
                contentDescription = "Call ${entry.roomName} again",
                tint = palette.onlineGreen,
                containerColor = palette.onlineSoft,
                visualSize = 40.dp,
                iconSize = 18.dp,
                onClick = onRedial,
            )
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
