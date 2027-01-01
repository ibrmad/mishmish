package dev.chat.core.rust.security

import org.json.JSONObject
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SealedRoomOpenPayload(
    val roomId: String,
    val accountUserId: String?,
    val createdAtMs: Long,
)

/**
 * Pure AES-256-GCM authenticated token codec for cold-start notification room deep-links.
 *
 * Tokens are bound with AAD (`AAD_PURPOSE`) and a per-session random `epoch` stored in
 * `SecureSessionStore`, so:
 * - Third-party apps cannot forge or tamper with exported `MainActivity` room-open intents.
 * - Tapping a notification after Android kills the process reliably opens the exact chat.
 * - Signing out rotates/clears the epoch, immediately invalidating all previous tokens.
 */
object NotificationRoomTokenCodec {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val AAD_PURPOSE = "mishmish_notif_room_token_v1"
    private const val FORMAT_VERSION: Byte = 1
    private const val MAX_AGE_MS = 24L * 60 * 60 * 1000L
    private const val MAX_FUTURE_SKEW_MS = 5L * 60 * 1000L

    fun seal(
        key: SecretKey,
        roomId: String,
        accountUserId: String?,
        epoch: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val json = JSONObject().apply {
            put("r", roomId)
            if (!accountUserId.isNullOrBlank()) {
                put("u", accountUserId)
            }
            put("t", nowMs)
            put("e", epoch)
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(AAD_PURPOSE.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val packed = ByteArray(2 + iv.size + ciphertext.size)
        packed[0] = FORMAT_VERSION
        packed[1] = (iv.size and 0xFF).toByte()
        System.arraycopy(iv, 0, packed, 2, iv.size)
        System.arraycopy(ciphertext, 0, packed, 2 + iv.size, ciphertext.size)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(packed)
    }

    fun open(
        key: SecretKey,
        token: String,
        expectedEpoch: String,
        nowMs: Long = System.currentTimeMillis(),
    ): SealedRoomOpenPayload? {
        if (token.isBlank() || expectedEpoch.isBlank()) return null
        return try {
            val packed = Base64.getUrlDecoder().decode(token)
            if (packed.size < 3 || packed[0] != FORMAT_VERSION) return null
            val ivLen = packed[1].toInt() and 0xFF
            if (ivLen == 0 || packed.size <= 2 + ivLen) return null
            val iv = packed.copyOfRange(2, 2 + ivLen)
            val ciphertext = packed.copyOfRange(2 + ivLen, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.updateAAD(AAD_PURPOSE.toByteArray(Charsets.UTF_8))
            val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            val json = JSONObject(plaintext)
            val epoch = json.optString("e", "")
            if (!constantTimeEquals(epoch, expectedEpoch)) return null
            val roomId = json.optString("r", "").trim()
            if (roomId.isEmpty()) return null
            val createdAtMs = json.optLong("t", -1L)
            if (createdAtMs <= 0L) return null
            val ageMs = nowMs - createdAtMs
            if (ageMs > MAX_AGE_MS || ageMs < -MAX_FUTURE_SKEW_MS) return null
            val accountUserId = json.optString("u", "").trim().takeIf { it.isNotEmpty() }
            SealedRoomOpenPayload(
                roomId = roomId,
                accountUserId = accountUserId,
                createdAtMs = createdAtMs,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val ab = a.toByteArray(Charsets.UTF_8)
        val bb = b.toByteArray(Charsets.UTF_8)
        if (ab.size != bb.size) return false
        var diff = 0
        for (i in ab.indices) {
            diff = diff or (ab[i].toInt() xor bb[i].toInt())
        }
        return diff == 0
    }
}
