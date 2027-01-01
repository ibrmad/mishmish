package dev.chat.feature.roomlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.bold.Checks
import com.adamglin.phosphoricons.fill.Bell
import com.adamglin.phosphoricons.fill.BellSlash
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PushPin
import com.adamglin.phosphoricons.fill.VideoCamera
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.RoomSummaryUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoomQuickActionsBottomSheet(
    room: RoomSummaryUi,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onMarkRead: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit,
) {
    val palette = LocalChatPalette.current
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp),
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

            if (room.unreadCount > 0) {
                QuickSheetActionRow(
                    icon = PhosphorIcons.Bold.Checks,
                    label = "Mark as read",
                    tint = palette.accentContent,
                    onClick = onMarkRead,
                )
            }
            QuickSheetActionRow(
                icon = PhosphorIcons.Fill.PushPin,
                label = if (room.isPinned) "Unpin chat" else "Pin chat",
                tint = MaterialTheme.colorScheme.onSurface,
                onClick = onTogglePin,
            )
            QuickSheetActionRow(
                icon = if (room.isMuted) PhosphorIcons.Fill.Bell else PhosphorIcons.Fill.BellSlash,
                label = if (room.isMuted) "Unmute notifications" else "Mute notifications",
                tint = MaterialTheme.colorScheme.onSurface,
                onClick = onToggleMute,
            )
            HorizontalDivider(
                color = palette.divider,
                thickness = 1.dp,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            QuickSheetActionRow(
                icon = PhosphorIcons.Fill.Phone,
                label = "Start voice call",
                tint = palette.onlineGreen,
                onClick = onVoiceCall,
            )
            QuickSheetActionRow(
                icon = PhosphorIcons.Fill.VideoCamera,
                label = "Start video call",
                tint = MaterialTheme.colorScheme.onSurface,
                onClick = onVideoCall,
            )
        }
    }
}

@Composable
private fun QuickSheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .tactileClickable(onClick = onClick, pressedScale = 0.98f)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconMedallion(
            icon = icon,
            contentDescription = null,
            tint = tint,
            containerColor = palette.subtleSurface,
            visualSize = 38.dp,
            iconSize = 18.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
