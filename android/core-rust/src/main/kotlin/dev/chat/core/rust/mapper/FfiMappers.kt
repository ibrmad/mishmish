package dev.chat.core.rust.mapper

import dev.chat.core.rust.model.AlbumSlotUi
import dev.chat.core.rust.model.MediaAlbumItemUi
import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.ReactionUi
import dev.chat.core.rust.model.ReplyPreviewUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SendStateUi
import dev.chat.core.rust.model.SpanKindUi
import dev.chat.core.rust.model.StyledSpanUi
import dev.chat.core.rust.model.TimelineRowUi
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import uniffi.chat_ffi.FfiMessageContent
import uniffi.chat_ffi.FfiRoomSummary
import uniffi.chat_ffi.FfiSendState
import uniffi.chat_ffi.FfiSpanKind
import uniffi.chat_ffi.FfiStickerFormat
import uniffi.chat_ffi.FfiTimelineRow
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

private val timeFormatThreadLocal = ThreadLocal.withInitial {
    SimpleDateFormat("HH:mm", Locale.getDefault())
}
private val monthDayFormatThreadLocal = ThreadLocal.withInitial {
    SimpleDateFormat("MMM d", Locale.getDefault())
}
private val fullDateFormatThreadLocal = ThreadLocal.withInitial {
    SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
}

internal fun FfiRoomSummary.toUi(): RoomSummaryUi = RoomSummaryUi(
    roomId = roomId,
    displayName = displayName,
    avatarMxc = avatarMxc,
    isDirect = isDirect,
    isEncrypted = isEncrypted,
    isInvited = isInvited,
    isPinned = isPinned,
    isMuted = isMuted,
    unreadCount = unreadCount.toInt(),
    highlightCount = highlightCount.toInt(),
    lastMessagePreview = lastMessagePreview ?: "No messages yet",
    lastMessageTimeLabel = formatTime(lastActivityTsMs),
    activeCallParticipants = activeCallParticipants.toInt(),
)

internal fun FfiTimelineRow.toUi(): TimelineRowUi {
    val uiContent = when (val c = content) {
        is FfiMessageContent.Text -> MessageContentUi.Text(
            plainBody = c.plainBody,
            spans = c.spans.map { StyledSpanUi(it.text, it.kind.toUi(), it.href) }.toImmutableList(),
            isEdited = c.isEdited,
        )
        is FfiMessageContent.MediaAlbum -> MessageContentUi.MediaAlbum(
            items = c.items.map {
                MediaAlbumItemUi(
                    eventId = it.eventId,
                    mxcUri = it.media.mxcUri,
                    encryptedFileJson = it.media.encryptedFileJson,
                    blurHash = it.media.blurhash,
                    isVideo = it.isVideo,
                    slot = AlbumSlotUi(it.slot.x, it.slot.y, it.slot.width, it.slot.height),
                )
            }.toImmutableList(),
            aspectRatio = c.aspectRatio,
        )
        is FfiMessageContent.VoiceNote -> MessageContentUi.VoiceNote(
            mxcUri = c.media.mxcUri,
            encryptedFileJson = c.media.encryptedFileJson,
            durationLabel = formatDuration(c.media.durationMs?.toLong() ?: 0L),
            waveform = c.waveform.map { it.toInt() and 0xFF }.toImmutableList(),
        )
        is FfiMessageContent.VideoNote -> MessageContentUi.VideoNote(
            durationLabel = formatDuration(c.media.durationMs?.toLong() ?: 0L),
            mxcUri = c.media.mxcUri,
            encryptedFileJson = c.media.encryptedFileJson,
            blurHash = c.media.blurhash,
        )
        is FfiMessageContent.Sticker -> MessageContentUi.Sticker(
            shortcode = c.body,
            emoji = c.body.trim().takeIf { it.isNotEmpty() && it.length <= 4 } ?: "✨",
            mxcUri = c.media.mxcUri,
            encryptedFileJson = c.media.encryptedFileJson,
            isAnimated = c.format == FfiStickerFormat.LOTTIE_TGS ||
                c.format == FfiStickerFormat.ANIMATED_WEBP ||
                c.media.mimeType.equals("image/gif", ignoreCase = true) ||
                c.media.mimeType.equals("image/apng", ignoreCase = true),
            isLottieTgs = c.format == FfiStickerFormat.LOTTIE_TGS,
            mimeType = c.media.mimeType,
            packName = null,
        )
        is FfiMessageContent.Image -> MessageContentUi.MediaAlbum(
            items = persistentListOf(
                MediaAlbumItemUi(
                    eventId = eventId ?: stableId,
                    mxcUri = c.media.mxcUri,
                    encryptedFileJson = c.media.encryptedFileJson,
                    blurHash = c.media.blurhash,
                    isVideo = false,
                    slot = AlbumSlotUi(0f, 0f, 1f, 1f),
                    caption = sanitizeMediaCaption(c.caption),
                ),
            ),
            aspectRatio = 1.2f,
        )
        is FfiMessageContent.Video -> MessageContentUi.MediaAlbum(
            items = persistentListOf(
                MediaAlbumItemUi(
                    eventId = eventId ?: stableId,
                    mxcUri = c.media.mxcUri,
                    encryptedFileJson = c.media.encryptedFileJson,
                    blurHash = c.media.blurhash,
                    isVideo = true,
                    slot = AlbumSlotUi(0f, 0f, 1f, 1f),
                    caption = sanitizeMediaCaption(c.caption),
                ),
            ),
            aspectRatio = 1.2f,
        )
        is FfiMessageContent.File -> MessageContentUi.FileAttachment(
            filename = c.filename,
            mxcUri = c.media.mxcUri,
            encryptedFileJson = c.media.encryptedFileJson,
            mimeType = c.media.mimeType,
            sizeBytes = c.media.sizeBytes?.toLong(),
        )
        FfiMessageContent.Redacted -> MessageContentUi.Text(
            plainBody = "Message deleted",
            spans = persistentListOf(StyledSpanUi("Message deleted", SpanKindUi.Italic)),
        )
        FfiMessageContent.UnableToDecrypt -> MessageContentUi.Text(
            plainBody = "Unable to decrypt. Restore key backup in Settings.",
            spans = persistentListOf(
                StyledSpanUi("Unable to decrypt. Restore key backup in Settings.", SpanKindUi.Italic),
            ),
        )
    }

    return TimelineRowUi(
        // Always key LazyColumn by stableId (unique_id) so local -> remote promotion never flickers
        stableId = stableId,
        eventId = eventId,
        senderName = senderName,
        isOwn = isOwn,
        timeLabel = formatTime(timestampMs),
        dateGroupLabel = formatDateGroup(timestampMs),
        sendState = when (sendState) {
            FfiSendState.SENDING -> SendStateUi.Sending
            FfiSendState.SENT -> SendStateUi.Sent
            FfiSendState.READ -> SendStateUi.Read
            FfiSendState.FAILED -> SendStateUi.Failed
        },
        showSenderHeader = showSenderHeader,
        replyTo = replyTo?.let { ReplyPreviewUi(it.eventId, it.senderName, it.bodyPreview) },
        reactions = reactions.map { ReactionUi(it.key, it.count.toInt(), it.includesMe) }.toImmutableList(),
        content = uiContent,
    )
}

