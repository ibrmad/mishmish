package dev.chat.feature.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallKeyRingTest {

    @Test
    fun extractsMatrixUserIdsIncludingNumericDeviceIdsAndPorts() {
        assertEquals("@alice:mishmi.sh", CallKeyRingLogic.extractMatrixUserId("@alice:mishmi.sh:DEV1"))
        assertEquals("@alice:mishmi.sh", CallKeyRingLogic.extractMatrixUserId("@alice:mishmi.sh"))
        // All-numeric Matrix device ID must NOT be misclassified as a port
        assertEquals("@bob:mishmi.sh", CallKeyRingLogic.extractMatrixUserId("@bob:mishmi.sh:123456"))
        assertEquals("@alice:mishmi.sh:8448", CallKeyRingLogic.extractMatrixUserId("@alice:mishmi.sh:8448:DEV1"))
        assertEquals("@bob:mishmi.sh:8448", CallKeyRingLogic.extractMatrixUserId("@bob:mishmi.sh:8448:123456"))
        assertNull(CallKeyRingLogic.extractMatrixUserId("invalid-user"))
        assertNull(CallKeyRingLogic.extractMatrixUserId("@:mishmi.sh"))
        assertNull(CallKeyRingLogic.extractMatrixUserId(null))
    }

    @Test
    fun rotationIsTwoPhaseAndMonotonicAcrossReconnects() {
        var counter = 0
        var nowMs = 1_700_000_000_000L
        val state = CallKeyRingState(
            keyGenerator = { "key-${counter++}" },
            clockMs = { nowMs },
        )

        val initial = state.initializeLocal("@alice:mishmi.sh:DEV1")
        assertEquals(0, initial.keyIndex)
        assertEquals(1_700_000_000_000L, initial.keyGeneration)
        assertEquals("key-0", initial.keyBase64)
        // toString must redact raw key bytes
        assertFalse(initial.toString().contains("key-0"))
        assertTrue(initial.toString().contains("[REDACTED]"))

        val candidate = state.prepareRotation()
        assertNotNull(candidate)
        assertTrue(candidate!!.keyGeneration > initial.keyGeneration)
        assertEquals("key-1", candidate.keyBase64)
        // Before commit, active key stays at initial generation
        assertEquals(initial.keyGeneration, state.currentLocalKey()?.keyGeneration)

        assertTrue(state.commitRotation(candidate))
        assertEquals(candidate.keyGeneration, state.currentLocalKey()?.keyGeneration)
        assertEquals("key-1", state.currentLocalKey()?.keyBase64)

        // Committing stale generation is rejected
        assertFalse(state.commitRotation(initial))

        // Clearing & re-initializing (reconnect even within the same millisecond) stays strictly monotonic
        state.clear()
        val reconnected = state.initializeLocal("@alice:mishmi.sh:DEV1")
        assertTrue(reconnected.keyGeneration > candidate.keyGeneration)
    }

    @Test
    fun rejectsStaleReplayedAndSelfRemoteKeys() {
        val state = CallKeyRingState(
            keyGenerator = { "local-key-0" },
            clockMs = { 1000L },
        )
        state.initializeLocal("@alice:mishmi.sh:DEV1")

        // Self identity is always rejected
        assertEquals(
            RemoteKeyDecision.RejectStaleOrSelf,
            state.evaluateRemoteKey("@alice:mishmi.sh:DEV1", 0, 2000L, "other-key"),
        )

        // First remote key accepted
        assertEquals(
            RemoteKeyDecision.Apply,
            state.evaluateRemoteKey("@bob:mishmi.sh:DEV2", 0, 1000L, "bob-key-0"),
        )
        state.recordRemoteKeyApplied("@bob:mishmi.sh:DEV2", 1000L, "bob-key-0")

        // Exact duplicate re-share is deduplicated
        assertEquals(
            RemoteKeyDecision.Duplicate,
            state.evaluateRemoteKey("@bob:mishmi.sh:DEV2", 0, 1000L, "bob-key-0"),
        )

        // Conflicting key at same generation is rejected
        assertEquals(
            RemoteKeyDecision.RejectStaleOrSelf,
            state.evaluateRemoteKey("@bob:mishmi.sh:DEV2", 0, 1000L, "bob-key-spoof"),
        )

        // Newer generation accepted
        assertEquals(
            RemoteKeyDecision.Apply,
            state.evaluateRemoteKey("@bob:mishmi.sh:DEV2", 0, 2000L, "bob-key-1"),
        )
        state.recordRemoteKeyApplied("@bob:mishmi.sh:DEV2", 2000L, "bob-key-1")

        // Older generation rejected (anti-rollback)
        assertEquals(
            RemoteKeyDecision.RejectStaleOrSelf,
            state.evaluateRemoteKey("@bob:mishmi.sh:DEV2", 0, 1000L, "bob-key-0"),
        )

        // Out-of-bounds keyIndex rejected
        assertEquals(
            RemoteKeyDecision.RejectStaleOrSelf,
            state.evaluateRemoteKey("@bob:mishmi.sh:DEV2", 16, 3000L, "bob-key-2"),
        )
    }
}
