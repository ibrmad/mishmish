mod auth;
mod crypto;
mod devices;
mod gif;
mod media;
mod push;
mod rooms;
mod rtc;
mod sync;
mod timeline;
mod verification;

use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use matrix_sdk::Client;
use matrix_sdk::Room;
use matrix_sdk::SessionChange;
use matrix_sdk::authentication::AuthSession;
use matrix_sdk::authentication::matrix::MatrixSession;
use matrix_sdk::authentication::oauth::OAuthSession;
use matrix_sdk::config::StoreConfig;
use matrix_sdk::cross_process_lock::CrossProcessLockConfig;
use matrix_sdk::notification_settings::NotificationSettings;
use matrix_sdk::ruma::events::room::message::OriginalSyncRoomMessageEvent;
use matrix_sdk::ruma::events::sticker::OriginalSyncStickerEvent;
use matrix_sdk_ui::notification_client::NotificationClient;
use matrix_sdk_ui::sync_service::SyncService;
use matrix_sdk_ui::timeline::Timeline;
use serde::{Deserialize, Serialize};
use tokio::runtime::Handle;
use tokio::sync::{OnceCell, broadcast, mpsc, watch};
use tokio::task::JoinHandle;
use url::Url;

use crate::error::{ChatError, ChatResult};
use crate::models::{HomeserverInfo, SearchHit};
use crate::search::{LocalSearchIndex, SearchCommand};

pub use auth::PendingOidcLogin;
pub use devices::{AccountDevice, DeleteDeviceOutcome};
pub use gif::{GifSearchItem, download_gif_to_file, search_gifs};
pub use push::{PushNotificationEvent, PushNotificationKind};
pub use rtc::{CallKeyEvent, CallSignalEvent, CallSignalKind, LiveKitJoinInfo};
pub use sync::SyncConnectionState;
pub use verification::{VerificationEmoji, VerificationStage, VerificationUpdate};

pub(super) const MAX_JSON_RESPONSE_BYTES: usize = 256 * 1024; // 256 KiB cap for discovery & RTC JSON
const SEARCH_WRITER_QUEUE_CAPACITY: usize = 256;
type ThreadTimelineMap = HashMap<(String, String), Arc<Timeline>>;

/// Serializable session payload persisted securely by the native OS (Android Keystore / iOS Keychain).
/// Supports both legacy Matrix password/token sessions and OAuth 2.0 / OIDC (`MSC3861`) sessions
/// while staying backwards-compatible with existing saved session JSON.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PersistedSession {
    pub homeserver_url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub matrix_session: Option<MatrixSession>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub oauth_session: Option<OAuthSession>,
}

/// Live Matrix 2.0 session powered by `matrix-sdk 0.21` + `matrix-sdk-ui::SyncService`
/// (unified MSC4186 Simplified Sliding Sync + `EncryptionSyncService` + `RoomSendQueue`).
pub struct LiveMatrixSession {
    client: Client,
    sync_service: Arc<SyncService>,
    notification_settings: Arc<NotificationSettings>,
    notification_client: OnceCell<NotificationClient>,
    http_client: matrix_sdk::reqwest::Client,
    media_cache_dir: PathBuf,
    search_index: Arc<Mutex<LocalSearchIndex>>,
    search_writer_tx: mpsc::Sender<SearchCommand>,
    timelines: tokio::sync::Mutex<HashMap<String, Arc<Timeline>>>,
    thread_timelines: tokio::sync::Mutex<ThreadTimelineMap>,
    active_room_id: Arc<Mutex<Option<(String, u64)>>>,
    active_room_gen: AtomicU64,
    live_unread_counts: Arc<Mutex<HashMap<String, u32>>>,
    unread_tx: Arc<watch::Sender<u64>>,
    rt_handle: Handle,
    sync_started: AtomicBool,
    sync_stop_requested: Arc<AtomicBool>,
    sync_supervisor_handle: Mutex<Option<JoinHandle<()>>>,
    active_verifications: Arc<tokio::sync::Mutex<HashMap<String, verification::ActiveVerification>>>,
    locally_cancelled_verifications: Arc<Mutex<HashSet<String>>>,
    verification_tasks: Arc<Mutex<Vec<JoinHandle<()>>>>,
    verification_tx: broadcast::Sender<VerificationUpdate>,
}

