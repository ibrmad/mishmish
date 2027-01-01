use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use matrix_sdk::deserialized_responses::TimelineEventKind;
use matrix_sdk::notification_settings::{IsEncrypted, IsOneToOne, RoomNotificationMode};
use matrix_sdk::ruma::api::client::push::{PusherIds, PusherInit, PusherKind};
use matrix_sdk::ruma::events::room::message::{MessageType, OriginalSyncRoomMessageEvent, Relation};
use matrix_sdk::ruma::events::sticker::OriginalSyncStickerEvent;
use matrix_sdk::ruma::events::{AnySyncMessageLikeEvent, AnySyncTimelineEvent};
use matrix_sdk::ruma::push::{HttpPusherData, PredefinedOverrideRuleId, PushFormat, RuleKind};
use matrix_sdk::ruma::{EventId, RoomId, UserId};
use matrix_sdk::{Room, RoomState};
use matrix_sdk_ui::notification_client::{
    NotificationClient, NotificationClientTimeouts, NotificationEvent, NotificationItem,
    NotificationProcessSetup, NotificationStatus, RawNotificationEvent,
};
use tokio::task::JoinHandle;
use url::Url;

use crate::error::{ChatError, ChatResult};

use super::{LiveMatrixSession, build_http_client, normalize_homeserver_url, read_bounded_bytes};

const CALL_SIGNAL_EVENT_TYPE: &str = "dev.chat.call.signal";
const MAX_CALL_SIGNAL_AGE_MS: u64 = 60_000;
const MAX_CALL_ID_LEN: usize = 128;
const MAX_LIVE_NOTIFICATION_AGE_MS: u64 = 120_000;
const MAX_UP_DISCOVERY_BODY_BYTES: usize = 64 * 1024;
const DEFAULT_UNIFIEDPUSH_MATRIX_GATEWAY: &str =
    "https://matrix.gateway.unifiedpush.org/_matrix/push/v1/notify";

/// Kind of decrypted push notification.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PushNotificationKind {
    Message,
    Invite,
    VoiceCall,
    VideoCall,
    CallHangup,
}

/// Decrypted Matrix push notification payload ready for Android `MessagingStyle` or `CallStyle`.
#[derive(Debug, Clone)]
pub struct PushNotificationEvent {
    pub room_id: String,
    pub event_id: String,
    pub room_name: String,
    pub sender_id: String,
    pub sender_name: String,
    pub body: String,
    pub is_direct: bool,
    pub kind: PushNotificationKind,
    pub call_id: Option<String>,
    pub timestamp_ms: i64,
}

impl LiveMatrixSession {
    /// Registers an HTTP Matrix pusher (`event_id_only`) for `UnifiedPush` or a Matrix push gateway.
    ///
    /// Probes the endpoint origin for standard `UnifiedPush` Matrix gateway discovery
    /// (`GET <origin>/_matrix/push/v1/notify` returning `{"unifiedpush":{"gateway":"matrix"}}`)
    /// and registers with `append = true` so multiple devices coexist cleanly.
    pub async fn register_http_pusher(
        &self,
        push_key: &str,
        app_id: &str,
        endpoint_url: &str,
        device_display_name: &str,
    ) -> ChatResult<String> {
        let clean_key = push_key.trim();
        let clean_app_id = app_id.trim();
        if clean_key.is_empty() || clean_app_id.is_empty() {
            return Err(ChatError::InvalidAddress(
                "push_key and app_id must not be empty".to_string(),
            ));
        }

        let validated_endpoint = normalize_homeserver_url(endpoint_url)?;
        let gateway_url = discover_unifiedpush_gateway(&validated_endpoint).await;

        let mut http_data = HttpPusherData::new(gateway_url.clone());
        http_data.format = Some(PushFormat::EventIdOnly);

        let pusher_init = PusherInit {
            ids: PusherIds::new(clean_key.to_string(), clean_app_id.to_string()),
            kind: PusherKind::Http(http_data),
            app_display_name: "Mishmish".to_string(),
            device_display_name: if device_display_name.trim().is_empty() {
                "Mishmish Android".to_string()
            } else {
                device_display_name.trim().to_string()
            },
            profile_tag: None,
            lang: "en".to_string(),
        };

        self.client
            .pusher()
            .set(pusher_init.into(), true)
            .await
            .map_err(|e| ChatError::Network(format!("failed to register pusher: {e}")))?;

        Ok(gateway_url)
    }

