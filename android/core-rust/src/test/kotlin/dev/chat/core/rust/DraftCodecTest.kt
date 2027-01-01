package dev.chat.core.rust

import dev.chat.core.rust.repo.DraftCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftCodecTest {

    @Test
    fun roundTripsValidDraftsAndDropsBlankEntries() {
        val encoded = DraftCodec.encode(
            mapOf(
                "!room1:mishmi.sh" to "See you at 8!",
                "!room2:mishmi.sh" to "   \n  ",
                "" to "ignored",
            ),
        )
        val decoded = DraftCodec.decode(encoded)
        assertEquals(mapOf("!room1:mishmi.sh" to "See you at 8!"), decoded)
    }

    @Test
    fun enforcesRoomCountLruAndCharacterCaps() {
        val huge = LinkedHashMap<String, String>().apply {
            for (idx in 1..80) {
                put("!room$idx:mishmi.sh", "a".repeat(5_000))
            }
        }
        val decoded = DraftCodec.decode(DraftCodec.encode(huge))
        assertEquals(64, decoded.size)
        assertTrue(decoded.values.all { it.length == 4_000 })
        // Oldest 16 rooms evicted; newest 64 retained
        assertFalse(decoded.containsKey("!room1:mishmi.sh"))
        assertFalse(decoded.containsKey("!room16:mishmi.sh"))
        assertTrue(decoded.containsKey("!room17:mishmi.sh"))
        assertTrue(decoded.containsKey("!room80:mishmi.sh"))
    }

    @Test
    fun ignoresNonStringValuesAndHandlesWhitespaceKeys() {
        val json = """{" !roomA:mishmi.sh ":"hello","!obj:mishmi.sh":{"a":1},"!arr:mishmi.sh":[1],"!num:mishmi.sh":42,"!null:mishmi.sh":null}"""
        val decoded = DraftCodec.decode(json)
        assertEquals(mapOf("!roomA:mishmi.sh" to "hello"), decoded)
    }

    @Test
    fun returnsEmptyOnCorruptOversizedOrBlankJson() {
        assertEquals(emptyMap<String, String>(), DraftCodec.decode(null))
        assertEquals(emptyMap<String, String>(), DraftCodec.decode(""))
        assertEquals(emptyMap<String, String>(), DraftCodec.decode("{not-json"))
        val oversized = "{\"!r:mishmi.sh\":\"" + "x".repeat(310_000) + "\"}"
        assertEquals(emptyMap<String, String>(), DraftCodec.decode(oversized))
    }
}
