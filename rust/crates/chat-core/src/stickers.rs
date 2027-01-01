use std::collections::{BTreeMap, HashMap};
use std::io::Read;

use flate2::read::GzDecoder;
use serde::Deserialize;

use crate::error::{ChatError, ChatResult};
use crate::models::{StickerFormat, StickerItem, StickerPack};

/// Hard safety limits for `.tgs` and `MSC2545` sticker pack parsing to prevent decompression
/// bombs and memory exhaustion on untrusted inputs.
pub const MAX_TGS_COMPRESSED_BYTES: usize = 512 * 1024; // 512 KiB compressed input cap
pub const MAX_TGS_DECOMPRESSED_BYTES: usize = 2 * 1024 * 1024; // 2 MiB decompressed cap
pub const MAX_MSC2545_JSON_BYTES: usize = 256 * 1024; // 256 KiB pack JSON cap
pub const MAX_MSC2545_STICKERS: usize = 200;

#[derive(Debug, Deserialize)]
struct RawPoniesPackEvent {
    #[serde(default)]
    pack: RawPackMeta,
    #[serde(default)]
    images: BTreeMap<String, RawPackImage>,
}

#[derive(Debug, Default, Deserialize)]
struct RawPackMeta {
    display_name: Option<String>,
    avatar_url: Option<String>,
    attribution: Option<String>,
    #[serde(default)]
    usage: Vec<String>,
}

#[derive(Debug, Deserialize)]
struct RawPackImage {
    url: String,
    body: Option<String>,
    #[serde(default)]
    usage: Vec<String>,
    #[serde(default)]
    info: RawImageInfo,
}

#[derive(Debug, Default, Deserialize)]
struct RawImageInfo {
    w: Option<u32>,
    h: Option<u32>,
    mimetype: Option<String>,
}

/// Parses an MSC2545 / `im.ponies.room_emotes` or `im.ponies.user_emotes` JSON event into a `StickerPack`.
pub fn parse_msc2545_pack(
    pack_id: &str,
    source_room_id: Option<String>,
    json_str: &str,
) -> ChatResult<StickerPack> {
    if json_str.len() > MAX_MSC2545_JSON_BYTES {
        return Err(ChatError::InvalidSticker(
            "MSC2545 pack JSON exceeds 256 KiB limit".to_string(),
        ));
    }
    let raw: RawPoniesPackEvent = serde_json::from_str(json_str)
        .map_err(|e| ChatError::InvalidSticker(format!("invalid MSC2545 JSON: {e}")))?;

    let default_usage = if raw.pack.usage.is_empty() {
        vec!["sticker".to_string(), "emoticon".to_string()]
    } else {
        raw.pack.usage
    };

    let mut stickers: Vec<StickerItem> = raw
        .images
        .into_iter()
        .filter(|(_, img)| img.url.starts_with("mxc://"))
        .take(MAX_MSC2545_STICKERS)
        .map(|(shortcode, img)| {
            let usage = if img.usage.is_empty() {
                &default_usage
            } else {
                &img.usage
            };
            let mime = img
                .info
                .mimetype
                .unwrap_or_else(|| "image/webp".to_string());
            let body = img.body.unwrap_or_else(|| shortcode.clone());
            let emojis = extract_emoji_hints(&body, &shortcode);

            StickerItem {
                shortcode,
                body,
                mxc_uri: img.url,
                format: classify_sticker_format(&mime),
                mime_type: mime,
                width: img.info.w.unwrap_or(512),
                height: img.info.h.unwrap_or(512),
                emojis,
                is_emoticon: usage.iter().any(|u| u == "emoticon"),
                is_sticker: usage.iter().any(|u| u == "sticker"),
            }
        })
        .collect();

    stickers.sort_by(|a, b| a.shortcode.cmp(&b.shortcode));

    Ok(StickerPack {
        pack_id: pack_id.to_string(),
        display_name: raw
            .pack
            .display_name
            .unwrap_or_else(|| pack_id.to_string()),
        avatar_mxc: raw.pack.avatar_url.filter(|u| u.starts_with("mxc://")),
        attribution: raw.pack.attribution,
        source_room_id,
        stickers,
    })
}

pub fn classify_sticker_format(mime_type: &str) -> StickerFormat {
    match mime_type.to_ascii_lowercase().as_str() {
        "application/x-tgsticker" | "application/lottie+json" => StickerFormat::LottieTgs,
        "video/webm" => StickerFormat::VideoWebm,
        "image/png" | "image/gif" | "image/apng" => StickerFormat::PngOrGif,
        _ => StickerFormat::StaticWebp,
    }
}