    /// Removes a previously registered HTTP pusher (e.g. on sign-out or disabling notifications).
    pub async fn unregister_http_pusher(&self, push_key: &str, app_id: &str) -> ChatResult<()> {
        let clean_key = push_key.trim();
        let clean_app_id = app_id.trim();
        if clean_key.is_empty() || clean_app_id.is_empty() {
            return Ok(());
        }

        self.client
            .pusher()
            .delete(PusherIds::new(clean_key.to_string(), clean_app_id.to_string()))
            .await
            .map_err(|e| ChatError::Network(format!("failed to unregister pusher: {e}")))?;

        Ok(())
    }

    async fn get_or_init_notification_client(&self) -> ChatResult<&NotificationClient> {
        self.notification_client
            .get_or_try_init(|| async {
                let timeouts = NotificationClientTimeouts {
                    sync_poll_timeout: Duration::from_secs(4),
                    sync_network_timeout: Duration::from_secs(6),
                    decryption_deadline: Duration::from_secs(8),
                    encryption_sync_poll_timeout: Duration::from_secs(3),
                    encryption_sync_network_timeout: Duration::from_secs(4),
                };

                let client = NotificationClient::new(
                    self.client.clone(),
                    NotificationProcessSetup::SingleProcess {
                        sync_service: Arc::clone(&self.sync_service),
                    },
                )
                .await
                .map_err(|e| ChatError::Protocol(format!("notification client init failed: {e}")))?
                .with_timeouts(timeouts);

                Ok(client)
            })
            .await
    }

    /// Fetches and decrypts a single pushed Matrix `(room_id, event_id)` using a cached
    /// `matrix_sdk_ui::NotificationClient` in single-process mode so concurrent pushes
    /// serialize cleanly on the shared `notifications` sliding-sync connection.
    ///
    /// Returns `Ok(None)` when the event was filtered out (muted/self), redacted, stale,
    /// an unencrypted call signal, or not found.
    pub async fn resolve_push_notification(
        &self,
        room_id_str: &str,
        event_id_str: &str,
    ) -> ChatResult<Option<PushNotificationEvent>> {
        let room_id = RoomId::parse(room_id_str)
            .map_err(|e| ChatError::InvalidAddress(format!("invalid room id: {e}")))?;
        let event_id = EventId::parse(event_id_str)
            .map_err(|e| ChatError::InvalidAddress(format!("invalid event id: {e}")))?;

        let notif_client = self.get_or_init_notification_client().await?;

        let status = notif_client
            .get_notification(&room_id, &event_id)
            .await
            .map_err(|e| ChatError::Network(format!("notification fetch failed: {e}")))?;

        let now_ms = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(u64::MAX));

