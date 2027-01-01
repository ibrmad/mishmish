use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use url::Url;

use crate::error::{ChatError, ChatResult};

use super::{
    build_http_client, build_http_client_no_redirects, read_bounded_bytes, validate_http_url_str,
};

const MAX_GIF_SEARCH_JSON_BYTES: usize = 512 * 1024; // 512 KiB JSON ceiling
const MAX_GIF_DOWNLOAD_BYTES: usize = 16 * 1024 * 1024; // 16 MiB GIF file ceiling
static GIF_TMP_COUNTER: AtomicU64 = AtomicU64::new(0);

/// Normalized remote GIF result returned from an opt-in Tenor v2, KLIPY v1, or self-hosted proxy.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GifSearchItem {
    pub id: String,
    pub title: String,
    pub preview_url: String,
    pub full_url: String,
    pub width: u32,
    pub height: u32,
}

/// Queries an opt-in external GIF catalog (Tenor v2, KLIPY v1, or custom HTTPS proxy) over our
/// hardened `rustls` HTTP client. All returned URLs are strictly validated as HTTPS-only.
pub async fn search_gifs(
    endpoint_url: &str,
    api_key: &str,
    query: &str,
    limit: u32,
) -> ChatResult<Vec<GifSearchItem>> {
    let base_url = validate_http_url_str(endpoint_url)?;
    let host = base_url.host_str().unwrap_or_default().to_ascii_lowercase();
    let clean_key = api_key.trim();
    let clean_query = query.trim();
    let capped_limit = limit.clamp(1, 40);

    let http = build_http_client_no_redirects(Duration::from_secs(8), Some(Duration::from_secs(12)))?;

    let request = if host == "tenor.googleapis.com" || host.ends_with(".tenor.googleapis.com") {
        if clean_key.is_empty() {
            return Err(ChatError::InvalidAddress(
                "Tenor API key is required for GIF search".to_string(),
            ));
        }
        let base = base_url.as_str().trim_end_matches('/');
        let path_suffix = if clean_query.is_empty() {
            "featured"
        } else {
            "search"
        };
        let target = if base.ends_with("/v2") {
            format!("{base}/{path_suffix}")
        } else {
            format!("{base}/v2/{path_suffix}")
        };
        let mut url = Url::parse(&target)
            .map_err(|e| ChatError::InvalidAddress(format!("invalid Tenor URL: {e}")))?;
        {
            let mut pairs = url.query_pairs_mut();
            pairs.append_pair("key", clean_key);
            pairs.append_pair("client_key", "mishmish_android");
            pairs.append_pair("limit", &capped_limit.to_string());
            pairs.append_pair("media_filter", "tinygif,gif");
            pairs.append_pair("contentfilter", "medium");
            if !clean_query.is_empty() {
                pairs.append_pair("q", clean_query);
            }
        }
        http.get(url)
    } else if host == "api.klipy.com" || host.ends_with(".klipy.com") {
        validate_klipy_api_key(clean_key)?;
        let endpoint_kind = if clean_query.is_empty() {
            "trending"
        } else {
            "search"
        };
        let mut url = Url::parse(&format!(
            "{}://{}{}",
            base_url.scheme(),
            base_url.host_str().unwrap_or("api.klipy.com"),
            base_url.port().map_or_else(String::new, |p| format!(":{p}"))
        ))
        .map_err(|e| ChatError::InvalidAddress(format!("invalid KLIPY URL: {e}")))?;
        url.path_segments_mut()
            .map_err(|()| ChatError::InvalidAddress("invalid KLIPY base URL".to_string()))?
            .extend(["api", "v1", clean_key, "gifs", endpoint_kind]);
        {
            let mut pairs = url.query_pairs_mut();
            pairs.append_pair("per_page", &capped_limit.to_string());
            if !clean_query.is_empty() {
                pairs.append_pair("q", clean_query);
            }
        }
        http.get(url)
    } else {
        // Generic self-hosted HTTPS proxy (e.g., https://mishmi.sh/api/gif)
        let mut url = base_url;
        {
            let mut pairs = url.query_pairs_mut();
            pairs.append_pair("limit", &capped_limit.to_string());
            if !clean_query.is_empty() {
                pairs.append_pair("q", clean_query);
            }
        }
        let mut req = http.get(url);
        if !clean_key.is_empty() {
            req = req.bearer_auth(clean_key);
        }
        req
    };

    let resp = request
        .send()
        .await
        .map_err(|e| ChatError::Network(format!("GIF search failed: {e}")))?;
    if !resp.status().is_success() {
        return Err(ChatError::Network(format!(
            "GIF search returned HTTP {}",
            resp.status()
        )));
    }
    let bytes = read_bounded_bytes(resp, MAX_GIF_SEARCH_JSON_BYTES).await?;
    parse_gif_search_response(&bytes)
}

