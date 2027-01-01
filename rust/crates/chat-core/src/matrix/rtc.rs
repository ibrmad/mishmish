use std::collections::HashSet;
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use matrix_sdk::deserialized_responses::EncryptionInfo;
use matrix_sdk::ruma::api::client::account::request_openid_token::v3::Request as OpenIdTokenRequest;
use matrix_sdk::ruma::events::call::member::{
    ActiveFocus, ActiveLivekitFocus, Application, CallApplicationContent, CallMemberEventContent,
    CallMemberStateKey, CallScope, Focus, LivekitFocus,
};
use matrix_sdk::ruma::events::room::member::MembershipState;
use matrix_sdk::ruma::events::rtc::notification::CallIntent;
use matrix_sdk::ruma::events::{AnySyncTimelineEvent, AnyToDeviceEvent, AnyToDeviceEventContent};
use matrix_sdk::ruma::serde::Raw;
use matrix_sdk::ruma::RoomId;
use matrix_sdk::{Room, RoomMemberships, RoomState};
use matrix_sdk_base::crypto::CollectStrategy;
use serde::{Deserialize, Serialize};
use tokio::task::JoinHandle;

use crate::error::{ChatError, ChatResult};

use super::{LiveMatrixSession, MAX_JSON_RESPONSE_BYTES, normalize_homeserver_url, read_bounded_bytes};

const MAX_JWT_ERROR_BODY_BYTES: usize = 4 * 1024;

/// Real `LiveKit` SFU credentials fetched via `MatrixRTC` (`/v1/rtc/transports` + `lk-jwt-service`).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveKitJoinInfo {
    pub livekit_url: String,
    pub jwt_token: String,
    pub room_id: String,
    pub participant_id: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum CallSignalKind {
    Ring,
    Hangup,
}

/// Decrypted incoming Matrix call signaling event (`dev.chat.call.signal`) delivered over E2EE Megolm.
/// Never carries `SFrame` key material (keys are distributed strictly via Olm to-device events).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CallSignalEvent {
    pub call_id: String,
    pub room_id: String,
    pub room_name: String,
    pub caller_id: String,
    pub caller_name: String,
    pub is_video: bool,
    pub is_direct: bool,
    pub kind: CallSignalKind,
}

/// Ephemeral per-participant `SFrame` media key delivered exclusively via Olm-encrypted to-device
/// events (`sh.mishmi.call.sframe_key`), never persisted to room timeline history.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CallKeyEvent {
    pub room_id: String,
    pub call_id: String,
    pub sender_id: String,
    pub participant_id: String,
    pub key_index: u32,
    pub key_generation: u64,
    pub key_base64: String,
}

impl std::fmt::Debug for CallKeyEvent {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("CallKeyEvent")
            .field("room_id", &self.room_id)
            .field("call_id", &self.call_id)
            .field("sender_id", &self.sender_id)
            .field("participant_id", &self.participant_id)
            .field("key_index", &self.key_index)
            .field("key_generation", &self.key_generation)
            .field("key_base64", &"[REDACTED]")
            .finish()
    }
}

const CALL_SIGNAL_EVENT_TYPE: &str = "dev.chat.call.signal";
const CALL_SFRAME_KEY_EVENT_TYPE: &str = "sh.mishmi.call.sframe_key";
const MAX_CALL_SIGNAL_AGE_MS: u64 = 60_000;
const CALL_MEMBERSHIP_EXPIRY_SECS: u64 = 3_600; // 1 hour auto-expiry prevents zombie active-call banners
const MAX_SFRAME_KEY_RING_SIZE: u32 = 16;
const SFRAME_KEY_BYTES_LEN: usize = 32;
const MAX_CALL_ID_LEN: usize = 128;

impl LiveMatrixSession {
    async fn discover_livekit_service_url(&self) -> ChatResult<String> {
        let transports = self
            .client
            .discover_rtc_transports()
            .await
            .map_err(|e| ChatError::Network(e.to_string()))?
            .unwrap_or_default();

        transports
            .into_iter()
            .find_map(|t| {
                let val = serde_json::to_value(&t).ok()?;
                if val.get("type")?.as_str()? == "livekit" {
                    val.get("livekit_service_url")?
                        .as_str()
                        .map(ToString::to_string)
                } else {
                    None
                }
            })
            .ok_or_else(|| {
                ChatError::Protocol(
                    "homeserver advertises no LiveKit MatrixRTC transport".to_string(),
                )
            })
    }