impl Drop for LiveMatrixSession {
    fn drop(&mut self) {
        self.sync_stop_requested.store(true, Ordering::SeqCst);
        if let Ok(mut guard) = self.sync_supervisor_handle.lock()
            && let Some(handle) = guard.take()
        {
            handle.abort();
        }
        if let Ok(mut tasks) = self.verification_tasks.lock() {
            for handle in tasks.drain(..) {
                handle.abort();
            }
        }
    }
}

impl std::fmt::Debug for LiveMatrixSession {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("LiveMatrixSession")
            .field("user_id", &self.client.user_id())
            .field("media_cache_dir", &self.media_cache_dir)
            .finish_non_exhaustive()
    }
}

impl LiveMatrixSession {
    /// Probes a homeserver URL (or server name) for Matrix 2.0 capabilities:
    /// `.well-known/matrix/client`, Sliding Sync (`MSC4186`), OIDC (`MSC2965`/`MSC3861`),
    /// and `MatrixRTC` `LiveKit` foci.
    pub async fn discover_homeserver(raw_server: &str) -> ChatResult<HomeserverInfo> {
        let normalized = normalize_homeserver_url(raw_server)?;
        let http = build_http_client(Duration::from_secs(8), Some(Duration::from_secs(12)))?;

        // Probe .well-known/matrix/client when available
        let mut base_url = normalized.as_str().trim_end_matches('/').to_string();
        let mut oidc_issuer = None;
        let mut rtc_livekit_service_url = None;

        let well_known_url = format!("{base_url}/.well-known/matrix/client");
        if let Ok(resp) = http.get(&well_known_url).send().await
            && resp.status().is_success()
            && let Ok(bytes) = read_bounded_bytes(resp, MAX_JSON_RESPONSE_BYTES).await
            && let Ok(wk) = serde_json::from_slice::<serde_json::Value>(&bytes)
        {
            if let Some(hs) = wk
                .get("m.homeserver")
                .and_then(|v| v.get("base_url"))
                .and_then(serde_json::Value::as_str)
                && let Ok(resolved) = normalize_homeserver_url(hs)
            {
                base_url = resolved.as_str().trim_end_matches('/').to_string();
            }
            oidc_issuer = wk
                .get("org.matrix.msc2965.authentication")
                .and_then(|v| v.get("issuer"))
                .and_then(serde_json::Value::as_str)
                .map(str::trim)
                .filter(|s| validate_http_url_str(s).is_ok())
                .map(ToString::to_string);
            rtc_livekit_service_url = wk
                .get("org.matrix.msc4143.rtc_foci")
                .and_then(serde_json::Value::as_array)
                .and_then(|arr| {
                    arr.iter().find_map(|f| {
                        if f.get("type")?.as_str()? == "livekit" {
                            f.get("livekit_service_url")?
                                .as_str()
                                .map(ToString::to_string)
                        } else {
                            None
                        }
                    })
                });
        }

        // Probe /_matrix/client/versions for genuine MSC4186 Simplified Sliding Sync support
        let versions_url = format!("{base_url}/_matrix/client/versions");
        let versions_resp = http
            .get(&versions_url)
            .send()
            .await
            .map_err(|e| ChatError::Network(format_error_chain(&e)))?;
        if !versions_resp.status().is_success() {
            return Err(ChatError::Network(format!(
                "homeserver returned {} for /_matrix/client/versions",
                versions_resp.status()
            )));
        }
        let versions_bytes = read_bounded_bytes(versions_resp, MAX_JSON_RESPONSE_BYTES).await?;
        let versions_json: serde_json::Value = serde_json::from_slice(&versions_bytes)
            .map_err(|e| ChatError::Protocol(format!("invalid versions JSON: {e}")))?;

        let supports_sliding_sync = versions_json
            .get("unstable_features")
            .and_then(|u| {
                u.get("org.matrix.simplified_msc3575")
                    .or_else(|| u.get("org.matrix.msc4186"))
            })
            .and_then(serde_json::Value::as_bool)
            .unwrap_or(false);

        // Probe standard Matrix 1.15 / MSC2965 auth metadata endpoint when .well-known omitted OIDC issuer
        if oidc_issuer.is_none() {
            for path in [
                "/_matrix/client/v1/auth_metadata",
                "/_matrix/client/unstable/org.matrix.msc2965/auth_metadata",
            ] {
                let meta_url = format!("{base_url}{path}");
                if let Ok(resp) = http.get(&meta_url).send().await
                    && resp.status().is_success()
                    && let Ok(bytes) = read_bounded_bytes(resp, MAX_JSON_RESPONSE_BYTES).await
                    && let Ok(meta) = serde_json::from_slice::<serde_json::Value>(&bytes)
                    && let Some(issuer) = meta
                        .get("issuer")
                        .and_then(serde_json::Value::as_str)
                        .map(str::trim)
                        .filter(|s| validate_http_url_str(s).is_ok())
                {
                    oidc_issuer = Some(issuer.to_string());
                    break;
                }
            }
        }

        Ok(HomeserverInfo {
            homeserver_url: base_url,
            oidc_issuer,
            supports_sliding_sync,
            rtc_livekit_service_url,
        })
    }

