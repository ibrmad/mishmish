package dev.chat.feature.calls

import androidx.compose.runtime.Immutable

enum class CallAudioRouteType {
    Earpiece,
    Speaker,
    Bluetooth,
    WiredHeadset,
    Other,
}

@Immutable
data class CallAudioRouteOption(
    val id: String,
    val label: String,
    val type: CallAudioRouteType,
)

/**
 * Pure audio-route selection policy for Android Core Telecom endpoints so routing behavior is
 * deterministic and unit-tested without requiring a live Telecom framework.
 */
internal object CallAudioRoutingLogic {

    /**
     * Picks the best initial route when a call connects:
     * Bluetooth > Wired headset > Speaker (for video) / Earpiece (for voice) > fallback.
     */
    fun preferredDefaultRoute(
        available: List<CallAudioRouteOption>,
        isVideo: Boolean,
    ): CallAudioRouteOption? {
        if (available.isEmpty()) return null
        available.firstOrNull { it.type == CallAudioRouteType.Bluetooth }?.let { return it }
        available.firstOrNull { it.type == CallAudioRouteType.WiredHeadset }?.let { return it }
        val preferredLocal = if (isVideo) CallAudioRouteType.Speaker else CallAudioRouteType.Earpiece
        available.firstOrNull { it.type == preferredLocal }?.let { return it }
        return available.firstOrNull { it.type == CallAudioRouteType.Speaker } ?: available.first()
    }

    /**
     * Computes the target route for a single-tap speaker toggle button.
     */
    fun nextSpeakerToggleTarget(
        current: CallAudioRouteOption?,
        available: List<CallAudioRouteOption>,
    ): CallAudioRouteOption? {
        if (available.isEmpty()) return null
        return if (current?.type == CallAudioRouteType.Speaker) {
            available.firstOrNull { it.type == CallAudioRouteType.Bluetooth }
                ?: available.firstOrNull { it.type == CallAudioRouteType.WiredHeadset }
                ?: available.firstOrNull { it.type == CallAudioRouteType.Earpiece }
                ?: available.firstOrNull { it.type != CallAudioRouteType.Speaker }
        } else {
            available.firstOrNull { it.type == CallAudioRouteType.Speaker }
        }
    }

    fun formatDuration(elapsedMs: Long): String {
        val totalSeconds = (elapsedMs / 1_000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