        match status {
            NotificationStatus::Event(item) => {
                // Skip notifications emitted by our own account
                if self.client.user_id() == Some(item.event.sender()) {
                    return Ok(None);
                }
                let Some(mapped) = map_notification_item(room_id_str, event_id_str, &item, now_ms)
                else {
                    return Ok(None);
                };

                // Fail closed for ALL call signals (rings and hangups): verify that THIS specific
                // event was actually decrypted from Megolm (not a plaintext injection).
                if matches!(
                    mapped.kind,
                    PushNotificationKind::VoiceCall
                        | PushNotificationKind::VideoCall
                        | PushNotificationKind::CallHangup
                ) {
                    let Some(room) = notif_client
                        .get_room(&room_id)
                        .or_else(|| self.client.get_room(&room_id))
                    else {
                        return Ok(None);
                    };
                    if room.state() != RoomState::Joined || !room.encryption_state().is_encrypted()
                    {
                        return Ok(None);
                    }
                    let Ok(timeline_ev) = room.event(&event_id, None).await else {
                        return Ok(None);
                    };
                    if !matches!(timeline_ev.kind, TimelineEventKind::Decrypted(_)) {
                        return Ok(None);
                    }
                }

                Ok(Some(mapped))
            }
            NotificationStatus::EventFilteredOut => {
                // Standard Matrix push rules have no rule matching custom `dev.chat.call.signal`
                // events after Megolm decryption (the server only pushed on `m.room.encrypted`).
                // Recover verified, decrypted call signals here while still honoring global/room
                // mute and ignored users, and failing closed on any plaintext or non-call event.
                self.resolve_filtered_call_signal(
                    notif_client,
                    &room_id,
                    &event_id,
                    room_id_str,
                    event_id_str,
                    now_ms,
                )
                .await
            }
            NotificationStatus::EventRedacted | NotificationStatus::EventNotFound => Ok(None),
        }
    }

    async fn resolve_filtered_call_signal(
        &self,
        notif_client: &NotificationClient,
        room_id: &RoomId,
        event_id: &EventId,
        room_id_str: &str,
        event_id_str: &str,
        now_ms: u64,
    ) -> ChatResult<Option<PushNotificationEvent>> {
        let Some(room) = notif_client
            .get_room(room_id)
            .or_else(|| self.client.get_room(room_id))
        else {
            return Ok(None);
        };
        if room.state() != RoomState::Joined || !room.encryption_state().is_encrypted() {
            return Ok(None);
        }
        let Ok(timeline_ev) = room.event(event_id, None).await else {
            return Ok(None);
        };
        // Fail closed: call signals MUST be decrypted from Megolm
        if !matches!(timeline_ev.kind, TimelineEventKind::Decrypted(_)) {
            return Ok(None);
        }

        let own_uid = self.client.user_id().map(matrix_sdk::ruma::UserId::as_str);
        let Some(parsed) =
            parse_decrypted_call_signal_event(timeline_ev.raw().json().get(), own_uid, now_ms)
        else {
            return Ok(None);
        };

        let Ok(sender_uid) = UserId::parse(&parsed.sender_id) else {
            return Ok(None);
        };
        // Use the room's client (freshly synced by NotificationClient on cold wake-ups)
        let room_client = room.client();
        if room_client.is_user_ignored(&sender_uid).await {
            return Ok(None);
        }
        let is_direct = room.is_direct().await.unwrap_or(false);

        let (kind, call_id, body) = match parsed.signal {
            CallSignalPush::Ring { call_id, is_video } => {
                if is_room_muted_for_calls(&room, is_direct).await {
                    return Ok(None);
                }
                let kind = if is_video {
                    PushNotificationKind::VideoCall
                } else {
                    PushNotificationKind::VoiceCall
                };
                let body = if is_video {
                    "Incoming video call".to_string()
                } else {
                    "Incoming voice call".to_string()
                };
                (kind, call_id, body)
            }
            CallSignalPush::Hangup { call_id } => {
                (PushNotificationKind::CallHangup, call_id, String::new())
            }
            CallSignalPush::Suppress => return Ok(None),
        };

        let member_display_name = room
            .get_member_no_sync(&sender_uid)
            .await
            .ok()
            .flatten()
            .and_then(|m| m.display_name().map(ToString::to_string));
        let sender_name = resolve_sender_name(member_display_name.as_deref(), &parsed.sender_id);
        let room_name = room
            .display_name()
            .await
            .ok()
            .map(|n| n.to_string())
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| sender_name.clone());

        Ok(Some(PushNotificationEvent {
            room_id: room_id_str.to_string(),
            event_id: event_id_str.to_string(),
            room_name,
            sender_id: parsed.sender_id,
            sender_name,
            body,
            is_direct,
            kind,
            call_id: Some(call_id),
            timestamp_ms: i64::try_from(parsed.origin_ts_ms).unwrap_or(0),
        }))
    }

    /// Subscribes to live decrypted incoming messages and stickers arriving over Sliding Sync so
    /// native notifications fire immediately even while the app is running without a `UnifiedPush`
    /// distributor (deduplicated by `event_id` on the client side).
    pub fn subscribe_incoming_notifications<F>(&self, on_notification: F) -> JoinHandle<()>
    where
        F: Fn(PushNotificationEvent) + Send + Sync + 'static,
    {
        let client = self.client.clone();
        let own_user_id = self.client.user_id().map(ToString::to_string);
        let callback = Arc::new(on_notification);

        let msg_handler = {
            let own_uid = own_user_id.clone();
            let cb = Arc::clone(&callback);
            client.add_event_handler(move |ev: OriginalSyncRoomMessageEvent, room: Room| {
                let own = own_uid.clone();
                let cb = Arc::clone(&cb);
                async move {
                    if own.as_deref() == Some(ev.sender.as_str()) {
                        return;
                    }
                    // Ignore message edits (`m.replace`) so editing a message does not re-notify
                    if matches!(ev.content.relates_to, Some(Relation::Replacement(_))) {
                        return;
                    }
                    let ev_ts_ms = u64::from(ev.origin_server_ts.get());
                    let now_ms = SystemTime::now()
                        .duration_since(UNIX_EPOCH)
                        .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(u64::MAX));
                    if now_ms > 0 && now_ms.saturating_sub(ev_ts_ms) > MAX_LIVE_NOTIFICATION_AGE_MS {
                        return;
                    }
                    let body = format_message_type_body(&ev.content.msgtype);
                    let notif = build_live_notification_event(
                        &room,
                        ev.event_id.as_str(),
                        ev.sender.as_str(),
                        body,
                        i64::try_from(ev_ts_ms).unwrap_or(0),
                    )
                    .await;
                    cb(notif);
                }
            })
        };

        let sticker_handler = {
            let own_uid = own_user_id;
            let cb = Arc::clone(&callback);
            client.add_event_handler(move |ev: OriginalSyncStickerEvent, room: Room| {
                let own = own_uid.clone();
                let cb = Arc::clone(&cb);
                async move {
                    if own.as_deref() == Some(ev.sender.as_str()) {
                        return;
                    }
                    // Ignore message edits (`m.replace`) so editing a message does not re-notify
                    if matches!(ev.content.relates_to, Some(Relation::Replacement(_))) {
                        return;
                    }
                    let ev_ts_ms = u64::from(ev.origin_server_ts.get());
                    let now_ms = SystemTime::now()
                        .duration_since(UNIX_EPOCH)
                        .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(u64::MAX));
                    if now_ms > 0 && now_ms.saturating_sub(ev_ts_ms) > MAX_LIVE_NOTIFICATION_AGE_MS {
                        return;
                    }
                    let notif = build_live_notification_event(
                        &room,
                        ev.event_id.as_str(),
                        ev.sender.as_str(),
                        "Sent a sticker".to_string(),
                        i64::try_from(ev_ts_ms).unwrap_or(0),
                    )
                    .await;
                    cb(notif);
                }
            })
        };

        // Construct guard before spawning so aborting before the first Tokio poll still cleans up
        let guard = NotificationHandlerGuard {
            client: self.client.clone(),
            handles: vec![msg_handler, sticker_handler],
        };
        self.rt_handle.spawn(async move {
            let _guard = guard;
            std::future::pending::<()>().await;
        })
    }
}

