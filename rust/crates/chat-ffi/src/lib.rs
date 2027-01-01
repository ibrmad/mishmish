#![allow(clippy::needless_pass_by_value)]

uniffi::setup_scaffolding!();

mod listeners;
#[cfg(feature = "matrix-live")]
mod session;
mod tools;
mod types;

pub use listeners::{
    FfiCallKeyListener, FfiCallSignalListener, FfiNotificationListener, FfiRoomListListener,
    FfiSessionChangeListener, FfiSubscription, FfiSyncStateListener, FfiTimelineListener,
    FfiTypingListener, FfiVerificationListener,
};
#[cfg(feature = "matrix-live")]
pub use session::{
    FfiMatrixSession, FfiPendingOidcLogin, ffi_discover_homeserver, ffi_download_gif_file,
    ffi_search_gifs, ffi_start_oidc_login,
};
pub use tools::{
    FfiSearchEngine, ffi_decode_tgs_sticker, ffi_engine_version, ffi_parse_matrix_html,
    ffi_parse_sticker_pack,
};
pub use types::{
    FfiAlbumLayoutSlot, FfiCallKeyEvent, FfiCallSignalEvent, FfiCallSignalKind, FfiChatError,
    FfiDirectoryUser, FfiFolderId, FfiFolderSummary, FfiGifSearchItem, FfiHomeserverInfo,
    FfiLiveKitJoinInfo,
    FfiMediaAlbumItem, FfiMediaInfo, FfiMessageContent, FfiOwnProfile, FfiPushNotification,
    FfiPushNotificationKind, FfiReactionBadge, FfiReplyPreview, FfiRoomDetails, FfiRoomMemberInfo,
    FfiRoomSummary, FfiSearchHit, FfiSendState, FfiSpaceSummary, FfiSpanKind, FfiStickerFormat,
    FfiStickerItem, FfiStickerPack, FfiStyledSpan, FfiSyncState, FfiTimelineRow,
    FfiVerificationEmoji, FfiVerificationStage, FfiVerificationUpdate,
};
