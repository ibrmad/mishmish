package dev.chat.core.rust.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.KeyGenerator

class NotificationRoomTokenCodecTest {

    private fun testKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `seals and opens cold-start room token cleanly`() {
        val key = testKey()
        val now = 1_750_000_000_000L
        val token = NotificationRoomTokenCodec.seal(
            key = key,
            roomId = "!secret:mishmi.sh",
            accountUserId = "@alice:mishmi.sh",
            epoch = "epoch-1",
            nowMs = now,
        )

        val opened = NotificationRoomTokenCodec.open(
            key = key,
            token = token,
            expectedEpoch = "epoch-1",
            nowMs = now + 60_000L,
        )
        assertNotNull(opened)
        assertEquals("!secret:mishmi.sh", opened?.roomId)
        assertEquals("@alice:mishmi.sh", opened?.accountUserId)
        assertEquals(now, opened?.createdAtMs)
    }

    @Test
    fun `rejects tampered, wrong-key, wrong-epoch, and expired tokens`() {
        val key = testKey()
        val otherKey = testKey()
        val now = 1_750_000_000_000L
        val token = NotificationRoomTokenCodec.seal(
            key = key,
            roomId = "!room:mishmi.sh",
            accountUserId = "@bob:mishmi.sh",
            epoch = "epoch-A",
            nowMs = now,
        )

        // Wrong key (third-party forgery)
        assertNull(NotificationRoomTokenCodec.open(otherKey, token, "epoch-A", now + 1_000L))
        // Rotated epoch (post sign-out invalidation)
        assertNull(NotificationRoomTokenCodec.open(key, token, "epoch-B", now + 1_000L))
        // Tampered ciphertext/tag byte in the middle of the token
        val mid = token.length / 2
        val flipped = if (token[mid] == 'A') 'B' else 'A'
        val tampered = token.substring(0, mid) + flipped + token.substring(mid + 1)
        assertNull(NotificationRoomTokenCodec.open(key, tampered, "epoch-A", now + 1_000L))
        // Expired (> 24h)
        assertNull(
            NotificationRoomTokenCodec.open(
                key = key,
                token = token,
                expectedEpoch = "epoch-A",
                nowMs = now + 24L * 60 * 60 * 1000L + 1L,
            ),
        )
        // Future clock skew (> 5m ahead)
        assertNull(
            NotificationRoomTokenCodec.open(
                key = key,
                token = token,
                expectedEpoch = "epoch-A",
                nowMs = now - 6L * 60 * 1000L,
            ),
        )
    }
}
