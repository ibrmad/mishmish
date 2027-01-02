use std::collections::{HashMap, HashSet};
use std::path::Path;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use futures_util::StreamExt;
use matrix_sdk::deserialized_responses::{RawAnySyncOrStrippedState, SyncOrStrippedState};
use matrix_sdk::notification_settings::{
    IsEncrypted, IsOneToOne, NotificationSettings, RoomNotificationMode,
};
use matrix_sdk::ruma::api::client::room::create_room::v3::{
    Request as CreateRoomRequest, RoomPreset,
};
use matrix_sdk::ruma::events::{InitialStateEvent, StateEventType, SyncStateEvent};
use matrix_sdk::ruma::events::call::member::CallMemberEventContent;
use matrix_sdk::ruma::events::room::encryption::RoomEncryptionEventContent;
use matrix_sdk::ruma::events::room::member::MembershipState;
use matrix_sdk::ruma::events::room::message::MessageType;
use matrix_sdk::ruma::events::room::power_levels::UserPowerLevel;
use matrix_sdk::ruma::events::space::child::SpaceChildEventContent;
use matrix_sdk::ruma::events::typing::SyncTypingEvent;
use matrix_sdk::ruma::{Int, OwnedEventId, OwnedRoomId, OwnedUserId};
use matrix_sdk::{Client, Room, RoomMemberships, RoomState};
use matrix_sdk_ui::timeline::{
    LatestEventValue as UiLatestEventValue, MsgLikeKind, RoomExt, TimelineDetails,
    TimelineItemContent,
};
use tokio::io::AsyncReadExt;
use tokio::task::JoinHandle;

use crate::error::{ChatError, ChatResult};
use crate::models::{
    DirectoryUser, OwnProfile, RoomDetails, RoomMemberInfo, RoomSummary, SpaceSummary, StickerPack,
};
use crate::search::SearchCommand;
use crate::stickers::parse_msc2545_pack;

use super::LiveMatrixSession;

const MAX_ROOM_DETAILS_MEMBERS: usize = 500;
const MAX_TYPING_USERS: usize = 20;
const MAX_AVATAR_UPLOAD_BYTES: usize = 10 * 1024 * 1024; // 10 MiB cap for profile/room avatars

impl LiveMatrixSession {
    /// Creates a new encrypted or unencrypted Matrix room on the homeserver and returns its room ID.
    pub async fn create_room(&self, name: &str, encrypted: bool) -> ChatResult<String> {
        self.create_group_room(name, None, &[], encrypted).await
    }

    /// Creates a new Matrix group room with optional topic, initial invited members, and optional E2EE.
    pub async fn create_group_room(
        &self,
        name: &str,
        topic: Option<&str>,
        invite_user_ids: &[String],
        encrypted: bool,
    ) -> ChatResult<String> {
        let mut req = CreateRoomRequest::new();
        req.name = Some(name.to_string());
        if let Some(t) = topic.map(str::trim).filter(|s| !s.is_empty()) {
            req.topic = Some(t.to_string());
        }
        let mut parsed_invites = Vec::with_capacity(invite_user_ids.len());
        for raw_uid in invite_user_ids {
            let trimmed = raw_uid.trim();
            if trimmed.is_empty() {
                continue;
            }
            let uid: OwnedUserId = trimmed
                .parse()
                .map_err(|_| ChatError::InvalidAddress(format!("invalid user_id: {trimmed}")))?;
            parsed_invites.push(uid);
        }
        req.invite = parsed_invites;
        req.preset = Some(RoomPreset::PrivateChat);
        if encrypted {
            req.initial_state
                .push(InitialStateEvent::with_empty_state_key(
                    RoomEncryptionEventContent::with_recommended_defaults(),
                )
                .to_raw_any());
        }

        let room = self
            .client
            .create_room(req)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(room.room_id().to_string())
    }

    /// Searches the homeserver user directory (`/_matrix/client/v3/user_directory/search`).
    pub async fn search_user_directory(
        &self,
        search_term: &str,
        limit: u32,
    ) -> ChatResult<Vec<DirectoryUser>> {
        let term = search_term.trim();
        if term.is_empty() {
            return Ok(Vec::new());
        }
        let own_user_id = self.client.user_id().map(ToString::to_string);
        let resp = self
            .client
            .search_users(term, u64::from(limit.clamp(1, 30)))
            .await
            .map_err(|e| ChatError::Network(e.to_string()))?;

        let users = resp
            .results
            .into_iter()
            .filter(|u| own_user_id.as_deref() != Some(u.user_id.as_str()))
            .map(|u| DirectoryUser {
                user_id: u.user_id.to_string(),
                display_name: u.display_name,
                avatar_mxc: u.avatar_url.map(|url| url.to_string()),
            })
            .collect();
        Ok(users)
    }

