package dev.chat.core.rust.model

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Immutable
sealed interface FolderId {
    data object All : FolderId
    data object Direct : FolderId
    data object Groups : FolderId
    data object Unread : FolderId
    data class Space(val spaceId: String) : FolderId
    data class Custom(val folderId: String) : FolderId
}

@Immutable
data class FolderTabUi(
    val id: FolderId,
    val title: String,
    val unreadCount: Int = 0,
)

@Immutable
data class SpaceSummaryUi(
    val spaceId: String,
    val displayName: String,
    val avatarMxc: String? = null,
)

@Immutable
data class RoomSummaryUi(
    val roomId: String,
    val displayName: String,
    val avatarMxc: String?,
    val isDirect: Boolean,
    val isEncrypted: Boolean,
    val isInvited: Boolean = false,
    val isPinned: Boolean,
    val isMuted: Boolean,
    val parentSpaceIds: ImmutableList<String> = persistentListOf(),
    val unreadCount: Int,
    val highlightCount: Int,
    val lastMessagePreview: String,
    val lastMessageTimeLabel: String,
    val activeCallParticipants: Int = 0,
)

enum class SendStateUi { Sending, Sent, Read, Failed }

@Immutable
sealed interface SyncStatusUi {
    data object Idle : SyncStatusUi
    data object Connected : SyncStatusUi
    data object Offline : SyncStatusUi
    data class Error(val reason: String) : SyncStatusUi
}

enum class SpanKindUi {
    Plain, Bold, Italic, Strikethrough, InlineCode, CodeBlock, BlockQuote, Spoiler, Link, UserMention
}

@Immutable
data class StyledSpanUi(
    val text: String,
    val kind: SpanKindUi,
    val href: String? = null,
)

