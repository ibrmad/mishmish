package dev.chat.app.navigation

import com.google.zxing.BarcodeFormat
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecurityAndShareUnitTest {

    @Test
    fun `direct share shortcut IDs round-trip cleanly and reject unknown prefixes`() {
        val roomId = "!abc123:mishmi.sh"
        val shortcutId = DirectShareManager.shortcutIdForRoom(roomId)
        assertEquals(roomId, DirectShareManager.roomIdFromShortcutId(shortcutId))
        assertNull(DirectShareManager.roomIdFromShortcutId(null))
        assertNull(DirectShareManager.roomIdFromShortcutId(""))
        assertNull(DirectShareManager.roomIdFromShortcutId("other_prefix:!abc123:mishmi.sh"))
        assertNull(DirectShareManager.roomIdFromShortcutId("mishmish_room:"))
    }

    @Test
    fun `extractRawQrBytes preserves binary Matrix QR bytes without UTF-8 corruption`() {
        val matrixHeader = "MATRIX".toByteArray(Charsets.US_ASCII)
        val binaryTail = byteArrayOf(0x02, 0x00, 0xFF.toByte(), 0x80.toByte(), 0xFE.toByte(), 0x01)
        val expected = matrixHeader + binaryTail

        val zxingResult = Result("corrupted\uFFFDtext", null, null, BarcodeFormat.QR_CODE).apply {
            putMetadata(ResultMetadataType.BYTE_SEGMENTS, listOf(matrixHeader, binaryTail))
        }

        assertArrayEquals(expected, extractRawQrBytes(zxingResult))
    }
}
