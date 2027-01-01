package dev.chat.core.rust.repo

import dev.chat.core.rust.model.SavedGifUi
import dev.chat.core.rust.model.StickerUi
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressionLibraryStoreTest {

    @Test
    fun recentStickersDeduplicatesAndMaintainsMruOrder() {
        val a = StickerUi("a", "😀", "Smile", "mxc://mishmi.sh/a", false)
        val b = StickerUi("b", "🔥", "Fire", "mxc://mishmi.sh/b", true, "application/x-tgsticker")

        val step1 = ExpressionLibraryStore.recordRecentSticker(persistentListOf(), a)
        val step2 = ExpressionLibraryStore.recordRecentSticker(step1, b)
        val step3 = ExpressionLibraryStore.recordRecentSticker(step2, a)

        assertEquals(listOf("a", "b"), step3.map { it.shortcode })
    }

    @Test
    fun favoriteStickerTogglesCleanlyAndRoundTripsJson() {
        val sticker = StickerUi("cat", "🐱", "Cat", "mxc://mishmi.sh/cat", true, "application/x-tgsticker")
        val (added, isFavAfterAdd) = ExpressionLibraryStore.toggleFavoriteSticker(persistentListOf(), sticker)
        assertTrue(isFavAfterAdd)
        assertEquals(1, added.size)

        val encoded = ExpressionLibraryStore.encodeLibrary(
            ExpressionLibraryState(
                recentStickers = added,
                favoriteStickers = added,
                savedGifs = persistentListOf(
                    SavedGifUi("g1", "mxc://mishmi.sh/g1", "Party", 1.5f, isFavorite = true),
                ),
            ),
        )
        val decoded = ExpressionLibraryStore.decodeLibrary(encoded)
        assertEquals(1, decoded.favoriteStickers.size)
        assertTrue(decoded.favoriteStickers.first().isLottieTgs)
        assertEquals(1, decoded.savedGifs.size)
        assertTrue(decoded.savedGifs.first().isFavorite)

        val (removed, isFavAfterRemove) = ExpressionLibraryStore.toggleFavoriteSticker(decoded.favoriteStickers, sticker)
        assertFalse(isFavAfterRemove)
        assertTrue(removed.isEmpty())
    }

    @Test
    fun savedGifUpsertPreservesFavoriteFlagAndGifPrefsRoundTrip() {
        val favGif = SavedGifUi("g1", "mxc://mishmi.sh/gif1", "Dance", 1.2f, isFavorite = true)
        val list1 = ExpressionLibraryStore.upsertSavedGif(persistentListOf(), favGif)
        val list2 = ExpressionLibraryStore.upsertSavedGif(
            list1,
            SavedGifUi("g1_dup", "mxc://mishmi.sh/gif1", "Dance", 1.2f, isFavorite = false),
        )
        assertEquals(1, list2.size)
        assertTrue(list2.first().isFavorite)

        val prefs = GifSearchPrefs(enabled = true, endpointUrl = "https://mishmi.sh/api/gif", apiKey = "tok_123")
        val decodedPrefs = ExpressionLibraryStore.decodeGifSearchPrefs(
            ExpressionLibraryStore.encodeGifSearchPrefs(prefs),
        )
        assertEquals(prefs, decodedPrefs)
        assertTrue(decodedPrefs.toUi().hasApiKey)
    }

    @Test
    fun encryptedFileJsonAndDuplicateGifIdsAreHandledCleanly() {
        val enc = """{"url":"mxc://mishmi.sh/e1","v":"v2"}"""
        val st = StickerUi("enc1", "🔥", "Enc", "mxc://mishmi.sh/e1", true, "image/webp", encryptedFileJson = enc)
        val g1 = SavedGifUi("dup", "mxc://mishmi.sh/g1", "One", 1.2f, true, encryptedFileJson = enc)
        val g2 = SavedGifUi("dup", "file:///app/saved_gifs/g2.gif", "Two", 1.0f, false)

        val raw = ExpressionLibraryStore.encodeLibrary(
            ExpressionLibraryState(
                favoriteStickers = persistentListOf(st),
                savedGifs = persistentListOf(g1, g2),
            ),
        )
        val decoded = ExpressionLibraryStore.decodeLibrary(raw)
        assertEquals(enc, decoded.favoriteStickers.first().encryptedFileJson)
        assertEquals(2, decoded.savedGifs.size)
        assertEquals(2, decoded.savedGifs.map { it.id }.toSet().size)
        assertEquals(enc, decoded.savedGifs.first().encryptedFileJson)
    }
}