    /// Logs in with username & password against a self-hosted homeserver and initializes SQLite + `SyncService`.
    pub async fn login_password(
        homeserver_url: &str,
        username: &str,
        password: &str,
        data_dir: &Path,
        passphrase: Option<&str>,
    ) -> ChatResult<Self> {
        let url = resolve_homeserver_url(homeserver_url).await?;
        let (client, media_cache_dir) = build_client(&url, data_dir, passphrase).await?;

        client
            .matrix_auth()
            .login_username(username, password)
            .initial_device_display_name("Mishmish Android")
            .await
            .map_err(|e| ChatError::AuthFailed(e.to_string()))?;

        Self::from_authenticated_client(client, data_dir, media_cache_dir).await
    }

    /// Restores a previously persisted session JSON (Matrix or OAuth 2.0) from secure native storage
    /// without re-entering credentials.
    pub async fn restore_session(
        persisted_json: &str,
        data_dir: &Path,
        passphrase: Option<&str>,
    ) -> ChatResult<Self> {
        let persisted: PersistedSession = serde_json::from_str(persisted_json)
            .map_err(|e| ChatError::AuthFailed(format!("invalid saved session: {e}")))?;
        let url = normalize_homeserver_url(&persisted.homeserver_url)?;
        let (client, media_cache_dir) = build_client(&url, data_dir, passphrase).await?;

        let auth_session: AuthSession = if let Some(oauth) = persisted.oauth_session {
            AuthSession::OAuth(Box::new(oauth))
        } else if let Some(matrix) = persisted.matrix_session {
            AuthSession::Matrix(matrix)
        } else {
            return Err(ChatError::AuthFailed(
                "invalid saved session: missing session payload".to_string(),
            ));
        };

        client
            .restore_session(auth_session)
            .await
            .map_err(|e| ChatError::AuthFailed(e.to_string()))?;

        Self::from_authenticated_client(client, data_dir, media_cache_dir).await
    }