    /// Discovers `MatrixRTC` `LiveKit` focus (`/_matrix/client/v1/rtc/transports`), requests a Matrix `OpenID`
    /// token, and exchanges it with `lk-jwt-service` (`/sfu/get`) for real `LiveKit` SFU credentials.
    pub async fn fetch_livekit_join_info(&self, room_id_str: &str) -> ChatResult<LiveKitJoinInfo> {
        let room = self.get_joined_room(room_id_str)?;
        if !room.encryption_state().is_encrypted() {
            return Err(ChatError::Protocol(
                "refusing to fetch call credentials for an unencrypted room".to_string(),
            ));
        }

        let service_url = self.discover_livekit_service_url().await?;

        let user_id = self
            .client
            .user_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_owned();
        let device_id = self
            .client
            .device_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_string();

        let openid = self
            .client
            .send(OpenIdTokenRequest::new(user_id.clone()))
            .await
            .map_err(|e| ChatError::Protocol(format!("OpenID token request failed: {e}")))?;

        let validated_service = normalize_homeserver_url(&service_url)?;
        let jwt_endpoint = format!("{}/sfu/get", validated_service.as_str().trim_end_matches('/'));
        if !cfg!(debug_assertions) && !jwt_endpoint.starts_with("https://") {
            return Err(ChatError::Protocol(
                "MatrixRTC LiveKit JWT endpoint must use https:// in release builds".to_string(),
            ));
        }
        let payload = serde_json::json!({
            "room": room_id_str,
            "device_id": device_id,
            "openid_token": {
                "access_token": openid.access_token,
                "token_type": "Bearer",
                "matrix_server_name": openid.matrix_server_name.as_str(),
                "expires_in": openid.expires_in.as_secs(),
            }
        });

        let body_bytes = serde_json::to_vec(&payload)
            .map_err(|e| ChatError::Protocol(format!("failed to encode OpenID payload: {e}")))?;

        let http_resp = self
            .http_client
            .post(&jwt_endpoint)
            .header("Content-Type", "application/json")
            .body(body_bytes)
            .send()
            .await
            .map_err(|e| ChatError::Network(format!("lk-jwt-service request failed: {e}")))?;

        if !http_resp.status().is_success() {
            let status = http_resp.status();
            let body = read_bounded_bytes(http_resp, MAX_JWT_ERROR_BODY_BYTES)
                .await
                .map(|b| String::from_utf8_lossy(&b).into_owned())
                .unwrap_or_default();
            return Err(ChatError::Protocol(format!(
                "lk-jwt-service returned {status}: {body}"
            )));
        }

        let resp_bytes = read_bounded_bytes(http_resp, MAX_JSON_RESPONSE_BYTES).await?;
        let json: serde_json::Value = serde_json::from_slice(&resp_bytes)
            .map_err(|e| ChatError::Protocol(format!("invalid lk-jwt-service JSON: {e}")))?;

        let livekit_url = json
            .get("url")
            .and_then(|v| v.as_str())
            .ok_or_else(|| ChatError::Protocol("missing url in lk-jwt-service response".to_string()))?
            .to_string();
        validate_livekit_ws_url(&livekit_url)?;
        let jwt_token = json
            .get("jwt")
            .and_then(|v| v.as_str())
            .ok_or_else(|| ChatError::Protocol("missing jwt in lk-jwt-service response".to_string()))?
            .to_string();
        let participant_id = extract_jwt_subject(&jwt_token)
            .unwrap_or_else(|| format!("{user_id}:{device_id}"));

        Ok(LiveKitJoinInfo {
            livekit_url,
            jwt_token,
            room_id: room_id_str.to_string(),
            participant_id,
        })
    }

    /// Sends an E2EE-encrypted call ring signal to room members without writing any media key
    /// material to room timeline history. Refuses to ring unencrypted rooms.
    pub async fn send_call_ring(
        &self,
        room_id_str: &str,
        call_id: &str,
        is_video: bool,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        if !room.encryption_state().is_encrypted() {
            return Err(ChatError::Protocol(
                "refusing to start an encrypted call in an unencrypted room".to_string(),
            ));
        }
        let clean_call_id = call_id.trim();
        if clean_call_id.is_empty() || clean_call_id.len() > MAX_CALL_ID_LEN {
            return Err(ChatError::InvalidAddress("invalid call_id".to_string()));
        }
        let payload = serde_json::json!({
            "kind": "ring",
            "call_id": clean_call_id,
            "is_video": is_video,
        });
        room.send_raw(CALL_SIGNAL_EVENT_TYPE, payload)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to send call ring: {e}")))?;
        Ok(())
    }