    /// Opens an existing active encrypted 1:1 Direct Message room with `user_id_str` when one
    /// already exists (preferring the most recently active room where the peer is still joined or
    /// invited), or creates a new encrypted DM room with `m.room.encryption` in `initial_state`.
    pub async fn create_dm(&self, user_id_str: &str) -> ChatResult<String> {
        let user_id: OwnedUserId = user_id_str
            .parse()
            .map_err(|_| ChatError::InvalidAddress(format!("invalid user_id: {user_id_str}")))?;

        let mut best_existing: Option<(u64, String)> = None;
        for room in self.client.get_dm_rooms(&user_id) {
            if room.is_space()
                || !room.encryption_state().is_encrypted()
                || room.active_members_count() > 2
            {
                continue;
            }
            let peer_active = match room.get_member_no_sync(&user_id).await {
                Ok(Some(member)) => matches!(
                    member.membership(),
                    MembershipState::Join | MembershipState::Invite
                ),
                _ => room.active_members_count() == 2,
            };
            if !peer_active {
                continue;
            }
            let stamp = room
                .latest_event_timestamp()
                .map(|t| u64::from(t.get()))
                .filter(|&ts| ts > 0)
                .or_else(|| room.recency_stamp().map(Into::into))
                .unwrap_or(0);
            let room_id = room.room_id().to_string();
            let is_newer = best_existing
                .as_ref()
                .is_none_or(|(best_stamp, best_id)| {
                    stamp > *best_stamp || (stamp == *best_stamp && room_id < *best_id)
                });
            if is_newer {
                best_existing = Some((stamp, room_id));
            }
        }
        if let Some((_, existing_room_id)) = best_existing {
            return Ok(existing_room_id);
        }

        let mut req = CreateRoomRequest::new();
        req.is_direct = true;
        req.preset = Some(RoomPreset::TrustedPrivateChat);
        req.invite = vec![user_id];
        req.initial_state
            .push(InitialStateEvent::with_empty_state_key(
                RoomEncryptionEventContent::with_recommended_defaults(),
            )
            .to_raw_any());
        let room = self
            .client
            .create_room(req)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(room.room_id().to_string())
    }

    /// Discovers Matrix `MSC2545` (`im.ponies.room_emotes`) sticker packs shared in joined rooms.
    pub async fn list_matrix_sticker_packs(&self) -> ChatResult<Vec<StickerPack>> {
        const MAX_PACK_ROOMS: usize = 64;
        const MAX_TOTAL_PACKS: usize = 32;
        let event_type = StateEventType::from("im.ponies.room_emotes");
        let mut packs: Vec<StickerPack> = Vec::new();
        let mut seen_ids: HashSet<String> = HashSet::new();

        for room in self
            .client
            .joined_rooms()
            .into_iter()
            .filter(|r| !r.is_space())
            .take(MAX_PACK_ROOMS)
        {
            let Ok(raw_events) = room.get_state_events(event_type.clone()).await else {
                continue;
            };
            let room_id_str = room.room_id().to_string();
            for raw in raw_events {
                if packs.len() >= MAX_TOTAL_PACKS {
                    break;
                }
                let raw_json = match raw {
                    RawAnySyncOrStrippedState::Sync(ev) => ev.json().get().to_string(),
                    RawAnySyncOrStrippedState::Stripped(ev) => ev.json().get().to_string(),
                };
                let Ok(val) = serde_json::from_str::<serde_json::Value>(&raw_json) else {
                    continue;
                };
                let Some(content_val) = val.get("content") else {
                    continue;
                };
                let state_key = val
                    .get("state_key")
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or("")
                    .trim();
                let pack_id = if state_key.is_empty() {
                    format!("room_pack:{room_id_str}")
                } else {
                    format!("room_pack:{room_id_str}:{state_key}")
                };
                if !seen_ids.insert(pack_id.clone()) {
                    continue;
                }
                let content_str = content_val.to_string();
                if let Ok(mut pack) =
                    parse_msc2545_pack(&pack_id, Some(room_id_str.clone()), &content_str)
                {
                    pack.stickers.retain(|s| s.is_sticker);
                    if !pack.stickers.is_empty() {
                        if pack.display_name == pack_id {
                            pack.display_name = room
                                .cached_display_name()
                                .map_or_else(|| "Room Stickers".to_string(), |n| n.to_string());
                        }
                        packs.push(pack);
                    }
                }
            }
        }

        packs.sort_by_cached_key(|p| (p.display_name.to_lowercase(), p.pack_id.clone()));
        Ok(packs)
    }

