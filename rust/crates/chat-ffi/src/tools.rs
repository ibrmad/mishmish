use std::sync::{Arc, Mutex};

use chat_core::markup::parse_matrix_html;
use chat_core::search::LocalSearchIndex;
use chat_core::stickers::{decode_tgs_to_lottie_json, parse_msc2545_pack};

use crate::types::{FfiChatError, FfiSearchHit, FfiStickerPack, FfiStyledSpan};

#[uniffi::export]
pub fn ffi_parse_matrix_html(html: String) -> Vec<FfiStyledSpan> {
    parse_matrix_html(&html).into_iter().map(Into::into).collect()
}

#[uniffi::export]
pub fn ffi_decode_tgs_sticker(bytes: Vec<u8>) -> Result<String, FfiChatError> {
    decode_tgs_to_lottie_json(&bytes).map_err(Into::into)
}

#[uniffi::export]
pub fn ffi_parse_sticker_pack(
    pack_id: String,
    source_room_id: Option<String>,
    json_str: String,
) -> Result<FfiStickerPack, FfiChatError> {
    parse_msc2545_pack(&pack_id, source_room_id, &json_str)
        .map(Into::into)
        .map_err(Into::into)
}

#[derive(Debug, uniffi::Object)]
pub struct FfiSearchEngine {
    inner: Mutex<LocalSearchIndex>,
}

#[uniffi::export]
impl FfiSearchEngine {
    #[uniffi::constructor]
    pub fn open_in_memory() -> Result<Arc<Self>, FfiChatError> {
        let idx = LocalSearchIndex::open_in_memory()?;
        Ok(Arc::new(Self {
            inner: Mutex::new(idx),
        }))
    }

    pub fn index_message(
        &self,
        room_id: String,
        event_id: String,
        sender_name: String,
        timestamp_ms: i64,
        body: String,
    ) -> Result<(), FfiChatError> {
        let guard = self.inner.lock().map_err(|_| FfiChatError::Core {
            reason: "search lock poisoned".to_string(),
        })?;
        guard
            .index_message(&room_id, &event_id, &sender_name, timestamp_ms, &body)
            .map_err(Into::into)
    }

    pub fn search(
        &self,
        query: String,
        room_id: Option<String>,
        limit: u32,
    ) -> Result<Vec<FfiSearchHit>, FfiChatError> {
        let guard = self.inner.lock().map_err(|_| FfiChatError::Core {
            reason: "search lock poisoned".to_string(),
        })?;
        let hits = guard.search(&query, room_id.as_deref(), limit)?;
        Ok(hits.into_iter().map(Into::into).collect())
    }
}

#[cfg(debug_assertions)]
const BUILD_PROFILE_VERSION: &str = concat!(
    "mishmish-core/",
    env!("CARGO_PKG_VERSION"),
    " [MISHMISH_PROFILE=debug]"
);

#[cfg(not(debug_assertions))]
const BUILD_PROFILE_VERSION: &str = concat!(
    "mishmish-core/",
    env!("CARGO_PKG_VERSION"),
    " [MISHMISH_PROFILE=release]"
);

#[uniffi::export]
pub fn ffi_engine_version() -> String {
    BUILD_PROFILE_VERSION.to_string()
}
