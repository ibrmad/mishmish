package dev.chat.feature.roomlist

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.regular.Copy
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.MishmishBrandBadge
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.repo.ChatRepository
import kotlinx.coroutines.launch

@Composable
internal fun KeyBackupDialog(
    repository: ChatRepository,
    currentState: String,
    onDismiss: () -> Unit,
    onStateUpdated: (String) -> Unit,
) {
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember(currentState) { mutableStateOf(currentState) }
    var savedKey by remember { mutableStateOf<String?>(null) }
    var enteredKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        savedKey = repository.loadSavedRecoveryKey()
    }

    fun copyKey(key: String) {
        val appCtx = context.applicationContext
        val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipLabel = "Mishmish Recovery Key"
        val clip = ClipData.newPlainText(clipLabel, key).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }
        cm.setPrimaryClip(clip)
        val copiedTimestamp = cm.primaryClipDescription?.timestamp ?: 0L
        Handler(Looper.getMainLooper()).postDelayed(
            {
                try {
                    // Inspect only primaryClipDescription (never primaryClip) so we never
                    // trigger Android 12+ "pasted from clipboard" toasts.
                    val desc = cm.primaryClipDescription ?: return@postDelayed
                    val sameLabel = desc.label?.toString() == clipLabel
                    val sameTime = copiedTimestamp == 0L || desc.timestamp == copiedTimestamp
                    if (sameLabel && sameTime) {
                        cm.clearPrimaryClip()
                    }
                } catch (_: Exception) {
                    // Best-effort auto-clear while app has focus
                }
            },
            60_000L,
        )
        repository.emitNoticeMessage("Recovery key copied")
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.cardSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            BlurBehindWindow()
            Text(
                text = "Chat key backup",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = when (state) {
                        "Enabled" -> "Your message keys are backed up. Keep your recovery key in a password manager so you can restore history on a new phone."
                        "Incomplete" -> "A key backup exists on your server. Enter your recovery key to read older messages on this phone."
                        else -> "Back up your keys so you can read older messages if you sign in on a new phone. Save the recovery key somewhere safe."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                )

                savedKey?.let { key ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.subtleSurface,
                        border = BorderStroke(0.75.dp, palette.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactileClickable(
                                onClick = { copyKey(key) },
                                role = Role.Button,
                                onClickLabel = "Copy recovery key",
                                pressedScale = 0.98f,
                            ),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Your recovery key",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accentContent,
                                )
                                Icon(
                                    imageVector = PhosphorIcons.Regular.Copy,
                                    contentDescription = null,
                                    tint = palette.accentContent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text = key,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                if (state == "Incomplete" || state == "Enabled") {
                    OutlinedTextField(
                        value = enteredKey,
                        onValueChange = { enteredKey = it },
                        label = { Text("Enter recovery key") },
                        placeholder = { Text("EsXX xxxx xxxx …") },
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
                }

                feedback?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isError) palette.destructiveSoft else palette.onlineSoft,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isError) palette.destructive else palette.onlineGreen,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            when {
                state == "Disabled" -> {
                    Button(
                        onClick = {
                            busy = true
                            feedback = null
                            scope.launch {
                                val res = repository.enableE2eeRecovery()
                                busy = false
                                res.fold(
                                    onSuccess = { key ->
                                        savedKey = key
                                        state = "Enabled"
                                        isError = false
                                        feedback = "Backup enabled. Copy your recovery key above and save it somewhere safe."
                                        onStateUpdated("Enabled")
                                    },
                                    onFailure = { e ->
                                        isError = true
                                        feedback = formatKeyBackupError(e, "Couldn't enable backup. Try again.")
                                    },
                                )
                            }
                        },
                        enabled = !busy,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text("Enable backup", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                enteredKey.isNotBlank() -> {
                    Button(
                        onClick = {
                            busy = true
                            feedback = null
                            scope.launch {
                                val res = repository.recoverE2ee(enteredKey)
                                busy = false
                                res.fold(
                                    onSuccess = {
                                        savedKey = enteredKey.trim()
                                        enteredKey = ""
                                        state = "Enabled"
                                        isError = false
                                        feedback = "Message history unlocked and restored."
                                        onStateUpdated("Enabled")
                                    },
                                    onFailure = { e ->
                                        isError = true
                                        feedback = formatKeyBackupError(e, "That recovery key didn't match. Check it and try again.")
                                    },
                                )
                            }
                        },
                        enabled = !busy,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text("Restore", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                else -> {
                    Button(
                        onClick = onDismiss,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Done", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        },
        dismissButton = {
            if (state == "Disabled" || enteredKey.isNotBlank()) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Close", color = palette.secondaryText)
                }
            }
        },
    )
}

@Composable
internal fun ClearCacheDialog(
    cacheSizeLabel: String,
    onDismiss: () -> Unit,
    onConfirmClear: () -> Unit,
) {
    val palette = LocalChatPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            BlurBehindWindow()
            Text("Clear media cache?", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Text(
                text = "This frees $cacheSizeLabel of cached media. Your chats and account stay untouched.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondaryText,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmClear,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Clear cache", style = MaterialTheme.typography.labelLarge)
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
internal fun AboutMishmishDialog(
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            BlurBehindWindow()
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MishmishBrandBadge(size = 64.dp)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Mishmish",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "mishmi.sh · v0.1.0",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.secondaryText,
                )
            }
        },
        text = {
            Text(
                text = "Private messaging and calls on Matrix.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondaryText,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Close", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

@Composable
internal fun EditProfileDialog(
    userId: String,
    initialDisplayName: String,
    avatarMxc: String?,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSaveDisplayName: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    var nameDraft by remember(initialDisplayName) { mutableStateOf(initialDisplayName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        shape = RoundedCornerShape(26.dp),
        title = {
            BlurBehindWindow()
            Text(
                text = "Edit profile",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            val avatarModel = remember(avatarMxc) {
                dev.chat.core.rust.media.matrixAvatarRequest(avatarMxc, sizePx = 256)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                dev.chat.core.design.components.TactileAvatar(
                    seedKey = userId,
                    displayName = nameDraft.ifBlank { userId },
                    avatarModel = avatarModel,
                    size = 76.dp,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onPickPhoto,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (avatarMxc != null) "Change photo" else "Add photo",
                            color = palette.accentContent,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    if (avatarMxc != null) {
                        TextButton(
                            onClick = onRemovePhoto,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = "Remove",
                                color = palette.destructive,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { if (it.length <= 64) nameDraft = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.cardBorder,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveDisplayName(nameDraft) },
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

private fun formatKeyBackupError(error: Throwable, fallback: String): String {
    val raw = error.message.orEmpty()
    return when {
        raw.contains("http", ignoreCase = true) ||
            raw.contains("dns", ignoreCase = true) ||
            raw.contains("timed out", ignoreCase = true) ||
            raw.contains("connection", ignoreCase = true) ->
            "Couldn't reach your server. Check your connection and try again."
        raw.contains("invalid", ignoreCase = true) ||
            raw.contains("decode", ignoreCase = true) ||
            raw.contains("base58", ignoreCase = true) ->
            "That recovery key looks invalid. Check for typos and try again."
        else -> fallback
    }
}