struct NotificationHandlerGuard {
    client: matrix_sdk::Client,
    handles: Vec<matrix_sdk::event_handler::EventHandlerHandle>,
}

impl Drop for NotificationHandlerGuard {
    fn drop(&mut self) {
        for h in self.handles.drain(..) {
            self.client.remove_event_handler(h);
        }
    }
}

async fn build_live_notification_event(
    room: &Room,
    event_id: &str,
    sender_id: &str,
    body: String,
    timestamp_ms: i64,
) -> PushNotificationEvent {
    let sender_display_name = matrix_sdk::ruma::UserId::parse(sender_id)
        .ok()
        .map(|uid| async move {
            room.get_member_no_sync(&uid)
                .await
                .ok()
                .flatten()
                .and_then(|m| m.display_name().map(ToString::to_string))
        });
    let resolved_member_name = match sender_display_name {
        Some(fut) => fut.await,
        None => None,
    };
    let sender_name = resolve_sender_name(resolved_member_name.as_deref(), sender_id);
    let room_name = room
        .display_name()
        .await
        .ok()
        .map(|n| n.to_string())
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| sender_name.clone());
    let is_direct = room.is_direct().await.unwrap_or(false);

    PushNotificationEvent {
        room_id: room.room_id().to_string(),
        event_id: event_id.to_string(),
        room_name,
        sender_id: sender_id.to_string(),
        sender_name,
        body,
        is_direct,
        kind: PushNotificationKind::Message,
        call_id: None,
        timestamp_ms,
    }
}