    async fn from_authenticated_client(
        client: Client,
        data_dir: &Path,
        media_cache_dir: PathBuf,
    ) -> ChatResult<Self> {
        // Ensure persistent offline-capable RoomSendQueue is enabled for instant local echoes
        client.send_queue().set_enabled(true).await;

        let sync_service = Arc::new(
            SyncService::builder(client.clone())
                .with_offline_mode()
                .build()
                .await
                .map_err(|e| ChatError::Protocol(e.to_string()))?,
        );
        let notification_settings = Arc::new(client.notification_settings().await);

        // Security hardening: remove any legacy plaintext FTS5 database files from disk and keep
        // the decrypted message search index strictly in volatile RAM.
        for suffix in ["", "-wal", "-shm"] {
            let legacy = data_dir.join(format!("search_fts5.sqlite{suffix}"));
            let _ = tokio::fs::remove_file(&legacy).await;
        }
        let search_index = Arc::new(Mutex::new(LocalSearchIndex::open_in_memory()?));
        let (search_writer_tx, mut search_writer_rx) =
            mpsc::channel::<SearchCommand>(SEARCH_WRITER_QUEUE_CAPACITY);
        let rt_handle = Handle::current();
        {
            let writer_index = Arc::clone(&search_index);
            rt_handle.spawn_blocking(move || {
                while let Some(cmd) = search_writer_rx.blocking_recv() {
                    if let Ok(mut guard) = writer_index.lock() {
                        let res = match cmd {
                            SearchCommand::Batch { upserts, removals } => {
                                guard.apply_batch(&upserts, &removals)
                            }
                            SearchCommand::RemoveRoom(room_id) => guard.remove_room(&room_id),
                        };
                        if let Err(err) = res {
                            tracing::warn!("in-memory FTS update failed: {err}");
                        }
                    }
                }
            });
        }

        // Dedicated non-redirecting client for MatrixRTC OpenID token exchange (/sfu/get)
        let http_client = build_http_client_no_redirects(
            Duration::from_secs(10),
            Some(Duration::from_secs(15)),
        )?;

        let active_room_id: Arc<Mutex<Option<(String, u64)>>> = Arc::new(Mutex::new(None));
        let live_unread_counts: Arc<Mutex<HashMap<String, u32>>> =
            Arc::new(Mutex::new(HashMap::new()));
        let (unread_tx_raw, _) = watch::channel(0_u64);
        let unread_tx = Arc::new(unread_tx_raw);

        // Real-time incoming message & sticker unread tracker (works reliably for E2EE rooms
        // even when Sliding Sync omits server push notification counts).
        install_live_unread_trackers(
            &client,
            Arc::clone(&active_room_id),
            Arc::clone(&live_unread_counts),
            Arc::clone(&unread_tx),
        );

        let (verification_tx, _) = broadcast::channel(32);

        Ok(Self {
            client,
            sync_service,
            notification_settings,
            notification_client: OnceCell::new(),
            http_client,
            media_cache_dir,
            search_index,
            search_writer_tx,
            timelines: tokio::sync::Mutex::new(HashMap::new()),
            thread_timelines: tokio::sync::Mutex::new(HashMap::new()),
            active_room_id,
            active_room_gen: AtomicU64::new(0),
            live_unread_counts,
            unread_tx,
            rt_handle,
            sync_started: AtomicBool::new(false),
            sync_stop_requested: Arc::new(AtomicBool::new(false)),
            sync_supervisor_handle: Mutex::new(None),
            active_verifications: Arc::new(tokio::sync::Mutex::new(HashMap::new())),
            locally_cancelled_verifications: Arc::new(Mutex::new(HashSet::new())),
            verification_tasks: Arc::new(Mutex::new(Vec::new())),
            verification_tx,
        })
    }

    pub fn user_id(&self) -> Option<String> {
        self.client.user_id().map(ToString::to_string)
    }

