package dev.chat.feature.calls

import androidx.compose.runtime.Immutable
import java.util.Locale

enum class CallConnectionQuality {
    Unknown,
    Excellent,
    Good,
    Poor,
    Lost,
}

enum class CallPipCorner {
    TopStart,
    TopEnd,
    BottomStart,
    BottomEnd,
}

@Immutable
data class CallParticipantUi(
    val identity: String,
    val displayName: String,
    val isLocal: Boolean = false,
    val isSpeaking: Boolean = false,
    val isMuted: Boolean = false,
    val isVideoEnabled: Boolean = false,
    val connectionQuality: CallConnectionQuality = CallConnectionQuality.Unknown,
)

/**
 * Pure layout, naming, and PiP corner-snap logic for active calls so every decision is
 * deterministic and unit-tested without requiring LiveKit or Android views.
 */
internal object CallLayoutLogic {

    /**
     * Resolves a human-friendly participant label from LiveKit identity/name metadata.
     * In a 1:1 DM, prefers the room title if LiveKit only exposes a raw Matrix user ID.
     */
    fun resolveParticipantDisplayName(
        identity: String?,
        liveKitName: String?,
        isDirect: Boolean,
        roomTitle: String,
    ): String {
        val cleanName = liveKitName?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("@") }
        if (cleanName != null) return cleanName

        if (isDirect) {
            val cleanRoom = roomTitle.trim()
            if (cleanRoom.isNotEmpty()) return cleanRoom
        }

        val raw = (liveKitName?.takeIf { it.isNotBlank() } ?: identity.orEmpty()).trim()
        if (raw.isEmpty()) return "Participant"

        val localpart = raw
            .removePrefix("@")
            .substringBefore(':')
            .substringBefore('|')
            .trim()
        if (localpart.isEmpty()) return "Participant"

        return localpart.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
        }
    }

    /**
     * Chooses the primary remote participant for single-stage focus:
     * speaking participant with video > any participant with video > active speaker > first remote.
     */
    fun selectPrimaryRemoteParticipant(
        remoteParticipants: List<CallParticipantUi>,
        remoteVideoIds: Set<String>,
    ): CallParticipantUi? {
        if (remoteParticipants.isEmpty()) return null
        return remoteParticipants.firstOrNull { it.isSpeaking && it.identity in remoteVideoIds }
            ?: remoteParticipants.firstOrNull { it.identity in remoteVideoIds }
            ?: remoteParticipants.firstOrNull { it.isSpeaking }
            ?: remoteParticipants.first()
    }

    /**
     * Projects the dragged PiP center forward with velocity and snaps to the nearest corner.
     */
    fun nearestCorner(
        centerX: Float,
        centerY: Float,
        boundsWidth: Float,
        boundsHeight: Float,
        velocityX: Float = 0f,
        velocityY: Float = 0f,
    ): CallPipCorner {
        val safeW = boundsWidth.coerceAtLeast(1f)
        val safeH = boundsHeight.coerceAtLeast(1f)
        // Project 140ms of fling inertia so gentle flicks cleanly cross the midline
        val projectedX = (centerX + velocityX * 0.14f).coerceIn(0f, safeW)
        val projectedY = (centerY + velocityY * 0.14f).coerceIn(0f, safeH)
        val isRight = projectedX >= safeW / 2f
        val isBottom = projectedY >= safeH / 2f
        return when {
            !isBottom && !isRight -> CallPipCorner.TopStart
            !isBottom && isRight -> CallPipCorner.TopEnd
            isBottom && !isRight -> CallPipCorner.BottomStart
            else -> CallPipCorner.BottomEnd
        }
    }

    /**
     * Resolves whether an upward swipe on the levitating Answer orb commits to accepting the call.
     * [upwardProgress] is in 0f..1f (0 = rest, 1 = full upward travel); negative [velocityY] is upward.
     */
    fun shouldCommitVerticalAnswer(
        upwardProgress: Float,
        velocityYPxPerSec: Float = 0f,
    ): Boolean {
        val clamped = upwardProgress.coerceIn(0f, 1f)
        val projected = (clamped + (-velocityYPxPerSec / 2_800f)).coerceIn(0f, 1.4f)
        return clamped >= 0.62f || (clamped >= 0.28f && projected >= 0.72f)
    }
}