fn format_message_type_body(msgtype: &MessageType) -> String {
    match msgtype {
        MessageType::Text(t) => t.body.clone(),
        MessageType::Notice(n) => n.body.clone(),
        MessageType::Emote(e) => format!("* {}", e.body),
        MessageType::Image(_) => "Sent a photo".to_string(),
        MessageType::Video(_) => "Sent a video".to_string(),
        MessageType::Audio(_) => "Sent a voice message".to_string(),
        MessageType::File(f) => format!("Sent a file: {}", f.body),
        _ => "New message".to_string(),
    }
}

/// Derives the standard `UnifiedPush` Matrix Push Gateway URL candidate from an endpoint URL.
/// E.g., `https://ntfy.sh/upAbc123?up=1` -> `https://ntfy.sh/_matrix/push/v1/notify`.
fn unifiedpush_gateway_candidate(endpoint: &Url) -> Option<String> {
    let scheme = endpoint.scheme();
    let host = endpoint.host_str()?;
    let port_part = endpoint
        .port()
        .map_or_else(String::new, |p| format!(":{p}"));
    Some(format!("{scheme}://{host}{port_part}/_matrix/push/v1/notify"))
}

/// Probes `<origin>/_matrix/push/v1/notify` for `UnifiedPush` Matrix gateway discovery
/// (`{"unifiedpush": {"gateway": "matrix"}}`).
///
/// When the distributor's origin does not host a built-in Matrix Push Gateway (for example Sunup
/// backed by Mozilla Autopush `updates.push.services.mozilla.com`), falls back to the standard
/// `UnifiedPush` Matrix Push Gateway (`matrix.gateway.unifiedpush.org`) so `WebPush` endpoints
/// receive properly formatted `TTL` headers instead of raw Matrix JSON.
async fn discover_unifiedpush_gateway(endpoint: &Url) -> String {
    if endpoint.path().ends_with("/_matrix/push/v1/notify") {
        return endpoint.as_str().to_string();
    }

    let fallback = default_gateway_for_endpoint(endpoint);
    let Some(candidate) = unifiedpush_gateway_candidate(endpoint) else {
        return fallback;
    };

    let Ok(http) = build_http_client(Duration::from_secs(5), Some(Duration::from_secs(8))) else {
        return fallback;
    };

    if let Ok(resp) = http.get(&candidate).send().await
        && resp.status().is_success()
        && let Ok(bytes) = read_bounded_bytes(resp, MAX_UP_DISCOVERY_BODY_BYTES).await
        && let Ok(json) = serde_json::from_slice::<serde_json::Value>(&bytes)
        && json
            .get("unifiedpush")
            .and_then(|u| u.get("gateway"))
            .and_then(serde_json::Value::as_str)
            == Some("matrix")
    {
        return candidate;
    }

    fallback
}

fn default_gateway_for_endpoint(endpoint: &Url) -> String {
    if endpoint.path().ends_with("/_matrix/push/v1/notify") {
        endpoint.as_str().to_string()
    } else {
        DEFAULT_UNIFIEDPUSH_MATRIX_GATEWAY.to_string()
    }
}

fn resolve_sender_name(display_name: Option<&str>, sender_id: &str) -> String {
    display_name
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string)
        .or_else(|| {
            sender_id
                .trim()
                .trim_start_matches('@')
                .split(':')
                .next()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string)
        })
        .unwrap_or_else(|| "Someone".to_string())
}

