package dev.chat.core.rust.repo

import org.json.JSONObject

/**
 * Compact, bounded JSON codec for encrypted per-room unsent message drafts stored via
 * [dev.chat.core.rust.security.SecureSessionStore].
 */
internal object DraftCodec {
    private const val MAX_ROOMS = 64
    private const val MAX_DRAFT_CHARS = 4_000
    private const val MAX_JSON_CHARS = 300_000

    /**
     * Sanitizes and bounds drafts in LRU order, retaining the most recently updated [MAX_ROOMS]
     * rooms (evicting the oldest entries first).
     */
    fun normalize(raw: Map<String, String>): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>(raw.size.coerceAtMost(MAX_ROOMS))
        for ((roomId, text) in raw) {
            val cleanRoom = roomId.trim()
            if (cleanRoom.isEmpty() || text.isBlank()) continue
            out.remove(cleanRoom)
            out[cleanRoom] = text.take(MAX_DRAFT_CHARS)
            if (out.size > MAX_ROOMS) {
                val oldestKey = out.keys.firstOrNull()
                if (oldestKey != null) out.remove(oldestKey)
            }
        }
        return out
    }

    fun encode(drafts: Map<String, String>): String {
        val clean = normalize(drafts)
        if (clean.isEmpty()) return ""
        val root = JSONObject()
        for ((roomId, text) in clean) {
            root.put(roomId, text)
        }
        return root.toString()
    }

    fun decode(json: String?): Map<String, String> {
        val trimmed = json?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_JSON_CHARS) return emptyMap()
        val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val cleanRoom = rawKey.trim()
            if (cleanRoom.isEmpty()) continue
            val value = root.opt(rawKey) as? String ?: continue
            if (value.isNotBlank()) {
                out.remove(cleanRoom)
                out[cleanRoom] = value.take(MAX_DRAFT_CHARS)
                if (out.size > MAX_ROOMS) {
                    val oldestKey = out.keys.firstOrNull()
                    if (oldestKey != null) out.remove(oldestKey)
                }
            }
        }
        return out
    }
}