/// Downloads a remote HTTPS GIF into a local cache file with strict magic-byte (`GIF8`) and size
/// (`<= 16 MiB`) verification so it can be uploaded E2EE-encrypted to Matrix.
pub async fn download_gif_to_file(gif_url: &str, dest_dir: &Path) -> ChatResult<PathBuf> {
    let parsed = validate_http_url_str(gif_url)?;
    let http = build_http_client(Duration::from_secs(10), Some(Duration::from_secs(25)))?;
    let resp = http
        .get(parsed)
        .send()
        .await
        .map_err(|e| ChatError::Media(format!("failed to download GIF: {e}")))?;
    if !resp.status().is_success() {
        return Err(ChatError::Media(format!(
            "GIF download returned HTTP {}",
            resp.status()
        )));
    }
    let bytes = read_bounded_bytes(resp, MAX_GIF_DOWNLOAD_BYTES).await?;
    if bytes.len() < 6 || (&bytes[..6] != b"GIF87a" && &bytes[..6] != b"GIF89a") {
        return Err(ChatError::Media(
            "downloaded file is not a valid GIF".to_string(),
        ));
    }

    tokio::fs::create_dir_all(dest_dir)
        .await
        .map_err(|e| ChatError::Storage(e.to_string()))?;

    let now_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(0));
    let seq = GIF_TMP_COUNTER.fetch_add(1, Ordering::Relaxed);
    let out_path = dest_dir.join(format!("gif_{now_ms}_{seq}.gif"));
    tokio::fs::write(&out_path, &bytes)
        .await
        .map_err(|e| ChatError::Storage(e.to_string()))?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = tokio::fs::set_permissions(&out_path, std::fs::Permissions::from_mode(0o600)).await;
    }
    Ok(out_path)
}

/// Parses Tenor v2 (`results[]`), KLIPY v1 (`data.data[]`), or custom proxy (`items[]`) JSON.
pub(crate) fn parse_gif_search_response(bytes: &[u8]) -> ChatResult<Vec<GifSearchItem>> {
    let root: serde_json::Value = serde_json::from_slice(bytes)
        .map_err(|e| ChatError::Protocol(format!("invalid GIF catalog JSON: {e}")))?;

    let raw_items = if let Some(results) = root.get("results").and_then(serde_json::Value::as_array) {
        parse_tenor_results(results)
    } else if let Some(items) = root
        .get("data")
        .and_then(|d| d.get("data").or(Some(d)))
        .and_then(serde_json::Value::as_array)
    {
        parse_klipy_results(items)
    } else if let Some(items) = root.get("items").and_then(serde_json::Value::as_array) {
        parse_proxy_results(items)
    } else {
        Vec::new()
    };

    let mut seen_ids = HashSet::new();
    Ok(raw_items
        .into_iter()
        .filter(|item| seen_ids.insert(item.id.clone()))
        .collect())
}

fn validate_klipy_api_key(key: &str) -> ChatResult<()> {
    if key.is_empty() {
        return Err(ChatError::InvalidAddress(
            "KLIPY API key is required for GIF search".to_string(),
        ));
    }
    let valid_chars = key
        .bytes()
        .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.'));
    if !valid_chars || key == "." || key == ".." {
        return Err(ChatError::InvalidAddress(
            "KLIPY API key contains invalid characters".to_string(),
        ));
    }
    Ok(())
}

