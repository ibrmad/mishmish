#[cfg(feature = "matrix-live")]
use chat_core::matrix::{
    AccountDevice, CallKeyEvent, CallSignalEvent, CallSignalKind, DeleteDeviceOutcome,
    GifSearchItem, LiveKitJoinInfo, PushNotificationEvent, PushNotificationKind,
    SyncConnectionState, VerificationEmoji, VerificationStage, VerificationUpdate,
};
use chat_core::models::{
    AlbumLayoutSlot, DirectoryUser, FolderId, FolderSummary, HomeserverInfo, LinkPreview,
    MediaAlbumItem, MediaInfo, MessageContent, OwnProfile, PollOption, ReactionBadge,
    ReadReceiptUser, ReplyPreview, RoomDetails, RoomMemberInfo, RoomSummary, SearchHit, SendState,
    SpaceSummary, SpanKind, StickerFormat, StickerPack, StyledSpan, ThreadSummaryInfo, TimelineRow,
};

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiChatError {
    #[error("{reason}")]
    Core { reason: String },
}

impl From<chat_core::ChatError> for FfiChatError {
    fn from(value: chat_core::ChatError) -> Self {
        Self::Core {
            reason: value.to_string(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiFolderId {
    All,
    Direct,
    Groups,
    Unread,
    Space { space_id: String },
    Custom { folder_id: String },
}

impl From<FolderId> for FfiFolderId {
    fn from(value: FolderId) -> Self {
        match value {
            FolderId::All => Self::All,
            FolderId::Direct => Self::Direct,
            FolderId::Groups => Self::Groups,
            FolderId::Unread => Self::Unread,
            FolderId::Space(space_id) => Self::Space { space_id },
            FolderId::Custom(folder_id) => Self::Custom { folder_id },
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiFolderSummary {
    pub id: FfiFolderId,
    pub title: String,
    pub unread_rooms: u32,
    pub unread_mentions: u32,
}

impl From<FolderSummary> for FfiFolderSummary {
    fn from(v: FolderSummary) -> Self {
        Self {
            id: v.id.into(),
            title: v.title,
            unread_rooms: v.unread_rooms,
            unread_mentions: v.unread_mentions,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiHomeserverInfo {
    pub homeserver_url: String,
    pub oidc_issuer: Option<String>,
    pub supports_sliding_sync: bool,
    pub rtc_livekit_service_url: Option<String>,
}

impl From<HomeserverInfo> for FfiHomeserverInfo {
    fn from(v: HomeserverInfo) -> Self {
        Self {
            homeserver_url: v.homeserver_url,
            oidc_issuer: v.oidc_issuer,
            supports_sliding_sync: v.supports_sliding_sync,
            rtc_livekit_service_url: v.rtc_livekit_service_url,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiSendState {
    Sending,
    Sent,
    Read,
    Failed,
}

impl From<SendState> for FfiSendState {
    fn from(v: SendState) -> Self {
        match v {
            SendState::Sending => Self::Sending,
            SendState::Sent => Self::Sent,
            SendState::Read => Self::Read,
            SendState::Failed => Self::Failed,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiSpanKind {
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

impl From<SpanKind> for FfiSpanKind {
    fn from(v: SpanKind) -> Self {
        match v {
            SpanKind::Plain => Self::Plain,
            SpanKind::Bold => Self::Bold,
            SpanKind::Italic => Self::Italic,
            SpanKind::Strikethrough => Self::Strikethrough,
            SpanKind::InlineCode => Self::InlineCode,
            SpanKind::CodeBlock => Self::CodeBlock,
            SpanKind::BlockQuote => Self::BlockQuote,
            SpanKind::Spoiler => Self::Spoiler,
            SpanKind::Link => Self::Link,
            SpanKind::UserMention => Self::UserMention,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiStyledSpan {
    pub text: String,
    pub kind: FfiSpanKind,
    pub href: Option<String>,
}

impl From<StyledSpan> for FfiStyledSpan {
    fn from(v: StyledSpan) -> Self {
        Self {
            text: v.text,
            kind: v.kind.into(),
            href: v.href,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMediaInfo {
    pub mxc_uri: String,
    pub encrypted_file_json: Option<String>,
    pub mime_type: String,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub size_bytes: Option<u64>,
    pub blurhash: Option<String>,
    pub duration_ms: Option<u32>,
}

impl From<MediaInfo> for FfiMediaInfo {
    fn from(v: MediaInfo) -> Self {
        Self {
            mxc_uri: v.mxc_uri,
            encrypted_file_json: v.encrypted_file_json,
            mime_type: v.mime_type,
            width: v.width,
            height: v.height,
            size_bytes: v.size_bytes,
            blurhash: v.blurhash,
            duration_ms: v.duration_ms,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAlbumLayoutSlot {
    pub x: f32,
    pub y: f32,
    pub width: f32,
    pub height: f32,
}

impl From<AlbumLayoutSlot> for FfiAlbumLayoutSlot {
    fn from(v: AlbumLayoutSlot) -> Self {
        Self {
            x: v.x,
            y: v.y,
            width: v.width,
            height: v.height,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMediaAlbumItem {
    pub event_id: String,
    pub media: FfiMediaInfo,
    pub is_video: bool,
    pub caption: Option<String>,
    pub slot: FfiAlbumLayoutSlot,
}

impl From<MediaAlbumItem> for FfiMediaAlbumItem {
    fn from(v: MediaAlbumItem) -> Self {
        Self {
            event_id: v.event_id,
            media: v.media.into(),
            is_video: v.is_video,
            caption: v.caption,
            slot: v.slot.into(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiReactionBadge {
    pub key: String,
    pub count: u32,
    pub includes_me: bool,
}

impl From<ReactionBadge> for FfiReactionBadge {
    fn from(v: ReactionBadge) -> Self {
        Self {
            key: v.key,
            count: v.count,
            includes_me: v.includes_me,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiReplyPreview {
    pub event_id: String,
    pub sender_name: String,
    pub body_preview: String,
}

impl From<ReplyPreview> for FfiReplyPreview {
    fn from(v: ReplyPreview) -> Self {
        Self {
            event_id: v.event_id,
            sender_name: v.sender_name,
            body_preview: v.body_preview,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiStickerFormat {
    StaticWebp,
    AnimatedWebp,
    LottieTgs,
    PngOrGif,
    VideoWebm,
}

impl From<StickerFormat> for FfiStickerFormat {
    fn from(v: StickerFormat) -> Self {
        match v {
            StickerFormat::StaticWebp => Self::StaticWebp,
            StickerFormat::AnimatedWebp => Self::AnimatedWebp,
            StickerFormat::LottieTgs => Self::LottieTgs,
            StickerFormat::PngOrGif => Self::PngOrGif,
            StickerFormat::VideoWebm => Self::VideoWebm,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiThreadSummary {
    pub reply_count: u32,
    pub latest_sender_name: String,
    pub latest_body_preview: String,
}

impl From<ThreadSummaryInfo> for FfiThreadSummary {
    fn from(v: ThreadSummaryInfo) -> Self {
        Self {
            reply_count: v.reply_count,
            latest_sender_name: v.latest_sender_name,
            latest_body_preview: v.latest_body_preview,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPollOption {
    pub id: String,
    pub text: String,
    pub vote_count: u32,
    pub selected_by_me: bool,
}

impl From<PollOption> for FfiPollOption {
    fn from(v: PollOption) -> Self {
        Self {
            id: v.id,
            text: v.text,
            vote_count: v.vote_count,
            selected_by_me: v.selected_by_me,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiMessageContent {
    Text {
        plain_body: String,
        spans: Vec<FfiStyledSpan>,
        is_edited: bool,
    },
    Image {
        media: FfiMediaInfo,
        caption: Option<String>,
    },
    Video {
        media: FfiMediaInfo,
        caption: Option<String>,
    },
    VideoNote {
        media: FfiMediaInfo,
    },
    VoiceNote {
        media: FfiMediaInfo,
        waveform: Vec<u8>,
    },
    Sticker {
        body: String,
        media: FfiMediaInfo,
        format: FfiStickerFormat,
        pack_room_id: Option<String>,
    },
    MediaAlbum {
        items: Vec<FfiMediaAlbumItem>,
        aspect_ratio: f32,
    },
    File {
        filename: String,
        media: FfiMediaInfo,
    },
    Poll {
        question: String,
        is_disclosed: bool,
        max_selections: u32,
        answers: Vec<FfiPollOption>,
        total_votes: u32,
        is_ended: bool,
        is_edited: bool,
    },
    Redacted,
    UnableToDecrypt,
}

impl From<MessageContent> for FfiMessageContent {
    fn from(v: MessageContent) -> Self {
        match v {
            MessageContent::Text {
                plain_body,
                spans,
                is_edited,
            } => Self::Text {
                plain_body,
                spans: spans.into_iter().map(Into::into).collect(),
                is_edited,
            },
            MessageContent::Image { media, caption } => Self::Image {
                media: media.into(),
                caption,
            },
            MessageContent::Video { media, caption } => Self::Video {
                media: media.into(),
                caption,
            },
            MessageContent::VideoNote { media } => Self::VideoNote {
                media: media.into(),
            },
            MessageContent::VoiceNote { media, waveform } => Self::VoiceNote {
                media: media.into(),
                waveform,
            },
            MessageContent::Sticker {
                body,
                media,
                format,
                pack_room_id,
            } => Self::Sticker {
                body,
                media: media.into(),
                format: format.into(),
                pack_room_id,
            },
            MessageContent::MediaAlbum {
                items,
                aspect_ratio,
            } => Self::MediaAlbum {
                items: items.into_iter().map(Into::into).collect(),
                aspect_ratio,
            },
            MessageContent::File { filename, media } => Self::File {
                filename,
                media: media.into(),
            },
            MessageContent::Poll {
                question,
                is_disclosed,
                max_selections,
                answers,
                total_votes,
                is_ended,
                is_edited,
            } => Self::Poll {
                question,
                is_disclosed,
                max_selections,
                answers: answers.into_iter().map(Into::into).collect(),
                total_votes,
                is_ended,
                is_edited,
            },
            MessageContent::Redacted => Self::Redacted,
            MessageContent::UnableToDecrypt => Self::UnableToDecrypt,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiReadReceiptUser {
    pub user_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub timestamp_ms: Option<i64>,
}

impl From<ReadReceiptUser> for FfiReadReceiptUser {
    fn from(v: ReadReceiptUser) -> Self {
        Self {
            user_id: v.user_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
            timestamp_ms: v.timestamp_ms,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTimelineRow {
    pub stable_id: String,
    pub event_id: Option<String>,
    pub sender_id: String,
    pub sender_name: String,
    pub sender_avatar_mxc: Option<String>,
    pub is_own: bool,
    pub timestamp_ms: i64,
    pub send_state: FfiSendState,
    pub reply_to: Option<FfiReplyPreview>,
    pub thread_root_id: Option<String>,
    pub thread_summary: Option<FfiThreadSummary>,
    pub reactions: Vec<FfiReactionBadge>,
    pub read_by: Vec<FfiReadReceiptUser>,
    pub show_sender_header: bool,
    pub content: FfiMessageContent,
}

impl From<TimelineRow> for FfiTimelineRow {
    fn from(v: TimelineRow) -> Self {
        Self {
            stable_id: v.stable_id,
            event_id: v.event_id,
            sender_id: v.sender_id,
            sender_name: v.sender_name,
            sender_avatar_mxc: v.sender_avatar_mxc,
            is_own: v.is_own,
            timestamp_ms: v.timestamp_ms,
            send_state: v.send_state.into(),
            reply_to: v.reply_to.map(Into::into),
            thread_root_id: v.thread_root_id,
            thread_summary: v.thread_summary.map(Into::into),
            reactions: v.reactions.into_iter().map(Into::into).collect(),
            read_by: v.read_by.into_iter().map(Into::into).collect(),
            show_sender_header: v.show_sender_header,
            content: v.content.into(),
        }
    }
}

#[allow(clippy::struct_excessive_bools)]
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRoomSummary {
    pub room_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub is_direct: bool,
    pub is_encrypted: bool,
    pub is_invited: bool,
    pub is_pinned: bool,
    pub is_muted: bool,
    pub parent_space_ids: Vec<String>,
    pub unread_count: u32,
    pub highlight_count: u32,
    pub last_message_preview: Option<String>,
    pub last_activity_ts_ms: i64,
    pub active_call_participants: u32,
}

impl From<RoomSummary> for FfiRoomSummary {
    fn from(v: RoomSummary) -> Self {
        Self {
            room_id: v.room_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
            is_direct: v.is_direct,
            is_encrypted: v.is_encrypted,
            is_invited: v.is_invited,
            is_pinned: v.is_pinned,
            is_muted: v.is_muted,
            parent_space_ids: v.parent_space_ids,
            unread_count: v.unread_count,
            highlight_count: v.highlight_count,
            last_message_preview: v.last_message_preview,
            last_activity_ts_ms: v.last_activity_ts_ms,
            active_call_participants: v.active_call_participants,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSpaceSummary {
    pub space_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub child_room_ids: Vec<String>,
}

impl From<SpaceSummary> for FfiSpaceSummary {
    fn from(v: SpaceSummary) -> Self {
        Self {
            space_id: v.space_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
            child_room_ids: v.child_room_ids,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSearchHit {
    pub room_id: String,
    pub event_id: String,
    pub sender_name: String,
    pub timestamp_ms: i64,
    pub snippet: String,
}

impl From<SearchHit> for FfiSearchHit {
    fn from(v: SearchHit) -> Self {
        Self {
            room_id: v.room_id,
            event_id: v.event_id,
            sender_name: v.sender_name,
            timestamp_ms: v.timestamp_ms,
            snippet: v.snippet,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiStickerItem {
    pub shortcode: String,
    pub body: String,
    pub mxc_uri: String,
    pub mime_type: String,
    pub format: FfiStickerFormat,
    pub width: u32,
    pub height: u32,
    pub emojis: Vec<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiStickerPack {
    pub pack_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub attribution: Option<String>,
    pub stickers: Vec<FfiStickerItem>,
}

impl From<StickerPack> for FfiStickerPack {
    fn from(v: StickerPack) -> Self {
        Self {
            pack_id: v.pack_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
            attribution: v.attribution,
            stickers: v
                .stickers
                .into_iter()
                .map(|s| FfiStickerItem {
                    shortcode: s.shortcode,
                    body: s.body,
                    mxc_uri: s.mxc_uri,
                    mime_type: s.mime_type,
                    format: s.format.into(),
                    width: s.width,
                    height: s.height,
                    emojis: s.emojis,
                })
                .collect(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiSyncState {
    Idle,
    Running,
    Offline,
    Error { reason: String },
    Terminated,
}

#[cfg(feature = "matrix-live")]
impl From<SyncConnectionState> for FfiSyncState {
    fn from(v: SyncConnectionState) -> Self {
        match v {
            SyncConnectionState::Idle => Self::Idle,
            SyncConnectionState::Running => Self::Running,
            SyncConnectionState::Offline => Self::Offline,
            SyncConnectionState::Error(reason) => Self::Error { reason },
            SyncConnectionState::Terminated => Self::Terminated,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLiveKitJoinInfo {
    pub livekit_url: String,
    pub jwt_token: String,
    pub room_id: String,
    pub participant_id: String,
}

#[cfg(feature = "matrix-live")]
impl From<LiveKitJoinInfo> for FfiLiveKitJoinInfo {
    fn from(v: LiveKitJoinInfo) -> Self {
        Self {
            livekit_url: v.livekit_url,
            jwt_token: v.jwt_token,
            room_id: v.room_id,
            participant_id: v.participant_id,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiCallSignalKind {
    Ring,
    Hangup,
}

#[cfg(feature = "matrix-live")]
impl From<CallSignalKind> for FfiCallSignalKind {
    fn from(v: CallSignalKind) -> Self {
        match v {
            CallSignalKind::Ring => Self::Ring,
            CallSignalKind::Hangup => Self::Hangup,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDirectoryUser {
    pub user_id: String,
    pub display_name: Option<String>,
    pub avatar_mxc: Option<String>,
}

impl From<DirectoryUser> for FfiDirectoryUser {
    fn from(v: DirectoryUser) -> Self {
        Self {
            user_id: v.user_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRoomMemberInfo {
    pub user_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub is_invited: bool,
    pub power_level: i64,
    pub is_self: bool,
    pub is_verified: bool,
}

impl From<RoomMemberInfo> for FfiRoomMemberInfo {
    fn from(v: RoomMemberInfo) -> Self {
        Self {
            user_id: v.user_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
            is_invited: v.is_invited,
            power_level: v.power_level,
            is_self: v.is_self,
            is_verified: v.is_verified,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRoomDetails {
    pub room_id: String,
    pub display_name: String,
    pub avatar_mxc: Option<String>,
    pub topic: Option<String>,
    pub invite_link: Option<String>,
    pub is_direct: bool,
    pub is_encrypted: bool,
    pub is_pinned: bool,
    pub members: Vec<FfiRoomMemberInfo>,
}

impl From<RoomDetails> for FfiRoomDetails {
    fn from(v: RoomDetails) -> Self {
        Self {
            room_id: v.room_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
            topic: v.topic,
            invite_link: v.invite_link,
            is_direct: v.is_direct,
            is_encrypted: v.is_encrypted,
            is_pinned: v.is_pinned,
            members: v.members.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiOwnProfile {
    pub user_id: String,
    pub display_name: Option<String>,
    pub avatar_mxc: Option<String>,
}

impl From<OwnProfile> for FfiOwnProfile {
    fn from(v: OwnProfile) -> Self {
        Self {
            user_id: v.user_id,
            display_name: v.display_name,
            avatar_mxc: v.avatar_mxc,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCallSignalEvent {
    pub call_id: String,
    pub room_id: String,
    pub room_name: String,
    pub caller_id: String,
    pub caller_name: String,
    pub is_video: bool,
    pub is_direct: bool,
    pub kind: FfiCallSignalKind,
}

#[cfg(feature = "matrix-live")]
impl From<CallSignalEvent> for FfiCallSignalEvent {
    fn from(v: CallSignalEvent) -> Self {
        Self {
            call_id: v.call_id,
            room_id: v.room_id,
            room_name: v.room_name,
            caller_id: v.caller_id,
            caller_name: v.caller_name,
            is_video: v.is_video,
            is_direct: v.is_direct,
            kind: v.kind.into(),
        }
    }
}

#[derive(Clone, uniffi::Record)]
pub struct FfiCallKeyEvent {
    pub room_id: String,
    pub call_id: String,
    pub sender_id: String,
    pub participant_id: String,
    pub key_index: u32,
    pub key_generation: u64,
    pub key_base64: String,
}

impl std::fmt::Debug for FfiCallKeyEvent {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("FfiCallKeyEvent")
            .field("room_id", &self.room_id)
            .field("call_id", &self.call_id)
            .field("sender_id", &self.sender_id)
            .field("participant_id", &self.participant_id)
            .field("key_index", &self.key_index)
            .field("key_generation", &self.key_generation)
            .field("key_base64", &"[REDACTED]")
            .finish()
    }
}

#[cfg(feature = "matrix-live")]
impl From<CallKeyEvent> for FfiCallKeyEvent {
    fn from(v: CallKeyEvent) -> Self {
        Self {
            room_id: v.room_id,
            call_id: v.call_id,
            sender_id: v.sender_id,
            participant_id: v.participant_id,
            key_index: v.key_index,
            key_generation: v.key_generation,
            key_base64: v.key_base64,
        }
    }
}

#[derive(Debug, Clone, Copy, uniffi::Enum)]
pub enum FfiPushNotificationKind {
    Message,
    Invite,
    VoiceCall,
    VideoCall,
    CallHangup,
}

#[cfg(feature = "matrix-live")]
impl From<PushNotificationKind> for FfiPushNotificationKind {
    fn from(v: PushNotificationKind) -> Self {
        match v {
            PushNotificationKind::Message => Self::Message,
            PushNotificationKind::Invite => Self::Invite,
            PushNotificationKind::VoiceCall => Self::VoiceCall,
            PushNotificationKind::VideoCall => Self::VideoCall,
            PushNotificationKind::CallHangup => Self::CallHangup,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPushNotification {
    pub room_id: String,
    pub event_id: String,
    pub room_name: String,
    pub sender_id: String,
    pub sender_name: String,
    pub body: String,
    pub is_direct: bool,
    pub kind: FfiPushNotificationKind,
    pub call_id: Option<String>,
    pub timestamp_ms: i64,
}

#[cfg(feature = "matrix-live")]
impl From<PushNotificationEvent> for FfiPushNotification {
    fn from(v: PushNotificationEvent) -> Self {
        Self {
            room_id: v.room_id,
            event_id: v.event_id,
            room_name: v.room_name,
            sender_id: v.sender_id,
            sender_name: v.sender_name,
            body: v.body,
            is_direct: v.is_direct,
            kind: v.kind.into(),
            call_id: v.call_id,
            timestamp_ms: v.timestamp_ms,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiVerificationEmoji {
    pub symbol: String,
    pub description: String,
}

#[cfg(feature = "matrix-live")]
impl From<VerificationEmoji> for FfiVerificationEmoji {
    fn from(v: VerificationEmoji) -> Self {
        Self {
            symbol: v.symbol,
            description: v.description,
        }
    }
}

#[derive(Debug, Clone, Copy, uniffi::Enum)]
pub enum FfiVerificationStage {
    Requested,
    WaitingForOther,
    Ready,
    QrScannedConfirm,
    ShowingEmojis,
    Confirmed,
    Done,
    Cancelled,
}

#[cfg(feature = "matrix-live")]
impl From<VerificationStage> for FfiVerificationStage {
    fn from(v: VerificationStage) -> Self {
        match v {
            VerificationStage::Requested => Self::Requested,
            VerificationStage::WaitingForOther => Self::WaitingForOther,
            VerificationStage::Ready => Self::Ready,
            VerificationStage::QrScannedConfirm => Self::QrScannedConfirm,
            VerificationStage::ShowingEmojis => Self::ShowingEmojis,
            VerificationStage::Confirmed => Self::Confirmed,
            VerificationStage::Done => Self::Done,
            VerificationStage::Cancelled => Self::Cancelled,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiVerificationUpdate {
    pub flow_id: String,
    pub other_user_id: String,
    pub other_display_name: String,
    pub is_self_verification: bool,
    pub is_incoming: bool,
    pub stage: FfiVerificationStage,
    pub emojis: Vec<FfiVerificationEmoji>,
    pub decimals: Vec<u16>,
    pub qr_matrix_width: u32,
    pub qr_matrix_modules: Vec<u8>,
    pub can_scan_qr: bool,
    pub cancel_reason: Option<String>,
}

#[cfg(feature = "matrix-live")]
impl From<VerificationUpdate> for FfiVerificationUpdate {
    fn from(v: VerificationUpdate) -> Self {
        Self {
            flow_id: v.flow_id,
            other_user_id: v.other_user_id,
            other_display_name: v.other_display_name,
            is_self_verification: v.is_self_verification,
            is_incoming: v.is_incoming,
            stage: v.stage.into(),
            emojis: v.emojis.into_iter().map(Into::into).collect(),
            decimals: v.decimals,
            qr_matrix_width: v.qr_matrix_width,
            qr_matrix_modules: v.qr_matrix_modules,
            can_scan_qr: v.can_scan_qr,
            cancel_reason: v.cancel_reason,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAccountDevice {
    pub device_id: String,
    pub display_name: String,
    pub last_seen_ip: Option<String>,
    pub last_seen_ts_ms: Option<i64>,
    pub is_current: bool,
    pub is_verified: bool,
}

#[cfg(feature = "matrix-live")]
impl From<AccountDevice> for FfiAccountDevice {
    fn from(v: AccountDevice) -> Self {
        Self {
            device_id: v.device_id,
            display_name: v.display_name,
            last_seen_ip: v.last_seen_ip,
            last_seen_ts_ms: v.last_seen_ts_ms,
            is_current: v.is_current,
            is_verified: v.is_verified,
        }
    }
}

#[derive(Debug, Clone, Copy, uniffi::Enum)]
pub enum FfiDeleteDeviceOutcome {
    Deleted,
    NeedsPasswordAuth,
}

#[cfg(feature = "matrix-live")]
impl From<DeleteDeviceOutcome> for FfiDeleteDeviceOutcome {
    fn from(v: DeleteDeviceOutcome) -> Self {
        match v {
            DeleteDeviceOutcome::Deleted => Self::Deleted,
            DeleteDeviceOutcome::NeedsPasswordAuth => Self::NeedsPasswordAuth,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiGifSearchItem {
    pub id: String,
    pub title: String,
    pub preview_url: String,
    pub full_url: String,
    pub width: u32,
    pub height: u32,
}

#[cfg(feature = "matrix-live")]
impl From<GifSearchItem> for FfiGifSearchItem {
    fn from(v: GifSearchItem) -> Self {
        Self {
            id: v.id,
            title: v.title,
            preview_url: v.preview_url,
            full_url: v.full_url,
            width: v.width,
            height: v.height,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLinkPreview {
    pub url: String,
    pub title: Option<String>,
    pub description: Option<String>,
    pub site_name: Option<String>,
    pub image_mxc: Option<String>,
}

impl From<LinkPreview> for FfiLinkPreview {
    fn from(v: LinkPreview) -> Self {
        Self {
            url: v.url,
            title: v.title,
            description: v.description,
            site_name: v.site_name,
            image_mxc: v.image_mxc,
        }
    }
}