fn map_notification_item(
    room_id: &str,
    event_id: &str,
    item: &NotificationItem,
    now_ms: u64,
) -> Option<PushNotificationEvent> {
    let sender_id = item.event.sender().to_string();
    let sender_name = resolve_sender_name(item.sender_display_name.as_deref(), &sender_id);
    let room_name = {
        let trimmed = item.room_computed_display_name.trim();
        if trimmed.is_empty() {
            sender_name.clone()
        } else {
            trimmed.to_string()
        }
    };

    let mut kind = PushNotificationKind::Message;
    let mut call_id = None;
    let mut timestamp_ms: i64 = 0;

    let body = match &item.event {
        NotificationEvent::Invite(_) => {
            kind = PushNotificationKind::Invite;
            "Invited you to chat".to_string()
        }
        NotificationEvent::Timeline(ev) => {
            let origin_ts_ms = u64::from(ev.origin_server_ts().get());
            timestamp_ms = i64::try_from(origin_ts_ms).unwrap_or(0);
            let raw_str = match &item.raw_event {
                RawNotificationEvent::Timeline(raw) => Some(raw.json().get()),
                RawNotificationEvent::Invite(_) => None,
            };
            extract_timeline_notification_body(
                ev,
                raw_str,
                item.is_room_encrypted == Some(true),
                origin_ts_ms,
                now_ms,
                &mut kind,
                &mut call_id,
            )?
        }
    };

    Some(PushNotificationEvent {
        room_id: room_id.to_string(),
        event_id: event_id.to_string(),
        room_name,
        sender_id,
        sender_name,
        body,
        is_direct: item.is_direct_message_room,
        kind,
        call_id,
        timestamp_ms,
    })
}

#[allow(clippy::too_many_arguments)]
fn extract_timeline_notification_body(
    ev: &AnySyncTimelineEvent,
    raw_json_str: Option<&str>,
    is_room_encrypted: bool,
    event_ts_ms: u64,
    now_ms: u64,
    kind: &mut PushNotificationKind,
    call_id: &mut Option<String>,
) -> Option<String> {
    if let AnySyncTimelineEvent::MessageLike(msg_like) = ev {
        match msg_like {
            AnySyncMessageLikeEvent::RoomMessage(room_msg) => {
                let orig = room_msg.as_original()?;
                return Some(format_message_type_body(&orig.content.msgtype));
            }
            AnySyncMessageLikeEvent::Sticker(_) => return Some("Sent a sticker".to_string()),
            AnySyncMessageLikeEvent::RoomEncrypted(_) => return Some("New message".to_string()),
            _ => {}
        }
    }

    // Handle custom encrypted call signaling (`dev.chat.call.signal`) explicitly so hangups,
    // stale rings, or unencrypted call signals never fall through to "New message".
    if let Some(raw_str) = raw_json_str
        && let Ok(raw_json) = serde_json::from_str::<serde_json::Value>(raw_str)
        && raw_json.get("type").and_then(serde_json::Value::as_str) == Some(CALL_SIGNAL_EVENT_TYPE)
    {
        return match classify_call_signal_push(&raw_json, is_room_encrypted, event_ts_ms, now_ms) {
            CallSignalPush::Ring {
                call_id: id,
                is_video,
            } => {
                *kind = if is_video {
                    PushNotificationKind::VideoCall
                } else {
                    PushNotificationKind::VoiceCall
                };
                *call_id = Some(id);
                Some(if is_video {
                    "Incoming video call".to_string()
                } else {
                    "Incoming voice call".to_string()
                })
            }
            CallSignalPush::Hangup { call_id: id } => {
                *kind = PushNotificationKind::CallHangup;
                *call_id = Some(id);
                Some(String::new())
            }
            CallSignalPush::Suppress => None,
        };
    }

    Some("New message".to_string())
}

#[derive(Debug, PartialEq, Eq)]
enum CallSignalPush {
    Ring {
        call_id: String,
        is_video: bool,
    },
    Hangup {
        call_id: String,
    },
    Suppress,
}

