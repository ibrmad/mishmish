package dev.chat.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MishmishPushPayloadTest {

    @Test
    fun parsesDirectMatrixPushGatewayPayload() {
        val raw = """
            {
              "notification": {
                "event_id": "${'$'}evt123",
                "room_id": "!room456:mishmi.sh",
                "counts": { "unread": 3 }
              }
            }
        """.trimIndent()

        val ref = MishmishPushService.parseMatrixPushPayload(raw)
        assertNotNull(ref)
        assertEquals("!room456:mishmi.sh", ref?.roomId)
        assertEquals("${'$'}evt123", ref?.eventId)
    }

    @Test
    fun parsesNtfyWrappedMatrixPushPayload() {
        val inner = """{"notification":{"event_id":"${'$'}nested9","room_id":"!dm1:mishmi.sh"}}"""
        val escaped = inner.replace("\"", "\\\"")
        val raw = """{"id":"abc","event":"message","message":"$escaped"}"""

        val ref = MishmishPushService.parseMatrixPushPayload(raw)
        assertNotNull(ref)
        assertEquals("!dm1:mishmi.sh", ref?.roomId)
        assertEquals("${'$'}nested9", ref?.eventId)
    }

    @Test
    fun rejectsMalformedOrNonMatrixPayloads() {
        assertNull(MishmishPushService.parseMatrixPushPayload(""))
        assertNull(MishmishPushService.parseMatrixPushPayload("hello world"))
        assertNull(MishmishPushService.parseMatrixPushPayload("""{"notification":{"room_id":"bad","event_id":"bad"}}"""))
    }

    @Test
    fun callNonceIsSingleUseAndRejectsForgedOrExpiredTokens() {
        val now = 1_700_000_000_000L
        val payload = PendingIncomingCallPayload(
            callId = "call-1",
            roomId = "!dm:mishmi.sh",
            roomName = "Alice",
            callerId = "@alice:mishmi.sh",
            callerName = "Alice",
            isVideo = true,
            isDirect = true,
            sframeKey = "secret-key-base64",
            autoAnswer = true,
            createdAtMs = now,
        )

        val openNonce = MishmishNotificationManager.registerPendingCallPayload(
            payload.copy(autoAnswer = false),
            nowMs = now,
        )
        val answerNonce = MishmishNotificationManager.registerPendingCallPayload(
            payload,
            nowMs = now,
        )

        // Unknown/forged nonce is rejected
        assertNull(MishmishNotificationManager.consumePendingCallNonce("forged-nonce", nowMs = now))

        // Valid nonce consumes once and invalidates sibling nonce for the same call
        val consumed = MishmishNotificationManager.consumePendingCallNonce(answerNonce, nowMs = now + 5_000L)
        assertNotNull(consumed)
        assertTrue(consumed?.autoAnswer == true)
        assertEquals("secret-key-base64", consumed?.sframeKey)
        assertNull(MishmishNotificationManager.consumePendingCallNonce(answerNonce, nowMs = now + 5_000L))
        assertNull(MishmishNotificationManager.consumePendingCallNonce(openNonce, nowMs = now + 5_000L))

        // Expired nonce (> 60s) is rejected
        val expiredNonce = MishmishNotificationManager.registerPendingCallPayload(
            payload.copy(callId = "call-2", autoAnswer = false),
            nowMs = now,
        )
        assertNull(MishmishNotificationManager.consumePendingCallNonce(expiredNonce, nowMs = now + 65_000L))
        assertFalse(expiredNonce.isBlank())
    }

    @Test
    fun deduplicatesRepeatedEventNotificationsWithinTtl() {
        val t0 = 1_700_000_000_000L
        val eventId = "${'$'}dedupe_evt_1"
        assertTrue(MishmishNotificationManager.markEventNotifiedIfNew(eventId, nowMs = t0))
        assertFalse(MishmishNotificationManager.markEventNotifiedIfNew(eventId, nowMs = t0 + 10_000L))
        // Allowed again after TTL expires
        assertTrue(MishmishNotificationManager.markEventNotifiedIfNew(eventId, nowMs = t0 + 305_000L))
    }
}