    /// Sends an E2EE-encrypted call hangup/cancel signal so ringing peers stop ringing immediately.
    pub async fn send_call_hangup(&self, room_id_str: &str, call_id: &str) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        if !room.encryption_state().is_encrypted() {
            return Err(ChatError::Protocol(
                "refusing to send call hangup in an unencrypted room".to_string(),
            ));
        }
        let payload = serde_json::json!({
            "kind": "hangup",
            "call_id": call_id,
        });
        room.send_raw(CALL_SIGNAL_EVENT_TYPE, payload)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to send call hangup: {e}")))?;
        Ok(())
    }

    /// Publishes standard `MatrixRTC` (`MSC3401`/`MSC4143`) `m.call.member` room state for this
    /// device so room lists and timelines show live active call presence (`"N in call now"`).
    /// Expires automatically after 1 hour if the device disconnects abruptly without leaving.
    pub async fn join_call_membership(
        &self,
        room_id_str: &str,
        call_id: &str,
        is_video: bool,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        if room.state() != RoomState::Joined || !room.encryption_state().is_encrypted() {
            return Err(ChatError::Protocol(
                "refusing to publish call membership for an unencrypted or non-joined room"
                    .to_string(),
            ));
        }
        let clean_call_id = call_id.trim();
        if clean_call_id.is_empty() || clean_call_id.len() > MAX_CALL_ID_LEN {
            return Err(ChatError::InvalidAddress("invalid call_id".to_string()));
        }
        let own_user_id = self
            .client
            .user_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_owned();
        let own_device_id = self
            .client
            .device_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_owned();

        let raw_service_url = self.discover_livekit_service_url().await?;
        let service_url = super::normalize_homeserver_url(&raw_service_url)?;
        let state_key = build_call_member_state_key(own_user_id, own_device_id.as_str());
        let app_content = CallApplicationContent::new_with_intent(
            clean_call_id.to_string(),
            CallScope::Room,
            if is_video {
                CallIntent::Video
            } else {
                CallIntent::Audio
            },
        );
        let content = CallMemberEventContent::new(
            Application::Call(app_content),
            own_device_id,
            ActiveFocus::Livekit(ActiveLivekitFocus::new()),
            vec![Focus::Livekit(LivekitFocus::new(service_url.to_string()))],
            None,
            Some(Duration::from_secs(CALL_MEMBERSHIP_EXPIRY_SECS)),
        );
        room.send_state_event_for_key(&state_key, content)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to publish call membership: {e}")))?;
        Ok(())
    }

    /// Clears this device's `m.call.member` room state on call end or room switch.
    pub async fn leave_call_membership(&self, room_id_str: &str) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        if room.state() != RoomState::Joined || !room.encryption_state().is_encrypted() {
            return Ok(());
        }
        let own_user_id = self
            .client
            .user_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_owned();
        let own_device_id = self
            .client
            .device_id()
            .ok_or(ChatError::NotAuthenticated)?;
        let state_key = build_call_member_state_key(own_user_id, own_device_id.as_str());
        room.send_state_event_for_key(&state_key, CallMemberEventContent::new_empty(None))
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to clear call membership: {e}")))?;
        Ok(())
    }

    /// Distributes this participant's ephemeral `SFrame` key exclusively over Olm-encrypted
    /// to-device events (`sh.mishmi.call.sframe_key`) to joined room members' devices.
    ///
    /// When `target_participant_ids` is `Some` and non-empty (for example when sharing with a
    /// newly connected peer or rotating keys after another participant leaves), only matching
    /// joined members (and specific `:DEVICE_ID` devices when present) receive the key.
    #[allow(clippy::too_many_arguments)]
    pub async fn distribute_call_key(
        &self,
        room_id_str: &str,
        call_id: &str,
        participant_id: &str,
        key_index: u32,
        key_generation: u64,
        key_base64: &str,
        target_participant_ids: Option<&[String]>,
    ) -> ChatResult<u32> {
        let room = self.get_joined_room(room_id_str)?;
        if !room.encryption_state().is_encrypted() {
            return Err(ChatError::Protocol(
                "refusing to distribute SFrame key for an unencrypted room".to_string(),
            ));
        }
        let clean_call_id = call_id.trim();
        let clean_participant_id = participant_id.trim();
        let clean_key = key_base64.trim();
        if clean_call_id.is_empty() || clean_call_id.len() > MAX_CALL_ID_LEN {
            return Err(ChatError::InvalidAddress("invalid call_id".to_string()));
        }
        if key_index >= MAX_SFRAME_KEY_RING_SIZE {
            return Err(ChatError::InvalidAddress(
                "key_index exceeds SFrame key ring size".to_string(),
            ));
        }
        if key_generation > i64::MAX as u64 {
            return Err(ChatError::InvalidAddress(
                "key_generation out of signed 64-bit range".to_string(),
            ));
        }
        validate_sframe_key_base64(clean_key)?;

        let own_user_id = self.client.user_id().ok_or(ChatError::NotAuthenticated)?;
        let own_device_id = self.client.device_id().ok_or(ChatError::NotAuthenticated)?;
        if !is_participant_bound_to_sender(
            clean_participant_id,
            own_user_id.as_str(),
            Some(own_device_id.as_str()),
        ) {
            return Err(ChatError::Protocol(
                "participant_id does not match current Matrix user/device".to_string(),
            ));
        }

        let recipient_devices = self
            .collect_call_key_recipient_devices(
                &room,
                own_user_id,
                own_device_id,
                target_participant_ids.filter(|list| !list.is_empty()),
            )
            .await?;

        if recipient_devices.is_empty() {
            return Ok(0);
        }

        let content_json = serde_json::json!({
            "room_id": room_id_str,
            "call_id": clean_call_id,
            "participant_id": clean_participant_id,
            "key_index": key_index,
            "key_generation": key_generation,
            "key": clean_key,
        });
        let raw_content: Raw<AnyToDeviceEventContent> =
            Raw::from_json(serde_json::value::to_raw_value(&content_json).map_err(|e| {
                ChatError::Protocol(format!("failed to encode SFrame key payload: {e}"))
            })?);

        let device_refs: Vec<_> = recipient_devices.iter().collect();
        let total = device_refs.len();
        let failures = self
            .client
            .encryption()
            .encrypt_and_send_raw_to_device(
                device_refs,
                CALL_SFRAME_KEY_EVENT_TYPE,
                raw_content,
                CollectStrategy::AllDevices,
            )
            .await
            .map_err(|e| ChatError::Network(format!("failed to send SFrame key to-device: {e}")))?;

        let delivered = total.saturating_sub(failures.len());
        if total > 0 && delivered == 0 {
            return Err(ChatError::Network(
                "failed to deliver SFrame key to any recipient device".to_string(),
            ));
        }
        Ok(u32::try_from(delivered).unwrap_or(u32::MAX))
    }

    async fn collect_call_key_recipient_devices(
        &self,
        room: &Room,
        own_user_id: &matrix_sdk::ruma::UserId,
        own_device_id: &matrix_sdk::ruma::DeviceId,
        targets: Option<&[String]>,
    ) -> ChatResult<Vec<matrix_sdk::encryption::identities::Device>> {
        let members = room
            .members(RoomMemberships::JOIN)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to load room members: {e}")))?;

        let encryption = self.client.encryption();
        let mut recipient_devices = Vec::new();
        for member in members {
            let member_uid = member.user_id();
            let mut allow_all_member_devices = targets.is_none();
            let mut target_device_ids: HashSet<&str> = HashSet::new();
            if let Some(target_list) = targets {
                for target in target_list {
                    match extract_target_device_for_member(target.trim(), member_uid.as_str()) {
                        Some(MemberDeviceTarget::AllDevices) => allow_all_member_devices = true,
                        Some(MemberDeviceTarget::SpecificDevice(dev_id)) => {
                            target_device_ids.insert(dev_id);
                        }
                        None => {}
                    }
                }
                if !allow_all_member_devices && target_device_ids.is_empty() {
                    continue;
                }
            }

            let mut user_devices = encryption
                .get_user_devices(member_uid)
                .await
                .map_err(|e| ChatError::Protocol(format!("failed to load devices: {e}")))?;
            let mut collected: Vec<_> = user_devices.devices().collect();
            let missing_requested_device = !target_device_ids.is_empty()
                && target_device_ids
                    .iter()
                    .any(|req_dev| !collected.iter().any(|d| d.device_id().as_str() == *req_dev));
            if collected.is_empty() || missing_requested_device {
                let _ = encryption.request_user_identity(member_uid).await;
                if let Ok(refreshed) = encryption.get_user_devices(member_uid).await {
                    user_devices = refreshed;
                    collected = user_devices.devices().collect();
                }
            }
            for device in collected {
                if device.user_id() == own_user_id && device.device_id() == own_device_id {
                    continue;
                }
                if !allow_all_member_devices
                    && !target_device_ids.contains(device.device_id().as_str())
                {
                    continue;
                }
                recipient_devices.push(device);
            }
        }
        Ok(recipient_devices)
    }

    /// Subscribes to incoming Olm-encrypted per-participant `SFrame` keys (`sh.mishmi.call.sframe_key`).
    ///
    /// Fail-closed verification:
    /// - Rejects any plaintext (unencrypted) to-device event (`encryption_info.is_none()`).
    /// - Requires `room_id` to be a joined, encrypted room and `sender` to be a joined member.
    /// - Verifies `participant_id` is cryptographically bound to the Olm-authenticated `sender`
    ///   (and `sender_device` when suffixed) so peers cannot spoof another participant's key.
    pub fn subscribe_call_keys<F>(&self, on_key: F) -> JoinHandle<()>
    where
        F: Fn(CallKeyEvent) + Send + Sync + 'static,
    {
        let client = self.client.clone();
        let own_user_id = self.client.user_id().map(ToString::to_string);
        let own_device_id = self.client.device_id().map(ToString::to_string);
        let callback = Arc::new(on_key);

        let handler = self.client.add_event_handler(
            move |raw: Raw<AnyToDeviceEvent>, encryption_info: Option<EncryptionInfo>| {
                let client_ref = client.clone();
                let own_uid = own_user_id.clone();
                let own_dev = own_device_id.clone();
                let cb = Arc::clone(&callback);
                async move {
                    // Fail closed: never accept unencrypted to-device SFrame keys
                    let Some(enc_info) = encryption_info else {
                        return;
                    };
                    if own_uid.as_deref() == Some(enc_info.sender.as_str())
                        && own_dev.as_deref()
                            == enc_info.sender_device.as_ref().map(|d| d.as_str())
                    {
                        return;
                    }
                    let Ok(val) = serde_json::from_str::<serde_json::Value>(raw.json().get())
                    else {
                        return;
                    };
                    let Some(event) = parse_verified_call_key_payload(
                        &val,
                        enc_info.sender.as_str(),
                        enc_info.sender_device.as_ref().map(|d| d.as_str()),
                    ) else {
                        return;
                    };
                    let Ok(room_id) = RoomId::parse(&event.room_id) else {
                        return;
                    };
                    let Some(room) = client_ref.get_room(&room_id) else {
                        return;
                    };
                    if room.state() != RoomState::Joined || !room.encryption_state().is_encrypted()
                    {
                        return;
                    }
                    // Prefer local membership cache so to-device processing does not stall on /members
                    let cached_member = room.get_member_no_sync(&enc_info.sender).await.ok().flatten();
                    let member = match cached_member {
                        Some(m) => m,
                        None => match room.get_member(&enc_info.sender).await {
                            Ok(Some(m)) => m,
                            _ => return,
                        },
                    };
                    if *member.membership() != MembershipState::Join {
                        return;
                    }
                    cb(event);
                }
            },
        );

        let guard = CallHandlerGuard {
            client: self.client.clone(),
            handle: Some(handler),
        };
        self.rt_handle.spawn(async move {
            let _guard = guard;
            std::future::pending::<()>().await;
        })
    }

    /// Subscribes to live incoming decrypted Matrix call signals (`Ring` / `Hangup`) across all rooms.
    /// Automatically ignores our own events, unencrypted room rings, and stale events older than 60s.
    pub fn subscribe_call_signals<F>(&self, on_signal: F) -> JoinHandle<()>
    where
        F: Fn(CallSignalEvent) + Send + Sync + 'static,
    {
        let client = self.client.clone();
        let own_user_id = self.client.user_id().map(ToString::to_string);
        let callback = Arc::new(on_signal);

        let handler = client.add_event_handler(
            move |raw: Raw<AnySyncTimelineEvent>,
                  room: Room,
                  encryption_info: Option<EncryptionInfo>| {
                let own_uid = own_user_id.clone();
                let cb = Arc::clone(&callback);
                async move {
                    // Fail closed: require both encrypted room state and decrypted Megolm event
                    if encryption_info.is_none() || !room.encryption_state().is_encrypted() {
                        return;
                    }
                    let Ok(val) = serde_json::from_str::<serde_json::Value>(raw.json().get()) else {
                        return;
                    };
                    if val.get("type").and_then(|v| v.as_str()) != Some(CALL_SIGNAL_EVENT_TYPE) {
                        return;
                    }
                    let Some(sender) = val.get("sender").and_then(|v| v.as_str()) else {
                        return;
                    };
                    if own_uid.as_deref() == Some(sender) {
                        return;
                    }

                    // Ignore stale historical call events on cold start / backfill
                    let event_ts_ms = val
                        .get("origin_server_ts")
                        .and_then(serde_json::Value::as_u64)
                        .unwrap_or(0);
                    let now_ms = SystemTime::now()
                        .duration_since(UNIX_EPOCH)
                        .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(u64::MAX));
                    if event_ts_ms > 0
                        && now_ms.saturating_sub(event_ts_ms) > MAX_CALL_SIGNAL_AGE_MS
                    {
                        return;
                    }

                    let Some(content) = val.get("content") else {
                        return;
                    };
                    let kind = match content.get("kind").and_then(|v| v.as_str()) {
                        Some("ring") => CallSignalKind::Ring,
                        Some("hangup") => CallSignalKind::Hangup,
                        _ => return,
                    };
                    let Some(call_id) = content
                        .get("call_id")
                        .and_then(|v| v.as_str())
                        .map(str::trim)
                        .filter(|s| !s.is_empty() && s.len() <= MAX_CALL_ID_LEN)
                    else {
                        return;
                    };
                    let is_video = content
                        .get("is_video")
                        .and_then(serde_json::Value::as_bool)
                        .unwrap_or(false);

                    let room_name = room
                        .display_name()
                        .await
                        .map_or_else(|_| room.room_id().to_string(), |n| n.to_string());
                    let is_direct = room.is_direct().await.unwrap_or(false);
                    let caller_name = sender
                        .strip_prefix('@')
                        .and_then(|s| s.split(':').next())
                        .unwrap_or(sender)
                        .to_string();

                    cb(CallSignalEvent {
                        call_id: call_id.to_string(),
                        room_id: room.room_id().to_string(),
                        room_name,
                        caller_id: sender.to_string(),
                        caller_name,
                        is_video,
                        is_direct,
                        kind,
                    });
                }
            },
        );

        let guard = CallHandlerGuard {
            client: self.client.clone(),
            handle: Some(handler),
        };
        self.rt_handle.spawn(async move {
            let _guard = guard;
            std::future::pending::<()>().await;
        })
    }
}