fn classify_call_signal_push(
    raw: &serde_json::Value,
    is_room_encrypted: bool,
    event_ts_ms: u64,
    now_ms: u64,
) -> CallSignalPush {
    if raw.get("type").and_then(serde_json::Value::as_str) != Some(CALL_SIGNAL_EVENT_TYPE) {
        return CallSignalPush::Suppress;
    }
    let Some(content) = raw.get("content") else {
        return CallSignalPush::Suppress;
    };
    let Some(sig_kind) = content.get("kind").and_then(serde_json::Value::as_str) else {
        return CallSignalPush::Suppress;
    };

    // Fail closed for ALL call signals (ring & hangup): require encrypted room & freshness <= 60s
    if !is_room_encrypted {
        return CallSignalPush::Suppress;
    }
    if now_ms > 0
        && (event_ts_ms == 0 || now_ms.saturating_sub(event_ts_ms) > MAX_CALL_SIGNAL_AGE_MS)
    {
        return CallSignalPush::Suppress;
    }
    let Some(call_id) = content
        .get("call_id")
        .and_then(serde_json::Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty() && s.len() <= MAX_CALL_ID_LEN)
    else {
        return CallSignalPush::Suppress;
    };

    match sig_kind {
        "ring" => {
            let is_video = content
                .get("is_video")
                .and_then(serde_json::Value::as_bool)
                .unwrap_or(false);
            CallSignalPush::Ring {
                call_id: call_id.to_string(),
                is_video,
            }
        }
        "hangup" => CallSignalPush::Hangup {
            call_id: call_id.to_string(),
        },
        _ => CallSignalPush::Suppress,
    }
}

async fn is_room_muted_for_calls(room: &Room, is_direct: bool) -> bool {
    let notif_settings = room.client().notification_settings().await;
    let master_muted = notif_settings
        .is_push_rule_enabled(
            RuleKind::Override,
            PredefinedOverrideRuleId::Master.as_str(),
        )
        .await
        .unwrap_or(false);
    if master_muted {
        return true;
    }
    let effective_mode = match notif_settings
        .get_user_defined_room_notification_mode(room.room_id())
        .await
        .or_else(|| room.cached_user_defined_notification_mode())
    {
        Some(mode) => mode,
        None => {
            notif_settings
                .get_default_room_notification_mode(IsEncrypted::Yes, IsOneToOne::from(is_direct))
                .await
        }
    };
    effective_mode == RoomNotificationMode::Mute
}

#[derive(Debug, PartialEq, Eq)]
struct ParsedCallSignalEvent {
    sender_id: String,
    origin_ts_ms: u64,
    signal: CallSignalPush,
}

