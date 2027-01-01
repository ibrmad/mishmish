package dev.chat.feature.calls

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.fill.Lock
import com.adamglin.phosphoricons.fill.Phone
import com.adamglin.phosphoricons.fill.PhoneDisconnect
import com.adamglin.phosphoricons.fill.VideoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chat.core.design.components.ChatMotion
import dev.chat.core.design.components.TactileAvatar
import dev.chat.core.design.components.TactileFeedback
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.design.components.tactileClickable

private val RingStageTop = Color(0xFF211C18)
private val RingStageBottom = Color(0xFF14110F)
private val RingSurface = Color(0xFF28231F)
private val RingBorder = Color(0xFF3C342E)
private val RingWarmWhite = Color(0xFFF7F3EC)
private val RingWarmMuted = Color(0xFFB7ADA3)
private val RingSage = Color(0xFF2E7D5A)
private val RingSageBright = Color(0xFF52B788)
private val RingDeclineCrimson = Color(0xFFC43627)

@Composable
fun IncomingCallOverlay(
    incoming: IncomingCallUiState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(RingStageTop, RingStageBottom)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(99.dp),
            color = RingSurface,
            border = BorderStroke(1.dp, RingBorder),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = PhosphorIcons.Fill.Lock,
                    contentDescription = "Encrypted",
                    tint = RingSageBright,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Incoming call",
                    color = RingWarmWhite,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        Spacer(Modifier.weight(1f))

        val reduced = rememberReducedMotion()
        val pulseState: State<Float>? = if (reduced) {
            null
        } else {
            val transition = rememberInfiniteTransition(label = "incoming_call_ring_halo")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1_600, easing = ChatMotion.EaseOutQuint),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "incoming_call_ring_progress",
            )
        }

        Box(
            modifier = Modifier.size(176.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (pulseState != null) {
                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .graphicsLayer {
                            val progress = pulseState.value
                            val scale = 1f + 0.34f * progress
                            scaleX = scale
                            scaleY = scale
                            alpha = (1f - progress) * 0.40f
                        }
                        .clip(CircleShape)
                        .border(1.5.dp, RingSageBright, CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .size(144.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                TactileAvatar(
                    seedKey = incoming.roomId,
                    displayName = incoming.callerName,
                    size = 118.dp,
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            text = incoming.callerName,
            color = RingWarmWhite,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (incoming.isVideo) "Video call" else "Voice call",
            color = RingWarmMuted,
            style = MaterialTheme.typography.bodyLarge,
        )

        Spacer(Modifier.weight(1.2f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .background(RingDeclineCrimson)
                        .tactileClickable(
                            onClick = onDecline,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.91f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = PhosphorIcons.Fill.PhoneDisconnect,
                        contentDescription = "Decline call",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Decline",
                    color = RingWarmMuted,
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .background(RingSage)
                        .tactileClickable(
                            onClick = onAccept,
                            feedback = TactileFeedback.Confirm,
                            pressedScale = 0.91f,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (incoming.isVideo) PhosphorIcons.Fill.VideoCamera else PhosphorIcons.Fill.Phone,
                        contentDescription = "Accept call",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Accept",
                    color = RingWarmMuted,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
