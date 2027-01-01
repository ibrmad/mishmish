package dev.chat.core.rust.demo

import dev.chat.core.rust.model.MessageContentUi
import dev.chat.core.rust.model.ReactionUi
import dev.chat.core.rust.model.RoomSummaryUi
import dev.chat.core.rust.model.SendStateUi
import dev.chat.core.rust.model.SpanKindUi
import dev.chat.core.rust.model.StickerPackUi
import dev.chat.core.rust.model.StickerUi
import dev.chat.core.rust.model.StyledSpanUi
import dev.chat.core.rust.model.TimelineRowUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

internal fun seedRooms(): ImmutableList<RoomSummaryUi> = persistentListOf(
    RoomSummaryUi(
        roomId = "!core:selfhosted.local",
        displayName = "Core Engineering",
        avatarMxc = null,
        isDirect = false,
        isEncrypted = true,
        isPinned = true,
        isMuted = false,
        unreadCount = 2,
        highlightCount = 1,
        lastMessagePreview = "Weekly sync call is live",
        lastMessageTimeLabel = "12:58",
        activeCallParticipants = 3,
    ),
    RoomSummaryUi(
        roomId = "!alice:selfhosted.local",
        displayName = "Alice",
        avatarMxc = null,
        isDirect = true,
        isEncrypted = true,
        isPinned = true,
        isMuted = false,
        unreadCount = 1,
        highlightCount = 0,
        lastMessagePreview = "Sent a voice message (0:14)",
        lastMessageTimeLabel = "12:41",
    ),
)

internal fun seedTimeline(roomId: String): ImmutableList<TimelineRowUi> = persistentListOf(
    TimelineRowUi(
        stableId = "$roomId:m5",
        senderName = "Alice",
        isOwn = false,
        timeLabel = "12:58",
        sendState = SendStateUi.Read,
        showSenderHeader = true,
        reactions = persistentListOf(
            ReactionUi("⚡", 3, includesMe = true),
            ReactionUi("🔥", 2, includesMe = false),
        ),
        content = MessageContentUi.Text(
            plainBody = "Swipe left to reply, double-tap to react, or tap the spoiler: Dinner is at 8 tonight.",
            spans = persistentListOf(
                StyledSpanUi("Swipe left to reply, double-tap to react, or tap the spoiler: ", SpanKindUi.Plain),
                StyledSpanUi("Dinner is at 8 tonight.", SpanKindUi.Spoiler),
            ),
        ),
    ),
    TimelineRowUi(
        stableId = "$roomId:m4",
        senderName = "Alice",
        isOwn = false,
        timeLabel = "12:55",
        sendState = SendStateUi.Read,
        showSenderHeader = false,
        content = MessageContentUi.VoiceNote(
            durationLabel = "0:14",
            waveform = persistentListOf(
                18, 35, 62, 80, 54, 41, 72, 95, 88, 60, 44, 30, 68, 92, 76, 51,
                38, 64, 85, 70, 48, 25, 42, 77, 90, 66, 50, 34, 22, 46, 58, 30,
            ),
        ),
    ),
)

internal fun seedStickerPacks(): ImmutableList<StickerPackUi> = persistentListOf(
    StickerPackUi(
        packId = "ponies_cats",
        displayName = "Animated Cats",
        iconEmoji = "🐱",
        stickers = persistentListOf(
            StickerUi("cat_wave", "👋", "Wave", "mxc://local/cat_wave", true),
            StickerUi("cat_lol", "😂", "Laugh", "mxc://local/cat_lol", true),
            StickerUi("cat_fire", "🔥", "Fire", "mxc://local/cat_fire", true),
            StickerUi("cat_love", "❤️", "Love", "mxc://local/cat_love", true),
            StickerUi("cat_party", "🎉", "Party", "mxc://local/cat_party", true),
            StickerUi("cat_rocket", "🚀", "Rocket", "mxc://local/cat_rocket", true),
            StickerUi("cat_cool", "😎", "Cool", "mxc://local/cat_cool", false),
            StickerUi("cat_think", "🤔", "Think", "mxc://local/cat_think", false),
        ),
    ),
    StickerPackUi(
        packId = "ponies_dev",
        displayName = "Everyday",
        iconEmoji = "✨",
        stickers = persistentListOf(
            StickerUi("ferris_fast", "⚡", "Quick", "mxc://local/ferris_fast", true),
            StickerUi("ferris_lock", "🔒", "Private", "mxc://local/ferris_lock", true),
            StickerUi("ferris_ship", "🚀", "On it", "mxc://local/ferris_ship", true),
            StickerUi("ferris_ok", "👌", "Sounds good", "mxc://local/ferris_ok", false),
        ),
    ),
)
