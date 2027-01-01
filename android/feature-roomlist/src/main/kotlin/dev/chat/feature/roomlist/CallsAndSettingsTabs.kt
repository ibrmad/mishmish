package dev.chat.feature.roomlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.VideoCamera
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileCard
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.RoomSummaryUi
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun CallsDestinationContent(
    rooms: ImmutableList<RoomSummaryUi>,
    onStartVoiceCall: (RoomSummaryUi) -> Unit,
    onStartVideoCall: (RoomSummaryUi) -> Unit,
) {
    val palette = LocalChatPalette.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                text = "Calls",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (rooms.isEmpty()) {
            item {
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
            item {
                TactileCard(modifier = Modifier.fillMaxWidth()) {
                    rooms.forEachIndexed { index, room ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TactileAvatar(
                                seedKey = room.roomId,
                                displayName = room.displayName,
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
                                    } else {
                                        "Voice & video"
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
                                onClick = { onStartVoiceCall(room) },
                            )
                            IconMedallion(
                                icon = PhosphorIcons.Fill.VideoCamera,
                                contentDescription = "Video call ${room.displayName}",
                                tint = MaterialTheme.colorScheme.onSurface,
                                containerColor = palette.subtleSurface,
                                visualSize = 40.dp,
                                onClick = { onStartVideoCall(room) },
                            )
                        }
                        if (index < rooms.lastIndex) {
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