    /// Exports the authenticated session payload (Matrix or OAuth 2.0) as JSON so Android Keystore
    /// / iOS Keychain can persist it.
    pub fn export_session_json(&self) -> ChatResult<String> {
        let homeserver_url = self.client.homeserver().to_string();
        let payload = if let Some(oauth_session) = self.client.oauth().full_session() {
            PersistedSession {
                homeserver_url,
                matrix_session: None,
                oauth_session: Some(oauth_session),
            }
        } else if let Some(matrix_session) = self.client.matrix_auth().session() {
            PersistedSession {
                homeserver_url,
                matrix_session: Some(matrix_session),
                oauth_session: None,
            }
        } else {
            return Err(ChatError::NotAuthenticated);
        };
        serde_json::to_string(&payload).map_err(|e| ChatError::Storage(e.to_string()))
    }

    /// Subscribes to token refresh / invalidation events so native storage always persists fresh
    /// OAuth 2.0 / refreshable access tokens immediately after automatic rotation.
    pub fn subscribe_session_changes<F>(&self, on_change: F) -> JoinHandle<()>
    where
        F: Fn(Option<String>, bool) + Send + Sync + 'static,
    {
        let client = self.client.clone();
        let mut rx = client.subscribe_to_session_changes();
        self.rt_handle.spawn(async move {
            let export_latest = |client: &Client| -> Option<String> {
                let homeserver_url = client.homeserver().to_string();
                if let Some(oauth_session) = client.oauth().full_session() {
                    serde_json::to_string(&PersistedSession {
                        homeserver_url,
                        matrix_session: None,
                        oauth_session: Some(oauth_session),
                    })
                    .ok()
                } else if let Some(matrix_session) = client.matrix_auth().session() {
                    serde_json::to_string(&PersistedSession {
                        homeserver_url,
                        matrix_session: Some(matrix_session),
                        oauth_session: None,
                    })
                    .ok()
                } else {
                    None
                }
            };
            loop {
                match rx.recv().await {
                    Ok(SessionChange::TokensRefreshed)
                    | Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => {
                        if let Some(updated) = export_latest(&client) {
                            on_change(Some(updated), false);
                        }
                    }
                    Ok(SessionChange::UnknownToken(_)) => {
                        on_change(None, true);
                    }
                    Err(tokio::sync::broadcast::error::RecvError::Closed) => break,
                }
            }
        })
    }

    pub fn search_local(
        &self,
        query: &str,
        room_id: Option<&str>,
        limit: u32,
    ) -> ChatResult<Vec<SearchHit>> {
        let guard = self
            .search_index
            .lock()
            .map_err(|_| ChatError::Search("search index lock poisoned".to_string()))?;
        guard.search(query, room_id, limit)
    }
}

/// Strictly validates an already-parsed URL without prepending a default scheme.
/// Only `https://` (or debug-only loopback `http://`) URLs with a host and no userinfo are allowed.
pub(super) fn validate_remote_http_url(url: &Url) -> ChatResult<()> {
    if !url.username().is_empty() || url.password().is_some() {
        return Err(ChatError::InvalidAddress(
            "URL credentials are not allowed".to_string(),
        ));
    }
    let host = url
        .host_str()
        .filter(|h| !h.trim().is_empty())
        .ok_or_else(|| ChatError::InvalidAddress("URL is missing a host".to_string()))?;

    match url.scheme() {
        "https" => Ok(()),
        "http" => {
            let is_loopback = matches!(host, "127.0.0.1" | "localhost" | "[::1]" | "::1");
            if cfg!(debug_assertions) && is_loopback {
                Ok(())
            } else {
                Err(ChatError::InvalidAddress(
                    "plaintext http:// is disabled; use https://".to_string(),
                ))
            }
        }
        other => Err(ChatError::InvalidAddress(format!(
            "unsupported URL scheme: {other}"
        ))),
    }
}

pub(super) fn validate_http_url_str(raw: &str) -> ChatResult<Url> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(ChatError::InvalidAddress("URL is empty".to_string()));
    }
    let url = Url::parse(trimmed)
        .map_err(|e| ChatError::InvalidAddress(format!("{raw}: {e}")))?;
    validate_remote_http_url(&url)?;
    Ok(url)
}