@Immutable
data class AlbumSlotUi(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

@Immutable
data class MediaAlbumItemUi(
    val eventId: String,
    val mxcUri: String,
    val encryptedFileJson: String? = null,
    val blurHash: String?,
    val isVideo: Boolean,
    val slot: AlbumSlotUi,
    val caption: String? = null,
    val isGif: Boolean = false,
)

@Immutable
data class ReactionUi(
    val emoji: String,
    val count: Int,
    val includesMe: Boolean,
)

@Immutable
data class ReplyPreviewUi(
    val eventId: String,
    val senderName: String,
    val snippet: String,
)

@Immutable
data class ThreadSummaryUi(
    val replyCount: Int,
    val latestSenderName: String,
    val latestSnippet: String,
)

@Immutable
data class PollOptionUi(
    val id: String,
    val text: String,
    val voteCount: Int,
    val selectedByMe: Boolean,
)

@Immutable
sealed interface MessageContentUi {
    @Immutable
    data class Text(
        val plainBody: String,
        val spans: ImmutableList<StyledSpanUi>,
        val isEdited: Boolean = false,
    ) : MessageContentUi

    @Immutable
    data class MediaAlbum(
        val items: ImmutableList<MediaAlbumItemUi>,
        val aspectRatio: Float,
    ) : MessageContentUi

    @Immutable
    data class VoiceNote(
        val mxcUri: String = "",
        val encryptedFileJson: String? = null,
        val durationLabel: String,
        val waveform: ImmutableList<Int>,
        val isPlaying: Boolean = false,
        val progress: Float = 0f,
    ) : MessageContentUi

    @Immutable
    data class VideoNote(
        val durationLabel: String,
        val mxcUri: String,
        val encryptedFileJson: String? = null,
        val blurHash: String?,
    ) : MessageContentUi

    @Immutable
    data class Sticker(
        val shortcode: String,
        val emoji: String,
        val mxcUri: String,
        val encryptedFileJson: String? = null,
        val isAnimated: Boolean,
        val isLottieTgs: Boolean = false,
        val mimeType: String = "image/png",
        val packName: String?,
    ) : MessageContentUi

    @Immutable
    data class FileAttachment(
        val filename: String,
        val mxcUri: String,
        val encryptedFileJson: String? = null,
        val mimeType: String,
        val sizeBytes: Long? = null,
    ) : MessageContentUi

    @Immutable
    data class Poll(
        val question: String,
        val isDisclosed: Boolean,
        val maxSelections: Int,
        val options: ImmutableList<PollOptionUi>,
        val totalVotes: Int,
        val isEnded: Boolean = false,
        val isEdited: Boolean = false,
    ) : MessageContentUi
}

@Immutable
data class ReadReceiptUserUi(
    val userId: String,
    val displayName: String,
    val avatarMxc: String? = null,
    val timestampMs: Long = 0L,
)

@Immutable
data class TimelineRowUi(
    val stableId: String,
    val eventId: String? = null,
    val senderName: String,
    val isOwn: Boolean,
    val timeLabel: String,
    val dateGroupLabel: String = "",
    val sendState: SendStateUi,
    val showSenderHeader: Boolean,
    val replyTo: ReplyPreviewUi? = null,
    val threadRootId: String? = null,
    val threadSummary: ThreadSummaryUi? = null,
    val reactions: ImmutableList<ReactionUi> = persistentListOf(),
    val readBy: ImmutableList<ReadReceiptUserUi> = persistentListOf(),
    val content: MessageContentUi,
) {
    val contentType: String
        get() = when (content) {
            is MessageContentUi.Text -> "text"
            is MessageContentUi.MediaAlbum -> "album"
            is MessageContentUi.VoiceNote -> "voice"
            is MessageContentUi.VideoNote -> "video_note"
            is MessageContentUi.Sticker -> "sticker"
            is MessageContentUi.FileAttachment -> "file"
            is MessageContentUi.Poll -> "poll"
        }
}

@Immutable
data class StickerUi(
    val shortcode: String,
    val emoji: String,
    val label: String,
    val mxcUri: String,
    val isAnimated: Boolean,
    val mimeType: String = "image/png",
    val encryptedFileJson: String? = null,
) {
    val isLottieTgs: Boolean
        get() = mimeType.equals("application/x-tgsticker", ignoreCase = true) ||
            mimeType.equals("application/lottie+json", ignoreCase = true)

    val stableKey: String
        get() = if (mxcUri.startsWith("mxc://") && !mxcUri.startsWith("mxc://local/")) {
            "$mxcUri|$shortcode"
        } else {
            shortcode
        }
}

@Immutable
data class StickerPackUi(
    val packId: String,
    val displayName: String,
    val iconEmoji: String,
    val stickers: ImmutableList<StickerUi>,
    val isCustom: Boolean = false,
    val avatarMxc: String? = null,
    val isMatrixRoomPack: Boolean = false,
)

@Immutable
data class SavedGifUi(
    val id: String,
    val mxcUri: String,
    val title: String,
    val aspectRatio: Float = 1.33f,
    val isFavorite: Boolean = false,
    val encryptedFileJson: String? = null,
)

@Immutable
data class RemoteGifUi(
    val id: String,
    val title: String,
    val previewUrl: String,
    val fullUrl: String,
    val aspectRatio: Float = 1.33f,
)

@Immutable
data class GifSearchConfigUi(
    val enabled: Boolean = false,
    val endpointUrl: String = DEFAULT_GIF_SEARCH_ENDPOINT,
    val hasApiKey: Boolean = false,
) {
    companion object {
        const val DEFAULT_GIF_SEARCH_ENDPOINT = "https://api.klipy.com"
        const val TENOR_V2_ENDPOINT = "https://tenor.googleapis.com/v2"
    }
}

@Immutable
data class DirectoryUserUi(
    val userId: String,
    val displayName: String,
    val avatarMxc: String? = null,
)

@Immutable
data class RoomMemberUi(
    val userId: String,
    val displayName: String,
    val avatarMxc: String? = null,
    val isInvited: Boolean = false,
    val powerLevel: Long = 0L,
    val isSelf: Boolean = false,
    val isVerified: Boolean = false,
)

@Immutable
data class RoomDetailsUi(
    val roomId: String,
    val displayName: String,
    val avatarMxc: String? = null,
    val topic: String? = null,
    val inviteLink: String? = null,
    val isDirect: Boolean = false,
    val isEncrypted: Boolean = true,
    val isPinned: Boolean = false,
    val members: ImmutableList<RoomMemberUi> = persistentListOf(),
)

@Immutable
data class OwnProfileUi(
    val userId: String,
    val displayName: String? = null,
    val avatarMxc: String? = null,
)

@Immutable
data class LinkPreviewUi(
    val url: String,
    val title: String? = null,
    val description: String? = null,
    val siteName: String? = null,
    val imageMxc: String? = null,
)

enum class CallHistoryDirection {
    Outgoing,
    Incoming,
    Missed,
}

@Immutable
data class CallHistoryEntryUi(
    val id: String,
    val roomId: String,
    val roomName: String,
    val avatarMxc: String? = null,
    val isVideo: Boolean,
    val direction: CallHistoryDirection,
    val timestampMs: Long,
    val durationMs: Long = 0L,
)

enum class StickerShape(val label: String) {
    Original("Original"),
    RoundedDieCut("Die-cut"),
    Circle("Circle"),
}

@Immutable
data class MessageSearchHitUi(
    val roomId: String,
    val roomName: String,
    val eventId: String,
    val senderName: String,
    val timeLabel: String,
    val snippet: String,
)

@Immutable
data class IncomingCallSignalUi(
    val callId: String,
    val roomId: String,
    val roomName: String,
    val callerId: String,
    val callerName: String,
    val isVideo: Boolean,
    val isRing: Boolean,
    val isDirect: Boolean = true,
)

@Immutable
data class IncomingCallKeyUi(
    val roomId: String,
    val callId: String,
    val senderId: String,
    val participantId: String,
    val keyIndex: Int,
    val keyGeneration: Long,
    val keyBase64: String,
) {
    override fun toString(): String =
        "IncomingCallKeyUi(roomId=$roomId, callId=$callId, senderId=$senderId, " +
            "participantId=$participantId, keyIndex=$keyIndex, keyGeneration=$keyGeneration, keyBase64=[REDACTED])"
}

enum class ThemeMode(val label: String) {
    System("System"),
    Light("Light"),
    Dark("Dark"),
}

@Immutable
data class HomeserverProbeUi(
    val normalizedUrl: String,
    val supportsSlidingSync: Boolean,
    val hasRtcSupport: Boolean,
    val oidcIssuer: String? = null,
)

enum class PushNotificationKindUi {
    Message,
    Invite,
    VoiceCall,
    VideoCall,
    CallHangup,
}

@Immutable
data class PushNotificationUi(
    val roomId: String,
    val eventId: String,
    val roomName: String,
    val senderId: String,
    val senderName: String,
    val body: String,
    val isDirect: Boolean,
    val kind: PushNotificationKindUi,
    val callId: String? = null,
    val timestampMs: Long = 0L,
)

@Immutable
data class PushStatusUi(
    val enabled: Boolean = true,
    val registered: Boolean = false,
    val distributorName: String? = null,
    val statusDetail: String = "Checking distributor",
)

@Immutable
data class VerificationEmojiUi(
    val symbol: String,
    val description: String,
)

@Immutable
data class QrMatrixUi(
    val width: Int,
    val darkModules: ImmutableList<Boolean>,
)

enum class VerificationStageUi {
    Requested,
    WaitingForOther,
    Ready,
    ShowingEmojis,
    QrScannedConfirm,
    Confirmed,
    Done,
    Cancelled,
}

@Immutable
data class ActiveVerificationUi(
    val flowId: String,
    val otherUserId: String,
    val otherDisplayName: String,
    val isSelfVerification: Boolean,
    val isIncoming: Boolean,
    val stage: VerificationStageUi,
    val emojis: ImmutableList<VerificationEmojiUi> = persistentListOf(),
    val decimals: ImmutableList<Int> = persistentListOf(),
    val qrMatrix: QrMatrixUi? = null,
    val canScanQr: Boolean = false,
    val cancelReason: String? = null,
)

@Immutable
data class AccountDeviceUi(
    val deviceId: String,
    val displayName: String? = null,
    val lastSeenIp: String? = null,
    val lastSeenTsMs: Long? = null,
    val isCurrent: Boolean = false,
    val isVerified: Boolean = false,
)

enum class DeleteDeviceOutcomeUi {
    Deleted,
    NeedsPasswordAuth,
}
