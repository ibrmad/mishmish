use std::io::Cursor;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, SystemTime};

const MAX_MEDIA_CACHE_BYTES: u64 = 250 * 1024 * 1024; // 250 MB LRU cap
const MAX_SINGLE_MEDIA_DOWNLOAD_BYTES: usize = 64 * 1024 * 1024; // 64 MiB per-item safety ceiling
static TMP_FILE_COUNTER: AtomicU64 = AtomicU64::new(0);

use matrix_sdk::EncryptionState;
use matrix_sdk::attachment::{AttachmentConfig, AttachmentInfo, BaseAudioInfo};
use matrix_sdk::media::{MediaFormat, MediaRequestParameters, MediaThumbnailSettings};
use matrix_sdk::ruma::events::AnyMessageLikeEventContent;
use matrix_sdk::ruma::events::GlobalAccountDataEventType;
use matrix_sdk::ruma::events::room::message::TextMessageEventContent;
use matrix_sdk::ruma::events::room::{EncryptedFile, ImageInfo, MediaSource};
use matrix_sdk::ruma::events::sticker::{StickerEventContent, StickerMediaSource};
use matrix_sdk::ruma::{OwnedMxcUri, UInt};
use serde_json::value::RawValue;
use sha2::{Digest, Sha256};
use tokio::io::AsyncReadExt;

use crate::error::{ChatError, ChatResult};

use super::LiveMatrixSession;

impl LiveMatrixSession {
    /// Uploads and sends a local image/video/audio/file attachment (automatically E2EE-encrypted
    /// in encrypted rooms), optionally attaching a user caption and explicit filename.
    pub async fn send_attachment_file(
        &self,
        room_id_str: &str,
        file_path: &Path,
        mime_type: &str,
        caption: Option<&str>,
        display_filename: Option<&str>,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let file = tokio::fs::File::open(file_path)
            .await
            .map_err(|e| ChatError::Media(format!("failed to open attachment: {e}")))?;
        let mut bytes = Vec::new();
        file.take((MAX_SINGLE_MEDIA_DOWNLOAD_BYTES + 1) as u64)
            .read_to_end(&mut bytes)
            .await
            .map_err(|e| ChatError::Media(format!("failed to read attachment: {e}")))?;
        if bytes.len() > MAX_SINGLE_MEDIA_DOWNLOAD_BYTES {
            return Err(ChatError::Media(format!(
                "attachment exceeds {} MiB limit",
                MAX_SINGLE_MEDIA_DOWNLOAD_BYTES / (1024 * 1024)
            )));
        }
        let filename = sanitize_attachment_filename(display_filename, file_path);
        let mime = mime_type
            .parse()
            .map_err(|e| ChatError::Media(format!("invalid mime_type {mime_type}: {e}")))?;

        let mut config = AttachmentConfig::new();
        if let Some(clean_caption) = caption.map(str::trim).filter(|s| !s.is_empty()) {
            config = config.caption(Some(TextMessageEventContent::plain(clean_caption)));
        }

        room.send_attachment(filename, &mime, bytes, config)
            .await
            .map_err(|e| ChatError::Media(e.to_string()))?;
        Ok(())
    }

    /// Uploads and sends a real Matrix voice note (`MSC3245`/`MSC3246`) with duration and normalized waveform.
    pub async fn send_voice_note_file(
        &self,
        room_id_str: &str,
        file_path: &Path,
        mime_type: &str,
        duration_ms: u64,
        waveform: Vec<u8>,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let bytes = tokio::fs::read(file_path)
            .await
            .map_err(|e| ChatError::Media(format!("failed to read voice note: {e}")))?;
        let size = UInt::try_from(bytes.len()).ok();
        let filename = file_path
            .file_name()
            .and_then(|s| s.to_str())
            .unwrap_or("voice-note.m4a")
            .to_string();
        let mime = mime_type
            .parse()
            .map_err(|e| ChatError::Media(format!("invalid mime_type {mime_type}: {e}")))?;

        let norm_waveform: Vec<f32> = waveform
            .into_iter()
            .map(|v| (f32::from(v) / 100.0).clamp(0.0, 1.0))
            .collect();

        let audio_info = BaseAudioInfo {
            duration: Some(Duration::from_millis(duration_ms.max(200))),
            size,
            waveform: if norm_waveform.is_empty() {
                None
            } else {
                Some(norm_waveform)
            },
        };
        let config = AttachmentConfig::new().info(AttachmentInfo::Voice(audio_info));
        room.send_attachment(filename, &mime, bytes, config)
            .await
            .map_err(|e| ChatError::Media(e.to_string()))?;
        Ok(())
    }

