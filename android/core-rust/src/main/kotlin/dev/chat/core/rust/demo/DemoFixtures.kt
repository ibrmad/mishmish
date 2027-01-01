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
        packId = "mishmish_reactions",
        displayName = "Quick Reactions",
        iconEmoji = "🔥",
        stickers = persistentListOf(
            StickerUi("rx_wave", "👋", "Wave", "mxc://local/rx_wave", true),
            StickerUi("rx_lol", "😂", "Laugh", "mxc://local/rx_lol", true),
            StickerUi("rx_love", "❤️", "Love", "mxc://local/rx_love", true),
            StickerUi("rx_fire", "🔥", "Fire", "mxc://local/rx_fire", true),
            StickerUi("rx_party", "🎉", "Party", "mxc://local/rx_party", true),
            StickerUi("rx_thumbs", "👍", "Nice", "mxc://local/rx_thumbs", false),
            StickerUi("rx_cheers", "🙌", "Cheers", "mxc://local/rx_cheers", true),
            StickerUi("rx_adore", "😍", "Adore", "mxc://local/rx_adore", true),
            StickerUi("rx_cool", "😎", "Cool", "mxc://local/rx_cool", false),
            StickerUi("rx_think", "🤔", "Hmm", "mxc://local/rx_think", false),
            StickerUi("rx_mindblown", "🤯", "Mind blown", "mxc://local/rx_mindblown", true),
            StickerUi("rx_plead", "🥺", "Please", "mxc://local/rx_plead", false),
            StickerUi("rx_sob", "😭", "Sob", "mxc://local/rx_sob", true),
            StickerUi("rx_skull", "💀", "Dead", "mxc://local/rx_skull", false),
            StickerUi("rx_sparkle", "✨", "Sparkle", "mxc://local/rx_sparkle", true),
        ),
    ),
    StickerPackUi(
        packId = "mishmish_cozy",
        displayName = "Cozy & Vibes",
        iconEmoji = "🍑",
        stickers = persistentListOf(
            StickerUi("cz_apricot", "🍑", "Mishmish", "mxc://local/cz_apricot", true),
            StickerUi("cz_coffee", "☕", "Coffee", "mxc://local/cz_coffee", false),
            StickerUi("cz_tea", "🫖", "Tea", "mxc://local/cz_tea", false),
            StickerUi("cz_croissant", "🥐", "Pastry", "mxc://local/cz_croissant", false),
            StickerUi("cz_moon", "🌙", "Goodnight", "mxc://local/cz_moon", true),
            StickerUi("cz_sun", "☀️", "Morning", "mxc://local/cz_sun", true),
            StickerUi("cz_music", "🎧", "Music", "mxc://local/cz_music", false),
            StickerUi("cz_game", "🎮", "Gaming", "mxc://local/cz_game", false),
            StickerUi("cz_rocket", "🚀", "Let's go", "mxc://local/cz_rocket", true),
            StickerUi("cz_fast", "⚡", "Quick", "mxc://local/cz_fast", true),
            StickerUi("cz_ok", "👌", "On it", "mxc://local/cz_ok", false),
            StickerUi("cz_thanks", "🙏", "Thanks", "mxc://local/cz_thanks", false),
            StickerUi("cz_flowers", "💐", "Flowers", "mxc://local/cz_flowers", false),
            StickerUi("cz_bear", "🧸", "Cozy", "mxc://local/cz_bear", false),
            StickerUi("cz_hearts", "🫶", "Heart hands", "mxc://local/cz_hearts", true),
        ),
    ),
    StickerPackUi(
        packId = "mishmish_cats",
        displayName = "Cats & Pals",
        iconEmoji = "🐱",
        stickers = persistentListOf(
            StickerUi("cat_happy", "😺", "Happy cat", "mxc://local/cat_happy", true),
            StickerUi("cat_joy", "😹", "Laughing cat", "mxc://local/cat_joy", true),
            StickerUi("cat_heart", "😻", "Love cat", "mxc://local/cat_heart", true),
            StickerUi("cat_smug", "😼", "Smug cat", "mxc://local/cat_smug", false),
            StickerUi("cat_shock", "🙀", "Shocked cat", "mxc://local/cat_shock", true),
            StickerUi("cat_sad", "😿", "Sad cat", "mxc://local/cat_sad", false),
            StickerUi("cat_paws", "🐾", "Paws", "mxc://local/cat_paws", false),
            StickerUi("pal_fox", "🦊", "Fox", "mxc://local/pal_fox", false),
            StickerUi("pal_bear", "🐻", "Bear", "mxc://local/pal_bear", false),
            StickerUi("pal_frog", "🐸", "Frog", "mxc://local/pal_frog", false),
        ),
    ),
)
