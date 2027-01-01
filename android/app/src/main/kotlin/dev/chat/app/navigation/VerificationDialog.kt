package dev.chat.app.navigation

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.fill.Check
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.X
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tabular
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chat.core.rust.model.ActiveVerificationUi
import dev.chat.core.rust.model.QrMatrixUi
import dev.chat.core.rust.model.VerificationEmojiUi
import dev.chat.core.rust.model.VerificationStageUi
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.floor

/**
 * Interactive Matrix verification dialog supporting both QR code display/scanning
 * and 7-emoji comparison for self-verification and user-to-user verification.
 */
@Composable
internal fun VerificationDialog(
    state: ActiveVerificationUi,
    onAccept: () -> Unit,
    onStartSas: () -> Unit,
    onScanQrBytes: suspend (ByteArray) -> Result<Unit>,
    onConfirmQr: () -> Unit,
    onConfirmMatch: () -> Unit,
    onMismatch: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit = {},
) {
    val palette = LocalChatPalette.current
    val context = LocalContext.current
    var showQrScanner by remember(state.flowId) { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            onNotice("Camera permission is needed to scan QR codes")
        }
    }

    fun openQrScannerWithPermission() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showQrScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val isTerminal = state.stage == VerificationStageUi.Done || state.stage == VerificationStageUi.Cancelled
    val targetTitle = if (state.isSelfVerification) {
        "Verify this phone"
    } else {
        "Verify ${state.otherDisplayName}"
    }

    Dialog(
        onDismissRequest = { if (isTerminal) onDismiss() else onCancel() },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = isTerminal),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = palette.cardSurface,
            border = BorderStroke(1.dp, palette.cardBorder),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val (badgeIcon, badgeTint, badgeBg) = when (state.stage) {
                    VerificationStageUi.Done,
                    VerificationStageUi.Confirmed,
                    -> Triple(
                        PhosphorIcons.Fill.Check,
                        palette.onlineGreen,
                        palette.onlineSoft,
                    )
                    VerificationStageUi.Cancelled -> Triple(
                        PhosphorIcons.Fill.X,
                        palette.destructive,
                        palette.destructiveSoft,
                    )
                    else -> Triple(
                        PhosphorIcons.Fill.Lock,
                        palette.accentContent,
                        palette.accentSoft,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = badgeIcon,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = when (state.stage) {
                        VerificationStageUi.Done -> "Verified"
                        VerificationStageUi.Cancelled -> "Verification stopped"
                        VerificationStageUi.QrScannedConfirm -> "Confirm scan"
                        else -> targetTitle
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(8.dp))

                when (state.stage) {
                    VerificationStageUi.Requested -> {
                        val prompt = if (state.isSelfVerification) {
                            "Another device signed into your account wants to verify this phone with a QR code or emojis."
                        } else {
                            "${state.otherDisplayName} wants to verify this chat with a QR code or emojis."
                        }
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DialogPillButton(
                                label = "Decline",
                                containerColor = palette.subtleSurface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onCancel,
                                modifier = Modifier.weight(1f),
                            )
                            DialogPillButton(
                                label = "Accept",
                                containerColor = palette.accent,
                                contentColor = Color.White,
                                onClick = onAccept,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    VerificationStageUi.Ready -> {
                        val qr = state.qrMatrix
                        if (qr != null || state.canScanQr) {
                            val qrPrompt = when {
                                qr != null && state.isSelfVerification ->
                                    "Scan this code with your other signed-in device, or scan theirs."
                                qr != null ->
                                    "Have ${state.otherDisplayName} scan this code, or scan theirs."
                                else ->
                                    "Scan the QR code shown on ${state.otherDisplayName}'s screen."
                            }
                            Text(
                                text = qrPrompt,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                                textAlign = TextAlign.Center,
                            )
                            if (qr != null) {
                                Spacer(Modifier.height(16.dp))
                                MatrixQrCodeView(
                                    matrix = qr,
                                    modifier = Modifier.widthIn(max = 228.dp),
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                            if (state.canScanQr) {
                                DialogPillButton(
                                    label = "Scan QR code",
                                    containerColor = palette.accent,
                                    contentColor = Color.White,
                                    onClick = ::openQrScannerWithPermission,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(10.dp))
                            }
                            DialogPillButton(
                                label = "Compare emojis instead",
                                containerColor = palette.subtleSurface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onStartSas,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            DialogPillButton(
                                label = "Cancel",
                                containerColor = Color.Transparent,
                                contentColor = palette.secondaryText,
                                onClick = onCancel,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                text = "Preparing emoji comparison…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.secondaryText,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(20.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(32.dp),
                                strokeWidth = 3.dp,
                                color = palette.accent,
                            )
                            Spacer(Modifier.height(22.dp))
                            DialogPillButton(
                                label = "Cancel",
                                containerColor = palette.subtleSurface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onCancel,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    VerificationStageUi.QrScannedConfirm -> {
                        val confirmCopy = if (state.isSelfVerification) {
                            "Your other device scanned this code. Confirm that it shows a green checkmark."
                        } else {
                            "${state.otherDisplayName} scanned your code. Confirm that their screen shows a green checkmark."
                        }
                        Text(
                            text = confirmCopy,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DialogPillButton(
                                label = "No, cancel",
                                containerColor = palette.destructiveSoft,
                                contentColor = palette.destructive,
                                onClick = onCancel,
                                modifier = Modifier.weight(1f),
                            )
                            DialogPillButton(
                                label = "Yes, confirm",
                                containerColor = palette.onlineGreen,
                                contentColor = Color.White,
                                onClick = onConfirmQr,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    VerificationStageUi.WaitingForOther,
                    VerificationStageUi.Confirmed,
                    -> {
                        val waitingCopy = when (state.stage) {
                            VerificationStageUi.Confirmed ->
                                "Waiting for ${state.otherDisplayName} to confirm…"
                            else ->
                                "Waiting for ${state.otherDisplayName} to accept…"
                        }
                        Text(
                            text = waitingCopy,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(20.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 3.dp,
                            color = palette.accent,
                        )
                        Spacer(Modifier.height(22.dp))
                        DialogPillButton(
                            label = "Cancel",
                            containerColor = palette.subtleSurface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    VerificationStageUi.ShowingEmojis -> {
                        Text(
                            text = "Confirm that these emojis match on ${state.otherDisplayName}'s screen in the same order.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))

                        if (state.emojis.isNotEmpty()) {
                            EmojiComparisonGrid(emojis = state.emojis)
                        } else if (state.decimals.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = palette.subtleSurface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = state.decimals.joinToString("   "),
                                    style = MaterialTheme.typography.headlineSmall.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 18.dp, horizontal = 12.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DialogPillButton(
                                label = "Don't match",
                                containerColor = palette.destructiveSoft,
                                contentColor = palette.destructive,
                                onClick = onMismatch,
                                modifier = Modifier.weight(1f),
                            )
                            DialogPillButton(
                                label = "They match",
                                containerColor = palette.positiveFill,
                                contentColor = Color.White,
                                onClick = onConfirmMatch,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    VerificationStageUi.Done -> {
                        val doneCopy = if (state.isSelfVerification) {
                            "This phone is now verified and trusted across your account."
                        } else {
                            "${state.otherDisplayName} is now verified on this phone."
                        }
                        Text(
                            text = doneCopy,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        DialogPillButton(
                            label = "Done",
                            containerColor = palette.positiveFill,
                            contentColor = Color.White,
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    VerificationStageUi.Cancelled -> {
                        Text(
                            text = state.cancelReason ?: "Verification cancelled",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(22.dp))
                        DialogPillButton(
                            label = "Close",
                            containerColor = palette.subtleSurface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (showQrScanner && state.stage == VerificationStageUi.Ready) {
        QrScannerOverlay(
            onScanBytes = onScanQrBytes,
            onClose = { showQrScanner = false },
        )
    }
}

@Composable
private fun MatrixQrCodeView(
    matrix: QrMatrixUi,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(1.dp, palette.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            val width = matrix.width
            if (width <= 0 || matrix.darkModules.size != width * width) return@Canvas
            val quietModules = 4
            val totalModules = width + quietModules * 2
            val cellSize = floor(size.minDimension / totalModules.toFloat()).coerceAtLeast(1f)
            val drawnSize = cellSize * totalModules
            val originX = floor((size.width - drawnSize) / 2f)
            val originY = floor((size.height - drawnSize) / 2f)
            val ink = Color(0xFF1A1613)

            for (row in 0 until width) {
                val rowOffset = row * width
                val top = originY + (row + quietModules) * cellSize
                for (col in 0 until width) {
                    if (matrix.darkModules[rowOffset + col]) {
                        drawRect(
                            color = ink,
                            topLeft = Offset(originX + (col + quietModules) * cellSize, top),
                            size = Size(cellSize, cellSize),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmojiComparisonGrid(emojis: ImmutableList<VerificationEmojiUi>) {
    val palette = LocalChatPalette.current
    val firstRow = emojis.take(4)
    val secondRow = emojis.drop(4).take(3)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.subtleSurface,
        border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                firstRow.forEach { emoji ->
                    EmojiTile(emoji = emoji, modifier = Modifier.weight(1f))
                }
            }
            if (secondRow.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(0.78f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    secondRow.forEach { emoji ->
                        EmojiTile(emoji = emoji, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmojiTile(
    emoji: VerificationEmojiUi,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    Column(
        modifier = modifier.padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = emoji.symbol,
            fontSize = 30.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = emoji.description,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DialogPillButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .tactileClickable(
                onClick = onClick,
                feedback = TactileFeedback.Confirm,
                pressedScale = 0.95f,
            ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
            )
        }
    }
}
