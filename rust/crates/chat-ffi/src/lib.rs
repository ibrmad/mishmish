#![allow(clippy::needless_pass_by_value)]

uniffi::setup_scaffolding!();

mod listeners;
#[cfg(feature = "matrix-live")]
mod session;
mod tools;
mod types;

pub use listeners::{
    FfiCallKeyListener, FfiCallSignalListener, FfiNotificationListener, FfiRoomListListener,
    FfiSubscription, FfiSyncStateListener, FfiTimelineListener, FfiTypingListener,
    FfiVerificationListener,
};
#[cfg(feature = "matrix-live")]
pub use session::{FfiMatrixSession, ffi_discover_homeserver};
pub use tools::{
    FfiSearchEngine, ffi_decode_tgs_sticker, ffi_engine_version, ffi_parse_matrix_html,
    ffi_parse_sticker_pack,
};
pub use types::{
    FfiAlbumLayoutSlot, FfiCallKeyEvent, FfiCallSignalEvent, FfiCallSignalKind, FfiChatError,
    FfiDirectoryUser, FfiFolderId, FfiFolderSummary, FfiHomeserverInfo, FfiLiveKitJoinInfo,
    FfiMediaAlbumItem, FfiMediaInfo, FfiMessageContent, FfiOwnProfile, FfiPushNotification,
    FfiPushNotificationKind, FfiReactionBadge, FfiReplyPreview, FfiRoomDetails, FfiRoomMemberInfo,
    FfiRoomSummary, FfiSearchHit, FfiSendState, FfiSpanKind, FfiStickerFormat, FfiStickerItem,
    FfiStickerPack, FfiStyledSpan, FfiSyncState, FfiTimelineRow, FfiVerificationEmoji,
    FfiVerificationStage, FfiVerificationUpdate,
};
