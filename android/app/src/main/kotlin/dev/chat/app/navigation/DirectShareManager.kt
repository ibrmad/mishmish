package dev.chat.app.navigation

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.chat.app.MainActivity
import dev.chat.core.rust.media.MatrixMediaRequest
import dev.chat.core.rust.model.RoomSummaryUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.min

/**
 * Publishes top recent joined chats as Android Direct Share contact shortcuts so sharing from
 * Gallery, Chrome, or other apps surfaces Mishmish chats directly in the Android Share Sheet.
 */
internal object DirectShareManager {
    const val SHARE_CATEGORY = "sh.mishmi.app.category.TEXT_SHARE_TARGET"
    private const val SHORTCUT_PREFIX = "mishmish_room:"
    private const val MAX_DIRECT_SHARE_TARGETS = 6
    private const val ICON_SIZE_PX = 108

    private val AVATAR_PALETTE = intArrayOf(
        0xFFC4411B.toInt(),
        0xFF27724E.toInt(),
        0xFF3E6188.toInt(),
        0xFF8C5332.toInt(),
        0xFF6B4E71.toInt(),
        0xFF2D6A6A.toInt(),
    )

    fun shortcutIdForRoom(roomId: String): String = "$SHORTCUT_PREFIX$roomId"

    fun roomIdFromShortcutId(shortcutId: String?): String? {
        if (shortcutId.isNullOrBlank()) return null
        if (!shortcutId.startsWith(SHORTCUT_PREFIX)) return null
        return shortcutId.removePrefix(SHORTCUT_PREFIX).takeIf { it.isNotBlank() }
    }

    suspend fun syncDirectShareShortcuts(
        context: Context,
        rooms: List<RoomSummaryUi>,
        resolveAvatarFile: suspend (MatrixMediaRequest) -> File?,
    ) = withContext(Dispatchers.IO) {
        try {
            val targets = rooms
                .asSequence()
                .filter { !it.isInvited && it.roomId.isNotBlank() }
                .take(MAX_DIRECT_SHARE_TARGETS)
                .toList()

            val targetIds = targets.map { shortcutIdForRoom(it.roomId) }.toSet()
            val existing = ShortcutManagerCompat.getDynamicShortcuts(context)
            val staleIds = existing
                .map { it.id }
                .filter { it.startsWith(SHORTCUT_PREFIX) && it !in targetIds }
            if (staleIds.isNotEmpty()) {
                ShortcutManagerCompat.removeDynamicShortcuts(context, staleIds)
            }

            targets.forEachIndexed { index, room ->
                val shortLabel = room.displayName.trim().ifBlank { "Chat" }.take(28)
                val avatarFile = room.avatarMxc
                    ?.takeIf { it.startsWith("mxc://") }
                    ?.let { mxc ->
                        resolveAvatarFile(
                            MatrixMediaRequest(
                                mxcUri = mxc,
                                isThumbnail = true,
                                widthPx = 128,
                                heightPx = 128,
                            ),
                        )
                    }
                val bitmap = decodeCircularAvatar(avatarFile) ?: renderMonogramAvatar(room.roomId, shortLabel)
                val person = Person.Builder()
                    .setKey(room.roomId)
                    .setName(shortLabel)
                    .setIcon(IconCompat.createWithAdaptiveBitmap(bitmap))
                    .build()

                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    action = Intent.ACTION_VIEW
                }
                val shortcut = ShortcutInfoCompat.Builder(context, shortcutIdForRoom(room.roomId))
                    .setShortLabel(shortLabel)
                    .setLongLabel(shortLabel)
                    .setIcon(IconCompat.createWithAdaptiveBitmap(bitmap))
                    .setPerson(person)
                    .setLongLived(true)
                    .setRank(index)
                    .setCategories(setOf(SHARE_CATEGORY))
                    .setIntent(launchIntent)
                    .build()
                ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            }
        } catch (e: Exception) {
            Log.w("DirectShareManager", "syncDirectShareShortcuts failed: ${e.message}")
        }
    }

    fun clearAllShortcuts(context: Context) {
        try {
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        } catch (e: Exception) {
            Log.w("DirectShareManager", "clearAllShortcuts failed: ${e.message}")
        }
    }

    private fun decodeCircularAvatar(file: File?): Bitmap? {
        if (file == null || !file.isFile || file.length() <= 0L) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > ICON_SIZE_PX * 2 && bounds.outHeight / sample > ICON_SIZE_PX * 2) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            try {
                cropCircleBitmap(decoded)
            } finally {
                decoded.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun cropCircleBitmap(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = ICON_SIZE_PX / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val minSide = min(src.width, src.height)
        val left = (src.width - minSide) / 2
        val top = (src.height - minSide) / 2
        canvas.drawBitmap(
            src,
            Rect(left, top, left + minSide, top + minSide),
            RectF(0f, 0f, ICON_SIZE_PX.toFloat(), ICON_SIZE_PX.toFloat()),
            paint,
        )
        return out
    }

    private fun renderMonogramAvatar(seedKey: String, displayName: String): Bitmap {
        val out = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgColor = AVATAR_PALETTE[abs(seedKey.hashCode()) % AVATAR_PALETTE.size]
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        canvas.drawRect(0f, 0f, ICON_SIZE_PX.toFloat(), ICON_SIZE_PX.toFloat(), bgPaint)

        val initial = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "M"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = ICON_SIZE_PX * 0.40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        val baseline = ICON_SIZE_PX / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(initial, ICON_SIZE_PX / 2f, baseline, textPaint)
        return out
    }
}
