package dev.chat.core.rust.repo

import dev.chat.core.rust.model.GifSearchConfigUi
import dev.chat.core.rust.model.SavedGifUi
import dev.chat.core.rust.model.StickerUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.json.JSONArray
import org.json.JSONObject

data class ExpressionLibraryState(
    val recentStickers: ImmutableList<StickerUi> = persistentListOf(),
    val favoriteStickers: ImmutableList<StickerUi> = persistentListOf(),
    val savedGifs: ImmutableList<SavedGifUi> = persistentListOf(),
)

data class GifSearchPrefs(
    val enabled: Boolean = false,
    val endpointUrl: String = GifSearchConfigUi.DEFAULT_GIF_SEARCH_ENDPOINT,
    val apiKey: String = "",
) {
    fun toUi(): GifSearchConfigUi = GifSearchConfigUi(
        enabled = enabled,
        endpointUrl = endpointUrl.ifBlank { GifSearchConfigUi.DEFAULT_GIF_SEARCH_ENDPOINT },
        hasApiKey = apiKey.isNotBlank(),
    )
}

/**
 * Pure, JVM-testable reducer and JSON serializer for recent stickers, favorite stickers,
 * saved/recent GIFs, and opt-in GIF search preferences.
 */
object ExpressionLibraryStore {

    private const val MAX_RECENT_STICKERS = 24
    private const val MAX_FAVORITE_STICKERS = 60
    private const val MAX_SAVED_GIFS = 40

    fun recordRecentSticker(
        current: ImmutableList<StickerUi>,
        sticker: StickerUi,
    ): ImmutableList<StickerUi> {
        val key = sticker.stableKey
        val filtered = current.filterNot { it.stableKey == key }
        return (listOf(sticker) + filtered).take(MAX_RECENT_STICKERS).toImmutableList()
    }

    fun toggleFavoriteSticker(
        current: ImmutableList<StickerUi>,
        sticker: StickerUi,
    ): Pair<ImmutableList<StickerUi>, Boolean> {
        val key = sticker.stableKey
        val exists = current.any { it.stableKey == key }
        return if (exists) {
            current.filterNot { it.stableKey == key }.toImmutableList() to false
        } else {
            (listOf(sticker) + current).take(MAX_FAVORITE_STICKERS).toImmutableList() to true
        }
    }

    fun upsertSavedGif(
        current: ImmutableList<SavedGifUi>,
        gif: SavedGifUi,
    ): ImmutableList<SavedGifUi> {
        val existing = current.find { it.mxcUri == gif.mxcUri || it.id == gif.id }
        val merged = gif.copy(
            id = existing?.id ?: gif.id,
            isFavorite = gif.isFavorite || (existing?.isFavorite == true),
        )
        val filtered = current.filterNot { it.mxcUri == merged.mxcUri || it.id == merged.id }
        return (listOf(merged) + filtered).take(MAX_SAVED_GIFS).toImmutableList()
    }

    fun toggleFavoriteGif(
        current: ImmutableList<SavedGifUi>,
        gifId: String,
    ): Pair<ImmutableList<SavedGifUi>, Boolean> {
        var nextFav = false
        val updated = current.map { item ->
            if (item.id == gifId) {
                nextFav = !item.isFavorite
                item.copy(isFavorite = nextFav)
            } else {
                item
            }
        }.toImmutableList()
        return updated to nextFav
    }

    fun removeSavedGif(
        current: ImmutableList<SavedGifUi>,
        gifId: String,
    ): ImmutableList<SavedGifUi> = current.filterNot { it.id == gifId }.toImmutableList()

    fun encodeLibrary(state: ExpressionLibraryState): String {
        val root = JSONObject()
        root.put("recent_stickers", encodeStickers(state.recentStickers))
        root.put("favorite_stickers", encodeStickers(state.favoriteStickers))
        val gifsArr = JSONArray()
        for (gif in state.savedGifs) {
            val obj = JSONObject()
                .put("id", gif.id)
                .put("mxc_uri", gif.mxcUri)
                .put("title", gif.title)
                .put("aspect_ratio", gif.aspectRatio.toDouble())
                .put("is_favorite", gif.isFavorite)
            if (!gif.encryptedFileJson.isNullOrBlank()) {
                obj.put("encrypted_file_json", gif.encryptedFileJson)
            }
            gifsArr.put(obj)
        }
        root.put("saved_gifs", gifsArr)
        return root.toString()
    }

