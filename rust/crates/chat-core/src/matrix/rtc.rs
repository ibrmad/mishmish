use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use matrix_sdk::Room;
use matrix_sdk::ruma::api::client::account::request_openid_token::v3::Request as OpenIdTokenRequest;
use matrix_sdk::ruma::events::AnySyncTimelineEvent;
use matrix_sdk::ruma::serde::Raw;
use serde::{Deserialize, Serialize};
use tokio::task::JoinHandle;

use crate::error::{ChatError, ChatResult};

use super::LiveMatrixSession;

/// Real `LiveKit` SFU credentials fetched via `MatrixRTC` (`/v1/rtc/transports` + `lk-jwt-service`).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveKitJoinInfo {
    pub livekit_url: String,
    pub jwt_token: String,
    pub room_id: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum CallSignalKind {
    Ring,
    Hangup,
}

/// Decrypted incoming Matrix call signaling event (`dev.chat.call.signal`) delivered over E2EE Megolm.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CallSignalEvent {
    pub call_id: String,
    pub room_id: String,
    pub room_name: String,
    pub caller_id: String,
    pub caller_name: String,
    pub is_video: bool,
    pub is_direct: bool,
    pub sframe_key: String,
    pub kind: CallSignalKind,
}

const CALL_SIGNAL_EVENT_TYPE: &str = "dev.chat.call.signal";
const MAX_CALL_SIGNAL_AGE_MS: u64 = 60_000;

impl LiveMatrixSession {
    /// Discovers `MatrixRTC` `LiveKit` focus (`/_matrix/client/v1/rtc/transports`), requests a Matrix `OpenID`
    /// token, and exchanges it with `lk-jwt-service` (`/sfu/get`) for real `LiveKit` SFU credentials.
    pub async fn fetch_livekit_join_info(&self, room_id_str: &str) -> ChatResult<LiveKitJoinInfo> {
        let transports = self
            .client
            .discover_rtc_transports()
            .await
            .map_err(|e| ChatError::Network(e.to_string()))?
            .unwrap_or_default();

        let service_url = transports
            .into_iter()
            .find_map(|t| {
                let val = serde_json::to_value(&t).ok()?;
                if val.get("type")?.as_str()? == "livekit" {
                    val.get("livekit_service_url")?.as_str().map(ToString::to_string)
                } else {
                    None
                }
            })
            .ok_or_else(|| {
                ChatError::Protocol("homeserver advertises no LiveKit MatrixRTC transport".to_string())
            })?;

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
            .send(OpenIdTokenRequest::new(user_id))
            .await
            .map_err(|e| ChatError::Protocol(format!("OpenID token request failed: {e}")))?;

        let jwt_endpoint = format!("{}/sfu/get", service_url.trim_end_matches('/'));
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
            let body = http_resp.text().await.unwrap_or_default();
            return Err(ChatError::Protocol(format!(
                "lk-jwt-service returned {status}: {body}"
            )));
        }

        let resp_bytes = http_resp
            .bytes()
            .await
            .map_err(|e| ChatError::Protocol(format!("failed reading lk-jwt-service body: {e}")))?;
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

        Ok(LiveKitJoinInfo {
            livekit_url,
            jwt_token,
            room_id: room_id_str.to_string(),
        })
    }

    /// Sends an E2EE-encrypted call ring signal carrying the ephemeral `SFrame` key to room members.
    /// Refuses to transmit key material in unencrypted rooms.
    pub async fn send_call_ring(
        &self,
        room_id_str: &str,
        call_id: &str,
        is_video: bool,
        sframe_key: &str,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        if !room.encryption_state().is_encrypted() {
            return Err(ChatError::Protocol(
                "refusing to send SFrame call key in an unencrypted room".to_string(),
            ));
        }
        let payload = serde_json::json!({
            "kind": "ring",
            "call_id": call_id,
            "is_video": is_video,
            "sframe_key": sframe_key,
        });
        room.send_raw(CALL_SIGNAL_EVENT_TYPE, payload)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to send call ring: {e}")))?;
        Ok(())
    }

    /// Sends an E2EE-encrypted call hangup/cancel signal so ringing peers stop ringing immediately.
    pub async fn send_call_hangup(&self, room_id_str: &str, call_id: &str) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let payload = serde_json::json!({
            "kind": "hangup",
            "call_id": call_id,
        });
        room.send_raw(CALL_SIGNAL_EVENT_TYPE, payload)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to send call hangup: {e}")))?;
        Ok(())
    }

    /// Subscribes to live incoming decrypted Matrix call signals (`Ring` / `Hangup`) across all rooms.
    /// Automatically ignores our own events and stale events older than 60s on reconnect.
    pub fn subscribe_call_signals<F>(&self, on_signal: F) -> JoinHandle<()>
    where
        F: Fn(CallSignalEvent) + Send + Sync + 'static,
    {
        let client = self.client.clone();
        let own_user_id = self.client.user_id().map(ToString::to_string);
        let callback = Arc::new(on_signal);

        let handler = client.add_event_handler(move |raw: Raw<AnySyncTimelineEvent>, room: Room| {
            let own_uid = own_user_id.clone();
            let cb = Arc::clone(&callback);
            async move {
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
                if event_ts_ms > 0 && now_ms.saturating_sub(event_ts_ms) > MAX_CALL_SIGNAL_AGE_MS {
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
                let Some(call_id) = content.get("call_id").and_then(|v| v.as_str()) else {
                    return;
                };
                let is_video = content
                    .get("is_video")
                    .and_then(serde_json::Value::as_bool)
                    .unwrap_or(false);
                let sframe_key = content
                    .get("sframe_key")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string();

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
                    sframe_key,
                    kind,
                });
            }
        });

        // Keep handler registered until subscription JoinHandle is aborted
        let client_cleanup = self.client.clone();
        self.rt_handle.spawn(async move {
            struct HandlerGuard {
                client: matrix_sdk::Client,
                handle: Option<matrix_sdk::event_handler::EventHandlerHandle>,
            }
            impl Drop for HandlerGuard {
                fn drop(&mut self) {
                    if let Some(h) = self.handle.take() {
                        self.client.remove_event_handler(h);
                    }
                }
            }
            let _guard = HandlerGuard {
                client: client_cleanup,
                handle: Some(handler),
            };
            std::future::pending::<()>().await;
        })
    }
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
    fn livekit_ws_url_validation_requires_wss_for_remote_hosts() {
        assert!(validate_livekit_ws_url("wss://rtc.example.com/livekit/sfu").is_ok());
        assert!(validate_livekit_ws_url("ws://rtc.example.com/livekit/sfu").is_err());
        assert!(validate_livekit_ws_url("https://rtc.example.com").is_err());
        if cfg!(debug_assertions) {
            assert!(validate_livekit_ws_url("ws://127.0.0.1:7880").is_ok());
        }
    }
}