    /// Invites a user (`@bob:localhost`) to a joined room.
    pub async fn invite_user(&self, room_id_str: &str, user_id_str: &str) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let user_id: OwnedUserId = user_id_str
            .parse()
            .map_err(|_| ChatError::InvalidAddress(format!("invalid user_id: {user_id_str}")))?;
        room.invite_user_by_id(&user_id)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))
    }

    /// Joins a room by room ID (e.g., accepting an invite). No-op if already joined.
    pub async fn join_room(&self, room_id_str: &str) -> ChatResult<()> {
        let room_id: OwnedRoomId = room_id_str
            .parse()
            .map_err(|_| ChatError::RoomNotFound(room_id_str.to_string()))?;
        if let Some(existing) = self.client.get_room(&room_id)
            && existing.state() == RoomState::Joined
        {
            return Ok(());
        }
        self.client
            .join_room_by_id(&room_id)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    /// Loads detailed metadata and active/invited members for a room's Chat Info screen.
    pub async fn get_room_details(&self, room_id_str: &str) -> ChatResult<RoomDetails> {
        let room = self.get_joined_room(room_id_str)?;
        let display_name = room
            .display_name()
            .await
            .map_or_else(|_| room.room_id().to_string(), |n| n.to_string());
        let topic = room.topic().filter(|t| !t.trim().is_empty());
        let is_direct = room.is_direct().await.unwrap_or(false);
        let is_encrypted = room.encryption_state().is_encrypted();
        let is_pinned = room.is_favourite();
        let own_uid = self.client.user_id().map(ToString::to_string);

        let raw_members = room
            .members(RoomMemberships::ACTIVE)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;

        let check_identities = raw_members.len() <= 50;
        let mut members: Vec<RoomMemberInfo> = Vec::with_capacity(raw_members.len());
        for m in raw_members {
            let uid = m.user_id().to_string();
            let is_self = own_uid.as_deref() == Some(uid.as_str());
            let is_invited = *m.membership() == MembershipState::Invite;
            let name = m
                .display_name()
                .filter(|s| !s.trim().is_empty())
                .map_or_else(
                    || {
                        uid.strip_prefix('@')
                            .and_then(|s| s.split(':').next())
                            .unwrap_or(&uid)
                            .to_string()
                    },
                    ToString::to_string,
                );
            let is_verified = check_identities
                && !is_self
                && !is_invited
                && self
                    .client
                    .encryption()
                    .get_user_identity(m.user_id())
                    .await
                    .ok()
                    .flatten()
                    .is_some_and(|id| id.is_verified());
            members.push(RoomMemberInfo {
                is_self,
                user_id: uid,
                display_name: name,
                avatar_mxc: m.avatar_url().map(ToString::to_string),
                is_invited,
                power_level: match m.power_level() {
                    UserPowerLevel::Infinite => 1000,
                    UserPowerLevel::Int(v) => i64::from(v),
                    _ => 0,
                },
                is_verified,
            });
        }

        // Sort: Admins/Mods first, then joined before invited, then alphabetical (precomputed keys)
        let mut keyed: Vec<(String, RoomMemberInfo)> = members
            .into_iter()
            .map(|m| (m.display_name.to_lowercase(), m))
            .collect();
        keyed.sort_by(|(a_low, a), (b_low, b)| {
            b.power_level
                .cmp(&a.power_level)
                .then_with(|| a.is_invited.cmp(&b.is_invited))
                .then_with(|| a_low.cmp(b_low))
        });
        let members: Vec<RoomMemberInfo> = keyed
            .into_iter()
            .take(MAX_ROOM_DETAILS_MEMBERS)
            .map(|(_, m)| m)
            .collect();

        let invite_link = if is_direct {
            None
        } else {
            room.matrix_to_permalink()
                .await
                .ok()
                .map(|uri| uri.to_string())
        };

        Ok(RoomDetails {
            room_id: room.room_id().to_string(),
            display_name,
            avatar_mxc: room.avatar_url().map(Into::into),
            topic,
            invite_link,
            is_direct,
            is_encrypted,
            is_pinned,
            members,
        })
    }

    /// Loads the signed-in user's Matrix profile (display name and avatar `mxc://` URI).
    pub async fn get_own_profile(&self) -> ChatResult<OwnProfile> {
        let user_id = self
            .client
            .user_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_string();
        let display_name = self
            .client
            .account()
            .get_display_name()
            .await
            .map_err(|e| ChatError::Network(format!("failed to load display name: {e}")))?
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        let avatar_mxc = self
            .client
            .account()
            .get_avatar_url()
            .await
            .map_err(|e| ChatError::Network(format!("failed to load avatar: {e}")))?
            .map(Into::into);
        Ok(OwnProfile {
            user_id,
            display_name,
            avatar_mxc,
        })
    }

    /// Updates the signed-in user's Matrix display name (clears it if blank).
    pub async fn set_own_display_name(&self, display_name: &str) -> ChatResult<()> {
        let trimmed = display_name.trim();
        let next = if trimmed.is_empty() {
            None
        } else {
            Some(trimmed)
        };
        self.client
            .account()
            .set_display_name(next)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to update display name: {e}")))
    }

    /// Uploads and sets the signed-in user's Matrix profile avatar image (`image/*`, <= 10 MiB).
    pub async fn upload_own_avatar(
        &self,
        file_path: &Path,
        mime_type: &str,
    ) -> ChatResult<String> {
        let (clean_mime, bytes) = read_avatar_image_bytes(file_path, mime_type).await?;
        let mime = clean_mime
            .parse()
            .map_err(|e| ChatError::Media(format!("invalid avatar mime type: {e}")))?;
        let uri = self
            .client
            .account()
            .upload_avatar(&mime, bytes)
            .await
            .map_err(|e| ChatError::Media(format!("failed to upload avatar: {e}")))?;
        Ok(uri.to_string())
    }

    /// Clears the signed-in user's Matrix profile avatar.
    pub async fn remove_own_avatar(&self) -> ChatResult<()> {
        self.client
            .account()
            .set_avatar_url(None)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to remove avatar: {e}")))
    }

    /// Uploads and sets a group room's avatar image (`image/*`, <= 10 MiB).
    pub async fn upload_room_avatar(
        &self,
        room_id_str: &str,
        file_path: &Path,
        mime_type: &str,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let (clean_mime, bytes) = read_avatar_image_bytes(file_path, mime_type).await?;
        let mime = clean_mime
            .parse()
            .map_err(|e| ChatError::Media(format!("invalid avatar mime type: {e}")))?;
        room.upload_avatar(&mime, bytes, None)
            .await
            .map_err(|e| ChatError::Media(format!("failed to update room avatar: {e}")))?;
        Ok(())
    }

    pub async fn rename_room(&self, room_id_str: &str, new_name: &str) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        room.set_name(new_name.trim().to_string())
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    pub async fn set_room_topic(&self, room_id_str: &str, new_topic: &str) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        room.set_room_topic(new_topic.trim())
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    pub async fn set_room_pinned(&self, room_id_str: &str, pinned: bool) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        room.set_is_favourite(pinned, None)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    /// Returns the room's current Matrix pinned event IDs (`m.room.pinned_events`), falling back
    /// to an explicit server state load when not yet cached locally.
    pub async fn get_pinned_event_ids(&self, room_id_str: &str) -> ChatResult<Vec<String>> {
        let room = self.get_joined_room(room_id_str)?;
        Ok(load_current_pinned_ids(&room).await)
    }

    /// Subscribes to live `m.room.pinned_events` updates for a joined room. Emits the current
    /// pinned IDs immediately (loading from server if uncached), then pushes updates whenever
    /// any member pins or unpins a message.
    pub fn subscribe_pinned_events<F>(&self, room_id_str: &str, on_update: F) -> ChatResult<JoinHandle<()>>
    where
        F: Fn(Vec<String>) + Send + Sync + 'static,
    {
        let room = self.get_joined_room(room_id_str)?;
        Ok(self.rt_handle.spawn(async move {
            let mut stream = room.pinned_event_ids_stream();
            let mut last_emitted = load_current_pinned_ids(&room).await;
            on_update(last_emitted.clone());
            while stream.next().await.is_some() {
                // Ignore RoomInfo updates while `m.room.pinned_events` is still uncached (`None`)
                // so unrelated updates (like mark_room_read) never wipe server-loaded pins.
                // An explicit empty state event `{"pinned": []}` returns `Some(vec![])` and clears cleanly.
                let Some(cached) = room.pinned_event_ids() else {
                    continue;
                };
                let mapped = dedup_pinned_ids(cached.into_iter().map(|id| id.to_string()).collect());
                if mapped != last_emitted {
                    last_emitted.clone_from(&mapped);
                    on_update(mapped);
                }
            }
        }))
    }

    /// Pins a server message event in the room via `m.room.pinned_events` and returns the updated
    /// list of pinned event IDs computed from the full loaded list.
    pub async fn pin_message(
        &self,
        room_id_str: &str,
        event_id_str: &str,
    ) -> ChatResult<Vec<String>> {
        let room = self.get_joined_room(room_id_str)?;
        let event_id: OwnedEventId = event_id_str
            .trim()
            .parse()
            .map_err(|e| ChatError::Protocol(format!("invalid event ID: {e}")))?;
        let mut existing = load_current_pinned_ids(&room).await;
        room.pin_event(&event_id)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to pin message: {e}")))?;
        let target = event_id.to_string();
        if !existing.iter().any(|id| id == &target) {
            existing.push(target);
        }
        Ok(dedup_pinned_ids(existing))
    }

    /// Unpins a server message event from `m.room.pinned_events` and returns the updated list
    /// computed from the full loaded list.
    pub async fn unpin_message(
        &self,
        room_id_str: &str,
        event_id_str: &str,
    ) -> ChatResult<Vec<String>> {
        let room = self.get_joined_room(room_id_str)?;
        let event_id: OwnedEventId = event_id_str
            .trim()
            .parse()
            .map_err(|e| ChatError::Protocol(format!("invalid event ID: {e}")))?;
        let mut existing = load_current_pinned_ids(&room).await;
        room.unpin_event(&event_id)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to unpin message: {e}")))?;
        let target = event_id.to_string();
        existing.retain(|id| id != &target);
        Ok(dedup_pinned_ids(existing))
    }

    /// Syncs a room's mute state to the Matrix homeserver via standard Push Rules so muting follows
    /// the user across all devices.
    pub async fn set_room_muted(&self, room_id_str: &str, muted: bool) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        if muted {
            self.notification_settings
                .set_room_notification_mode(room.room_id(), RoomNotificationMode::Mute)
                .await
                .map_err(|e| ChatError::Protocol(format!("failed to mute room: {e}")))?;
        } else {
            let is_encrypted = IsEncrypted::from(room.encryption_state().is_encrypted());
            let is_one_to_one = IsOneToOne::from(room.is_direct().await.unwrap_or(false));
            self.notification_settings
                .unmute_room(room.room_id(), is_encrypted, is_one_to_one)
                .await
                .map_err(|e| ChatError::Protocol(format!("failed to unmute room: {e}")))?;
        }
        Ok(())
    }

    pub async fn kick_member(
        &self,
        room_id_str: &str,
        user_id_str: &str,
        reason: Option<&str>,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let uid: OwnedUserId = user_id_str
            .parse()
            .map_err(|_| ChatError::InvalidAddress(format!("invalid user_id: {user_id_str}")))?;
        room.kick_user(&uid, reason)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    pub async fn ban_member(
        &self,
        room_id_str: &str,
        user_id_str: &str,
        reason: Option<&str>,
    ) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        let uid: OwnedUserId = user_id_str
            .parse()
            .map_err(|_| ChatError::InvalidAddress(format!("invalid user_id: {user_id_str}")))?;
        room.ban_user(&uid, reason)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    pub async fn set_member_power_level(
        &self,
        room_id_str: &str,
        user_id_str: &str,
        power_level: i64,
    ) -> ChatResult<()> {
        if !(0..=100).contains(&power_level) {
            return Err(ChatError::Protocol(
                "power level must be between 0 and 100".to_string(),
            ));
        }
        let room = self.get_joined_room(room_id_str)?;
        let uid: OwnedUserId = user_id_str
            .parse()
            .map_err(|_| ChatError::InvalidAddress(format!("invalid user_id: {user_id_str}")))?;
        let ruma_level = Int::try_from(power_level)
            .map_err(|_| ChatError::Protocol("invalid power level".to_string()))?;
        room.update_power_levels(vec![(uid.as_ref(), ruma_level)])
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    pub async fn leave_room(&self, room_id_str: &str) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        room.leave()
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        // Purge local derived state (cached Timeline + thread timelines + live unread + RAM FTS index)
        self.timelines.lock().await.remove(room_id_str);
        self.thread_timelines
            .lock()
            .await
            .retain(|(rid, _), _| rid != room_id_str);
        if let Ok(mut counts) = self.live_unread_counts.lock() {
            counts.remove(room_id_str);
        }
        let _ = self
            .search_writer_tx
            .send(SearchCommand::RemoveRoom(room_id_str.to_string()))
            .await;
        Ok(())
    }

    /// Subscribes to live Matrix `m.typing` ephemeral notifications across all rooms.
    pub fn subscribe_typing<F>(&self, on_typing: F) -> JoinHandle<()>
    where
        F: Fn(String, Vec<String>) + Send + Sync + 'static,
    {
        let client = self.client.clone();
        let own_uid = self.client.user_id().map(ToString::to_string);
        let cb = Arc::new(on_typing);

        let handler = client.add_event_handler(move |ev: SyncTypingEvent, room: Room| {
            let own = own_uid.clone();
            let callback = Arc::clone(&cb);
            async move {
                let mut names = Vec::new();
                for uid in ev.content.user_ids.into_iter().take(MAX_TYPING_USERS) {
                    let uid_str = uid.as_str();
                    if own.as_deref() == Some(uid_str) {
                        continue;
                    }
                    let label = match room.get_member_no_sync(&uid).await {
                        Ok(Some(member)) => member
                            .display_name()
                            .filter(|s| !s.trim().is_empty())
                            .map_or_else(
                                || {
                                    uid_str
                                        .strip_prefix('@')
                                        .and_then(|s| s.split(':').next())
                                        .unwrap_or(uid_str)
                                        .to_string()
                                },
                                ToString::to_string,
                            ),
                        _ => uid_str
                            .strip_prefix('@')
                            .and_then(|s| s.split(':').next())
                            .unwrap_or(uid_str)
                            .to_string(),
                    };
                    names.push(label);
                }
                callback(room.room_id().to_string(), names);
            }
        });

        let client_cleanup = self.client.clone();
        self.rt_handle.spawn(async move {
            struct Guard {
                client: Client,
                handle: Option<matrix_sdk::event_handler::EventHandlerHandle>,
            }
            impl Drop for Guard {
                fn drop(&mut self) {
                    if let Some(h) = self.handle.take() {
                        self.client.remove_event_handler(h);
                    }
                }
            }
            let _guard = Guard {
                client: client_cleanup,
                handle: Some(handler),
            };
            std::future::pending::<()>().await;
        })
    }

    /// Subscribes to live room list and Matrix Spaces updates with zero polling.
    /// Fires immediately with cached rooms & spaces, then pushes debounced updates whenever any
    /// room state, unread badge, latest event, invite, or server push-rule (mute) changes.
    pub fn subscribe_room_list<F>(&self, on_update: F) -> JoinHandle<()>
    where
        F: Fn(Vec<RoomSummary>, Vec<SpaceSummary>) + Send + Sync + 'static,
    {
        let client = self.client.clone();
        let sync_service = Arc::clone(&self.sync_service);
        let notif_settings = Arc::clone(&self.notification_settings);
        let active_room_id = Arc::clone(&self.active_room_id);
        let live_unread_counts = Arc::clone(&self.live_unread_counts);
        let mut unread_rx = self.unread_tx.subscribe();
        let (call_member_guard, mut call_member_rx) = subscribe_call_member_updates(&client);

        self.rt_handle.spawn(async move {
            let _call_member_guard = call_member_guard;
            let mut listened_rooms: HashSet<OwnedRoomId> = HashSet::new();
            let mut notif_rx = notif_settings.subscribe_to_changes();
            let mut has_active_calls = false;

            // Immediate first paint from local SQLite store + live NotificationSettings rules
            if let Some(active) = emit_room_list_snapshot(
                &client,
                &notif_settings,
                &active_room_id,
                &live_unread_counts,
                &mut listened_rooms,
                &on_update,
            )
            .await
            {
                has_active_calls = active;
            }

            let mut notable_rx = client.room_info_notable_update_receiver();
            let room_list = sync_service.room_list_service().all_rooms().await.ok();

            if let Some(ref rl) = room_list {
                let (entries_stream, controller) = rl.entries_with_dynamic_adapters(100);
                controller.set_filter(Box::new(|_| true));
                let mut entries = Box::pin(entries_stream);

                loop {
                    let changed = tokio::select! {
                        biased;
                        res = unread_rx.changed() => res.is_ok(),
                        res = call_member_rx.changed() => res.is_ok(),
                        res = notif_rx.recv() => !matches!(res, Err(tokio::sync::broadcast::error::RecvError::Closed)),
                        res = notable_rx.recv() => res.is_ok(),
                        item = entries.next() => item.is_some(),
                        () = tokio::time::sleep(Duration::from_secs(60)), if has_active_calls => true,
                    };
                    if !changed {
                        break;
                    }
                    tokio::time::sleep(Duration::from_millis(60)).await;
                    while notable_rx.try_recv().is_ok() {}
                    while notif_rx.try_recv().is_ok() {}
                    let _ = unread_rx.borrow_and_update();
                    let _ = call_member_rx.borrow_and_update();
                    if let Some(active) = emit_room_list_snapshot(
                        &client,
                        &notif_settings,
                        &active_room_id,
                        &live_unread_counts,
                        &mut listened_rooms,
                        &on_update,
                    )
                    .await
                    {
                        has_active_calls = active;
                    }
                }
            }
            loop {
                let changed = tokio::select! {
                    biased;
                    res = unread_rx.changed() => res.is_ok(),
                    res = call_member_rx.changed() => res.is_ok(),
                    res = notif_rx.recv() => !matches!(res, Err(tokio::sync::broadcast::error::RecvError::Closed)),
                    res = notable_rx.recv() => res.is_ok(),
                    () = tokio::time::sleep(Duration::from_secs(60)), if has_active_calls => true,
                };
                if !changed {
                    break;
                }
                tokio::time::sleep(Duration::from_millis(60)).await;
                while notable_rx.try_recv().is_ok() {}
                while notif_rx.try_recv().is_ok() {}
                let _ = unread_rx.borrow_and_update();
                let _ = call_member_rx.borrow_and_update();
                if let Some(active) = emit_room_list_snapshot(
                    &client,
                    &notif_settings,
                    &active_room_id,
                    &live_unread_counts,
                    &mut listened_rooms,
                    &on_update,
                )
                .await
                {
                    has_active_calls = active;
                }
            }
        })
    }

    /// Snapshots currently synced joined rooms into UI-ready `RoomSummary` structs.
    pub async fn snapshot_rooms(&self) -> ChatResult<Vec<RoomSummary>> {
        let mut listened = HashSet::new();
        let (rooms, _) = build_room_list_snapshot(
            &self.client,
            &self.notification_settings,
            &self.active_room_id,
            &self.live_unread_counts,
            &mut listened,
        )
        .await?;
        Ok(rooms)
    }

    /// Snapshots currently joined Matrix Spaces and their child room IDs.
    pub async fn snapshot_spaces(&self) -> ChatResult<Vec<SpaceSummary>> {
        let mut listened = HashSet::new();
        let (_, spaces) = build_room_list_snapshot(
            &self.client,
            &self.notification_settings,
            &self.active_room_id,
            &self.live_unread_counts,
            &mut listened,
        )
        .await?;
        Ok(spaces)
    }

    pub(super) fn get_joined_room(&self, room_id_str: &str) -> ChatResult<matrix_sdk::Room> {
        let room_id: OwnedRoomId = room_id_str
            .parse()
            .map_err(|_| ChatError::RoomNotFound(room_id_str.to_string()))?;
        self.client
            .get_room(&room_id)
            .ok_or_else(|| ChatError::RoomNotFound(room_id_str.to_string()))
    }
}