    fun decodeLibrary(rawJson: String?): ExpressionLibraryState {
        if (rawJson.isNullOrBlank()) return ExpressionLibraryState()
        return try {
            val root = JSONObject(rawJson)
            val recents = decodeStickers(root.optJSONArray("recent_stickers"), MAX_RECENT_STICKERS)
            val favs = decodeStickers(root.optJSONArray("favorite_stickers"), MAX_FAVORITE_STICKERS)
            val gifsArr = root.optJSONArray("saved_gifs")
            val gifs = mutableListOf<SavedGifUi>()
            val seenMxc = mutableSetOf<String>()
            val seenIds = mutableSetOf<String>()
            if (gifsArr != null) {
                for (i in 0 until gifsArr.length()) {
                    if (gifs.size >= MAX_SAVED_GIFS) break
                    val obj = gifsArr.optJSONObject(i) ?: continue
                    val mxc = obj.optString("mxc_uri").trim()
                    val validUri = mxc.startsWith("mxc://") || mxc.startsWith("file://")
                    if (!validUri || !seenMxc.add(mxc)) continue
                    val rawId = obj.optString("id").trim().ifEmpty { "gif_$i" }
                    val uniqueId = if (seenIds.add(rawId)) rawId else "${rawId}_$i"
                    seenIds.add(uniqueId)
                    val ratio = obj.optDouble("aspect_ratio", 1.33).toFloat().coerceIn(0.65f, 1.85f)
                    val encJson = obj.optString("encrypted_file_json").trim().takeIf { it.isNotEmpty() }
                    gifs += SavedGifUi(
                        id = uniqueId,
                        mxcUri = mxc,
                        title = obj.optString("title", "GIF").ifBlank { "GIF" },
                        aspectRatio = ratio,
                        isFavorite = obj.optBoolean("is_favorite", false),
                        encryptedFileJson = encJson,
                    )
                }
            }
            ExpressionLibraryState(
                recentStickers = recents.toImmutableList(),
                favoriteStickers = favs.toImmutableList(),
                savedGifs = gifs.toImmutableList(),
            )
        } catch (_: Exception) {
            ExpressionLibraryState()
        }
    }

    fun encodeGifSearchPrefs(prefs: GifSearchPrefs): String = JSONObject()
        .put("enabled", prefs.enabled)
        .put("endpoint_url", prefs.endpointUrl.trim())
        .put("api_key", prefs.apiKey.trim())
        .toString()

    fun decodeGifSearchPrefs(rawJson: String?): GifSearchPrefs {
        if (rawJson.isNullOrBlank()) return GifSearchPrefs()
        return try {
            val root = JSONObject(rawJson)
            GifSearchPrefs(
                enabled = root.optBoolean("enabled", false),
                endpointUrl = root.optString("endpoint_url", GifSearchConfigUi.DEFAULT_GIF_SEARCH_ENDPOINT)
                    .trim()
                    .ifEmpty { GifSearchConfigUi.DEFAULT_GIF_SEARCH_ENDPOINT },
                apiKey = root.optString("api_key", "").trim(),
            )
        } catch (_: Exception) {
            GifSearchPrefs()
        }
    }

    private fun encodeStickers(stickers: List<StickerUi>): JSONArray {
        val arr = JSONArray()
        for (st in stickers) {
            val obj = JSONObject()
                .put("shortcode", st.shortcode)
                .put("emoji", st.emoji)
                .put("label", st.label)
                .put("mxc_uri", st.mxcUri)
                .put("is_animated", st.isAnimated)
                .put("mime_type", st.mimeType)
            if (!st.encryptedFileJson.isNullOrBlank()) {
                obj.put("encrypted_file_json", st.encryptedFileJson)
            }
            arr.put(obj)
        }
        return arr
    }

    private fun decodeStickers(arr: JSONArray?, maxCount: Int): List<StickerUi> {
        if (arr == null) return emptyList()
        val result = mutableListOf<StickerUi>()
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            if (result.size >= maxCount) break
            val obj = arr.optJSONObject(i) ?: continue
            val shortcode = obj.optString("shortcode").trim()
            val mxcUri = obj.optString("mxc_uri").trim()
            if (shortcode.isEmpty() && !mxcUri.startsWith("mxc://")) continue
            val encJson = obj.optString("encrypted_file_json").trim().takeIf { it.isNotEmpty() }
            val sticker = StickerUi(
                shortcode = shortcode.ifEmpty { "st_$i" },
                emoji = obj.optString("emoji", "✨").ifBlank { "✨" },
                label = obj.optString("label", "Sticker").ifBlank { "Sticker" },
                mxcUri = mxcUri,
                isAnimated = obj.optBoolean("is_animated", false),
                mimeType = obj.optString("mime_type", "image/png").ifBlank { "image/png" },
                encryptedFileJson = encJson,
            )
            if (seen.add(sticker.stableKey)) {
                result += sticker
            }
        }
        return result
    }
}
