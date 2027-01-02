package dev.chat.feature.timeline.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.regular.Prohibit
import com.adamglin.phosphoricons.regular.ShieldCheck
import com.adamglin.phosphoricons.regular.UserMinus
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.DirectoryUserUi
import dev.chat.core.rust.model.RoomMemberUi
import dev.chat.core.rust.repo.ChatRepository
import kotlinx.coroutines.delay

@Composable
internal fun EditGroupDialog(
    initialName: String,
    initialTopic: String,
    onDismiss: () -> Unit,
    onSave: (name: String, topic: String) -> Unit,
) {
    val palette = LocalChatPalette.current
    var name by remember(initialName) { mutableStateOf(initialName) }
    var topic by remember(initialTopic) { mutableStateOf(initialTopic) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            BlurBehindWindow()
            Text("Edit group", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Group name") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.cardBorder,
                        focusedLabelColor = palette.accentContent,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Topic") },
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.cardBorder,
                        focusedLabelColor = palette.accentContent,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.trim().isNotEmpty(),
                onClick = { onSave(name.trim(), topic.trim()) },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Save", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Cancel", color = palette.secondaryText)
            }
        },
    )
}

@Composable
internal fun LeaveRoomDialog(
    isDirect: Boolean,
    displayTitle: String,
    onDismiss: () -> Unit,
    onConfirmLeave: () -> Unit,
) {
    val palette = LocalChatPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            BlurBehindWindow()
            Text(
                text = if (isDirect) "Leave this chat?" else "Leave $displayTitle?",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = "You will no longer receive messages from this conversation unless re-invited.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondaryText,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmLeave,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.destructiveFill,
                    contentColor = Color.White,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Leave", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Cancel", color = palette.secondaryText)
            }
        },
    )
}

@Composable
internal fun InviteMemberDialog(
    repository: ChatRepository,
    onDismiss: () -> Unit,
    onInvite: (String) -> Unit,
) {
    val palette = LocalChatPalette.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<DirectoryUserUi>>(emptyList()) }
    var hasSearched by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = emptyList()
            hasSearched = false
            return@LaunchedEffect
        }
        hasSearched = false
        delay(180)
        results = repository.searchUserDirectory(q)
        hasSearched = true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            BlurBehindWindow()
            Text("Invite member", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search name or @handle:server") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.cardBorder,
                        focusedLabelColor = palette.accentContent,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hasSearched && results.isEmpty() && query.trim().length >= 2) {
                    Text(
                        text = "No matching people found",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                results.take(4).forEach { user ->
                    val avatarReq = remember(user.avatarMxc) { matrixAvatarRequest(user.avatarMxc) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .tactileClickable(onClick = { onInvite(user.userId) })
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TactileAvatar(
                            seedKey = user.userId,
                            displayName = user.displayName,
                            avatarModel = avatarReq,
                            size = 34.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = user.userId,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val clean = query.trim()
            val validHandle = clean.startsWith("@") && clean.contains(":")
            Button(
                onClick = { if (validHandle) onInvite(clean) },
                enabled = validHandle,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Invite", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Cancel", color = palette.secondaryText)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemberActionsBottomSheet(
    member: RoomMemberUi,
    canChangeRole: Boolean,
    onDismiss: () -> Unit,
    onSetPowerLevel: (Long) -> Unit,
    onKick: () -> Unit,
    onBan: () -> Unit,
) {
    val palette = LocalChatPalette.current
    var confirmBan by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.canvasBackground,
        shape = MishmishSheetShape,
        dragHandle = { MishmishSheetDragHandle() },
        scrimColor = Color.Black.copy(alpha = 0.14f),
    ) {
        BlurBehindWindow()
        val cardBorder = BorderStroke(
            width = 0.5.dp,
            color = palette.cardBorder.copy(alpha = if (palette.isDark) 0.72f else 0.55f),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                val memberAvatarReq = remember(member.avatarMxc) { matrixAvatarRequest(member.avatarMxc) }
                TactileAvatar(
                    seedKey = member.userId,
                    displayName = member.displayName,
                    avatarModel = memberAvatarReq,
                    size = 44.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = member.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = member.userId,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.cardSurface,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (canChangeRole && !member.isInvited) {
                        val isMod = member.powerLevel >= 50L
                        MemberActionSheetRow(
                            icon = PhosphorIcons.Regular.ShieldCheck,
                            label = if (isMod) "Remove moderator role" else "Make moderator",
                            tint = MaterialTheme.colorScheme.onSurface,
                            medallionBg = palette.subtleSurface,
                            onClick = { onSetPowerLevel(if (isMod) 0L else 50L) },
                        )
                        HorizontalDivider(
                            color = palette.divider.copy(alpha = 0.72f),
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                        )
                    }

                    MemberActionSheetRow(
                        icon = PhosphorIcons.Regular.UserMinus,
                        label = if (member.isInvited) "Cancel invite" else "Remove from group",
                        tint = palette.destructive,
                        medallionBg = palette.destructiveSoft,
                        onClick = onKick,
                    )

                    HorizontalDivider(
                        color = palette.divider.copy(alpha = 0.72f),
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                    )

                    MemberActionSheetRow(
                        icon = PhosphorIcons.Regular.Prohibit,
                        label = "Ban from group",
                        tint = palette.destructive,
                        medallionBg = palette.destructiveSoft,
                        onClick = { confirmBan = true },
                    )
                }
            }
        }
    }

    if (confirmBan) {
        AlertDialog(
            onDismissRequest = { confirmBan = false },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text("Ban ${member.displayName}?", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Text(
                    text = "They will be removed and prevented from rejoining this group unless unbanned.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmBan = false
                        onBan()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.destructiveFill,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Ban", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmBan = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }
}

@Composable
private fun MemberActionSheetRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    medallionBg: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .tactileClickable(onClick = onClick, pressedScale = 0.985f)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconMedallion(
            icon = icon,
            contentDescription = null,
            tint = tint,
            containerColor = medallionBg,
            visualSize = 38.dp,
            iconSize = 18.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}
