package dev.chat.feature.timeline.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.regular.Camera
import com.adamglin.phosphoricons.regular.ChartBar
import com.adamglin.phosphoricons.regular.FileText
import com.adamglin.phosphoricons.regular.Image
import com.adamglin.phosphoricons.regular.VideoCamera
import com.adamglin.phosphoricons.fill.VideoCamera
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette
import dev.chrisbanes.haze.HazeState

private data class AttachDeckAction(
    val label: String,
    val a11yDescription: String,
    val icon: ImageVector,
    val tint: Color,
    val containerTint: Color,
    val onClick: () -> Unit,
)

/**
 * Floating frosted-glass attachment deck anchored directly above the composer capsule.
 * Replaces the stock dropdown menu with tactile warm-palette circular medallions.
 */
@Composable
internal fun ComposerAttachmentDeck(
    hazeState: HazeState?,
    isOpen: Boolean,
    onPickMedia: () -> Unit,
    onTakePhoto: () -> Unit,
    onRecordVideo: () -> Unit,
    onRecordVideoNote: () -> Unit,
    onPickFile: () -> Unit,
    onCreatePoll: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val swatches = palette.avatarSwatches
    val softAlpha = if (palette.isDark) 0.24f else 0.14f
    fun foregroundTone(swatch: Color): Color =
        if (palette.isDark) lerp(swatch, Color(0xFFF5F0E9), 0.56f) else swatch

    val photosColor = palette.accentContent
    val cameraColor = foregroundTone(swatches.getOrElse(3) { palette.accentContent })
    val videoColor = foregroundTone(swatches.getOrElse(4) { palette.accentContent })
    val videoNoteColor = palette.onlineGreen
    val fileColor = foregroundTone(swatches.getOrElse(1) { palette.secondaryText })
    val pollColor = foregroundTone(swatches.getOrElse(2) { palette.onlineGreen })

    val actions = buildList {
        add(
            AttachDeckAction(
                label = "Photos",
                a11yDescription = "Attach photos and videos",
                icon = PhosphorIcons.Regular.Image,
                tint = photosColor,
                containerTint = palette.accentSoft,
                onClick = {
                    onDismiss()
                    onPickMedia()
                },
            ),
        )
        add(
            AttachDeckAction(
                label = "Camera",
                a11yDescription = "Take photo",
                icon = PhosphorIcons.Regular.Camera,
                tint = cameraColor,
                containerTint = cameraColor.copy(alpha = softAlpha),
                onClick = {
                    onDismiss()
                    onTakePhoto()
                },
            ),
        )
        add(
            AttachDeckAction(
                label = "Video",
                a11yDescription = "Record video",
                icon = PhosphorIcons.Regular.VideoCamera,
                tint = videoColor,
                containerTint = videoColor.copy(alpha = softAlpha),
                onClick = {
                    onDismiss()
                    onRecordVideo()
                },
            ),
        )
        add(
            AttachDeckAction(
                label = "Video note",
                a11yDescription = "Record video note",
                icon = PhosphorIcons.Fill.VideoCamera,
                tint = videoNoteColor,
                containerTint = palette.onlineSoft,
                onClick = {
                    onDismiss()
                    onRecordVideoNote()
                },
            ),
        )
        add(
            AttachDeckAction(
                label = "File",
                a11yDescription = "Attach document or file",
                icon = PhosphorIcons.Regular.FileText,
                tint = fileColor,
                containerTint = fileColor.copy(alpha = softAlpha),
                onClick = {
                    onDismiss()
                    onPickFile()
                },
            ),
        )
        if (onCreatePoll != null) {
            add(
                AttachDeckAction(
                    label = "Poll",
                    a11yDescription = "Create poll",
                    icon = PhosphorIcons.Regular.ChartBar,
                    tint = pollColor,
                    containerTint = pollColor.copy(alpha = softAlpha),
                    onClick = {
                        onDismiss()
                        onCreatePoll()
                    },
                ),
            )
        }
    }

    val rows = actions.chunked(3)
    val deckShape = RoundedCornerShape(22.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp)
            .composerGlass(
                hazeState = hazeState,
                shape = deckShape,
                focused = false,
                animateRim = false,
            )
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowItems.forEach { item ->
                    AttachDeckTile(
                        action = item,
                        enabled = isOpen,
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat((3 - rowItems.size).coerceAtLeast(0)) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AttachDeckTile(
    action: AttachDeckAction,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(16.dp))
            .tactileClickable(
                enabled = enabled,
                onClick = action.onClick,
                role = Role.Button,
                feedback = TactileFeedback.Confirm,
                pressedScale = 0.92f,
            )
            .clearAndSetSemantics {
                contentDescription = action.a11yDescription
            }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(action.containerTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = action.tint,
                modifier = Modifier.size(21.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = action.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
