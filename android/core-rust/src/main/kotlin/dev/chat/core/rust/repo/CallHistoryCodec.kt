package dev.chat.core.rust.repo

import dev.chat.core.rust.model.CallHistoryDirection
import dev.chat.core.rust.model.CallHistoryEntryUi
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Compact JSON serializer/deserializer for encrypted per-account call history (capped at 60 entries).
 */
object CallHistoryCodec {
    private const val MAX_ENTRIES = 60

    fun append(
        existing: List<CallHistoryEntryUi>,
        entry: CallHistoryEntryUi,
    ): List<CallHistoryEntryUi> {
        val deduped = existing.filterNot { it.id == entry.id }
        return (listOf(entry) + deduped).take(MAX_ENTRIES)
    }

    fun encode(entries: List<CallHistoryEntryUi>): String {
        val arr = JSONArray()
        for (entry in entries.take(MAX_ENTRIES)) {
            val obj = JSONObject()
            obj.put("id", entry.id)
            obj.put("roomId", entry.roomId)
            obj.put("roomName", entry.roomName)
            if (entry.avatarMxc != null) obj.put("avatarMxc", entry.avatarMxc)
            obj.put("isVideo", entry.isVideo)
            obj.put(
                "direction",
                when (entry.direction) {
                    CallHistoryDirection.Outgoing -> "outgoing"
                    CallHistoryDirection.Incoming -> "incoming"
                    CallHistoryDirection.Missed -> "missed"
                },
            )
            obj.put("timestampMs", entry.timestampMs)
            obj.put("durationMs", entry.durationMs)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decode(rawJson: String?): List<CallHistoryEntryUi> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(rawJson)
            buildList(arr.length().coerceAtMost(MAX_ENTRIES)) {
                for (i in 0 until arr.length().coerceAtMost(MAX_ENTRIES)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val roomId = obj.optString("roomId").trim()
                    val roomName = obj.optString("roomName").trim()
                    if (id.isEmpty() || roomId.isEmpty() || roomName.isEmpty()) continue
                    val direction = when (obj.optString("direction").trim().lowercase(Locale.ROOT)) {
                        "incoming" -> CallHistoryDirection.Incoming
                        "missed" -> CallHistoryDirection.Missed
                        else -> CallHistoryDirection.Outgoing
                    }
                    add(
                        CallHistoryEntryUi(
                            id = id,
                            roomId = roomId,
                            roomName = roomName,
                            avatarMxc = obj.optString("avatarMxc").takeIf { it.startsWith("mxc://") },
                            isVideo = obj.optBoolean("isVideo", false),
                            direction = direction,
                            timestampMs = obj.optLong("timestampMs", 0L).coerceAtLeast(0L),
                            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
