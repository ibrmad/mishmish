package dev.chat.feature.timeline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.DirectoryUserUi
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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    containerColor = palette.destructive,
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

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(180)
        results = repository.searchUserDirectory(q)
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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                results.take(4).forEach { user ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .tactileClickable(onClick = { onInvite(user.userId) })
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TactileAvatar(seedKey = user.userId, displayName = user.displayName, size = 34.dp)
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
