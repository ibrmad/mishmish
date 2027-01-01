use thiserror::Error;

/// Structured error type surfaced cleanly across FFI without leaking sensitive tokens or keys.
#[derive(Debug, Error)]
pub enum ChatError {
    #[error("invalid URL or server address: {0}")]
    InvalidAddress(String),

    #[error("authentication failed: {0}")]
    AuthFailed(String),

    #[error("network error: {0}")]
    Network(String),

    #[error("storage error: {0}")]
    Storage(String),

    #[error("matrix protocol error: {0}")]
    Protocol(String),

    #[error("room not found: {0}")]
    RoomNotFound(String),

    #[error("media error: {0}")]
    Media(String),

    #[error("sticker payload invalid or exceeds safety limit: {0}")]
    InvalidSticker(String),

    #[error("search error: {0}")]
    Search(String),

    #[error("not authenticated")]
    NotAuthenticated,
}

pub type ChatResult<T> = Result<T, ChatError>;