async fn emit_room_list_snapshot<F>(
    client: &Client,
    notif_settings: &NotificationSettings,
    active_room_id: &Arc<Mutex<Option<(String, u64)>>>,
    live_unread_counts: &Arc<Mutex<HashMap<String, u32>>>,
    listened_rooms: &mut HashSet<OwnedRoomId>,
    on_update: &F,
) -> Option<bool>
where
    F: Fn(Vec<RoomSummary>, Vec<SpaceSummary>),
{
    let (rooms, spaces) = build_room_list_snapshot(
        client,
        notif_settings,
        active_room_id,
        live_unread_counts,
        listened_rooms,
    )
    .await
    .ok()?;
    let has_active_calls = rooms.iter().any(|r| r.active_call_participants > 0);
    on_update(rooms, spaces);
    Some(has_active_calls)
}

#[allow(clippy::too_many_lines)]
async fn build_room_list_snapshot(
    client: &Client,
    notif_settings: &NotificationSettings,
    active_room_id: &Arc<Mutex<Option<(String, u64)>>>,
    live_unread_counts: &Arc<Mutex<HashMap<String, u32>>>,
    listened_rooms: &mut HashSet<OwnedRoomId>,
) -> ChatResult<(Vec<RoomSummary>, Vec<SpaceSummary>)> {
    let all_rooms = client.rooms();
    let mut spaces = Vec::new();
    let mut room_to_spaces: HashMap<String, Vec<String>> = HashMap::new();

    // First pass: collect joined Matrix Spaces and map their `m.space.child` relationships locally
    for room in &all_rooms {
        if room.state() != RoomState::Joined || !room.is_space() {
            continue;
        }
        let space_id = room.room_id().to_string();
        let display_name = room
            .display_name()
            .await
            .map_or_else(|_| space_id.clone(), |n| n.to_string());
        let mut child_room_ids = Vec::new();
        if let Ok(events) = room
            .get_state_events_static::<SpaceChildEventContent>()
            .await
        {
            for raw_ev in events {
                if let Ok(SyncOrStrippedState::Sync(SyncStateEvent::Original(ev))) =
                    raw_ev.deserialize()
                    && !ev.content.via.is_empty()
                {
                    let child_id = ev.state_key.to_string();
                    room_to_spaces
                        .entry(child_id.clone())
                        .or_default()
                        .push(space_id.clone());
                    child_room_ids.push(child_id);
                }
            }
        }
        child_room_ids.sort();
        child_room_ids.dedup();
        spaces.push(SpaceSummary {
            space_id,
            display_name,
            avatar_mxc: room.avatar_url().map(Into::into),
            child_room_ids,
        });
    }
    spaces.sort_by_cached_key(|a| (a.display_name.to_lowercase(), a.space_id.clone()));

    let mut summaries = Vec::with_capacity(all_rooms.len());
    let open_room = active_room_id
        .lock()
        .ok()
        .and_then(|g| g.as_ref().map(|(rid, _)| rid.clone()));
    let live_counts_snapshot = live_unread_counts
        .lock()
        .map(|g| g.clone())
        .unwrap_or_default();

    for room in all_rooms {
        if (room.state() != RoomState::Joined && room.state() != RoomState::Invited)
            || room.is_space()
        {
            continue;
        }
        let rid = room.room_id().to_string();
        let display_name = room
            .display_name()
            .await
            .map_or_else(|_| rid.clone(), |n| n.to_string());

        let unread_counts = room.unread_notification_counts();
        let client_unread = room.num_unread_messages();
        let live_unread = u64::from(*live_counts_snapshot.get(&rid).unwrap_or(&0));
        let is_direct = room.is_direct().await.unwrap_or(false);
        let is_encrypted = room.encryption_state().is_encrypted();
        let is_invited = room.state() == RoomState::Invited;
        let is_marked_unread = room.is_marked_unread();
        let is_muted = notif_settings
            .get_user_defined_room_notification_mode(room.room_id())
            .await
            .or_else(|| room.cached_user_defined_notification_mode())
            == Some(RoomNotificationMode::Mute);
        let effective_unread = if open_room.as_deref() == Some(rid.as_str()) {
            0
        } else {
            client_unread
                .max(unread_counts.notification_count)
                .max(live_unread)
                .max(u64::from(is_invited || is_marked_unread))
        };

        if listened_rooms.insert(room.room_id().to_owned())
            && let Some(latest_events) = client.latest_events().await
        {
            let _ = latest_events.listen_to_room(room.room_id()).await;
        }

        let latest = room.latest_event().await;
        let latest_ts = room
            .latest_event_timestamp()
            .map_or(0, |t| i64::from(t.get()));
        let recency_ts = room
            .recency_stamp()
            .map_or(0, |s| i64::try_from(u64::from(s)).unwrap_or(0));
        let last_activity_ts_ms = if latest_ts > 0 { latest_ts } else { recency_ts };

        let (last_message_preview, last_message_sender) = if is_invited {
            (Some("Room invite, tap to join".to_string()), None)
        } else {
            extract_latest_event_preview(&latest)
        };

        let mut parent_space_ids = room_to_spaces.remove(&rid).unwrap_or_default();
        parent_space_ids.sort();
        parent_space_ids.dedup();
        let active_call_participants = if is_invited || !is_encrypted {
            0
        } else {
            count_distinct_call_participants(&room.active_room_call_participants())
        };

        summaries.push(RoomSummary {
            room_id: rid,
            display_name,
            avatar_mxc: room.avatar_url().map(|u| u.to_string()),
            is_direct,
            is_encrypted,
            is_invited,
            is_pinned: room.is_favourite(),
            is_muted,
            parent_space_ids,
            custom_folder_ids: vec![],
            unread_count: u32::try_from(effective_unread).unwrap_or(u32::MAX),
            highlight_count: u32::try_from(unread_counts.highlight_count).unwrap_or(u32::MAX),
            last_message_preview,
            last_message_sender,
            last_activity_ts_ms,
            active_call_participants,
        });
    }

    crate::folders::sort_rooms(&mut summaries);
    Ok((summaries, spaces))
}