fn build_call_member_state_key(
    user_id: matrix_sdk::ruma::OwnedUserId,
    device_id: &str,
) -> CallMemberStateKey {
    // Prefix with `_` per MSC3401/MSC4143 so state_key (`_@user:server_DEVICE_m.call`) satisfies
    // Matrix room auth rules forbidding non-member state_keys starting with `@` != sender.
    CallMemberStateKey::new(user_id, Some(format!("{device_id}_m.call")), true)
}

struct CallHandlerGuard {
    client: matrix_sdk::Client,
    handle: Option<matrix_sdk::event_handler::EventHandlerHandle>,
}

impl Drop for CallHandlerGuard {
    fn drop(&mut self) {
        if let Some(h) = self.handle.take() {
            self.client.remove_event_handler(h);
        }
    }
}

fn parse_verified_call_key_payload(
    raw: &serde_json::Value,
    authenticated_sender: &str,
    authenticated_device: Option<&str>,
) -> Option<CallKeyEvent> {
    if raw.get("type").and_then(serde_json::Value::as_str) != Some(CALL_SFRAME_KEY_EVENT_TYPE) {
        return None;
    }
    if let Some(json_sender) = raw.get("sender").and_then(serde_json::Value::as_str)
        && json_sender != authenticated_sender
    {
        return None;
    }
    let content = raw.get("content")?;
    let room_id = content
        .get("room_id")
        .and_then(serde_json::Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())?;
    let call_id = content
        .get("call_id")
        .and_then(serde_json::Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty() && s.len() <= MAX_CALL_ID_LEN)?;
    let participant_id = content
        .get("participant_id")
        .and_then(serde_json::Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())?;
    if !is_participant_bound_to_sender(participant_id, authenticated_sender, authenticated_device) {
        return None;
    }
    let key_index = u32::try_from(content.get("key_index")?.as_u64()?).ok()?;
    if key_index >= MAX_SFRAME_KEY_RING_SIZE {
        return None;
    }
    let key_generation = content
        .get("key_generation")
        .and_then(serde_json::Value::as_u64)
        .unwrap_or(0);
    if key_generation > i64::MAX as u64 {
        return None;
    }
    let key_base64 = content
        .get("key")
        .and_then(serde_json::Value::as_str)
        .map(str::trim)?;
    validate_sframe_key_base64(key_base64).ok()?;

    Some(CallKeyEvent {
        room_id: room_id.to_string(),
        call_id: call_id.to_string(),
        sender_id: authenticated_sender.to_string(),
        participant_id: participant_id.to_string(),
        key_index,
        key_generation,
        key_base64: key_base64.to_string(),
    })
}