    /// Uploads and sends a real E2EE-compatible Matrix `m.sticker` event over the room timeline.
    /// Fails closed if the room's encryption state is `Unknown` so encrypted rooms never leak plaintext.
    pub async fn send_sticker_file(
        &self,
        room_id_str: &str,
        body: &str,
        file_path: &Path,
        mime_type: &str,
        width: u32,
        height: u32,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let enc_state = room
            .latest_encryption_state()
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to verify room encryption: {e}")))?;
        let is_encrypted = match enc_state {
            EncryptionState::Encrypted => true,
            EncryptionState::NotEncrypted => false,
            EncryptionState::Unknown => {
                return Err(ChatError::Protocol(
                    "refusing to send sticker while room encryption state is unknown".to_string(),
                ));
            }
        };

        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let bytes = read_local_file_bounded(file_path, MAX_SINGLE_MEDIA_DOWNLOAD_BYTES).await?;
        let size = UInt::try_from(bytes.len()).ok();

        let mut info = ImageInfo::new();
        info.mimetype = Some(mime_type.to_string());
        info.width = Some(UInt::from(width));
        info.height = Some(UInt::from(height));
        info.size = size;

        let source = if is_encrypted {
            let mut cursor = Cursor::new(bytes);
            let encrypted_file = self
                .client
                .upload_encrypted_file(&mut cursor)
                .await
                .map_err(|e| ChatError::Media(format!("failed to upload encrypted sticker: {e}")))?;
            StickerMediaSource::Encrypted(Box::new(encrypted_file))
        } else {
            let mime = mime_type
                .parse()
                .map_err(|e| ChatError::Media(format!("invalid mime_type {mime_type}: {e}")))?;
            let resp = self
                .client
                .media()
                .upload(&mime, bytes, None)
                .await
                .map_err(|e| ChatError::Media(format!("failed to upload sticker: {e}")))?;
            StickerMediaSource::Plain(resp.content_uri)
        };

        let content = StickerEventContent::with_source(body.to_string(), info, source);
        timeline
            .send(AnyMessageLikeEventContent::Sticker(content))
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to send sticker: {e}")))?;
        Ok(())
    }

    /// Uploads a local image file to the Matrix media repository and returns its `mxc://` URI.
    pub async fn upload_media_file(&self, file_path: &Path, mime_type: &str) -> ChatResult<String> {
        let bytes = read_local_file_bounded(file_path, MAX_SINGLE_MEDIA_DOWNLOAD_BYTES).await?;
        let mime = mime_type
            .parse()
            .map_err(|e| ChatError::Media(format!("invalid mime_type {mime_type}: {e}")))?;
        let resp = self
            .client
            .media()
            .upload(&mime, bytes, None)
            .await
            .map_err(|e| ChatError::Media(format!("failed to upload media: {e}")))?;
        Ok(resp.content_uri.to_string())
    }

    /// Sends a custom `mxc://` sticker into a room (re-uploading encrypted for E2EE rooms).
    pub async fn send_sticker_mxc(
        &self,
        room_id_str: &str,
        body: &str,
        mxc_uri: &str,
        mime_type: &str,
        width: u32,
        height: u32,
    ) -> ChatResult<()> {
        let clean_mxc = mxc_uri.trim();
        if !clean_mxc.starts_with("mxc://") {
            return Err(ChatError::Media("sticker URI must use mxc://".to_string()));
        }
        let room = self.get_joined_room(room_id_str)?;
        let enc_state = room
            .latest_encryption_state()
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to verify room encryption: {e}")))?;
        match enc_state {
            EncryptionState::Encrypted => {
                let local_path = self.fetch_media_to_cache(clean_mxc, None, None, None).await?;
                return self
                    .send_sticker_file(room_id_str, body, &local_path, mime_type, width, height)
                    .await;
            }
            EncryptionState::Unknown => {
                return Err(ChatError::Protocol(
                    "refusing to send sticker while room encryption state is unknown".to_string(),
                ));
            }
            EncryptionState::NotEncrypted => {}
        }
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let mut info = ImageInfo::new();
        info.mimetype = Some(mime_type.to_string());
        info.width = Some(UInt::from(width));
        info.height = Some(UInt::from(height));
        let source = StickerMediaSource::Plain(OwnedMxcUri::from(clean_mxc));
        let content = StickerEventContent::with_source(body.to_string(), info, source);
        timeline
            .send(AnyMessageLikeEventContent::Sticker(content))
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to send sticker: {e}")))?;
        Ok(())
    }