fn extract_latest_event_preview(latest: &UiLatestEventValue) -> (Option<String>, Option<String>) {
    match latest {
        UiLatestEventValue::Remote {
            sender,
            profile,
            content,
            ..
        } => {
            let sender_name = match profile {
                TimelineDetails::Ready(p) => p
                    .display_name
                    .clone()
                    .unwrap_or_else(|| sender.to_string()),
                _ => sender.to_string(),
            };
            (preview_for_timeline_content(content), Some(sender_name))
        }
        UiLatestEventValue::Local { content, .. } => {
            (preview_for_timeline_content(content), Some("You".to_string()))
        }
        UiLatestEventValue::RemoteInvite { .. } => {
            (Some("Room invite, tap to join".to_string()), None)
        }
        UiLatestEventValue::None => (None, None),
    }
}

fn preview_for_timeline_content(content: &TimelineItemContent) -> Option<String> {
    match content {
        TimelineItemContent::MsgLike(msg_like) => match &msg_like.kind {
            MsgLikeKind::Message(m) => Some(preview_for_msgtype(m.msgtype())),
            MsgLikeKind::Sticker(s) => Some(format!("Sticker {}", s.content().body)),
            MsgLikeKind::Poll(p) => Some(format!("Poll: {}", p.results().question)),
            MsgLikeKind::Redacted => Some("Message deleted".to_string()),
            MsgLikeKind::UnableToDecrypt(_) => Some("Encrypted message".to_string()),
            _ => None,
        },
        _ => None,
    }
}