fn parse_tenor_results(results: &[serde_json::Value]) -> Vec<GifSearchItem> {
    let mut out = Vec::new();
    for (idx, item) in results.iter().enumerate() {
        let formats = item.get("media_formats");
        let preview = formats
            .and_then(|f| f.get("tinygif").or_else(|| f.get("nanogif")).or_else(|| f.get("gif")));
        let full = formats
            .and_then(|f| f.get("mediumgif").or_else(|| f.get("gif")).or_else(|| f.get("tinygif")));
        let Some(preview_url) = preview
            .and_then(|m| m.get("url"))
            .and_then(serde_json::Value::as_str)
            .filter(|u| validate_http_url_str(u).is_ok())
        else {
            continue;
        };
        let full_url = full
            .and_then(|m| m.get("url"))
            .and_then(serde_json::Value::as_str)
            .filter(|u| validate_http_url_str(u).is_ok())
            .unwrap_or(preview_url);
        let (width, height) = extract_dims_pair(
            preview
                .and_then(|m| m.get("dims"))
                .or_else(|| full.and_then(|m| m.get("dims"))),
        );
        let id = item
            .get("id")
            .and_then(serde_json::Value::as_str)
            .filter(|s| !s.is_empty())
            .map_or_else(|| format!("tenor_{idx}"), ToString::to_string);
        let title = item
            .get("content_description")
            .or_else(|| item.get("title"))
            .and_then(serde_json::Value::as_str)
            .unwrap_or("GIF")
            .trim()
            .chars()
            .take(80)
            .collect();
        out.push(GifSearchItem {
            id,
            title,
            preview_url: preview_url.to_string(),
            full_url: full_url.to_string(),
            width,
            height,
        });
    }
    out
}

fn parse_klipy_results(items: &[serde_json::Value]) -> Vec<GifSearchItem> {
    let mut out = Vec::new();
    for (idx, item) in items.iter().enumerate() {
        let file = item.get("file");
        let preview = file
            .and_then(|f| f.get("sm").or_else(|| f.get("xs")).or_else(|| f.get("md")))
            .and_then(|s| s.get("gif"));
        let full = file
            .and_then(|f| f.get("md").or_else(|| f.get("hd")).or_else(|| f.get("sm")))
            .and_then(|s| s.get("gif"));
        let Some(preview_url) = preview
            .and_then(|m| m.get("url"))
            .and_then(serde_json::Value::as_str)
            .filter(|u| validate_http_url_str(u).is_ok())
        else {
            continue;
        };
        let full_url = full
            .and_then(|m| m.get("url"))
            .and_then(serde_json::Value::as_str)
            .filter(|u| validate_http_url_str(u).is_ok())
            .unwrap_or(preview_url);
        let width = extract_u32_dim(preview.and_then(|m| m.get("width")), 320);
        let height = extract_u32_dim(preview.and_then(|m| m.get("height")), 240);
        let id = item
            .get("id")
            .and_then(|v| {
                v.as_str()
                    .map(ToString::to_string)
                    .or_else(|| v.as_u64().map(|n| n.to_string()))
            })
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| format!("klipy_{idx}"));
        let title = item
            .get("title")
            .and_then(serde_json::Value::as_str)
            .unwrap_or("GIF")
            .trim()
            .chars()
            .take(80)
            .collect();
        out.push(GifSearchItem {
            id,
            title,
            preview_url: preview_url.to_string(),
            full_url: full_url.to_string(),
            width,
            height,
        });
    }
    out
}

fn parse_proxy_results(items: &[serde_json::Value]) -> Vec<GifSearchItem> {
    let mut out = Vec::new();
    for (idx, item) in items.iter().enumerate() {
        let Some(preview_url) = item
            .get("preview_url")
            .or_else(|| item.get("url"))
            .and_then(serde_json::Value::as_str)
            .filter(|u| validate_http_url_str(u).is_ok())
        else {
            continue;
        };
        let full_url = item
            .get("full_url")
            .or_else(|| item.get("url"))
            .and_then(serde_json::Value::as_str)
            .filter(|u| validate_http_url_str(u).is_ok())
            .unwrap_or(preview_url);
        let width = extract_u32_dim(item.get("width"), 320);
        let height = extract_u32_dim(item.get("height"), 240);
        let id = item
            .get("id")
            .and_then(serde_json::Value::as_str)
            .filter(|s| !s.is_empty())
            .map_or_else(|| format!("proxy_{idx}"), ToString::to_string);
        let title = item
            .get("title")
            .and_then(serde_json::Value::as_str)
            .unwrap_or("GIF")
            .trim()
            .chars()
            .take(80)
            .collect();
        out.push(GifSearchItem {
            id,
            title,
            preview_url: preview_url.to_string(),
            full_url: full_url.to_string(),
            width,
            height,
        });
    }
    out
}

