package dev.chat.core.rust.repo

import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure MSC2545 (`im.ponies.user_emotes`) serializer, parser, and immutable state reducer
 * for custom user sticker packs. Free of Android `Context` dependencies for direct JVM testing.
 */
object StickerPackStore {

    fun addSticker(
        current: ImmutableList<StickerPackUi>,
        packId: String,
        packName: String,
        newSticker: StickerUi,
    ): ImmutableList<StickerPackUi> {
        val existingIdx = current.indexOfFirst { it.packId == packId }
        val nextList = if (existingIdx >= 0) {
            current.mapIndexed { idx, p ->
                if (idx == existingIdx) {
                    p.copy(stickers = (listOf(newSticker) + p.stickers).toImmutableList())
                } else {
                    p
                }
            }
        } else {
            listOf(
                StickerPackUi(
                    packId = packId,
                    displayName = packName.ifBlank { "My Stickers" },
                    iconEmoji = newSticker.emoji.ifBlank { "⭐" },
                    stickers = persistentListOf(newSticker),
                    isCustom = true,
                ),
            ) + current
        }
        return nextList.toImmutableList()
    }

    fun createPack(
        current: ImmutableList<StickerPackUi>,
        packId: String,
        displayName: String,
        iconEmoji: String,
    ): ImmutableList<StickerPackUi> {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) return current
        val cleanEmoji = iconEmoji.trim().ifEmpty { "✨" }
        val newPack = StickerPackUi(
            packId = packId,
            displayName = cleanName,
            iconEmoji = cleanEmoji,
            stickers = persistentListOf(),
            isCustom = true,
        )
        return (listOf(newPack) + current).toImmutableList()
    }

    fun removeSticker(
        current: ImmutableList<StickerPackUi>,
        packId: String,
        shortcode: String,
    ): ImmutableList<StickerPackUi> = current.map { pack ->
        if (pack.packId == packId && pack.isCustom) {
            pack.copy(stickers = pack.stickers.filterNot { it.shortcode == shortcode }.toImmutableList())
        } else {
            pack
        }
    }.toImmutableList()

    fun deletePack(
        current: ImmutableList<StickerPackUi>,
        packId: String,
    ): ImmutableList<StickerPackUi> = current
        .filterNot { it.packId == packId && it.isCustom }
        .toImmutableList()

    fun encodeCustomPacksJson(packs: List<StickerPackUi>): String {
        val root = JSONObject()
        val images = JSONObject()
        val packsArray = JSONArray()
        for (pack in packs) {
            val pObj = JSONObject()
                .put("pack_id", pack.packId)
                .put("display_name", pack.displayName)
                .put("icon_emoji", pack.iconEmoji)
            val stickersArr = JSONArray()
            for (st in pack.stickers) {
                val sObj = JSONObject()
                    .put("shortcode", st.shortcode)
                    .put("emoji", st.emoji)
                    .put("label", st.label)
                    .put("url", st.mxcUri)
                    .put("mime_type", st.mimeType)
                stickersArr.put(sObj)
                // Also populate standard MSC2545 `images` map for cross-client interoperability
                images.put(
                    st.shortcode,
                    JSONObject()
                        .put("url", st.mxcUri)
                        .put("body", st.label)
                        .put("usage", JSONArray().put("sticker")),
                )
            }
            pObj.put("stickers", stickersArr)
            packsArray.put(pObj)
        }
        root.put("images", images)
        root.put("dev.chat.packs", packsArray)
        return root.toString()
    }

    fun parseCustomPacksJson(rawJson: String): List<StickerPackUi> {
        val root = JSONObject(rawJson)
        val packsArr = root.optJSONArray("dev.chat.packs")
        if (packsArr != null && packsArr.length() > 0) {
            val result = mutableListOf<StickerPackUi>()
            val seenPackIds = mutableSetOf<String>()
            for (i in 0 until packsArr.length()) {
                val pObj = packsArr.optJSONObject(i) ?: continue
                val packId = pObj.optString("pack_id", "custom_$i").ifBlank { "custom_$i" }
                if (!seenPackIds.add(packId)) continue
                val stickersArr = pObj.optJSONArray("stickers") ?: JSONArray()
                val stickers = mutableListOf<StickerUi>()
                val seenShortcodes = mutableSetOf<String>()
                for (j in 0 until stickersArr.length()) {
                    val sObj = stickersArr.optJSONObject(j) ?: continue
                    val url = sObj.optString("url")
                    if (!url.startsWith("mxc://")) continue
                    val shortcode = sObj.optString("shortcode", "st_$j").ifBlank { "st_$j" }
                    if (!seenShortcodes.add(shortcode)) continue
                    stickers += StickerUi(
                        shortcode = shortcode,
                        emoji = sObj.optString("emoji", "⭐"),
                        label = sObj.optString("label", "Sticker"),
                        mxcUri = url,
                        isAnimated = false,
                        mimeType = sObj.optString("mime_type", "image/png"),
                    )
                }
                result += StickerPackUi(
                    packId = packId,
                    displayName = pObj.optString("display_name", "My Stickers"),
                    iconEmoji = pObj.optString("icon_emoji", "✨"),
                    stickers = stickers.toImmutableList(),
                    isCustom = true,
                )
            }
            return result
        }
        // Fallback: read standard MSC2545 `images` map written by another Matrix client
        val images = root.optJSONObject("images") ?: return emptyList()
        val stickers = mutableListOf<StickerUi>()
        val keys = images.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val item = images.optJSONObject(key) ?: continue
            val url = item.optString("url")
            if (!url.startsWith("mxc://")) continue
            stickers += StickerUi(
                shortcode = key,
                emoji = "⭐",
                label = item.optString("body", key),
                mxcUri = url,
                isAnimated = false,
            )
        }
        return if (stickers.isEmpty()) {
            emptyList()
        } else {
            listOf(
                StickerPackUi(
                    packId = "my_stickers",
                    displayName = "My Stickers",
                    iconEmoji = "✨",
                    stickers = stickers.toImmutableList(),
                    isCustom = true,
                ),
            )
        }
    }
}