fn normalize_homeserver_url(raw_server: &str) -> ChatResult<Url> {
    let trimmed = raw_server.trim();
    if trimmed.is_empty() {
        return Err(ChatError::InvalidAddress("homeserver URL is empty".to_string()));
    }
    let normalized = if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
        trimmed.to_string()
    } else {
        format!("https://{trimmed}")
    };
    let url = Url::parse(&normalized)
        .map_err(|e| ChatError::InvalidAddress(format!("{raw_server}: {e}")))?;
    validate_remote_http_url(&url)?;
    Ok(url)
}

/// Resolves a server URL (or bare domain like `mishmi.sh`) via `/.well-known/matrix/client`
/// when available, falling back to the normalized URL directly.
pub(super) async fn resolve_homeserver_url(raw_server: &str) -> ChatResult<Url> {
    let normalized = normalize_homeserver_url(raw_server)?;
    if let Ok(http) = build_http_client(Duration::from_secs(5), Some(Duration::from_secs(8))) {
        let wk_url = format!(
            "{}/.well-known/matrix/client",
            normalized.as_str().trim_end_matches('/')
        );
        if let Ok(resp) = http.get(&wk_url).send().await
            && resp.status().is_success()
            && let Ok(bytes) = read_bounded_bytes(resp, MAX_JSON_RESPONSE_BYTES).await
            && let Ok(wk) = serde_json::from_slice::<serde_json::Value>(&bytes)
            && let Some(hs) = wk
                .get("m.homeserver")
                .and_then(|v| v.get("base_url"))
                .and_then(serde_json::Value::as_str)
            && let Ok(resolved) = normalize_homeserver_url(hs)
        {
            return Ok(resolved);
        }
    }
    Ok(normalized)
}

pub(super) async fn build_client(
    url: &Url,
    data_dir: &Path,
    passphrase: Option<&str>,
) -> ChatResult<(Client, PathBuf)> {
    let sqlite_dir = data_dir.join("matrix_store");
    let media_cache_dir = data_dir.join("media_cache");
    tokio::fs::create_dir_all(&sqlite_dir)
        .await
        .map_err(|e| ChatError::Storage(e.to_string()))?;
    tokio::fs::create_dir_all(&media_cache_dir)
        .await
        .map_err(|e| ChatError::Storage(e.to_string()))?;

    let store_config = StoreConfig::new(CrossProcessLockConfig::MultiProcess {
        holder_name: "mishmish-core".to_string(),
    });
    let http_client = build_http_client(Duration::from_secs(15), None)?;

    let client = Client::builder()
        .homeserver_url(url.as_str())
        .http_client(http_client)
        .store_config(store_config)
        .sqlite_store(&sqlite_dir, passphrase)
        // Keep past encrypted room history private to existing members and avoid experimental
        // MSC4268 key-bundle uploads blocking invites from unverified devices.
        .with_enable_share_history_on_invite(false)
        .handle_refresh_tokens()
        .build()
        .await
        .map_err(|e| ChatError::Network(format_error_chain(&e)))?;

    Ok((client, media_cache_dir))
}

/// Builds a `reqwest::Client` backed by `rustls-webpki` and Mozilla's compiled-in root CA
/// bundle (`webpki-root-certs`). Avoids Android's `PKIXRevocationChecker` false-positive
/// revocation errors when cleartext HTTP CRL/OCSP fetches are blocked by `network_security_config`.
///
/// Transport security invariants:
/// - In release builds (`!cfg!(debug_assertions)`), enforces `https_only(true)`.
/// - Redirects are capped at 3 hops and never allow an `https://` origin to downgrade to `http://`.
pub(super) fn build_http_client(
    connect_timeout: Duration,
    request_timeout: Option<Duration>,
) -> ChatResult<matrix_sdk::reqwest::Client> {
    build_http_client_inner(connect_timeout, request_timeout, true)
}

