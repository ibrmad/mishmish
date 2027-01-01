package dev.chat.feature.roomlist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.fill.Check
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.regular.ArrowsClockwise
import com.adamglin.phosphoricons.regular.Bell
import com.adamglin.phosphoricons.regular.CaretRight
import com.adamglin.phosphoricons.regular.Copy
import com.adamglin.phosphoricons.regular.Info
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import com.adamglin.phosphoricons.regular.Moon
import com.adamglin.phosphoricons.regular.PaperPlaneTilt
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.SignOut
import com.adamglin.phosphoricons.regular.Sun
import com.adamglin.phosphoricons.regular.Trash
import dev.chat.core.design.components.IconMedallion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileCard
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.media.matrixAvatarRequest
import dev.chat.core.rust.model.SyncStatusUi
import dev.chat.core.rust.model.ThemeMode
import dev.chat.core.rust.repo.AuthState
import dev.chat.core.rust.repo.ChatRepository
import kotlinx.coroutines.launch

@Composable
internal fun SettingsDestinationContent(
    repository: ChatRepository,
    authState: AuthState,
    syncStatus: SyncStatusUi,
    roomCount: Int,
    mutedCount: Int,
    hasNotificationPermission: Boolean = true,
    onConfigureNotifications: () -> Unit = {},
    onSendTestNotification: () -> Unit = {},
    onRetrySync: () -> Unit,
    onRequestSignOut: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeMode by repository.themeMode.collectAsStateWithLifecycle()
    val pushStatus by repository.pushStatus.collectAsStateWithLifecycle()
    val deviceVerificationState by repository.deviceVerificationState.collectAsStateWithLifecycle()
    val ownProfile by repository.ownProfile.collectAsStateWithLifecycle()

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var recoveryState by remember(authState) { mutableStateOf(repository.getE2eeRecoveryState()) }
    var showKeyBackupDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = repository.uploadOwnAvatar(context, uri)
                if (res.isFailure) {
                    repository.emitNoticeMessage("Couldn't update photo")
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        cacheBytes = repository.computeMediaCacheBytes()
        recoveryState = repository.getE2eeRecoveryState()
        repository.refreshDeviceVerificationState()
        if (authState is AuthState.Live) {
            repository.refreshOwnProfile()
        }
    }

    val identityLabel = when (authState) {
        is AuthState.Live -> authState.userId
        AuthState.OfflineDemo -> "Offline mode"
        else -> "Not signed in"
    }
    val displayHandleName = remember(authState, identityLabel, ownProfile) {
        when (authState) {
            is AuthState.Live -> ownProfile?.displayName?.takeIf { it.isNotBlank() }
                ?: identityLabel.removePrefix("@").substringBefore(":").replaceFirstChar { it.uppercase() }
            AuthState.OfflineDemo -> "Preview"
            else -> "Not signed in"
        }
    }
    val syncLabel = if (authState !is AuthState.Live) {
        "Not connected"
    } else {
        when (syncStatus) {
            SyncStatusUi.Connected -> "Connected"
            SyncStatusUi.Offline -> "Offline, waiting for network"
            is SyncStatusUi.Error -> "Connection paused"
            SyncStatusUi.Idle -> "Connecting…"
        }
    }
    val chatNoun = if (roomCount == 1) "chat" else "chats"
    val backupStatusLabel = when (recoveryState) {
        "Enabled" -> "Protected"
        "Incomplete" -> "Restore needed"
        "Disabled" -> "Off"
        else -> if (authState is AuthState.Live) "Checking" else "Preview"
    }
    val backupStatusColor = when (recoveryState) {
        "Enabled" -> palette.onlineGreen
        "Incomplete" -> palette.warning
        else -> palette.secondaryText
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 132.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        // Profile Hero Card
        item {
            TactileCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TactileAvatar(
                        seedKey = identityLabel,
                        displayName = displayHandleName,
                        avatarModel = matrixAvatarRequest(ownProfile?.avatarMxc, sizePx = 220),
                        size = 58.dp,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayHandleName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = identityLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(5.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val statusDotColor = when (syncStatus) {
                                SyncStatusUi.Connected -> palette.onlineGreen
                                SyncStatusUi.Offline, is SyncStatusUi.Error -> palette.warning
                                SyncStatusUi.Idle -> palette.secondaryText
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusDotColor),
                            )
                            Text(
                                text = syncLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                            )
                        }
                    }
                    if (authState is AuthState.Live) {
                        IconMedallion(
                            icon = PhosphorIcons.Regular.PencilSimple,
                            contentDescription = "Edit profile",
                            tint = MaterialTheme.colorScheme.onSurface,
                            containerColor = palette.subtleSurface,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                            onClick = { showEditProfileDialog = true },
                        )
                        IconMedallion(
                            icon = PhosphorIcons.Regular.Copy,
                            contentDescription = "Copy Matrix handle",
                            tint = MaterialTheme.colorScheme.onSurface,
                            containerColor = palette.subtleSurface,
                            visualSize = 38.dp,
                            iconSize = 18.dp,
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Mishmish handle", identityLabel))
                                repository.emitNoticeMessage("Copied $identityLabel")
                            },
                        )
                    }
                }
                HorizontalDivider(color = palette.divider, thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Chats",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryText,
                    )
                    Text(
                        text = buildString {
                            append("$roomCount $chatNoun")
                            if (mutedCount > 0) append(" · $mutedCount muted")
                        },
                        style = MaterialTheme.typography.labelLarge.tabular(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Appearance Card (Live System / Light / Dark switcher)
        item {
            SettingsSectionLabel("Appearance")
            Spacer(Modifier.height(6.dp))
            TactileCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconMedallion(
                            icon = if (palette.isDark) PhosphorIcons.Regular.Moon else PhosphorIcons.Regular.Sun,
                            contentDescription = null,
                            tint = palette.accentContent,
                            containerColor = palette.accentSoft,
                            visualSize = 38.dp,
                            iconSize = 19.dp,
                        )
                        Column {
                            Text(
                                text = "Theme",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (palette.isDark) "Dark" else "Light",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = palette.subtleSurface,
                        border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = mode == themeMode
                                val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                                val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) activeBg else Color.Transparent)
                                        .tactileClickable(
                                            onClick = { repository.setThemeMode(mode) },
                                            feedback = TactileFeedback.Tap,
                                            pressedScale = 0.95f,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) activeInk else palette.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Notifications Card (UnifiedPush + Android notification permission + test trigger)
        item {
            SettingsSectionLabel("Notifications")
            Spacer(Modifier.height(6.dp))
            TactileCard(modifier = Modifier.fillMaxWidth()) {
                val pushBadge = when {
                    !hasNotificationPermission -> "Allow"
                    pushStatus.registered -> "Active"
                    authState !is AuthState.Live -> "Preview"
                    else -> "Setup"
                }
                val pushBadgeColor = when {
                    !hasNotificationPermission -> palette.accentContent
                    pushStatus.registered -> palette.onlineGreen
                    else -> palette.secondaryText
                }
                val pushSubtitle = when {
                    !hasNotificationPermission -> "Allow Android notifications for new messages and calls"
                    authState !is AuthState.Live -> "Sign in to receive background alerts"
                    else -> pushStatus.statusDetail
                }
                SettingsRowItem(
                    icon = PhosphorIcons.Regular.Bell,
                    iconTint = if (pushStatus.registered && hasNotificationPermission) palette.onlineGreen else palette.accentContent,
                    iconBg = if (pushStatus.registered && hasNotificationPermission) palette.onlineSoft else palette.accentSoft,
                    title = "Background push",
                    subtitle = pushSubtitle,
                    trailingLabel = pushBadge,
                    trailingColor = pushBadgeColor,
                    onClick = onConfigureNotifications,
                )
                HorizontalDivider(
                    color = palette.divider,
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                )
                SettingsRowItem(
                    icon = PhosphorIcons.Regular.PaperPlaneTilt,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    iconBg = palette.subtleSurface,
                    title = "Send test notification",
                    subtitle = "Preview message alerts and quick reply",
                    onClick = onSendTestNotification,
                )
            }
        }

        // Privacy & Security Card (Device Verification + Key Backup + RAM Search)
        item {
            SettingsSectionLabel("Privacy & security")
            Spacer(Modifier.height(6.dp))
            TactileCard(modifier = Modifier.fillMaxWidth()) {
                val isDeviceVerified = deviceVerificationState == "Verified"
                val verifyBadge = when {
                    authState !is AuthState.Live -> "Preview"
                    isDeviceVerified -> "Verified"
                    deviceVerificationState == "Unverified" -> "Verify"
                    else -> "Check"
                }
                val verifySubtitle = when {
                    authState !is AuthState.Live -> "Sign in to verify your devices"
                    isDeviceVerified -> "This phone is trusted across your account"
                    else -> "Match emojis with another signed-in device"
                }
                SettingsRowItem(
                    icon = PhosphorIcons.Fill.Check,
                    iconTint = if (isDeviceVerified) palette.onlineGreen else palette.accentContent,
                    iconBg = if (isDeviceVerified) palette.onlineSoft else palette.accentSoft,
                    title = "Device verification",
                    subtitle = verifySubtitle,
                    trailingLabel = verifyBadge,
                    trailingColor = if (isDeviceVerified) palette.onlineGreen else palette.accentContent,
                    onClick = if (authState is AuthState.Live && !isDeviceVerified) {
                        { repository.startSelfVerification() }
                    } else {
                        null
                    },
                )
                HorizontalDivider(
                    color = palette.divider,
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                )
                SettingsRowItem(
                    icon = PhosphorIcons.Fill.Lock,
                    iconTint = if (recoveryState == "Enabled") palette.onlineGreen else palette.accentContent,
                    iconBg = if (recoveryState == "Enabled") palette.onlineSoft else palette.accentSoft,
                    title = "Chat key backup",
                    subtitle = "Keep older messages readable on new phones",
                    trailingLabel = backupStatusLabel,
                    trailingColor = backupStatusColor,
                    onClick = if (authState is AuthState.Live) {
                        {
                            recoveryState = repository.getE2eeRecoveryState()
                            showKeyBackupDialog = true
                        }
                    } else {
                        null
                    },
                )
                HorizontalDivider(
                    color = palette.divider,
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                )
                SettingsRowItem(
                    icon = PhosphorIcons.Regular.MagnifyingGlass,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    iconBg = palette.subtleSurface,
                    title = "Message search",
                    subtitle = "Stored in memory only, never saved to disk",
                    trailingLabel = "Private",
                    trailingColor = palette.onlineGreen,
                    onClick = null,
                )
            }
        }

        // Storage & Cache Card (Real Cache Size + One-Tap Clear)
        item {
            SettingsSectionLabel("Storage")
            Spacer(Modifier.height(6.dp))
            TactileCard(modifier = Modifier.fillMaxWidth()) {
                SettingsRowItem(
                    icon = PhosphorIcons.Regular.Trash,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    iconBg = palette.subtleSurface,
                    title = "Storage & cache",
                    subtitle = "Cached photos, videos, and stickers",
                    trailingLabel = formatByteSize(cacheBytes),
                    trailingColor = palette.accentContent,
                    onClick = { showClearCacheDialog = true },
                )
            }
        }

        // Connection, About & Account Actions Card
        item {
            SettingsSectionLabel("Account")
            Spacer(Modifier.height(6.dp))
            TactileCard(modifier = Modifier.fillMaxWidth()) {
                SettingsRowItem(
                    icon = PhosphorIcons.Regular.ArrowsClockwise,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    iconBg = palette.subtleSurface,
                    title = "Reconnect",
                    subtitle = "Sync messages now",
                    onClick = {
                        onRetrySync()
                        repository.emitNoticeMessage("Reconnecting…")
                    },
                )
                HorizontalDivider(
                    color = palette.divider,
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                )
                SettingsRowItem(
                    icon = PhosphorIcons.Regular.Info,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    iconBg = palette.subtleSurface,
                    title = "About Mishmish",
                    subtitle = "mishmi.sh · v0.1.0",
                    onClick = { showAboutDialog = true },
                )
                HorizontalDivider(
                    color = palette.divider,
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                )
                SettingsRowItem(
                    icon = PhosphorIcons.Regular.SignOut,
                    iconTint = palette.destructive,
                    iconBg = palette.destructiveSoft,
                    title = "Sign out",
                    titleColor = palette.destructive,
                    subtitle = "Removes your session and local keys from this phone",
                    showChevron = false,
                    onClick = onRequestSignOut,
                )
            }
        }
    }

    if (showKeyBackupDialog) {
        KeyBackupDialog(
            repository = repository,
            currentState = recoveryState,
            onDismiss = {
                recoveryState = repository.getE2eeRecoveryState()
                showKeyBackupDialog = false
            },
            onStateUpdated = { next -> recoveryState = next },
        )
    }

    if (showClearCacheDialog) {
        ClearCacheDialog(
            cacheSizeLabel = formatByteSize(cacheBytes),
            onDismiss = { showClearCacheDialog = false },
            onConfirmClear = {
                showClearCacheDialog = false
                scope.launch {
                    cacheBytes = repository.clearMediaCache()
                }
            },
        )
    }

    if (showAboutDialog) {
        AboutMishmishDialog(onDismiss = { showAboutDialog = false })
    }

    if (showEditProfileDialog && authState is AuthState.Live) {
        EditProfileDialog(
            userId = identityLabel,
            initialDisplayName = ownProfile?.displayName.orEmpty(),
            avatarMxc = ownProfile?.avatarMxc,
            onPickPhoto = {
                avatarPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onRemovePhoto = {
                scope.launch {
                    val res = repository.removeOwnAvatar()
                    if (res.isFailure) {
                        repository.emitNoticeMessage("Couldn't remove photo")
                    }
                }
            },
            onSaveDisplayName = { newName ->
                showEditProfileDialog = false
                scope.launch {
                    val res = repository.updateOwnDisplayName(newName)
                    if (res.isFailure) {
                        repository.emitNoticeMessage("Couldn't update display name")
                    }
                }
            },
            onDismiss = { showEditProfileDialog = false },
        )
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    val palette = LocalChatPalette.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = palette.secondaryText,
        modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp),
    )
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailingLabel: String? = null,
    trailingColor: Color = LocalChatPalette.current.secondaryText,
    showChevron: Boolean = true,
    onClick: (() -> Unit)?,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .then(
                if (onClick != null) {
                    Modifier.tactileClickable(onClick = onClick, pressedScale = 0.985f)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconMedallion(
            icon = icon,
            contentDescription = null,
            tint = iconTint,
            containerColor = iconBg,
            visualSize = 38.dp,
            iconSize = 19.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailingLabel != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = trailingLabel,
                style = MaterialTheme.typography.labelMedium.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = trailingColor,
            )
        }
        if (onClick != null && showChevron) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = PhosphorIcons.Regular.CaretRight,
                contentDescription = null,
                tint = palette.secondaryText.copy(alpha = 0.55f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

internal fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes < kb -> "$bytes B"
        bytes < mb -> "%.1f KB".format(bytes / kb)
        bytes < gb -> "%.1f MB".format(bytes / mb)
        else -> "%.2f GB".format(bytes / gb)
    }
}
