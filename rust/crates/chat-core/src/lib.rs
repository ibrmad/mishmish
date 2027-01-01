#![recursion_limit = "256"]

//! Shared Matrix 2.0 application core for high-FPS native mobile clients.
//!
//! Keeps all heavy work off mobile UI threads:
//! - Matrix Sliding Sync (`MSC4186`) & E2EE (`matrix-sdk` + `matrix-sdk-ui`)
//! - Telegram-style chat folders & Matrix Spaces categorization
//! - Client-side media album mosaic grouping
//! - Off-main-thread Matrix HTML + spoiler span parsing
//! - `MSC2545` (`im.ponies.*`) sticker packs & bomb-safe `.tgs` Lottie decompression
//! - Encrypted/local SQLite FTS5 instant search

pub mod album_reducer;
pub mod error;
pub mod folders;
pub mod markup;
#[cfg(feature = "matrix-live")]
pub mod matrix;
#[cfg(feature = "matrix-live")]
pub use matrix as matrix_client;
pub mod models;
pub mod search;
pub mod stickers;

pub use error::{ChatError, ChatResult};
pub use models::*;
