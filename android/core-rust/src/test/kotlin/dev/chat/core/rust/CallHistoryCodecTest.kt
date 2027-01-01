package dev.chat.core.rust

import dev.chat.core.rust.model.CallHistoryDirection
import dev.chat.core.rust.model.CallHistoryEntryUi
import dev.chat.core.rust.repo.CallHistoryCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallHistoryCodecTest {

    @Test
    fun roundTripsAndDeduplicatesAndCapsEntries() {
        val first = CallHistoryEntryUi(
            id = "call-1",
            roomId = "!dm:mishmi.sh",
            roomName = "Alice",
            avatarMxc = "mxc://mishmi.sh/avatar1",
            isVideo = true,
            direction = CallHistoryDirection.Outgoing,
            timestampMs = 1_700_000_000_000L,
            durationMs = 95_000L,
        )
        val second = CallHistoryEntryUi(
            id = "call-2",
            roomId = "!grp:mishmi.sh",
            roomName = "Design",
            avatarMxc = null,
            isVideo = false,
            direction = CallHistoryDirection.Missed,
            timestampMs = 1_700_000_100_000L,
            durationMs = 0L,
        )

        val list = CallHistoryCodec.append(listOf(first), second)
        val encoded = CallHistoryCodec.encode(list)
        assertTrue(encoded.contains("\"direction\":\"missed\""))
        assertTrue(encoded.contains("\"direction\":\"outgoing\""))
        val decoded = CallHistoryCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("call-2", decoded[0].id)
        assertEquals(CallHistoryDirection.Missed, decoded[0].direction)
        assertNull(decoded[0].avatarMxc)
        assertEquals("mxc://mishmi.sh/avatar1", decoded[1].avatarMxc)
        assertEquals(95_000L, decoded[1].durationMs)

        // Legacy capitalized enum names still decode cleanly
        val legacy = """[{"id":"c3","roomId":"!r:x","roomName":"Bob","isVideo":false,"direction":"Incoming","timestampMs":10,"durationMs":5000}]"""
        val decodedLegacy = CallHistoryCodec.decode(legacy)
        assertEquals(1, decodedLegacy.size)
        assertEquals(CallHistoryDirection.Incoming, decodedLegacy[0].direction)

        // Updating an existing call id deduplicates and promotes to newest
        val updatedFirst = first.copy(durationMs = 120_000L)
        val updatedList = CallHistoryCodec.append(decoded, updatedFirst)
        assertEquals(2, updatedList.size)
        assertEquals("call-1", updatedList[0].id)
        assertEquals(120_000L, updatedList[0].durationMs)

        // Malformed JSON safely yields empty list
        assertTrue(CallHistoryCodec.decode("{not-json").isEmpty())
    }
}