fn preview_for_msgtype(msgtype: &MessageType) -> String {
    match msgtype {
        MessageType::Text(t) => t.body.clone(),
        MessageType::Notice(n) => n.body.clone(),
        MessageType::Image(_) => "📷 Photo".to_string(),
        MessageType::Video(_) => "🎬 Video".to_string(),
        MessageType::Audio(_) => "🎤 Voice message".to_string(),
        MessageType::File(f) => format!("📎 {}", f.filename.as_deref().unwrap_or(&f.body)),
        _ => msgtype.body().to_string(),
    }
}

async fn read_avatar_image_bytes(
    file_path: &Path,
    mime_type: &str,
) -> ChatResult<(String, Vec<u8>)> {
    let clean_mime = mime_type.trim().to_ascii_lowercase();
    if !matches!(
        clean_mime.as_str(),
        "image/jpeg" | "image/png" | "image/webp" | "image/gif"
    ) {
        return Err(ChatError::Media(
            "avatar must be a JPEG, PNG, WebP, or GIF image".to_string(),
        ));
    }
    let file = tokio::fs::File::open(file_path)
        .await
        .map_err(|e| ChatError::Media(format!("failed to open avatar file: {e}")))?;
    let mut bytes = Vec::new();
    file.take((MAX_AVATAR_UPLOAD_BYTES + 1) as u64)
        .read_to_end(&mut bytes)
        .await
        .map_err(|e| ChatError::Media(format!("failed to read avatar file: {e}")))?;
    if bytes.len() > MAX_AVATAR_UPLOAD_BYTES {
        return Err(ChatError::Media("avatar image exceeds 10 MiB limit".to_string()));
    }
    if bytes.is_empty() {
        return Err(ChatError::Media("avatar file is empty".to_string()));
    }
    Ok((clean_mime, bytes))
}

