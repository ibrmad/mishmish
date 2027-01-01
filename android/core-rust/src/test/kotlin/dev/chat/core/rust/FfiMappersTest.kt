package dev.chat.core.rust

import dev.chat.core.rust.mapper.formatDateGroup
import dev.chat.core.rust.mapper.formatDuration
import dev.chat.core.rust.mapper.formatTime
import dev.chat.core.rust.mapper.sanitizeMediaCaption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class FfiMappersTest {

    @Test
    fun formatDurationHandlesZeroNegativeAndMinutes() {
        assertEquals("0:00", formatDuration(0L))
        assertEquals("0:00", formatDuration(-5000L))
        assertEquals("0:09", formatDuration(9_400L))
        assertEquals("2:05", formatDuration(125_000L))
    }

    @Test
    fun formatTimeReturnsEmptyForNonPositiveTimestamps() {
        assertEquals("", formatTime(0L))
        assertEquals("", formatTime(-1L))
        assertTrue(formatTime(System.currentTimeMillis()).matches(Regex("\\d{2}:\\d{2}")))
    }

    @Test
    fun formatDateGroupHandlesTodayYesterdayAndNewYearBoundary() {
        val zone = ZoneOffset.UTC
        val jan1 = LocalDate.of(2026, 1, 1)
        val dec31 = LocalDate.of(2025, 12, 31)
        val dec20 = LocalDate.of(2025, 12, 20)

        val jan1Ms = jan1.atTime(10, 0).toInstant(zone).toEpochMilli()
        val dec31Ms = dec31.atTime(23, 30).toInstant(zone).toEpochMilli()
        val dec20Ms = dec20.atTime(12, 0).toInstant(zone).toEpochMilli()

        assertEquals("Today", formatDateGroup(jan1Ms, zone, today = jan1))
        assertEquals("Yesterday", formatDateGroup(dec31Ms, zone, today = jan1))
        assertTrue(formatDateGroup(dec20Ms, zone, today = jan1).contains("2025"))
    }

    @Test
    fun sanitizeMediaCaptionHidesAutoUploadFilenameButKeepsUserCaption() {
        assertNull(sanitizeMediaCaption(null))
        assertNull(sanitizeMediaCaption("   "))
        assertNull(sanitizeMediaCaption("media_1735689012_a1b2c3d4.jpg"))
        assertNull(sanitizeMediaCaption("capture_1735689012_a1b2c3d4.mp4"))
        assertEquals("Sunset at the beach", sanitizeMediaCaption("  Sunset at the beach  "))
    }
}
