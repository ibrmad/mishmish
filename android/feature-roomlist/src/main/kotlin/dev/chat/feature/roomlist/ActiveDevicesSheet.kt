package dev.chat.feature.roomlist

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedSecureTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.fill.Check
import com.adamglin.phosphoricons.regular.ArrowsClockwise
import com.adamglin.phosphoricons.regular.DeviceMobile
import com.adamglin.phosphoricons.regular.PencilSimple
import com.adamglin.phosphoricons.regular.SignOut
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.mirrorInRtl
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.AccountDeviceUi
import dev.chat.core.rust.model.DeleteDeviceOutcomeUi
import dev.chat.core.rust.repo.ChatRepository
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActiveDevicesSheet(
    repository: ChatRepository,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    var devices by remember { mutableStateOf<ImmutableList<AccountDeviceUi>>(persistentListOf()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var busyDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var deviceToRename by remember { mutableStateOf<AccountDeviceUi?>(null) }
    var deviceToSignOut by remember { mutableStateOf<AccountDeviceUi?>(null) }
    var passwordPromptDevice by remember { mutableStateOf<AccountDeviceUi?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }

    suspend fun reloadDevices() {
        isLoading = true
        errorMessage = null
        repository.listAccountDevices()
            .onSuccess { list ->
                devices = list
                isLoading = false
            }
            .onFailure { err ->
                errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "Couldn't load devices"
                isLoading = false
            }
    }

    LaunchedEffect(Unit) {
        reloadDevices()
    }

    val currentDevices = remember(devices) { devices.filter { it.isCurrent } }
    val otherDevices = remember(devices) { devices.filter { !it.isCurrent } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.canvasBackground,
        shape = MishmishSheetShape,
        dragHandle = { MishmishSheetDragHandle() },
        scrimColor = Color.Black.copy(alpha = 0.14f),
    ) {
        BlurBehindWindow()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Signed-in devices",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Review active sessions and sign out unfamiliar devices",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .tactileClickable(
                            enabled = !isLoading,
                            onClick = { scope.launch { reloadDevices() } },
                            pressedScale = 0.88f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Regular.ArrowsClockwise,
                        contentDescription = "Refresh devices",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            when {
                isLoading && devices.isEmpty() -> {
                    DeviceSkeletonCards(reducedMotion = reduced)
                }

                errorMessage != null && devices.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = errorMessage ?: "Couldn't load devices",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { scope.launch { reloadDevices() } },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Try again", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (currentDevices.isNotEmpty()) {
                            item(key = "section_current", contentType = "section_header") {
                                Text(
                                    text = "This phone",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accentContent,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                                )
                            }
                            items(
                                items = currentDevices,
                                key = { it.deviceId },
                                contentType = { "device_card" },
                            ) { device ->
                                DeviceCardRow(
                                    device = device,
                                    isBusy = device.deviceId in busyDeviceIds,
                                    onRename = { deviceToRename = device },
                                    onSignOut = null,
                                    modifier = if (reduced) {
                                        Modifier
                                    } else {
                                        Modifier.animateItem(
                                            fadeInSpec = tween(170, easing = ChatMotion.EaseOutQuint),
                                            placementSpec = spring(dampingRatio = 0.88f, stiffness = 540f),
                                            fadeOutSpec = tween(120),
                                        )
                                    },
                                )
                            }
                        }

                        if (otherDevices.isNotEmpty()) {
                            item(key = "section_other", contentType = "section_header") {
                                Text(
                                    text = "Other devices (${otherDevices.size})",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accentContent,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                )
                            }
                            items(
                                items = otherDevices,
                                key = { it.deviceId },
                                contentType = { "device_card" },
                            ) { device ->
                                DeviceCardRow(
                                    device = device,
                                    isBusy = device.deviceId in busyDeviceIds,
                                    onRename = { deviceToRename = device },
                                    onSignOut = { deviceToSignOut = device },
                                    modifier = if (reduced) {
                                        Modifier
                                    } else {
                                        Modifier.animateItem(
                                            fadeInSpec = tween(170, easing = ChatMotion.EaseOutQuint),
                                            placementSpec = spring(dampingRatio = 0.88f, stiffness = 540f),
                                            fadeOutSpec = tween(120),
                                        )
                                    },
                                )
                            }
                        } else if (currentDevices.isNotEmpty()) {
                            item(key = "no_other_devices", contentType = "empty_banner") {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = palette.subtleSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp),
                                ) {
                                    Text(
                                        text = "No other devices are signed into this account.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.secondaryText,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val renameTarget = deviceToRename
    if (renameTarget != null) {
        var nameInput by remember(renameTarget.deviceId) {
            mutableStateOf(renameTarget.displayName.orEmpty())
        }
        AlertDialog(
            onDismissRequest = { deviceToRename = null },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "Rename device",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { if (it.length <= 120) nameInput = it },
                    label = { Text("Device name") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.cardBorder,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = nameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            deviceToRename = null
                            busyDeviceIds = busyDeviceIds + renameTarget.deviceId
                            scope.launch {
                                try {
                                    repository.renameAccountDevice(renameTarget.deviceId, trimmed)
                                        .onSuccess { reloadDevices() }
                                        .onFailure {
                                            repository.emitNoticeMessage(
                                                it.message?.takeIf { m -> m.isNotBlank() }
                                                    ?: "Couldn't rename device",
                                            )
                                        }
                                } finally {
                                    busyDeviceIds = busyDeviceIds - renameTarget.deviceId
                                }
                            }
                        }
                    },
                    enabled = nameInput.trim().isNotEmpty(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Save", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deviceToRename = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }

    val signOutTarget = deviceToSignOut
    if (signOutTarget != null) {
        val label = signOutTarget.displayName ?: signOutTarget.deviceId
        AlertDialog(
            onDismissRequest = { deviceToSignOut = null },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "Sign out $label?",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Text(
                    text = "That device will lose access to your chats immediately and will need to sign in again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        deviceToSignOut = null
                        busyDeviceIds = busyDeviceIds + signOutTarget.deviceId
                        scope.launch {
                            try {
                                repository.deleteAccountDevice(signOutTarget.deviceId, password = null)
                                    .onSuccess { outcome ->
                                        when (outcome) {
                                            DeleteDeviceOutcomeUi.Deleted -> reloadDevices()
                                            DeleteDeviceOutcomeUi.NeedsPasswordAuth -> {
                                                passwordError = null
                                                passwordPromptDevice = signOutTarget
                                            }
                                        }
                                    }
                                    .onFailure { err ->
                                        repository.emitNoticeMessage(
                                            err.message?.takeIf { it.isNotBlank() }
                                                ?: "Couldn't sign out device",
                                        )
                                    }
                            } finally {
                                busyDeviceIds = busyDeviceIds - signOutTarget.deviceId
                            }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.destructiveFill,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Sign out", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deviceToSignOut = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }

    val pwTarget = passwordPromptDevice
    if (pwTarget != null) {
        val passwordState = rememberTextFieldState()
        var submitting by remember(pwTarget.deviceId) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {
                if (!submitting) {
                    passwordPromptDevice = null
                    passwordError = null
                }
            },
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(26.dp),
            title = {
                BlurBehindWindow()
                Text(
                    text = "Confirm your password",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Enter your account password to sign out ${pwTarget.displayName ?: pwTarget.deviceId}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondaryText,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedSecureTextField(
                        state = passwordState,
                        label = { Text("Account password") },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.cardBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!passwordError.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = passwordError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.destructive,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val pw = passwordState.text.toString()
                        if (pw.isEmpty() || submitting) return@Button
                        submitting = true
                        passwordError = null
                        busyDeviceIds = busyDeviceIds + pwTarget.deviceId
                        scope.launch {
                            try {
                                repository.deleteAccountDevice(pwTarget.deviceId, password = pw)
                                    .onSuccess { outcome ->
                                        when (outcome) {
                                            DeleteDeviceOutcomeUi.Deleted -> {
                                                passwordPromptDevice = null
                                                reloadDevices()
                                            }
                                            DeleteDeviceOutcomeUi.NeedsPasswordAuth -> {
                                                passwordError = "Password confirmation required"
                                            }
                                        }
                                    }
                                    .onFailure { err ->
                                        passwordError = err.message?.takeIf { it.isNotBlank() }
                                            ?: "Incorrect password"
                                    }
                            } finally {
                                submitting = false
                                busyDeviceIds = busyDeviceIds - pwTarget.deviceId
                            }
                        }
                    },
                    enabled = !submitting && passwordState.text.isNotEmpty(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.destructiveFill,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (submitting) "Signing out…" else "Sign out", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!submitting) {
                            passwordPromptDevice = null
                            passwordError = null
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = palette.secondaryText)
                }
            },
        )
    }
}

@Composable
private fun DeviceSkeletonCards(reducedMotion: Boolean) {
    val palette = LocalChatPalette.current
    val pulseState = if (reducedMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "devices_skeleton")
        transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "devices_skeleton_alpha",
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp)
            .clearAndSetSemantics { contentDescription = "Loading signed-in devices" }
            .graphicsLayer { alpha = pulseState?.value ?: 0.65f },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(2) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.cardSurface,
                border = BorderStroke(
                    width = 0.5.dp,
                    color = palette.cardBorder.copy(alpha = if (palette.isDark) 0.72f else 0.55f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(palette.subtleSurface),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.52f)
                                .height(14.dp)
                                .clip(CircleShape)
                                .background(palette.subtleSurface),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.36f)
                                .height(11.dp)
                                .clip(CircleShape)
                                .background(palette.subtleSurface.copy(alpha = 0.72f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceCardRow(
    device: AccountDeviceUi,
    isBusy: Boolean,
    onRename: () -> Unit,
    onSignOut: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val title = device.displayName ?: if (device.isCurrent) "This phone" else "Unnamed device"
    val lastSeenLabel = remember(device.lastSeenTsMs, device.lastSeenIp) {
        buildDeviceMetaLine(device.lastSeenTsMs, device.lastSeenIp)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.cardSurface,
        border = BorderStroke(
            width = 0.5.dp,
            color = palette.cardBorder.copy(alpha = if (palette.isDark) 0.72f else 0.55f),
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (device.isVerified) palette.onlineSoft else palette.subtleSurface),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Regular.DeviceMobile,
                        contentDescription = null,
                        tint = if (device.isVerified) palette.onlineGreen else palette.secondaryText,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        DeviceTrustBadge(isVerified = device.isVerified)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = device.deviceId,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (lastSeenLabel != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = lastSeenLabel,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = palette.divider.copy(alpha = 0.7f), thickness = 0.5.dp)
            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(18.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                }
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .tactileClickable(
                            onClick = onRename,
                            enabled = !isBusy,
                            role = Role.Button,
                            onClickLabel = "Rename $title",
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.94f,
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Regular.PencilSimple,
                        contentDescription = null,
                        tint = palette.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Rename",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (onSignOut != null) {
                    Spacer(Modifier.width(4.dp))
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .tactileClickable(
                                onClick = onSignOut,
                                enabled = !isBusy,
                                role = Role.Button,
                                onClickLabel = "Sign out $title",
                                feedback = TactileFeedback.Confirm,
                                pressedScale = 0.94f,
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Regular.SignOut,
                            contentDescription = null,
                            tint = palette.destructive,
                            modifier = Modifier
                                .mirrorInRtl()
                                .size(16.dp),
                        )
                        Text(
                            text = "Sign out",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.destructive,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceTrustBadge(isVerified: Boolean) {
    val palette = LocalChatPalette.current
    Surface(
        shape = CircleShape,
        color = if (isVerified) palette.onlineSoft else palette.subtleSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isVerified) {
                Icon(
                    imageVector = PhosphorIcons.Fill.Check,
                    contentDescription = null,
                    tint = palette.onlineGreen,
                    modifier = Modifier.size(11.dp),
                )
            }
            Text(
                text = if (isVerified) "Verified" else "Unverified",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isVerified) palette.onlineGreen else palette.secondaryText,
            )
        }
    }
}

private fun buildDeviceMetaLine(lastSeenTsMs: Long?, lastSeenIp: String?): String? {
    val parts = buildList {
        if (lastSeenTsMs != null && lastSeenTsMs > 0L) {
            val formatted = formatLastSeen(lastSeenTsMs)
            add("Active $formatted")
        }
        if (!lastSeenIp.isNullOrBlank()) {
            add(lastSeenIp)
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun formatLastSeen(tsMs: Long): String {
    val diffMs = (System.currentTimeMillis() - tsMs).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    val hours = diffMs / 3_600_000L
    val days = diffMs / 86_400_000L
    return when {
        mins < 2L -> "just now"
        mins < 60L -> "${mins}m ago"
        hours < 24L -> "${hours}h ago"
        days < 7L -> "${days}d ago"
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(tsMs))
    }
}