/// Builds a hardened `reqwest::Client` that refuses all HTTP redirects (used for `OpenID` token
/// POST requests to `lk-jwt-service` so credentials are never redirected to another host/scheme).
pub(super) fn build_http_client_no_redirects(
    connect_timeout: Duration,
    request_timeout: Option<Duration>,
) -> ChatResult<matrix_sdk::reqwest::Client> {
    build_http_client_inner(connect_timeout, request_timeout, false)
}

fn build_http_client_inner(
    connect_timeout: Duration,
    request_timeout: Option<Duration>,
    allow_redirects: bool,
) -> ChatResult<matrix_sdk::reqwest::Client> {
    use matrix_sdk::reqwest::redirect::Policy;

    let root_certs: Vec<matrix_sdk::reqwest::Certificate> = webpki_root_certs::TLS_SERVER_ROOT_CERTS
        .iter()
        .filter_map(|der| matrix_sdk::reqwest::Certificate::from_der(der.as_ref()).ok())
        .collect();
    let redirect_policy = if allow_redirects {
        Policy::custom(|attempt| {
            if attempt.previous().len() >= 3 {
                return attempt.error("too many HTTP redirects");
            }
            if validate_remote_http_url(attempt.url()).is_err() {
                return attempt.error("refusing redirect to unsafe URL");
            }
            let target_scheme = attempt.url().scheme();
            let came_from_https = attempt.previous().iter().any(|u| u.scheme() == "https");
            if (!cfg!(debug_assertions) || came_from_https) && target_scheme != "https" {
                return attempt.error("refusing redirect to non-HTTPS URL");
            }
            attempt.follow()
        })
    } else {
        Policy::none()
    };

    let mut builder = matrix_sdk::reqwest::Client::builder()
        .connect_timeout(connect_timeout)
        .tls_certs_only(root_certs)
        .redirect(redirect_policy);
    if !cfg!(debug_assertions) {
        builder = builder.https_only(true);
    }
    if let Some(timeout) = request_timeout {
        builder = builder.timeout(timeout);
    }
    builder
        .build()
        .map_err(|e| ChatError::Network(format_error_chain(&e)))
}

/// Streams an HTTP response body into memory while enforcing a hard `max_bytes` ceiling so
/// untrusted discovery or RTC endpoints cannot exhaust client memory.
pub(super) async fn read_bounded_bytes(
    mut resp: matrix_sdk::reqwest::Response,
    max_bytes: usize,
) -> ChatResult<Vec<u8>> {
    if let Some(len) = resp.content_length()
        && len > max_bytes as u64
    {
        return Err(ChatError::Protocol(format!(
            "HTTP response too large ({len} bytes > {max_bytes} byte limit)"
        )));
    }
    let initial_cap = resp
        .content_length()
        .and_then(|l| usize::try_from(l).ok())
        .map_or(0, |l| l.min(max_bytes).min(64 * 1024));
    let mut buf = Vec::with_capacity(initial_cap);
    while let Some(chunk) = resp
        .chunk()
        .await
        .map_err(|e| ChatError::Network(format_error_chain(&e)))?
    {
        if buf.len().saturating_add(chunk.len()) > max_bytes {
            return Err(ChatError::Protocol(format!(
                "HTTP response exceeded {max_bytes} byte limit"
            )));
        }
        buf.extend_from_slice(&chunk);
    }
    Ok(buf)
}

fn format_error_chain(err: &dyn std::error::Error) -> String {
    let mut parts = vec![err.to_string()];
    let mut cur = err.source();
    while let Some(src) = cur {
        parts.push(src.to_string());
        cur = src.source();
    }
    parts.join(": ")
}

