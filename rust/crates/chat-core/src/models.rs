use serde::{Deserialize, Serialize};

/// Logical chat folder tab (Telegram-style swipeable tabs backed by Matrix metadata & Spaces).
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum FolderId {
    All,
    Direct,
    Groups,
    Unread,
    Space(String),
    Custom(String),
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FolderSummary {
    pub id: FolderId,
    pub title: String,
    pub unread_rooms: u32,
    pub unread_mentions: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SpaceSummary {
    pub space_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub child_room_ids: Vec<String>,
}

#[allow(clippy::struct_excessive_bools)]
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RoomSummary {
    pub room_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub is_direct: bool,
    pub is_encrypted: bool,
    pub is_invited: bool,
    pub is_pinned: bool,
    pub is_muted: bool,
    pub parent_space_ids: Vec<String>,
    pub custom_folder_ids: Vec<String>,
    pub unread_count: u32,
    pub highlight_count: u32,
    pub last_message_preview: Option<String>,
    pub last_message_sender: Option<String>,
    pub last_activity_ts_ms: i64,
    pub active_call_participants: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum SendState {
    Sending,
    Sent,
    Read,
    Failed,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum SpanKind {
    Plain,
    Bold,
    Italic,
    Strikethrough,
    InlineCode,
    CodeBlock,
    BlockQuote,
    Spoiler,
    Link,
    UserMention,
}

/// Pre-parsed styled text run so Android/iOS UI threads never run HTML/regex parsers during 120fps scroll.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StyledSpan {
    pub text: String,
    pub kind: SpanKind,
    pub href: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MediaInfo {
    pub mxc_uri: String,
    pub encrypted_file_json: Option<String>,
    pub mime_type: String,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub size_bytes: Option<u64>,
    pub blurhash: Option<String>,
    pub thumbnail_mxc: Option<String>,
    pub duration_ms: Option<u32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum StickerFormat {
    StaticWebp,
    AnimatedWebp,
    LottieTgs,
    PngOrGif,
    VideoWebm,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StickerItem {
    pub shortcode: String,
    pub body: String,
    pub mxc_uri: String,
    pub mime_type: String,
    pub format: StickerFormat,
    pub width: u32,
    pub height: u32,
    pub emojis: Vec<String>,
    pub is_emoticon: bool,
    pub is_sticker: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StickerPack {
    pub pack_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub attribution: Option<String>,
    pub source_room_id: Option<String>,
    pub stickers: Vec<StickerItem>,
}

/// Pre-computed normalized cell rectangle inside a Telegram-style photo mosaic album (0.0..=1.0).
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct AlbumLayoutSlot {
    pub x: f32,
    pub y: f32,
    pub width: f32,
    pub height: f32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MediaAlbumItem {
    pub event_id: String,
    pub media: MediaInfo,
    pub is_video: bool,
    pub caption: Option<String>,
    pub slot: AlbumLayoutSlot,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ReactionBadge {
    pub key: String,
    pub count: u32,
    pub includes_me: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ReadReceiptUser {
    pub user_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub timestamp_ms: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ReplyPreview {
    pub event_id: String,
    pub sender_name: String,
    pub body_preview: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ThreadSummaryInfo {
    pub reply_count: u32,
    pub latest_sender_name: String,
    pub latest_body_preview: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PollOption {
    pub id: String,
    pub text: String,
    pub vote_count: u32,
    pub selected_by_me: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub enum MessageContent {
    Text {
        plain_body: String,
        spans: Vec<StyledSpan>,
        is_edited: bool,
    },
    Image {
        media: MediaInfo,
        caption: Option<String>,
    },
    Video {
        media: MediaInfo,
        caption: Option<String>,
    },
    VideoNote {
        media: MediaInfo,
    },
    VoiceNote {
        media: MediaInfo,
        /// 64-bin normalized waveform values (0..=100) from MSC3246
        waveform: Vec<u8>,
    },
    Sticker {
        body: String,
        media: MediaInfo,
        format: StickerFormat,
        pack_room_id: Option<String>,
    },
    MediaAlbum {
        items: Vec<MediaAlbumItem>,
        aspect_ratio: f32,
    },
    File {
        filename: String,
        media: MediaInfo,
    },
    Poll {
        question: String,
        is_disclosed: bool,
        max_selections: u32,
        answers: Vec<PollOption>,
        total_votes: u32,
        is_ended: bool,
        is_edited: bool,
    },
    Redacted,
    UnableToDecrypt,
}

/// Raw ungrouped event item before timeline reduction (used by album grouping).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct RawTimelineMessage {
    pub stable_id: String,
    pub event_id: Option<String>,
    pub sender_id: String,
    pub sender_name: String,
    pub sender_avatar_mxc: Option<String>,
    pub is_own: bool,
    pub timestamp_ms: i64,
    pub send_state: SendState,
    pub reply_to: Option<ReplyPreview>,
    pub thread_root_id: Option<String>,
    pub thread_summary: Option<ThreadSummaryInfo>,
    pub reactions: Vec<ReactionBadge>,
    pub read_by: Vec<ReadReceiptUser>,
    pub album_group_id: Option<String>,
    pub content: MessageContent,
}

/// Final immutable row rendered directly by Android `LazyColumn` / iOS `UICollectionView`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct TimelineRow {
    pub stable_id: String,
    pub event_id: Option<String>,
    pub sender_id: String,
    pub sender_name: String,
    pub sender_avatar_mxc: Option<String>,
    pub is_own: bool,
    pub timestamp_ms: i64,
    pub send_state: SendState,
    pub reply_to: Option<ReplyPreview>,
    pub thread_root_id: Option<String>,
    pub thread_summary: Option<ThreadSummaryInfo>,
    pub reactions: Vec<ReactionBadge>,
    pub read_by: Vec<ReadReceiptUser>,
    pub show_sender_header: bool,
    pub content: MessageContent,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SearchHit {
    pub room_id: String,
    pub event_id: String,
    pub sender_name: String,
    pub timestamp_ms: i64,
    pub snippet: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct HomeserverInfo {
    pub homeserver_url: String,
    pub oidc_issuer: Option<String>,
    pub supports_sliding_sync: bool,
    pub rtc_livekit_service_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DirectoryUser {
    pub user_id: String,
    pub display_name: Option<String>,
    pub avatar_mxc: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RoomMemberInfo {
    pub user_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub is_invited: bool,
    pub power_level: i64,
    pub is_self: bool,
    pub is_verified: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RoomDetails {
    pub room_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub topic: Option<String>,
    pub invite_link: Option<String>,
    pub is_direct: bool,
    pub is_encrypted: bool,
    pub is_pinned: bool,
    pub members: Vec<RoomMemberInfo>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct OwnProfile {
    pub user_id: String,
    pub display_name: Option<String>,
    pub avatar_mxc: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LinkPreview {
    pub url: String,
    pub title: Option<String>,
    pub description: Option<String>,
    pub site_name: Option<String>,
    pub image_mxc: Option<String>,
}
