package dev.chat.app.navigation

import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Immutable
data class SharedContentIntent(
    val text: String? = null,
    val uris: ImmutableList<Uri> = persistentListOf(),
    val preselectedRoomId: String? = null,
)

/**
 * Explicit destination picker for external Android Share Sheet (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)
 * and Direct Share shortcut payloads so external apps can never auto-send without user confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareTargetBottomSheet(
    payload: SharedContentIntent,
    rooms: ImmutableList<RoomSummaryUi>,
    onSelectRoom: (RoomSummaryUi) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    var filter by remember { mutableStateOf("") }
    val preselectedRoom = remember(rooms, payload.preselectedRoomId) {
        payload.preselectedRoomId?.let { id ->
            rooms.find { !it.isInvited && it.roomId == id }
        }
    }
    val joinedRooms = remember(rooms, filter, preselectedRoom) {
        val q = filter.trim().lowercase()
        rooms.filter {
            !it.isInvited &&
                (q.isNotEmpty() || it.roomId != preselectedRoom?.roomId) &&
                (q.isEmpty() || it.displayName.lowercase().contains(q))
        }
    }
    val summaryLabel = remember(payload) {
        val count = payload.uris.size
        when {
            count > 1 -> "Send $count items to a chat"
            count == 1 -> "Send attachment to a chat"
            !payload.text.isNullOrBlank() -> payload.text.trim().take(80)
            else -> "Send to a chat"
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
                text = "Share to Mishmish",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = summaryLabel,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (preselectedRoom != null && filter.isBlank()) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = palette.accentSoft,
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TactileAvatar(
                            seedKey = preselectedRoom.roomId,
                            displayName = preselectedRoom.displayName,
                            avatarModel = matrixAvatarRequest(preselectedRoom.avatarMxc),
                            size = 44.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preselectedRoom.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Selected shortcut",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accentContent,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = { onSelectRoom(preselectedRoom) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Send", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = {
                    Text(if (preselectedRoom != null) "Or choose another chat" else "Filter chats")
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.cardBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            if (joinedRooms.isEmpty() && preselectedRoom == null) {
                Text(
                    text = "No matching chats",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else if (joinedRooms.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(joinedRooms, key = { it.roomId }) { room ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .tactileClickable(
                                    onClick = { onSelectRoom(room) },
                                    feedback = TactileFeedback.Confirm,
                                    pressedScale = 0.98f,
                                )
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TactileAvatar(
                                seedKey = room.roomId,
                                displayName = room.displayName,
                                avatarModel = matrixAvatarRequest(room.avatarMxc),
                                size = 44.dp,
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
                                    text = if (room.isDirect) "Direct chat" else "Group chat",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                )
                            }
                        }
                        HorizontalDivider(color = palette.divider, thickness = 1.dp)
                    }
                }
            } else {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