const MAX_PINNED_EVENT_IDS: usize = 50;

struct RoomListEventGuard {
    client: Client,
    handle: Option<matrix_sdk::event_handler::EventHandlerHandle>,
}

impl Drop for RoomListEventGuard {
    fn drop(&mut self) {
        if let Some(h) = self.handle.take() {
            self.client.remove_event_handler(h);
        }
    }
}

fn subscribe_call_member_updates(
    client: &Client,
) -> (RoomListEventGuard, tokio::sync::watch::Receiver<u64>) {
    let (tx, rx) = tokio::sync::watch::channel(0_u64);
    let handle = client.add_event_handler(move |_ev: SyncStateEvent<CallMemberEventContent>| {
        let tx = tx.clone();
        async move {
            tx.send_modify(|n| *n = n.wrapping_add(1));
        }
    });
    (
        RoomListEventGuard {
            client: client.clone(),
            handle: Some(handle),
        },
        rx,
    )
}

fn count_distinct_call_participants(user_ids: &[OwnedUserId]) -> u32 {
    let unique: HashSet<&str> = user_ids.iter().map(|uid| uid.as_str()).collect();
    u32::try_from(unique.len()).unwrap_or(u32::MAX)
}

async fn load_current_pinned_ids(room: &Room) -> Vec<String> {
    let raw_ids = if let Some(cached) = room.pinned_event_ids() {
        cached
    } else {
        room.load_pinned_events()
            .await
            .ok()
            .flatten()
            .unwrap_or_default()
    };
    dedup_pinned_ids(raw_ids.into_iter().map(|id| id.to_string()).collect())
}

