package dev.chat.core.rust.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore (AES-256-GCM, TEE/StrongBox-backed where supported by device hardware) storage for:
 * 1. The Matrix SQLite store encryption passphrase
 * 2. The serialized authenticated `FfiMatrixSession` JSON
 * 3. Encrypted user preferences (e.g. muted rooms)
 *
 * Security-critical writes use synchronous `commit()` so credentials/keys are never lost on crash.
 */
class SecureSessionStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val rng = SecureRandom()

    val dataDir: File
        get() = File(appContext.filesDir, "matrix_core").apply { mkdirs() }

    /** Returns (or generates & seals) a 256-bit passphrase for SQLite/SQLCipher store encryption. */
    fun getOrCreateDbPassphrase(): String {
        val existing = readDecrypted(KEY_DB_PASSPHRASE)
        if (existing != null) return existing
        val randomBytes = ByteArray(32).also { rng.nextBytes(it) }
        val passphrase = Base64.encodeToString(randomBytes, Base64.NO_WRAP)
        writeEncrypted(KEY_DB_PASSPHRASE, passphrase)
        return passphrase
    }

    fun saveSessionJson(sessionJson: String) {
        writeEncrypted(KEY_SESSION_JSON, sessionJson)
    }

    fun loadSessionJson(): String? = readDecrypted(KEY_SESSION_JSON)

    fun saveRecoveryKey(recoveryKey: String) {
        writeEncrypted(KEY_RECOVERY_KEY, recoveryKey)
    }

    fun loadRecoveryKey(): String? = readDecrypted(KEY_RECOVERY_KEY)

    fun saveMutedRoomIds(roomIds: Set<String>) {
        if (roomIds.isEmpty()) {
            prefs.edit().remove(KEY_MUTED_ROOMS).apply()
        } else {
            writeEncrypted(KEY_MUTED_ROOMS, roomIds.joinToString("\n"))
        }
    }

    fun loadMutedRoomIds(): Set<String> {
        val raw = readDecrypted(KEY_MUTED_ROOMS) ?: return emptySet()
        return raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun saveThemeMode(modeName: String) {
        prefs.edit().putString(KEY_THEME_MODE, modeName).apply()
    }

    fun loadThemeMode(): String? = prefs.getString(KEY_THEME_MODE, null)

    fun savePushEndpoint(endpointUrl: String, gatewayUrl: String) {
        writeEncrypted(KEY_PUSH_ENDPOINT, endpointUrl)
        writeEncrypted(KEY_PUSH_GATEWAY, gatewayUrl)
    }

    fun loadPushEndpoint(): String? = readDecrypted(KEY_PUSH_ENDPOINT)

    fun loadPushGateway(): String? = readDecrypted(KEY_PUSH_GATEWAY)

    fun clearPushEndpoint() {
        prefs.edit()
            .remove(KEY_PUSH_ENDPOINT)
            .remove(KEY_PUSH_GATEWAY)
            .commit()
    }

    fun savePushEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PUSH_ENABLED, enabled).apply()
    }

    fun loadPushEnabled(): Boolean = prefs.getBoolean(KEY_PUSH_ENABLED, true)

    fun saveCallHistoryJson(json: String) {
        if (json.isBlank()) {
            prefs.edit().remove(KEY_CALL_HISTORY).commit()
        } else {
            writeEncrypted(KEY_CALL_HISTORY, json)
        }
    }

    fun loadCallHistoryJson(): String? = readDecrypted(KEY_CALL_HISTORY)

    fun saveExpressionLibraryJson(json: String) {
        if (json.isBlank()) {
            prefs.edit().remove(KEY_EXPRESSION_LIBRARY).commit()
        } else {
            writeEncrypted(KEY_EXPRESSION_LIBRARY, json)
        }
    }

    fun loadExpressionLibraryJson(): String? = readDecrypted(KEY_EXPRESSION_LIBRARY)

    fun saveGifSearchPrefsJson(json: String) {
        if (json.isBlank()) {
            prefs.edit().remove(KEY_GIF_SEARCH_PREFS).commit()
        } else {
            writeEncrypted(KEY_GIF_SEARCH_PREFS, json)
        }
    }

    fun loadGifSearchPrefsJson(): String? = readDecrypted(KEY_GIF_SEARCH_PREFS)

    fun saveDraftsJson(json: String) {
        if (json.isBlank()) {
            prefs.edit().remove(KEY_DRAFTS).commit()
        } else {
            writeEncrypted(KEY_DRAFTS, json)
        }
    }

    fun loadDraftsJson(): String? = readDecrypted(KEY_DRAFTS)

    fun saveLinkPreviewsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LINK_PREVIEWS_ENABLED, enabled).commit()
    }

    fun loadLinkPreviewsEnabled(): Boolean = prefs.getBoolean(KEY_LINK_PREVIEWS_ENABLED, false)

    fun clearSession() {
        prefs.edit()
            .remove(KEY_SESSION_JSON)
            .remove(KEY_RECOVERY_KEY)
            .remove(KEY_MUTED_ROOMS)
            .remove(KEY_PUSH_ENDPOINT)
            .remove(KEY_PUSH_GATEWAY)
            .remove(KEY_CALL_HISTORY)
            .remove(KEY_EXPRESSION_LIBRARY)
            .remove(KEY_GIF_SEARCH_PREFS)
            .remove(KEY_DRAFTS)
            .remove(KEY_LINK_PREVIEWS_ENABLED)
            .commit()
    }

    /** Clears stored session/recovery credentials, rotates DB passphrase, and wipes local Matrix store and caches. */
    fun clearAllData() {
        prefs.edit()
            .remove(KEY_DB_PASSPHRASE)
            .remove(KEY_SESSION_JSON)
            .remove(KEY_RECOVERY_KEY)
            .remove(KEY_MUTED_ROOMS)
            .remove(KEY_PUSH_ENDPOINT)
            .remove(KEY_PUSH_GATEWAY)
            .remove(KEY_CALL_HISTORY)
            .remove(KEY_EXPRESSION_LIBRARY)
            .remove(KEY_GIF_SEARCH_PREFS)
            .remove(KEY_DRAFTS)
            .remove(KEY_LINK_PREVIEWS_ENABLED)
            .commit()
        File(appContext.filesDir, "matrix_core").deleteRecursively()
        SENSITIVE_CACHE_DIRS.forEach { dirName ->
            File(appContext.cacheDir, dirName).deleteRecursively()
        }
    }

    private fun writeEncrypted(prefKey: String, plaintext: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        cipher.updateAAD(prefKey.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + ciphertext.size)
        // High bit marks V2 AAD-bound ciphertext (prevents cross-key ciphertext substitution)
        packed[0] = (FORMAT_V2_AAD_FLAG or (iv.size and 0x7F)).toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(ciphertext, 0, packed, 1 + iv.size, ciphertext.size)
        prefs.edit().putString(prefKey, Base64.encodeToString(packed, Base64.NO_WRAP)).commit()
    }

    private fun readDecrypted(prefKey: String): String? {
        val encoded = prefs.getString(prefKey, null) ?: return null
        return try {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            if (packed.size < 2) return null
            val header = packed[0].toInt() and 0xFF
            val hasAad = (header and FORMAT_V2_AAD_FLAG) != 0
            val ivLen = header and 0x7F
            if (ivLen == 0 || packed.size <= 1 + ivLen) return null
            val iv = packed.copyOfRange(1, 1 + ivLen)
            val ciphertext = packed.copyOfRange(1 + ivLen, packed.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
            if (hasAad) {
                cipher.updateAAD(prefKey.toByteArray(Charsets.UTF_8))
            }
            val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            if (!hasAad) {
                // Best-effort transparent upgrade of legacy V1 entry to V2 AAD-bound format
                // without discarding the already-decrypted plaintext on transient write errors.
                try {
                    writeEncrypted(prefKey, plaintext)
                } catch (_: Exception) {
                    // Keep returning decrypted plaintext; upgrade will retry on next read
                }
            }
            plaintext
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEYSTORE_ALIAS = "dev_chat_master_aes256_gcm"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT_V2_AAD_FLAG = 0x80
        const val PREFS_NAME = "chat_secure_session"
        const val KEY_DB_PASSPHRASE = "db_passphrase_v1"
        const val KEY_SESSION_JSON = "matrix_session_v1"
        const val KEY_RECOVERY_KEY = "matrix_e2ee_recovery_key_v1"
        const val KEY_MUTED_ROOMS = "muted_room_ids_v1"
        const val KEY_THEME_MODE = "ui_theme_mode_v1"
        const val KEY_PUSH_ENDPOINT = "push_endpoint_v1"
        const val KEY_PUSH_GATEWAY = "push_gateway_v1"
        const val KEY_PUSH_ENABLED = "push_enabled_v1"
        const val KEY_CALL_HISTORY = "call_history_v1"
        const val KEY_EXPRESSION_LIBRARY = "expression_library_v1"
        const val KEY_GIF_SEARCH_PREFS = "gif_search_prefs_v1"
        const val KEY_DRAFTS = "room_drafts_v1"
        const val KEY_LINK_PREVIEWS_ENABLED = "link_previews_enabled_v1"
        val SENSITIVE_CACHE_DIRS = listOf(
            "video_thumbs",
            "coil_image_cache",
            "custom_stickers",
            "downloaded_gifs",
            "outgoing_media",
            "opened_files",
            "camera_captures",
            "rendered_stickers",
            "voice_notes",
            "voice_recordings",
            "video_notes",
        )
    }
}