/// Ensures a `LiveKit` `participant_id` belongs to the authenticated Matrix `sender_id`
/// (`@user:domain` or `@user:domain:DEVICE_ID`). When a `:DEVICE_ID` suffix is present and the
/// Olm-authenticated `sender_device` is known, they must match identically.
fn is_participant_bound_to_sender(
    participant_id: &str,
    sender_id: &str,
    sender_device: Option<&str>,
) -> bool {
    if participant_id == sender_id {
        return true;
    }
    let Some(rest) = participant_id.strip_prefix(sender_id) else {
        return false;
    };
    let Some(device_suffix) = rest.strip_prefix(':') else {
        return false;
    };
    if device_suffix.is_empty() {
        return false;
    }
    match sender_device {
        Some(expected_device) => device_suffix == expected_device,
        None => false,
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum MemberDeviceTarget<'a> {
    AllDevices,
    SpecificDevice(&'a str),
}

/// Matches a `LiveKit` participant identity (or bare Matrix user ID) against an authoritative
/// joined `member_uid` (`@user:domain` or `@user:domain:port`).
fn extract_target_device_for_member<'a>(
    target: &'a str,
    member_uid: &str,
) -> Option<MemberDeviceTarget<'a>> {
    if target == member_uid {
        return Some(MemberDeviceTarget::AllDevices);
    }
    let rest = target.strip_prefix(member_uid)?;
    let device_id = rest.strip_prefix(':')?;
    if device_id.is_empty() {
        return None;
    }
    Some(MemberDeviceTarget::SpecificDevice(device_id))
}

