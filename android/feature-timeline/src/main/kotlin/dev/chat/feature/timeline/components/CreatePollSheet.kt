package dev.chat.feature.timeline.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Bold
import com.adamglin.phosphoricons.bold.Plus
import com.adamglin.phosphoricons.bold.X
import dev.chat.core.design.components.BlurBehindWindow
import dev.chat.core.design.components.MishmishSheetDragHandle
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tactileClickable
import dev.chat.core.design.theme.LocalChatPalette

private const val MAX_POLL_OPTIONS_UI = 10

/**
 * Clean bottom sheet for creating a Matrix poll in the active chat or thread.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreatePollSheet(
    onCreatePoll: (question: String, options: List<String>, maxSelections: Int, isDisclosed: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalChatPalette.current
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var allowMultiple by remember { mutableStateOf(false) }
    var hideVotesUntilClosed by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }

    val cleanOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
    val canSubmit = !submitting && question.trim().isNotEmpty() && cleanOptions.size >= 2

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.cardBorder,
        focusedLabelColor = palette.accentContent,
        cursorColor = palette.accent,
    )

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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Create poll",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            OutlinedTextField(
                value = question,
                onValueChange = { if (it.length <= 300) question = it },
                label = { Text("Question") },
                placeholder = { Text("Ask something…") },
                maxLines = 3,
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Options",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.accentContent,
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { idx, value ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = value,
                            onValueChange = { next ->
                                if (next.length <= 200) options[idx] = next
                            },
                            placeholder = { Text("Option ${idx + 1}") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f),
                        )
                        if (options.size > 2) {
                            IconButton(
                                onClick = { options.removeAt(idx) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = PhosphorIcons.Bold.X,
                                    contentDescription = "Remove option ${idx + 1}",
                                    tint = palette.secondaryText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (options.size < MAX_POLL_OPTIONS_UI) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.subtleSurface,
                    border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .tactileClickable(
                            onClick = { options.add("") },
                            role = Role.Button,
                            feedback = TactileFeedback.Tap,
                            pressedScale = 0.98f,
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = PhosphorIcons.Bold.Plus,
                            contentDescription = null,
                            tint = palette.accentContent,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Add option",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.accentContent,
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.subtleSurface.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, palette.cardBorder.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PollToggleRow(
                        title = "Allow multiple answers",
                        subtitle = "Members can pick more than one option",
                        checked = allowMultiple,
                        onCheckedChange = { allowMultiple = it },
                    )
                    HorizontalDivider(
                        color = palette.divider,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                    PollToggleRow(
                        title = "Hide votes until closed",
                        subtitle = "Results appear only after you end the poll",
                        checked = hideVotesUntilClosed,
                        onCheckedChange = { hideVotesUntilClosed = it },
                    )
                }
            }

            Spacer(Modifier.height(2.dp))

            Button(
                enabled = canSubmit,
                onClick = {
                    if (!canSubmit) return@Button
                    submitting = true
                    val maxSel = if (allowMultiple) cleanOptions.size else 1
                    onCreatePoll(question.trim(), cleanOptions, maxSel, !hideVotesUntilClosed)
                    onDismiss()
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            ) {
                Text(
                    text = "Create poll",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PollToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalChatPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accent,
            ),
        )
    }
}