fn install_live_unread_trackers(
    client: &Client,
    active_room_id: Arc<Mutex<Option<(String, u64)>>>,
    live_unread_counts: Arc<Mutex<HashMap<String, u32>>>,
    unread_tx: Arc<watch::Sender<u64>>,
) {
    let own_uid = client.user_id().map(ToString::to_string);
    {
        let active = Arc::clone(&active_room_id);
        let counts = Arc::clone(&live_unread_counts);
        let tx = Arc::clone(&unread_tx);
        let own = own_uid.clone();
        client.add_event_handler(move |ev: OriginalSyncRoomMessageEvent, room: Room| {
            let active = Arc::clone(&active);
            let counts = Arc::clone(&counts);
            let tx = Arc::clone(&tx);
            let own = own.clone();
            async move {
                record_live_unread(
                    own.as_deref(),
                    ev.sender.as_str(),
                    u64::from(ev.origin_server_ts.get()),
                    room.room_id().as_str(),
                    &active,
                    &counts,
                    &tx,
                );
            }
        });
    }
    client.add_event_handler(move |ev: OriginalSyncStickerEvent, room: Room| {
        let active = Arc::clone(&active_room_id);
        let counts = Arc::clone(&live_unread_counts);
        let tx = Arc::clone(&unread_tx);
        let own = own_uid.clone();
        async move {
            record_live_unread(
                own.as_deref(),
                ev.sender.as_str(),
                u64::from(ev.origin_server_ts.get()),
                room.room_id().as_str(),
                &active,
                &counts,
                &tx,
            );
        }
    });
}

fn record_live_unread(
    own_uid: Option<&str>,
    sender: &str,
    ev_ms: u64,
    room_id: &str,
    active_room_id: &Mutex<Option<(String, u64)>>,
    live_unread_counts: &Mutex<HashMap<String, u32>>,
    unread_tx: &watch::Sender<u64>,
) {
    if own_uid == Some(sender) {
        return;
    }
    let now_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(u64::MAX));
    if now_ms.saturating_sub(ev_ms) > 300_000 {
        return;
    }
    let is_open = active_room_id
        .lock()
        .is_ok_and(|g| g.as_ref().is_some_and(|(rid, _)| rid == room_id));
    if !is_open {
        if let Ok(mut map) = live_unread_counts.lock() {
            *map.entry(room_id.to_string()).or_insert(0) += 1;
        }
        unread_tx.send_modify(|v| *v = v.wrapping_add(1));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn persisted_session_preserves_legacy_matrix_json_compatibility() {
        let legacy_json = r#"{
            "homeserver_url": "https://mishmi.sh/",
            "matrix_session": {
                "user_id": "@alice:mishmi.sh",
                "device_id": "DEV1",
                "access_token": "tok_abc",
                "refresh_token": null
            }
        }"#;
        let parsed: PersistedSession = serde_json::from_str(legacy_json).unwrap();
        assert_eq!(parsed.homeserver_url, "https://mishmi.sh/");
        assert!(parsed.matrix_session.is_some());
        assert!(parsed.oauth_session.is_none());

        let empty_json = r#"{"homeserver_url": "https://mishmi.sh/"}"#;
        let parsed_empty: PersistedSession = serde_json::from_str(empty_json).unwrap();
        assert!(parsed_empty.matrix_session.is_none());
        assert!(parsed_empty.oauth_session.is_none());
    }

    #[test]
    fn validate_remote_http_url_rejects_non_http_schemes_and_userinfo() {
        assert!(validate_http_url_str("https://auth.mishmi.sh/authorize").is_ok());
        assert!(validate_http_url_str("http://evil.example/authorize").is_err());
        assert!(validate_http_url_str("tel:1234").is_err());
        assert!(validate_http_url_str("mailto:a@b.com").is_err());
        assert!(validate_http_url_str("javascript:alert(1)").is_err());
        assert!(validate_http_url_str("intent://example.com#Intent;end").is_err());
        assert!(validate_http_url_str("https://user:pass@mishmi.sh").is_err());
        assert!(validate_http_url_str("").is_err());
        if cfg!(debug_assertions) {
            assert!(validate_http_url_str("http://127.0.0.1:8080/auth").is_ok());
            assert!(validate_http_url_str("http://localhost:8080/auth").is_ok());
        }
    }
}