fn extract_u32_dim(val: Option<&serde_json::Value>, fallback: u32) -> u32 {
    val.and_then(serde_json::Value::as_u64)
        .and_then(|v| u32::try_from(v).ok())
        .filter(|&v| v > 0)
        .unwrap_or(fallback)
}

fn extract_dims_pair(dims: Option<&serde_json::Value>) -> (u32, u32) {
    let Some(arr) = dims.and_then(serde_json::Value::as_array) else {
        return (320, 240);
    };
    let w = arr
        .first()
        .and_then(serde_json::Value::as_u64)
        .and_then(|v| u32::try_from(v).ok())
        .filter(|&v| v > 0)
        .unwrap_or(320);
    let h = arr
        .get(1)
        .and_then(serde_json::Value::as_u64)
        .and_then(|v| u32::try_from(v).ok())
        .filter(|&v| v > 0)
        .unwrap_or(240);
    (w, h)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_tenor_v2_and_filters_unsafe_urls() {
        let json = br#"{
            "results": [
                {
                    "id": "101",
                    "content_description": "Happy Cat",
                    "media_formats": {
                        "tinygif": { "url": "https://media.tenor.com/tiny.gif", "dims": [220, 180] },
                        "gif": { "url": "https://media.tenor.com/full.gif", "dims": [480, 392] }
                    }
                },
                {
                    "id": "102",
                    "content_description": "Unsafe HTTP",
                    "media_formats": {
                        "tinygif": { "url": "http://evil.example/a.gif", "dims": [200, 200] }
                    }
                }
            ]
        }"#;
        let items = parse_gif_search_response(json).unwrap();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].id, "101");
        assert_eq!(items[0].title, "Happy Cat");
        assert_eq!(items[0].preview_url, "https://media.tenor.com/tiny.gif");
        assert_eq!(items[0].full_url, "https://media.tenor.com/full.gif");
        assert_eq!((items[0].width, items[0].height), (220, 180));
    }

    #[test]
    fn parses_klipy_v1_and_custom_proxy_formats() {
        let klipy = br#"{
            "data": {
                "data": [
                    {
                        "id": 42,
                        "title": "Wave",
                        "file": {
                            "sm": { "gif": { "url": "https://static.klipy.com/sm.gif", "width": 200, "height": 150 } },
                            "hd": { "gif": { "url": "https://static.klipy.com/hd.gif", "width": 480, "height": 360 } }
                        }
                    }
                ]
            }
        }"#;
        let items = parse_gif_search_response(klipy).unwrap();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].id, "42");
        assert_eq!(items[0].full_url, "https://static.klipy.com/hd.gif");

        let proxy = br#"{
            "items": [
                {
                    "id": "p1",
                    "title": "Party",
                    "preview_url": "https://mishmi.sh/gif/p1_sm.gif",
                    "full_url": "https://mishmi.sh/gif/p1.gif",
                    "width": 300,
                    "height": 300
                }
            ]
        }"#;
        let proxy_items = parse_gif_search_response(proxy).unwrap();
        assert_eq!(proxy_items.len(), 1);
        assert_eq!(proxy_items[0].title, "Party");
    }

    #[test]
    fn rejects_klipy_path_traversal_and_deduplicates_gif_ids() {
        assert!(validate_klipy_api_key("abc_123-XYZ.9").is_ok());
        assert!(validate_klipy_api_key("").is_err());
        assert!(validate_klipy_api_key("..").is_err());
        assert!(validate_klipy_api_key(".").is_err());
        assert!(validate_klipy_api_key("foo\\..\\admin").is_err());
        assert!(validate_klipy_api_key("foo/bar").is_err());

        let dup_json = br#"{
            "items": [
                { "id": "same", "title": "First", "preview_url": "https://mishmi.sh/1.gif" },
                { "id": "same", "title": "Duplicate", "preview_url": "https://mishmi.sh/2.gif" }
            ]
        }"#;
        let items = parse_gif_search_response(dup_json).unwrap();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].title, "First");
    }
}
