package dev.chat.feature.roomlist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import com.adamglin.phosphoricons.regular.Devices
import com.adamglin.phosphoricons.regular.EyeSlash
import com.adamglin.phosphoricons.regular.Fingerprint
import com.adamglin.phosphoricons.regular.Info
import com.adamglin.phosphoricons.regular.Link
import com.adamglin.phosphoricons.regular.MagnifyingGlass
import com.adamglin.phosphoricons.regular.PaperPlaneTilt
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.SignOut
import com.adamglin.phosphoricons.regular.Trash
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.chatMotionSpec
import dev.chat.core.design.components.mirrorInRtl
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
    onToggleAppLock: (Boolean) -> Unit = {},
    onRetrySync: () -> Unit,
    onRequestSignOut: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeMode by repository.themeMode.collectAsStateWithLifecycle()
    val appLockEnabled by repository.appLockEnabled.collectAsStateWithLifecycle()
    val screenSecurityEnabled by repository.screenSecurityEnabled.collectAsStateWithLifecycle()
    val pushStatus by repository.pushStatus.collectAsStateWithLifecycle()
    val deviceVerificationState by repository.deviceVerificationState.collectAsStateWithLifecycle()
    val ownProfile by repository.ownProfile.collectAsStateWithLifecycle()
    val linkPreviewsEnabled by repository.linkPreviewsEnabled.collectAsStateWithLifecycle()

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var recoveryState by remember(authState) { mutableStateOf(repository.getE2eeRecoveryState()) }
    var showKeyBackupDialog by remember { mutableStateOf(false) }
    var showActiveDevicesSheet by remember { mutableStateOf(false) }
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
        contentPadding = PaddingValues(top = 14.dp, bottom = 128.dp),
    ) {
        item(key = "settings_title") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        // Full-bleed Profile Header (no outer card box)
        item(key = "profile_header") {
            val ownAvatarModel = remember(ownProfile?.avatarMxc) {
                matrixAvatarRequest(ownProfile?.avatarMxc, sizePx = 240)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TactileAvatar(
                    seedKey = identityLabel,
                    displayName = displayHandleName,
                    avatarModel = ownAvatarModel,
                    size = 62.dp,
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
                    Spacer(Modifier.height(2.dp))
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
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusDotColor),
                        )
                        Text(
                            text = buildString {
                                append(syncLabel)
                                append(" · $roomCount $chatNoun")
                                if (mutedCount > 0) append(" · $mutedCount muted")
                            },
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (authState is AuthState.Live) {
                    SettingsActionIcon(
                        icon = PhosphorIcons.Regular.PencilSimple,
                        contentDescription = "Edit profile",
                        onClick = { showEditProfileDialog = true },
                    )
                    SettingsActionIcon(
                        icon = PhosphorIcons.Regular.Copy,
                        contentDescription = "Copy handle",
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Mishmish handle", identityLabel))
                            repository.emitNoticeMessage("Copied $identityLabel")
                        },
                    )
                }
            }
            SettingsSectionDivider()
        }

        // Appearance (Sleek unboxed segmented switcher)
        item(key = "appearance_section") {
            SettingsSectionLabel("Appearance")
            Surface(
                shape = CircleShape,
                color = palette.subtleSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = mode == themeMode
                        val activeBg = if (palette.isDark) Color(0xFFF5F0E9) else Color(0xFF241F1C)
                        val activeInk = if (palette.isDark) Color(0xFF171412) else Color(0xFFFAF7F2)
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) activeBg else Color.Transparent,
                            animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                            label = "theme_pill_bg",
                        )
                        val pillInk by animateColorAsState(
                            targetValue = if (selected) activeInk else palette.secondaryText,
                            animationSpec = chatMotionSpec(ChatMotion.ease(180)),
                            label = "theme_pill_ink",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(pillBg)
                                .tactileClickable(
                                    onClick = { repository.setThemeMode(mode) },
                                    role = Role.Tab,
                                    feedback = TactileFeedback.Tap,
                                    pressedScale = 0.95f,
                                )
                                .semantics { this.selected = selected },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = pillInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SettingsSectionDivider()
        }

        // Notifications
        item(key = "notifications_section") {
            SettingsSectionLabel("Notifications")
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
                title = "Background push",
                subtitle = pushSubtitle,
                trailingLabel = pushBadge,
                trailingColor = pushBadgeColor,
                onClick = onConfigureNotifications,
            )
            SettingsInsetDivider()
            SettingsRowItem(
                icon = PhosphorIcons.Regular.PaperPlaneTilt,
                iconTint = palette.secondaryText,
                title = "Send test notification",
                subtitle = "Preview message alerts and quick reply",
                mirrorIconInRtl = true,
                onClick = onSendTestNotification,
            )
            SettingsSectionDivider()
        }

        // Privacy & Security
        item(key = "privacy_section") {
            SettingsSectionLabel("Privacy & security")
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
                else -> "Scan a QR code or match emojis with another device"
            }
            SettingsRowItem(
                icon = PhosphorIcons.Fill.Check,
                iconTint = if (isDeviceVerified) palette.onlineGreen else palette.accentContent,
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
            SettingsInsetDivider()
            SettingsRowItem(
                icon = PhosphorIcons.Regular.Devices,
                iconTint = palette.accentContent,
                title = "Signed-in devices",
                subtitle = if (authState is AuthState.Live) {
                    "Review and sign out other phones or browsers"
                } else {
                    "Sign in to manage your devices"
                },
                onClick = if (authState is AuthState.Live) {
                    { showActiveDevicesSheet = true }
                } else {
                    null
                },
            )
            SettingsInsetDivider()
            SettingsRowItem(
                icon = PhosphorIcons.Fill.Lock,
                iconTint = if (recoveryState == "Enabled") palette.onlineGreen else palette.accentContent,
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
            SettingsInsetDivider()
            SettingsToggleRowItem(
                icon = PhosphorIcons.Regular.Fingerprint,
                iconTint = if (appLockEnabled) palette.onlineGreen else palette.secondaryText,
                title = "App lock",
                subtitle = "Require fingerprint, face, or PIN to open Mishmish",
                checked = appLockEnabled,
                enabled = authState is AuthState.Live,
                onCheckedChange = onToggleAppLock,
            )
            SettingsInsetDivider()
            SettingsToggleRowItem(
                icon = PhosphorIcons.Regular.EyeSlash,
                iconTint = if (screenSecurityEnabled) palette.onlineGreen else palette.secondaryText,
                title = "Block screenshots",
                subtitle = "Hide previews in recent apps and block screen captures",
                checked = screenSecurityEnabled,
                enabled = true,
                onCheckedChange = { enabled ->
                    repository.setScreenSecurityEnabled(enabled)
                },
            )
            SettingsInsetDivider()
            SettingsToggleRowItem(
                icon = PhosphorIcons.Regular.Link,
                iconTint = if (linkPreviewsEnabled) palette.accentContent else palette.secondaryText,
                title = "Link previews",
                subtitle = "Show titles and thumbnails via your server. Off by default.",
                checked = linkPreviewsEnabled,
                enabled = true,
                onCheckedChange = repository::setLinkPreviewsEnabled,
            )
            SettingsInsetDivider()
            SettingsRowItem(
                icon = PhosphorIcons.Regular.MagnifyingGlass,
                iconTint = palette.secondaryText,
                title = "Message search",
                subtitle = "Stored in memory only, never saved to disk",
                trailingLabel = "Private",
                trailingColor = palette.onlineGreen,
                onClick = null,
            )
            SettingsSectionDivider()
        }

        // Storage & Account
        item(key = "storage_and_account_section") {
            SettingsSectionLabel("Storage & account")
            SettingsRowItem(
                icon = PhosphorIcons.Regular.Trash,
                iconTint = palette.secondaryText,
                title = "Storage & cache",
                subtitle = "Cached photos, videos, and stickers",
                trailingLabel = formatByteSize(cacheBytes),
                trailingColor = palette.accentContent,
                onClick = { showClearCacheDialog = true },
            )
            SettingsInsetDivider()
            SettingsRowItem(
                icon = PhosphorIcons.Regular.ArrowsClockwise,
                iconTint = palette.secondaryText,
                title = "Reconnect",
                subtitle = "Sync messages now",
                onClick = {
                    onRetrySync()
                    repository.emitNoticeMessage("Reconnecting…")
                },
            )
            SettingsInsetDivider()
            SettingsRowItem(
                icon = PhosphorIcons.Regular.Info,
                iconTint = palette.secondaryText,
                title = "About Mishmish",
                subtitle = "mishmi.sh · v0.1.0",
                onClick = { showAboutDialog = true },
            )
            SettingsInsetDivider()
            SettingsRowItem(
                icon = PhosphorIcons.Regular.SignOut,
                iconTint = palette.destructive,
                title = "Sign out",
                titleColor = palette.destructive,
                subtitle = "Removes your session and local keys from this phone",
                showChevron = false,
                mirrorIconInRtl = true,
                onClick = onRequestSignOut,
            )
        }
    }

    if (showActiveDevicesSheet && authState is AuthState.Live) {
        ActiveDevicesSheet(
            repository = repository,
            onDismiss = { showActiveDevicesSheet = false },
        )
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
private fun SettingsActionIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .tactileClickable(onClick = onClick, pressedScale = 0.88f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    val palette = LocalChatPalette.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = palette.accentContent,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsInsetDivider() {
    val palette = LocalChatPalette.current
    HorizontalDivider(
        color = palette.divider.copy(alpha = 0.72f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(start = 52.dp, end = 16.dp),
    )
}

@Composable
private fun SettingsSectionDivider() {
    val palette = LocalChatPalette.current
    HorizontalDivider(
        color = palette.divider.copy(alpha = 0.85f),
        thickness = 0.5.dp,
    )
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailingLabel: String? = null,
    trailingColor: Color = LocalChatPalette.current.secondaryText,
    showChevron: Boolean = true,
    mirrorIconInRtl: Boolean = false,
    onClick: (() -> Unit)?,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .then(
                if (onClick != null) {
                    Modifier.tactileClickable(onClick = onClick, pressedScale = 0.985f)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier
                .then(if (mirrorIconInRtl) Modifier.mirrorInRtl() else Modifier)
                .size(21.dp),
        )
        Spacer(Modifier.width(15.dp))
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
                Spacer(Modifier.height(2.dp))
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
                tint = palette.secondaryText.copy(alpha = 0.50f),
                modifier = Modifier
                    .size(14.dp)
                    .mirrorInRtl(),
            )
        }
    }
}

@Composable
private fun SettingsToggleRowItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalChatPalette.current
    val animatedIconTint by animateColorAsState(
        targetValue = iconTint,
        animationSpec = chatMotionSpec(ChatMotion.ease(180)),
        label = "settings_toggle_icon_tint",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = animatedIconTint,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.width(15.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = if (palette.isDark) Color(0xFFD6CEC6) else palette.secondaryText,
                uncheckedTrackColor = palette.subtleSurface,
                uncheckedBorderColor = palette.secondaryText.copy(alpha = if (palette.isDark) 0.55f else 0.45f),
            ),
        )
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