internal fun FfiSpanKind.toUi(): SpanKindUi = when (this) {
    FfiSpanKind.PLAIN -> SpanKindUi.Plain
    FfiSpanKind.BOLD -> SpanKindUi.Bold
    FfiSpanKind.ITALIC -> SpanKindUi.Italic
    FfiSpanKind.STRIKETHROUGH -> SpanKindUi.Strikethrough
    FfiSpanKind.INLINE_CODE -> SpanKindUi.InlineCode
    FfiSpanKind.CODE_BLOCK -> SpanKindUi.CodeBlock
    FfiSpanKind.BLOCK_QUOTE -> SpanKindUi.BlockQuote
    FfiSpanKind.SPOILER -> SpanKindUi.Spoiler
    FfiSpanKind.LINK -> SpanKindUi.Link
    FfiSpanKind.USER_MENTION -> SpanKindUi.UserMention
}

internal fun formatTime(tsMs: Long): String {
    if (tsMs <= 0L) return ""
    return timeFormatThreadLocal.get()?.format(Date(tsMs)) ?: ""
}

internal fun formatDateGroup(
    tsMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zoneId),
): String {
    if (tsMs <= 0L) return ""
    val targetDate = Instant.ofEpochMilli(tsMs).atZone(zoneId).toLocalDate()
    val dayDiff = ChronoUnit.DAYS.between(targetDate, today)
    return when {
        dayDiff == 0L -> "Today"
        dayDiff == 1L -> "Yesterday"
        targetDate.year == today.year -> monthDayFormatThreadLocal.get()?.format(Date(tsMs)) ?: ""
        else -> fullDateFormatThreadLocal.get()?.format(Date(tsMs)) ?: ""
    }
}

internal fun sanitizeMediaCaption(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    // Hide auto-generated upload/camera filenames (e.g., media_1700000000_abcd1234.jpg)
    if (trimmed.matches(Regex("^(media|capture)_\\d+_[a-zA-Z0-9]+\\.[a-z0-9]{2,5}$"))) return null
    return trimmed
}

internal fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