    /// Persists custom sticker packs (`MSC2545` `im.ponies.user_emotes`) into Matrix account data
    /// so custom packs sync seamlessly across all user devices.
    pub async fn save_custom_stickers_json(&self, json_str: &str) -> ChatResult<()> {
        let raw_val: Box<RawValue> = RawValue::from_string(json_str.to_string())
            .map_err(|e| ChatError::Protocol(format!("invalid sticker JSON: {e}")))?;
        let raw_event = matrix_sdk::ruma::serde::Raw::from_json(raw_val);
        let event_type = GlobalAccountDataEventType::from("im.ponies.user_emotes");
        self.client
            .account()
            .set_account_data_raw(event_type, raw_event)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to save custom stickers: {e}")))?;
        Ok(())
    }

    /// Loads persisted custom sticker packs (`im.ponies.user_emotes`) from Matrix account data.
    pub async fn load_custom_stickers_json(&self) -> ChatResult<Option<String>> {
        let event_type = GlobalAccountDataEventType::from("im.ponies.user_emotes");
        let raw = self
            .client
            .account()
            .account_data_raw(event_type)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to load custom stickers: {e}")))?;
        Ok(raw.map(|r| r.json().get().to_string()))
    }

    /// Fetches an authenticated (`MSC3916`) and optionally E2EE-encrypted Matrix media item to our
    /// deterministic local disk cache, returning the local file path for zero-copy Android Coil 3 loading.
    ///
    /// Security invariants:
    /// - Rejects non-`mxc://` URIs.
    /// - Parses and validates `encrypted_file_json` BEFORE any cache lookup and binds the canonical
    ///   `EncryptedFile` key/iv/hash descriptor (or `"plain"`) into the cache key so plain vs.
    ///   encrypted fetches or mismatched descriptors can never collide on a cached file.
    pub async fn fetch_media_to_cache(
        &self,
        mxc_uri: &str,
        encrypted_file_json: Option<&str>,
        thumbnail_width: Option<u32>,
        thumbnail_height: Option<u32>,
    ) -> ChatResult<PathBuf> {
        let clean_mxc = mxc_uri.trim();
        if !clean_mxc.starts_with("mxc://") {
            return Err(ChatError::Media("media URI must use mxc://".to_string()));
        }

        let (source, descriptor_tag) = if let Some(enc_json) = encrypted_file_json {
            let encrypted_file: EncryptedFile = serde_json::from_str(enc_json)
                .map_err(|e| ChatError::Media(format!("invalid encrypted file JSON: {e}")))?;
            if encrypted_file.url.as_str() != clean_mxc {
                return Err(ChatError::Media(
                    "encrypted media descriptor URL does not match mxc URI".to_string(),
                ));
            }
            let tag = encrypted_file_descriptor_tag(&encrypted_file)?;
            (MediaSource::Encrypted(Box::new(encrypted_file)), tag)
        } else {
            (
                MediaSource::Plain(OwnedMxcUri::from(clean_mxc)),
                "plain".to_string(),
            )
        };

        let variant = match (thumbnail_width, thumbnail_height) {
            (Some(w), Some(h)) => format!("thumb_{w}x{h}"),
            _ => "full".to_string(),
        };
        let cache_path = self.media_cache_path_for(clean_mxc, &variant, &descriptor_tag);
        if cache_path.exists() {
            return Ok(cache_path);
        }

        let format = match (thumbnail_width, thumbnail_height) {
            (Some(w), Some(h)) => MediaFormat::Thumbnail(MediaThumbnailSettings::new(
                UInt::from(w),
                UInt::from(h),
            )),
            _ => MediaFormat::File,
        };

        let bytes = self
            .client
            .media()
            .get_media_content(&MediaRequestParameters { source, format }, true)
            .await
            .map_err(|e| ChatError::Media(e.to_string()))?;

        if bytes.len() > MAX_SINGLE_MEDIA_DOWNLOAD_BYTES {
            return Err(ChatError::Media(format!(
                "downloaded media exceeds {} MiB limit",
                MAX_SINGLE_MEDIA_DOWNLOAD_BYTES / (1024 * 1024)
            )));
        }

        let seq = TMP_FILE_COUNTER.fetch_add(1, Ordering::Relaxed);
        let tmp_path = cache_path.with_extension(format!("tmp.{}.{seq}", std::process::id()));
        if let Err(e) = tokio::fs::write(&tmp_path, &bytes).await {
            let _ = tokio::fs::remove_file(&tmp_path).await;
            return Err(ChatError::Storage(e.to_string()));
        }
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = tokio::fs::set_permissions(&tmp_path, std::fs::Permissions::from_mode(0o600)).await;
        }
        if let Err(e) = tokio::fs::rename(&tmp_path, &cache_path).await {
            let _ = tokio::fs::remove_file(&tmp_path).await;
            return Err(ChatError::Storage(e.to_string()));
        }

