package dev.chat.feature.calls

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.fill.Bluetooth
import com.adamglin.phosphoricons.fill.Check
import com.adamglin.phosphoricons.fill.Headphones
import com.adamglin.phosphoricons.fill.Microphone
import com.adamglin.phosphoricons.fill.MicrophoneSlash
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.SpeakerHigh
import com.adamglin.phosphoricons.fill.VideoCamera
import dev.chat.core.design.components.MishmishSheetShape
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.tactileClickable
import kotlinx.collections.immutable.ImmutableList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CallAudioRouteSheet(
    routes: ImmutableList<CallAudioRouteOption>,
    activeRouteId: String?,
    onSelectRoute: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MishmishSheetShape,
        containerColor = CallStageTokens.SurfaceSheet,
        contentColor = CallStageTokens.WarmIvory,
        dragHandle = { CallSheetDragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
        ) {
            Text(
                text = "Audio output",
                style = MaterialTheme.typography.titleLarge,
                color = CallStageTokens.WarmIvory,
                modifier = Modifier.padding(bottom = 14.dp),
            )

            routes.forEach { route ->
                val isSelected = route.id == activeRouteId
                val icon = when (route.type) {
                    CallAudioRouteType.Bluetooth -> PhosphorIcons.Fill.Bluetooth
                    CallAudioRouteType.WiredHeadset -> PhosphorIcons.Fill.Headphones
                    CallAudioRouteType.Speaker -> PhosphorIcons.Fill.SpeakerHigh
                    else -> PhosphorIcons.Fill.Phone
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) CallStageTokens.SageSoft else Color.Transparent,
                    border = if (isSelected) {
                        BorderStroke(1.dp, CallStageTokens.Sage.copy(alpha = 0.45f))
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .heightIn(min = 54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .tactileClickable(
                            onClick = {
                                onSelectRoute(route.id)
                                onDismiss()
                            },
                            role = Role.RadioButton,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.98f,
                        )
                        .semantics { selected = isSelected },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) {
                                        CallStageTokens.Sage.copy(alpha = 0.22f)
                                    } else {
                                        CallStageTokens.SurfaceElevated
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (isSelected) CallStageTokens.Sage else CallStageTokens.WarmSand,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = route.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = CallStageTokens.WarmIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = PhosphorIcons.Fill.Check,
                                contentDescription = "Selected",
                                tint = CallStageTokens.Sage,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CallParticipantsSheet(
    callState: ActiveCallUiState,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MishmishSheetShape,
        containerColor = CallStageTokens.SurfaceSheet,
        contentColor = CallStageTokens.WarmIvory,
        dragHandle = { CallSheetDragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
        ) {
            Text(
                text = "In this call (${callState.remoteParticipantCount + 1})",
                style = MaterialTheme.typography.titleLarge,
                color = CallStageTokens.WarmIvory,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
            ) {
                item(key = "local_self", contentType = "participant_row") {
                    ParticipantSheetRow(
                        seedKey = "local_you",
                        name = "You",
                        isSpeaking = callState.isLocalSpeaking,
                        isMuted = callState.isMuted,
                        isVideoEnabled = callState.isVideo,
                    )
                }
                items(
                    items = callState.participants,
                    key = { it.identity },
                    contentType = { "participant_row" },
                ) { peer ->
                    ParticipantSheetRow(
                        seedKey = peer.identity,
                        name = peer.displayName,
                        isSpeaking = peer.isSpeaking,
                        isMuted = peer.isMuted,
                        isVideoEnabled = peer.isVideoEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun ParticipantSheetRow(
    seedKey: String,
    name: String,
    isSpeaking: Boolean,
    isMuted: Boolean,
    isVideoEnabled: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSpeaking) CallStageTokens.SageSoft.copy(alpha = 0.7f) else Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TactileAvatar(
            seedKey = seedKey,
            displayName = name,
            size = 42.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = CallStageTokens.WarmIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isSpeaking) {
                Text(
                    text = "Speaking",
                    style = MaterialTheme.typography.labelSmall,
                    color = CallStageTokens.Sage,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isVideoEnabled) {
                Icon(
                    imageVector = PhosphorIcons.Fill.VideoCamera,
                    contentDescription = "Camera on",
                    tint = CallStageTokens.WarmSand,
                    modifier = Modifier.size(18.dp),
                )
            }
            Icon(
                imageVector = if (isMuted) PhosphorIcons.Fill.MicrophoneSlash else PhosphorIcons.Fill.Microphone,
                contentDescription = if (isMuted) "Muted" else "Microphone on",
                tint = if (isMuted) CallStageTokens.Persimmon else CallStageTokens.Sage,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun CallSheetDragHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(CallStageTokens.ChromeBorder),
        )
    }
}