/// Extracts the `sub` claim (`LiveKit` participant identity) from a JWT payload without mutating
/// or logging the token.
fn extract_jwt_subject(jwt: &str) -> Option<String> {
    let payload_b64 = jwt.split('.').nth(1)?;
    let decoded = decode_base64_bytes(payload_b64).ok()?;
    let json: serde_json::Value = serde_json::from_slice(&decoded).ok()?;
    json.get("sub")
        .and_then(serde_json::Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string)
}

fn validate_sframe_key_base64(key: &str) -> ChatResult<()> {
    let decoded = decode_base64_bytes(key)?;
    if decoded.len() != SFRAME_KEY_BYTES_LEN {
        return Err(ChatError::InvalidAddress(format!(
            "SFrame key must decode to {SFRAME_KEY_BYTES_LEN} bytes"
        )));
    }
    Ok(())
}

/// Decodes standard or URL-safe base64 (with or without `=` padding).
fn decode_base64_bytes(input: &str) -> ChatResult<Vec<u8>> {
    let trimmed = input.trim_end_matches('=');
    if trimmed.is_empty() || trimmed.len() % 4 == 1 {
        return Err(ChatError::InvalidAddress(
            "invalid base64 length".to_string(),
        ));
    }
    let mut out = Vec::with_capacity((trimmed.len() * 3) / 4);
    let mut buf: u32 = 0;
    let mut bits: u8 = 0;
    for b in trimmed.bytes() {
        let val: u32 = match b {
            b'A'..=b'Z' => u32::from(b - b'A'),
            b'a'..=b'z' => u32::from(b - b'a') + 26,
            b'0'..=b'9' => u32::from(b - b'0') + 52,
            b'+' | b'-' => 62,
            b'/' | b'_' => 63,
            _ => {
                return Err(ChatError::InvalidAddress(
                    "invalid base64 character".to_string(),
                ));
            }
        };
        buf = (buf << 6) | val;
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buf >> bits) & 0xFF) as u8);
        }
    }
    Ok(out)
}

