package dev.chat.feature.timeline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.TimelineRowUi
import kotlinx.collections.immutable.ImmutableList

/**
 * Destination picker for forwarding a timeline message to another joined chat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ForwardTargetBottomSheet(
    rows: ImmutableList<TimelineRowUi>,
    currentRoomId: String,
    rooms: ImmutableList<RoomSummaryUi>,
    onSelectRoom: (RoomSummaryUi) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    var filter by remember { mutableStateOf("") }
    var forwarded by remember { mutableStateOf(false) }

    val candidateRooms = remember(rooms, filter, currentRoomId) {
        val q = filter.trim().lowercase()
        val matching = rooms.filter {
            !it.isInvited && (q.isEmpty() || it.displayName.lowercase().contains(q))
        }
        // Surface other chats first while still allowing forwarding to the same chat
        matching.sortedBy { it.roomId == currentRoomId }
    }
    val title = if (rows.size <= 1) "Forward message" else "Forward ${rows.size} messages"
    val snippet = remember(rows) {
        if (rows.size == 1) {
            rows.first().previewSnippet().take(90)
        } else {
            val firstPreview = rows.firstOrNull()?.previewSnippet()?.take(56).orEmpty()
            if (firstPreview.isNotEmpty()) "$firstPreview + ${rows.size - 1} more"
            else "${rows.size} selected messages"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        shape = MishmishSheetShape,
        dragHandle = { MishmishSheetDragHandle() },
        scrimColor = Color.Black.copy(alpha = 0.14f),
    ) {
        BlurBehindWindow()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = snippet,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Search chats") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.cardBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            if (candidateRooms.isEmpty()) {
                Text(
                    text = "No matching chats",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(
                        items = candidateRooms,
                        key = { it.roomId },
                        contentType = { "forward_target" },
                    ) { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .tactileClickable(
                                    enabled = !forwarded,
                                    onClick = {
                                        if (forwarded) return@tactileClickable
                                        forwarded = true
                                        onSelectRoom(target)
                                    },
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.98f,
                                )
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val avatarModel = remember(target.avatarMxc) { matrixAvatarRequest(target.avatarMxc) }
                            TactileAvatar(
                                seedKey = target.roomId,
                                displayName = target.displayName,
                                avatarModel = avatarModel,
                                size = 44.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = target.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when {
                                        target.roomId == currentRoomId -> "Current chat"
                                        target.isDirect -> "Direct chat"
                                        else -> "Group chat"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                )
                            }
                        }
                        HorizontalDivider(color = palette.divider, thickness = 1.dp)
                    }
                }
            }
        }
    }
}