/// Safely decompresses a Telegram `.tgs` (gzipped Lottie JSON) byte slice with strict gzip-bomb protection.
pub fn decode_tgs_to_lottie_json(bytes: &[u8]) -> ChatResult<String> {
    // Allow uncompressed Lottie JSON passthrough if already UTF-8 JSON
    if bytes.first() == Some(&b'{') {
        if bytes.len() > MAX_TGS_DECOMPRESSED_BYTES {
            return Err(ChatError::InvalidSticker("Lottie JSON exceeds 2 MiB limit".to_string()));
        }
        return String::from_utf8(bytes.to_vec())
            .map_err(|e| ChatError::InvalidSticker(format!("invalid UTF-8 Lottie JSON: {e}")));
    }

    if bytes.len() > MAX_TGS_COMPRESSED_BYTES {
        return Err(ChatError::InvalidSticker(
            "compressed TGS payload exceeds 512 KiB limit".to_string(),
        ));
    }

    let decoder = GzDecoder::new(bytes);
    let mut limited = decoder.take((MAX_TGS_DECOMPRESSED_BYTES + 1) as u64);
    let mut out = Vec::new();
    limited
        .read_to_end(&mut out)
        .map_err(|e| ChatError::InvalidSticker(format!("failed to gunzip TGS payload: {e}")))?;

    if out.len() > MAX_TGS_DECOMPRESSED_BYTES {
        return Err(ChatError::InvalidSticker(
            "TGS payload exceeded 2 MiB safety cap".to_string(),
        ));
    }

    let json = String::from_utf8(out)
        .map_err(|e| ChatError::InvalidSticker(format!("TGS payload not UTF-8: {e}")))?;

    // Lightweight structural sanity check that payload is a JSON object
    if !json.trim_start().starts_with('{') {
        return Err(ChatError::InvalidSticker(
            "TGS payload is not a JSON object".to_string(),
        ));
    }

    Ok(json)
}

/// Builds a fast O(1) lookup table from emoji -> matching stickers across all installed packs.
pub fn build_emoji_sticker_index(packs: &[StickerPack]) -> HashMap<String, Vec<StickerItem>> {
    let mut index: HashMap<String, Vec<StickerItem>> = HashMap::new();
    for pack in packs {
        for sticker in &pack.stickers {
            if !sticker.is_sticker {
                continue;
            }
            for emoji in &sticker.emojis {
                index.entry(emoji.clone()).or_default().push(sticker.clone());
            }
        }
    }
    index
}

fn extract_emoji_hints(body: &str, shortcode: &str) -> Vec<String> {
    let mut hints = Vec::new();
    for ch in body.chars().chain(shortcode.chars()) {
        // Basic Unicode emoji plane detection (Pictographs, Emoticons, Dingbats, Supplemental Symbols)
        let cp = ch as u32;
        if (0x1F300..=0x1FAFF).contains(&cp) || (0x2600..=0x27BF).contains(&cp) {
            let s = ch.to_string();
            if !hints.contains(&s) {
                hints.push(s);
            }
        }
    }
    hints
}

#[cfg(test)]
mod tests {
    use super::*;
    use flate2::Compression;
    use flate2::write::GzEncoder;
    use std::io::Write;

    #[test]
    fn parses_msc2545_pack_and_indexes_emoji() {
        let raw = r#"{
            "pack": { "display_name": "Cats", "avatar_url": "mxc://ex/icon" },
            "images": {
                "happy": {
                    "url": "mxc://ex/cat1",
                    "body": "😂 laughing cat",
                    "info": { "w": 512, "h": 512, "mimetype": "application/x-tgsticker" }
                }
            }
        }"#;

        let pack = parse_msc2545_pack("cats", None, raw).unwrap();
        assert_eq!(pack.display_name, "Cats");
        assert_eq!(pack.stickers.len(), 1);
        assert_eq!(pack.stickers[0].format, StickerFormat::LottieTgs);

        let index = build_emoji_sticker_index(&[pack]);
        assert_eq!(index.get("😂").map(Vec::len), Some(1));
    }

    #[test]
    fn decompresses_valid_tgs_and_rejects_oversized_payload() {
        let mut enc = GzEncoder::new(Vec::new(), Compression::default());
        enc.write_all(br#"{"v":"5.5.2","fr":60,"w":512,"h":512}"#).unwrap();
        let compressed = enc.finish().unwrap();

        let decoded = decode_tgs_to_lottie_json(&compressed).unwrap();
        assert!(decoded.contains(r#""fr":60"#));

        // Bomb check (> 2 MiB of spaces inside valid JSON)
        let mut bomb = GzEncoder::new(Vec::new(), Compression::fast());
        bomb.write_all(b"{").unwrap();
        bomb.write_all(&vec![b' '; MAX_TGS_DECOMPRESSED_BYTES + 128])
            .unwrap();
        bomb.write_all(b"}").unwrap();
        let bomb_bytes = bomb.finish().unwrap();
        assert!(decode_tgs_to_lottie_json(&bomb_bytes).is_err());

        // Compressed input cap check (> 512 KiB)
        let oversized_compressed = vec![0x1f; MAX_TGS_COMPRESSED_BYTES + 1];
        assert!(decode_tgs_to_lottie_json(&oversized_compressed).is_err());
    }

    #[test]
    fn enforces_msc2545_json_size_and_sticker_count_caps() {
        let oversized_json = " ".repeat(MAX_MSC2545_JSON_BYTES + 1);
        assert!(parse_msc2545_pack("huge", None, &oversized_json).is_err());

        let mut images = serde_json::Map::new();
        for i in 0..(MAX_MSC2545_STICKERS + 25) {
            images.insert(
                format!("st_{i:04}"),
                serde_json::json!({ "url": format!("mxc://mishmi.sh/s{i}") }),
            );
        }
        let payload = serde_json::json!({ "images": images }).to_string();
        let pack = parse_msc2545_pack("many", None, &payload).unwrap();
        assert_eq!(pack.stickers.len(), MAX_MSC2545_STICKERS);
    }
}