fn validate_livekit_ws_url(raw_url: &str) -> ChatResult<()> {
    let parsed = url::Url::parse(raw_url)
        .map_err(|e| ChatError::Protocol(format!("invalid LiveKit URL from JWT service: {e}")))?;
    match parsed.scheme() {
        "wss" => Ok(()),
        "ws" if cfg!(debug_assertions)
            && matches!(parsed.host_str(), Some("localhost" | "127.0.0.1")) =>
        {
            Ok(())
        }
        other => Err(ChatError::Protocol(format!(
            "rejected LiveKit SFU URL scheme '{other}' (wss:// required)"
        ))),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn call_member_state_key_uses_underscore_prefix_for_matrix_auth_rules() {
        let Ok(alice) = "@alice:mishmi.sh".parse::<matrix_sdk::ruma::OwnedUserId>() else {
            return;
        };
        let key = build_call_member_state_key(alice, "DEV123");
        assert!(key.as_ref().starts_with('_'));
        assert_eq!(key.as_ref(), "_@alice:mishmi.sh_DEV123_m.call");
    }

    #[test]
    fn livekit_ws_url_validation_requires_wss_for_remote_hosts() {
        assert!(validate_livekit_ws_url("wss://rtc.example.com/livekit/sfu").is_ok());
        assert!(validate_livekit_ws_url("ws://rtc.example.com/livekit/sfu").is_err());
        assert!(validate_livekit_ws_url("https://rtc.example.com").is_err());
        if cfg!(debug_assertions) {
            assert!(validate_livekit_ws_url("ws://127.0.0.1:7880").is_ok());
        }
    }

    #[test]
    fn extracts_livekit_subject_from_jwt_payload() {
        // Payload: {"sub":"@alice:mishmi.sh:DEV123","room":"!abc:mishmi.sh"}
        let jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJAYWxpY2U6bWlzaG1pLnNoOkRFVjEyMyIsInJvb20iOiIhYWJjOm1pc2htaS5zaCJ9.sig";
        assert_eq!(
            extract_jwt_subject(jwt),
            Some("@alice:mishmi.sh:DEV123".to_string())
        );
        assert_eq!(extract_jwt_subject("not-a-jwt"), None);
    }

    #[test]
    fn enforces_participant_binding_to_authenticated_olm_sender() {
        assert!(is_participant_bound_to_sender(
            "@alice:mishmi.sh:DEV1",
            "@alice:mishmi.sh",
            Some("DEV1"),
        ));
        assert!(is_participant_bound_to_sender(
            "@alice:mishmi.sh",
            "@alice:mishmi.sh",
            Some("DEV1"),
        ));
        // Reject :DEVICE_ID suffix when Olm sender_device is unavailable (fail closed)
        assert!(!is_participant_bound_to_sender(
            "@alice:mishmi.sh:DEV1",
            "@alice:mishmi.sh",
            None,
        ));
        // Reject cross-device spoofing
        assert!(!is_participant_bound_to_sender(
            "@alice:mishmi.sh:DEV2",
            "@alice:mishmi.sh",
            Some("DEV1"),
        ));
        // Reject cross-user spoofing and prefix-collision attacks
        assert!(!is_participant_bound_to_sender(
            "@bob:mishmi.sh:DEV1",
            "@alice:mishmi.sh",
            Some("DEV1"),
        ));
        assert!(!is_participant_bound_to_sender(
            "@alice:mishmi.sh.evil:DEV1",
            "@alice:mishmi.sh",
            Some("DEV1"),
        ));
        assert!(!is_participant_bound_to_sender(
            "@alice:mishmi.sh:",
            "@alice:mishmi.sh",
            Some("DEV1"),
        ));
    }

    #[test]
    fn validates_verified_call_key_to_device_payload() {
        let valid_key_b64 = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
        let raw = serde_json::json!({
            "type": "sh.mishmi.call.sframe_key",
            "sender": "@alice:mishmi.sh",
            "content": {
                "room_id": "!dm:mishmi.sh",
                "call_id": "call-7",
                "participant_id": "@alice:mishmi.sh:DEV1",
                "key_index": 0,
                "key_generation": 2,
                "key": valid_key_b64,
            }
        });
        let parsed =
            parse_verified_call_key_payload(&raw, "@alice:mishmi.sh", Some("DEV1"));
        assert_eq!(
            parsed,
            Some(CallKeyEvent {
                room_id: "!dm:mishmi.sh".to_string(),
                call_id: "call-7".to_string(),
                sender_id: "@alice:mishmi.sh".to_string(),
                participant_id: "@alice:mishmi.sh:DEV1".to_string(),
                key_index: 0,
                key_generation: 2,
                key_base64: valid_key_b64.to_string(),
            })
        );

        // Reject spoofed participant_id
        assert!(parse_verified_call_key_payload(&raw, "@bob:mishmi.sh", Some("DEV1")).is_none());

        // Reject short key (< 32 bytes)
        let mut short_key = raw.clone();
        short_key["content"]["key"] = serde_json::json!("c2hvcnQ=");
        assert!(parse_verified_call_key_payload(&short_key, "@alice:mishmi.sh", Some("DEV1")).is_none());

        // Reject out-of-range key_index
        let mut bad_idx = raw.clone();
        bad_idx["content"]["key_index"] = serde_json::json!(16);
        assert!(parse_verified_call_key_payload(&bad_idx, "@alice:mishmi.sh", Some("DEV1")).is_none());

        // Reject key_generation exceeding signed i64::MAX
        let mut huge_gen = raw;
        huge_gen["content"]["key_generation"] = serde_json::json!(u64::MAX);
        assert!(parse_verified_call_key_payload(&huge_gen, "@alice:mishmi.sh", Some("DEV1")).is_none());

        // Ensure Debug redacts key material
        let debug_str = format!("{parsed:?}");
        assert!(!debug_str.contains(valid_key_b64));
        assert!(debug_str.contains("[REDACTED]"));
    }

    #[test]
    fn matches_target_participant_ids_including_numeric_devices_and_ports() {
        assert_eq!(
            extract_target_device_for_member("@bob:mishmi.sh:123456", "@bob:mishmi.sh"),
            Some(MemberDeviceTarget::SpecificDevice("123456"))
        );
        assert_eq!(
            extract_target_device_for_member("@bob:mishmi.sh:8448:123456", "@bob:mishmi.sh:8448"),
            Some(MemberDeviceTarget::SpecificDevice("123456"))
        );
        assert_eq!(
            extract_target_device_for_member("@bob:mishmi.sh", "@bob:mishmi.sh"),
            Some(MemberDeviceTarget::AllDevices)
        );
        assert_eq!(
            extract_target_device_for_member("@bob:mishmi.sh.evil:DEV1", "@bob:mishmi.sh"),
            None
        );
    }
}
