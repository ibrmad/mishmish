package dev.chat.feature.calls

import android.util.Base64
import java.security.SecureRandom

/**
 * Pure key-ring and participant-identity utilities for per-participant MatrixRTC SFrame E2EE.
 *
 * Note on `LOCAL_KEY_INDEX = 0`: `livekit-android 2.32.0` (`E2EEManager`) binds published sender
 * `FrameCryptor` instances to their initial key index and does not expose `setKeyIndex` for live
 * tracks. Rotating fresh 256-bit keys in-place at index 0 with strictly monotonic epoch-derived
 * `keyGeneration` values ensures active mic/camera senders immediately encrypt with the new key
 * without dropping or republishing tracks.
 */
object CallKeyRingLogic {
    const val KEY_RING_SIZE: Int = 16
    const val LOCAL_KEY_INDEX: Int = 0
    const val REMOTE_KEY_BUFFER_TTL_MS: Long = 90_000L
    const val MAX_BUFFERED_REMOTE_KEYS: Int = 64
    const val PERIODIC_ROTATION_INTERVAL_MS: Long = 5 * 60_000L

    private val secureRandom = SecureRandom()

    fun generateKeyBase64(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    /**
     * Best-effort extraction of the Matrix user ID (`@localpart:server[:port]`) from a LiveKit
     * participant identity. Only treats the third colon-separated segment as a TCP port when a
     * fourth device segment is present and the port is in `1..65535`, avoiding false matches on
     * all-numeric Matrix device IDs such as `@bob:mishmi.sh:123456`.
     */
    fun extractMatrixUserId(participantId: String?): String? {
        val clean = participantId?.trim()?.takeIf { it.startsWith("@") } ?: return null
        val parts = clean.split(':')
        if (parts.size < 2 || parts[0].length <= 1 || parts[1].isBlank()) return null
        if (parts.size >= 4) {
            val port = parts[2].toIntOrNull()
            if (port != null && port in 1..65535) {
                return "${parts[0]}:${parts[1]}:${parts[2]}"
            }
        }
        return "${parts[0]}:${parts[1]}"
    }
}

data class LocalSFrameKey(
    val participantId: String,
    val keyIndex: Int,
    val keyGeneration: Long,
    val keyBase64: String,
) {
    override fun toString(): String =
        "LocalSFrameKey(participantId=$participantId, keyIndex=$keyIndex, " +
            "keyGeneration=$keyGeneration, keyBase64=[REDACTED])"
}

enum class RemoteKeyDecision {
    Apply,
    Duplicate,
    RejectStaleOrSelf,
}

/**
 * Tracks the local participant's active ephemeral SFrame key and enforces monotonic generation
 * acceptance for remote participants so replayed or out-of-order Olm to-device keys can never
 * downgrade an active participant's decryption key.
 *
 * Local generations are seeded from an epoch-monotonic clock so a reconnecting or rejoining
 * participant always advances past prior generations instead of resetting to `0` and being
 * rejected by peers.
 */
class CallKeyRingState(
    private val keyGenerator: () -> String = CallKeyRingLogic::generateKeyBase64,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private var currentLocal: LocalSFrameKey? = null
    private var lastIssuedLocalGeneration: Long = 0L
    private val remoteLatestByParticipant = HashMap<String, Pair<Long, String>>()

    fun currentLocalKey(): LocalSFrameKey? = currentLocal

    fun initializeLocal(participantId: String): LocalSFrameKey {
        require(participantId.isNotBlank()) { "participantId must not be blank" }
        val nextGen = maxOf(clockMs().coerceAtLeast(1L), lastIssuedLocalGeneration + 1L)
        lastIssuedLocalGeneration = nextGen
        val key = LocalSFrameKey(
            participantId = participantId.trim(),
            keyIndex = CallKeyRingLogic.LOCAL_KEY_INDEX,
            keyGeneration = nextGen,
            keyBase64 = keyGenerator(),
        )
        currentLocal = key
        remoteLatestByParticipant.clear()
        return key
    }

    fun rebindLocalParticipant(newParticipantId: String): LocalSFrameKey? {
        val current = currentLocal ?: return null
        val clean = newParticipantId.trim()
        if (clean.isBlank() || clean == current.participantId) return current
        val updated = current.copy(participantId = clean)
        currentLocal = updated
        return updated
    }

    /**
     * Generates a fresh 256-bit key candidate at a strictly higher generation without mutating
     * active state until Olm to-device distribution succeeds via [commitRotation].
     */
    fun prepareRotation(): LocalSFrameKey? {
        val current = currentLocal ?: return null
        val nextGen = maxOf(clockMs().coerceAtLeast(1L), current.keyGeneration + 1L, lastIssuedLocalGeneration + 1L)
        return LocalSFrameKey(
            participantId = current.participantId,
            keyIndex = CallKeyRingLogic.LOCAL_KEY_INDEX,
            keyGeneration = nextGen,
            keyBase64 = keyGenerator(),
        )
    }

    fun commitRotation(candidate: LocalSFrameKey): Boolean {
        val current = currentLocal ?: return false
        if (candidate.participantId != current.participantId) return false
        if (candidate.keyGeneration <= current.keyGeneration) return false
        lastIssuedLocalGeneration = maxOf(lastIssuedLocalGeneration, candidate.keyGeneration)
        currentLocal = candidate
        return true
    }

    fun evaluateRemoteKey(
        participantId: String,
        keyIndex: Int,
        keyGeneration: Long,
        keyBase64: String,
    ): RemoteKeyDecision {
        if (participantId.isBlank() || keyBase64.isBlank()) {
            return RemoteKeyDecision.RejectStaleOrSelf
        }
        if (keyIndex !in 0 until CallKeyRingLogic.KEY_RING_SIZE) {
            return RemoteKeyDecision.RejectStaleOrSelf
        }
        if (currentLocal?.participantId == participantId) {
            return RemoteKeyDecision.RejectStaleOrSelf
        }
        val existing = remoteLatestByParticipant[participantId]
        if (existing != null) {
            val (existingGen, existingKey) = existing
            if (keyGeneration < existingGen) return RemoteKeyDecision.RejectStaleOrSelf
            if (keyGeneration == existingGen && existingKey == keyBase64) {
                return RemoteKeyDecision.Duplicate
            }
            // Reject conflicting key material claiming the same generation
            if (keyGeneration == existingGen) return RemoteKeyDecision.RejectStaleOrSelf
        }
        return RemoteKeyDecision.Apply
    }

    fun recordRemoteKeyApplied(participantId: String, keyGeneration: Long, keyBase64: String) {
        remoteLatestByParticipant[participantId] = keyGeneration to keyBase64
    }

    fun removeRemoteParticipant(participantId: String) {
        remoteLatestByParticipant.remove(participantId)
    }

    fun clear() {
        currentLocal = null
        remoteLatestByParticipant.clear()
    }
}