        let cache_dir = self.media_cache_dir.clone();
        self.rt_handle.spawn(async move {
            prune_media_cache_lru(&cache_dir, MAX_MEDIA_CACHE_BYTES).await;
        });

        Ok(cache_path)
    }

    pub fn media_cache_path_for(
        &self,
        mxc_uri: &str,
        variant: &str,
        descriptor_tag: &str,
    ) -> PathBuf {
        self.media_cache_dir
            .join(compute_media_cache_key(mxc_uri, variant, descriptor_tag))
    }
}

async fn read_local_file_bounded(file_path: &Path, max_bytes: usize) -> ChatResult<Vec<u8>> {
    let file = tokio::fs::File::open(file_path)
        .await
        .map_err(|e| ChatError::Media(format!("failed to open media file: {e}")))?;
    let mut bytes = Vec::new();
    file.take((max_bytes + 1) as u64)
        .read_to_end(&mut bytes)
        .await
        .map_err(|e| ChatError::Media(format!("failed to read media file: {e}")))?;
    if bytes.len() > max_bytes {
        return Err(ChatError::Media(format!(
            "media file exceeds {} MiB limit",
            max_bytes / (1024 * 1024)
        )));
    }
    Ok(bytes)
}

fn compute_media_cache_key(mxc_uri: &str, variant: &str, descriptor_tag: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(mxc_uri.as_bytes());
    hasher.update(b"|");
    hasher.update(variant.as_bytes());
    hasher.update(b"|");
    hasher.update(descriptor_tag.as_bytes());
    hex::encode(hasher.finalize())
}

fn encrypted_file_descriptor_tag(file: &EncryptedFile) -> ChatResult<String> {
    // Round-trip through serde_json::Value (BTreeMap-backed objects) for deterministic key order
    // across all EncryptedFile fields (url, v, iv, key, hashes).
    let canonical_val = serde_json::to_value(file)
        .map_err(|e| ChatError::Media(format!("failed to canonicalize encrypted file: {e}")))?;
    let canonical_bytes = serde_json::to_vec(&canonical_val)
        .map_err(|e| ChatError::Media(format!("failed to serialize encrypted file: {e}")))?;
    let mut hasher = Sha256::new();
    hasher.update(b"enc|");
    hasher.update(&canonical_bytes);
    Ok(format!("enc:{}", hex::encode(hasher.finalize())))
}

pub(super) fn extract_media_source(source: &MediaSource) -> (String, Option<String>) {
    match source {
        MediaSource::Plain(uri) => (uri.to_string(), None),
        MediaSource::Encrypted(enc) => (
            enc.url.to_string(),
            serde_json::to_string(enc).ok(),
        ),
    }
}

pub(super) fn extract_sticker_source(source: &StickerMediaSource) -> (String, Option<String>) {
    match source {
        StickerMediaSource::Plain(uri) => (uri.to_string(), None),
        StickerMediaSource::Encrypted(enc) => (
            enc.url.to_string(),
            serde_json::to_string(enc).ok(),
        ),
        _ => (String::new(), None),
    }
}