fn dedup_pinned_ids(raw: Vec<String>) -> Vec<String> {
    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for id in raw {
        let trimmed = id.trim();
        if trimmed.starts_with('$') && seen.insert(trimmed.to_string()) {
            out.push(trimmed.to_string());
        }
    }
    if out.len() > MAX_PINNED_EVENT_IDS {
        let keep_from = out.len() - MAX_PINNED_EVENT_IDS;
        out.drain(..keep_from);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dedup_pinned_ids_preserves_order_filters_invalid_and_caps_newest() {
        let mut input = vec![
            "$ev1".to_string(),
            "not_an_event".to_string(),
            "$ev2".to_string(),
            "$ev1".to_string(),
            " $ev3 ".to_string(),
        ];
        assert_eq!(
            dedup_pinned_ids(input.clone()),
            vec!["$ev1".to_string(), "$ev2".to_string(), "$ev3".to_string()]
        );

        input.clear();
        for idx in 0..65 {
            input.push(format!("$ev_{idx}"));
        }
        let capped = dedup_pinned_ids(input);
        assert_eq!(capped.len(), MAX_PINNED_EVENT_IDS);
        assert_eq!(capped.first().map(String::as_str), Some("$ev_15"));
        assert_eq!(capped.last().map(String::as_str), Some("$ev_64"));
    }

    #[test]
    fn counts_distinct_active_call_participants_across_devices() {
        let Ok(alice) = "@alice:mishmi.sh".parse::<OwnedUserId>() else {
            return;
        };
        let Ok(bob) = "@bob:mishmi.sh".parse::<OwnedUserId>() else {
            return;
        };
        assert_eq!(count_distinct_call_participants(&[]), 0);
        assert_eq!(
            count_distinct_call_participants(&[alice.clone(), alice, bob]),
            2
        );
    }
}
