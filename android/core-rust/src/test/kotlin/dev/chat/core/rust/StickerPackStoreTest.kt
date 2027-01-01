package dev.chat.core.rust

import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerUi
import dev.chat.core.rust.repo.StickerPackStore
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerPackStoreTest {

    @Test
    fun encodeAndParseRoundTripPreservesCustomPacks() {
        val sticker = StickerUi(
            shortcode = "cat_wave",
            emoji = "👋",
            label = "Wave",
            mxcUri = "mxc://localhost/abc123",
            isAnimated = false,
            mimeType = "image/png",
        )
        val pack = StickerPackUi(
            packId = "custom_1",
            displayName = "Cats",
            iconEmoji = "🐱",
            stickers = persistentListOf(sticker),
            isCustom = true,
        )

        val encoded = StickerPackStore.encodeCustomPacksJson(listOf(pack))
        val decoded = StickerPackStore.parseCustomPacksJson(encoded)

        assertEquals(1, decoded.size)
        val restored = decoded.first()
        assertEquals("custom_1", restored.packId)
        assertEquals("Cats", restored.displayName)
        assertEquals("🐱", restored.iconEmoji)
        assertTrue(restored.isCustom)
        assertEquals(1, restored.stickers.size)
        assertEquals("mxc://localhost/abc123", restored.stickers.first().mxcUri)
        assertEquals("Wave", restored.stickers.first().label)
    }

    @Test
    fun parseFallsBackToStandardMsc2545ImagesMap() {
        val thirdPartyJson = """
            {
              "images": {
                "party_parrot": {
                  "url": "mxc://matrix.org/parrot1",
                  "body": "Party Parrot",
                  "usage": ["sticker"]
                },
                "invalid_non_mxc": {
                  "url": "https://example.com/nope.png",
                  "body": "Ignored"
                }
              }
            }
        """.trimIndent()

        val decoded = StickerPackStore.parseCustomPacksJson(thirdPartyJson)

        assertEquals(1, decoded.size)
        assertEquals("My Stickers", decoded.first().displayName)
        assertEquals(1, decoded.first().stickers.size)
        assertEquals("party_parrot", decoded.first().stickers.first().shortcode)
        assertEquals("mxc://matrix.org/parrot1", decoded.first().stickers.first().mxcUri)
    }

    @Test
    fun createAddAndRemoveCustomStickerMutatesImmutably() {
        val initial = persistentListOf<StickerPackUi>()
        val withPack = StickerPackStore.createPack(initial, "p1", "  Favorites  ", "")
        assertEquals(1, withPack.size)
        assertEquals("Favorites", withPack.first().displayName)
        assertEquals("✨", withPack.first().iconEmoji)

        val st = StickerUi("s1", "🔥", "Fire", "mxc://localhost/fire", isAnimated = false)
        val withSticker = StickerPackStore.addSticker(withPack, "p1", "Favorites", st)
        assertEquals(1, withSticker.first().stickers.size)

        val afterRemove = StickerPackStore.removeSticker(withSticker, "p1", "s1")
        assertTrue(afterRemove.first().stickers.isEmpty())
    }

    @Test
    fun customPacksRejectNonMxcUrlsAndDuplicateIds() {
        val maliciousJson = """
            {
              "dev.chat.packs": [
                {
                  "pack_id": "p1",
                  "display_name": "Custom",
                  "stickers": [
                    { "shortcode": "ok", "url": "mxc://mishmi.sh/good1" },
                    { "shortcode": "ok", "url": "mxc://mishmi.sh/dup" },
                    { "shortcode": "local_file", "url": "file:///data/data/sh.mishmi.app/secret.png" },
                    { "shortcode": "provider", "url": "content://com.example/secret" },
                    { "shortcode": "http_url", "url": "https://evil.example/a.png" }
                  ]
                },
                {
                  "pack_id": "p1",
                  "display_name": "Duplicate Pack",
                  "stickers": [
                    { "shortcode": "x", "url": "mxc://mishmi.sh/ignored" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val decoded = StickerPackStore.parseCustomPacksJson(maliciousJson)
        assertEquals(1, decoded.size)
        assertEquals(1, decoded.first().stickers.size)
        assertEquals("mxc://mishmi.sh/good1", decoded.first().stickers.first().mxcUri)
    }
}