fn parse_decrypted_call_signal_event(
    raw_json_str: &str,
    own_user_id: Option<&str>,
    now_ms: u64,
) -> Option<ParsedCallSignalEvent> {
    let raw_json: serde_json::Value = serde_json::from_str(raw_json_str).ok()?;
    if raw_json.get("type").and_then(serde_json::Value::as_str) != Some(CALL_SIGNAL_EVENT_TYPE) {
        return None;
    }
    let sender_id = raw_json
        .get("sender")
        .and_then(serde_json::Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())?;
    if own_user_id == Some(sender_id) {
        return None;
    }
    let origin_ts_ms = raw_json
        .get("origin_server_ts")
        .and_then(serde_json::Value::as_u64)
        .unwrap_or(0);
    let signal = classify_call_signal_push(&raw_json, true, origin_ts_ms, now_ms);
    if matches!(signal, CallSignalPush::Suppress) {
        return None;
    }
    Some(ParsedCallSignalEvent {
        sender_id: sender_id.to_string(),
        origin_ts_ms,
        signal,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn derives_standard_unifiedpush_matrix_gateway_from_endpoint() {
        let ep = Url::parse("https://ntfy.sh/upAbc123?up=1").ok();
        assert_eq!(
            ep.as_ref().and_then(unifiedpush_gateway_candidate),
            Some("https://ntfy.sh/_matrix/push/v1/notify".to_string())
        );

        let custom_port = Url::parse("https://push.mishmi.sh:8443/UP?token=abc").ok();
        assert_eq!(
            custom_port.as_ref().and_then(unifiedpush_gateway_candidate),
            Some("https://push.mishmi.sh:8443/_matrix/push/v1/notify".to_string())
        );

        // Sunup / Mozilla Autopush endpoints have no built-in Matrix gateway and must fall back
        // to the UnifiedPush Matrix Push Gateway rather than posting raw Matrix JSON to Mozilla.
        let sunup = Url::parse("https://updates.push.services.mozilla.com/wpush/v2/abc123").ok();
        assert_eq!(
            sunup.as_ref().map(default_gateway_for_endpoint),
            Some(DEFAULT_UNIFIEDPUSH_MATRIX_GATEWAY.to_string())
        );
    }

    #[test]
    fn classifies_call_signals_with_encryption_and_freshness_checks() {
        let now_ms = 1_700_000_100_000_u64;
        let ring = serde_json::json!({
            "type": "dev.chat.call.signal",
            "content": {
                "kind": "ring",
                "call_id": "call-42",
                "is_video": true
            }
        });

        assert_eq!(
            classify_call_signal_push(&ring, true, now_ms - 5_000, now_ms),
            CallSignalPush::Ring {
                call_id: "call-42".to_string(),
                is_video: true,
            }
        );

        // Unencrypted room must be suppressed (fail closed)
        assert_eq!(
            classify_call_signal_push(&ring, false, now_ms - 5_000, now_ms),
            CallSignalPush::Suppress
        );

        // Stale ring (> 60s) or missing timestamp (0) must be suppressed
        assert_eq!(
            classify_call_signal_push(&ring, true, now_ms - 65_000, now_ms),
            CallSignalPush::Suppress
        );
        assert_eq!(
            classify_call_signal_push(&ring, true, 0, now_ms),
            CallSignalPush::Suppress
        );

        // Hangup emits CallSignalPush::Hangup so Android cancels CallStyle notification
        let hangup = serde_json::json!({
            "type": "dev.chat.call.signal",
            "content": { "kind": "hangup", "call_id": "call-42" }
        });
        assert_eq!(
            classify_call_signal_push(&hangup, true, now_ms - 5_000, now_ms),
            CallSignalPush::Hangup {
                call_id: "call-42".to_string(),
            }
        );
        // Unencrypted or stale hangups must also be suppressed (fail closed)
        assert_eq!(
            classify_call_signal_push(&hangup, false, now_ms - 5_000, now_ms),
            CallSignalPush::Suppress
        );
        assert_eq!(
            classify_call_signal_push(&hangup, true, now_ms - 65_000, now_ms),
            CallSignalPush::Suppress
        );

        // Unknown signal kind must be suppressed, not rendered as a text message
        let unknown = serde_json::json!({
            "type": "dev.chat.call.signal",
            "content": { "kind": "unknown", "call_id": "call-42" }
        });
        assert_eq!(
            classify_call_signal_push(&unknown, true, now_ms - 5_000, now_ms),
            CallSignalPush::Suppress
        );
    }

    #[test]
    fn parses_filtered_decrypted_call_signal_events_and_rejects_self_and_non_calls() {
        let now_ms = 1_700_000_100_000_u64;
        let ring_json = serde_json::json!({
            "type": "dev.chat.call.signal",
            "sender": "@alice:mishmi.sh",
            "origin_server_ts": now_ms - 2_000,
            "content": {
                "kind": "ring",
                "call_id": "call-99",
                "is_video": false
            }
        })
        .to_string();

        assert_eq!(
            parse_decrypted_call_signal_event(&ring_json, Some("@bob:mishmi.sh"), now_ms),
            Some(ParsedCallSignalEvent {
                sender_id: "@alice:mishmi.sh".to_string(),
                origin_ts_ms: now_ms - 2_000,
                signal: CallSignalPush::Ring {
                    call_id: "call-99".to_string(),
                    is_video: false,
                },
            })
        );

        // Self-sent rings must be ignored
        assert_eq!(
            parse_decrypted_call_signal_event(&ring_json, Some("@alice:mishmi.sh"), now_ms),
            None
        );

        // Regular messages filtered out by push rules must never be recovered here
        let msg_json = serde_json::json!({
            "type": "m.room.message",
            "sender": "@alice:mishmi.sh",
            "origin_server_ts": now_ms - 1_000,
            "content": { "msgtype": "m.text", "body": "hello" }
        })
        .to_string();
        assert_eq!(
            parse_decrypted_call_signal_event(&msg_json, Some("@bob:mishmi.sh"), now_ms),
            None
        );
    }

    #[test]
    fn sanitizes_blank_sender_display_names() {
        assert_eq!(
            resolve_sender_name(Some("Alice"), "@alice:mishmi.sh"),
            "Alice"
        );
        assert_eq!(
            resolve_sender_name(Some("   "), "@alice:mishmi.sh"),
            "alice"
        );
        assert_eq!(resolve_sender_name(Some(""), ""), "Someone");
        assert_eq!(resolve_sender_name(None, "@:mishmi.sh"), "Someone");
    }
}