/// Evicts oldest cached media files by modification time whenever total size exceeds `max_bytes`.
async fn prune_media_cache_lru(cache_dir: &Path, max_bytes: u64) {
    let Ok(mut entries) = tokio::fs::read_dir(cache_dir).await else {
        return;
    };
    let mut files: Vec<(PathBuf, u64, SystemTime)> = Vec::new();
    let mut total_bytes: u64 = 0;

    while let Ok(Some(entry)) = entries.next_entry().await {
        let Ok(meta) = entry.metadata().await else {
            continue;
        };
        if !meta.is_file() {
            continue;
        }
        let len = meta.len();
        let mtime = meta.modified().unwrap_or(SystemTime::UNIX_EPOCH);
        total_bytes = total_bytes.saturating_add(len);
        files.push((entry.path(), len, mtime));
    }

    if total_bytes <= max_bytes {
        return;
    }

    // Oldest modified files first
    files.sort_by_key(|(_, _, mtime)| *mtime);
    for (path, len, _) in files {
        if total_bytes <= max_bytes {
            break;
        }
        if tokio::fs::remove_file(&path).await.is_ok() {
            total_bytes = total_bytes.saturating_sub(len);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn prune_media_cache_lru_evicts_oldest_files_first() {
        let dir = std::env::temp_dir().join(format!(
            "chat_lru_test_{}_{}",
            std::process::id(),
            TMP_FILE_COUNTER.fetch_add(1, Ordering::Relaxed)
        ));
        tokio::fs::create_dir_all(&dir).await.unwrap();
        let old_file = dir.join("old_item");
        let new_file = dir.join("new_item");
        tokio::fs::write(&old_file, vec![1u8; 600]).await.unwrap();
        tokio::time::sleep(Duration::from_millis(25)).await;
        tokio::fs::write(&new_file, vec![2u8; 600]).await.unwrap();

        prune_media_cache_lru(&dir, 700).await;

        assert!(!old_file.exists(), "oldest cached file should be evicted");
        assert!(new_file.exists(), "newest cached file should be kept");
        let _ = tokio::fs::remove_dir_all(&dir).await;
    }

    #[test]
    fn media_cache_key_binds_encrypted_descriptor_and_separates_plain_vs_encrypted() {
        let desc_a: EncryptedFile = serde_json::from_str(
            r#"{
                "url": "mxc://mishmi.sh/media123",
                "v": "v2",
                "iv": "AAAAAAAAAAAAAAAAAAAAAA",
                "hashes": {"sha256": "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU"},
                "key": {
                    "kty": "oct",
                    "key_ops": ["encrypt", "decrypt"],
                    "alg": "A256CTR",
                    "k": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                    "ext": true
                }
            }"#,
        )
        .unwrap();
        let desc_b: EncryptedFile = serde_json::from_str(
            r#"{
                "url": "mxc://mishmi.sh/media123",
                "v": "v2",
                "iv": "BBBBBBBBBBBBBBBBBBBBBB",
                "hashes": {"sha256": "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU"},
                "key": {
                    "kty": "oct",
                    "key_ops": ["encrypt", "decrypt"],
                    "alg": "A256CTR",
                    "k": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                    "ext": true
                }
            }"#,
        )
        .unwrap();

        let key_plain = compute_media_cache_key("mxc://mishmi.sh/media123", "full", "plain");
        let key_a = compute_media_cache_key(
            "mxc://mishmi.sh/media123",
            "full",
            &encrypted_file_descriptor_tag(&desc_a).unwrap(),
        );
        let key_b = compute_media_cache_key(
            "mxc://mishmi.sh/media123",
            "full",
            &encrypted_file_descriptor_tag(&desc_b).unwrap(),
        );

        assert_ne!(key_plain, key_a, "plain and encrypted cache keys must never collide");
        assert_ne!(key_a, key_b, "distinct EncryptedFile descriptors must not share cache key");
    }

    #[test]
    fn sanitizes_attachment_filenames_against_traversal() {
        assert_eq!(
            sanitize_attachment_filename(Some("../../secret/report.pdf"), Path::new("/tmp/x")),
            "report.pdf"
        );
        assert_eq!(
            sanitize_attachment_filename(Some("  "), Path::new("/tmp/photo.jpg")),
            "photo.jpg"
        );
        assert_eq!(
            sanitize_attachment_filename(Some(".."), Path::new("/tmp/doc.txt")),
            "doc.txt"
        );
        // Strip ASCII control chars and Unicode bidi override characters (extension spoofing)
        assert_eq!(
            sanitize_attachment_filename(Some("inv\u{202E}fdp.exe\r\n"), Path::new("/tmp/a")),
            "invfdp.exe"
        );
    }
}

fn is_unsafe_filename_char(ch: char) -> bool {
    ch.is_control()
        || matches!(
            ch,
            '\u{200E}'
                | '\u{200F}'
                | '\u{202A}'..='\u{202E}'
                | '\u{2066}'..='\u{2069}'
                | '\u{061C}'
                | '\u{FEFF}'
        )
}

fn sanitize_attachment_filename(display_filename: Option<&str>, file_path: &Path) -> String {
    if let Some(raw) = display_filename {
        let base = raw
            .trim()
            .rsplit(['/', '\\'])
            .next()
            .map(|s| s.chars().filter(|&c| !is_unsafe_filename_char(c)).collect::<String>())
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty() && s != "." && s != "..");
        if let Some(clean) = base {
            return clean.chars().take(180).collect();
        }
    }
    file_path
        .file_name()
        .and_then(|s| s.to_str())
        .map(|s| s.chars().filter(|&c| !is_unsafe_filename_char(c)).collect::<String>())
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "attachment".to_string())
}
