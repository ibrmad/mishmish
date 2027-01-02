use std::path::Path;
use std::sync::Arc;

use chat_core::matrix::{
    LiveMatrixSession, PendingOidcLogin, download_gif_to_file, search_gifs,
};
use tokio::sync::Mutex as AsyncMutex;

use crate::listeners::{
    FfiCallKeyListener, FfiCallSignalListener, FfiNotificationListener, FfiPinnedEventsListener,
    FfiRoomListListener, FfiSessionChangeListener, FfiSubscription, FfiSyncStateListener,
    FfiTimelineListener, FfiTypingListener, FfiVerificationListener,
};
use crate::types::{
    FfiAccountDevice, FfiChatError, FfiDeleteDeviceOutcome, FfiDirectoryUser, FfiGifSearchItem,
    FfiHomeserverInfo, FfiLinkPreview, FfiLiveKitJoinInfo, FfiOwnProfile, FfiPushNotification,
    FfiRoomDetails, FfiRoomSummary, FfiSearchHit, FfiSpaceSummary, FfiStickerPack, FfiTimelineRow,
};

/// Live authenticated Matrix 2.0 session exported across `UniFFI` to Kotlin & Swift.
#[derive(Debug, uniffi::Object)]
pub struct FfiMatrixSession {
    inner: LiveMatrixSession,
}

#[uniffi::export(async_runtime = "tokio")]
impl FfiMatrixSession {
    #[uniffi::constructor]
    pub async fn login_password(
        homeserver_url: String,
        username: String,
        password: String,
        data_dir: String,
        passphrase: Option<String>,
    ) -> Result<Arc<Self>, FfiChatError> {
        let inner = LiveMatrixSession::login_password(
            &homeserver_url,
            &username,
            &password,
            Path::new(&data_dir),
            passphrase.as_deref(),
        )
        .await?;
        Ok(Arc::new(Self { inner }))
    }

    #[uniffi::constructor]
    pub async fn register_with_token(
        homeserver_url: String,
        username: String,
        password: String,
        invite_token: String,
        data_dir: String,
        passphrase: Option<String>,
    ) -> Result<Arc<Self>, FfiChatError> {
        let inner = LiveMatrixSession::register_with_token(
            &homeserver_url,
            &username,
            &password,
            &invite_token,
            Path::new(&data_dir),
            passphrase.as_deref(),
        )
        .await?;
        Ok(Arc::new(Self { inner }))
    }

    #[uniffi::constructor]
    pub async fn restore_session(
        persisted_json: String,
        data_dir: String,
        passphrase: Option<String>,
    ) -> Result<Arc<Self>, FfiChatError> {
        let inner = LiveMatrixSession::restore_session(
            &persisted_json,
            Path::new(&data_dir),
            passphrase.as_deref(),
        )
        .await?;
        Ok(Arc::new(Self { inner }))
    }

    pub fn user_id(&self) -> Option<String> {
        self.inner.user_id()
    }

    pub fn export_session_json(&self) -> Result<String, FfiChatError> {
        self.inner.export_session_json().map_err(Into::into)
    }

    pub fn subscribe_session_changes(
        &self,
        listener: Arc<dyn FfiSessionChangeListener>,
    ) -> Arc<FfiSubscription> {
        let handle = self
            .inner
            .subscribe_session_changes(move |updated_json, invalidated| {
                if invalidated {
                    listener.on_session_invalidated();
                } else if let Some(json) = updated_json {
                    listener.on_tokens_refreshed(json);
                }
            });
        FfiSubscription::new(handle)
    }

    pub fn start_background_sync(&self) -> Result<(), FfiChatError> {
        self.inner.start_background_sync().map_err(Into::into)
    }

    pub fn subscribe_sync_state(
        &self,
        listener: Arc<dyn FfiSyncStateListener>,
    ) -> Arc<FfiSubscription> {
        let handle = self.inner.subscribe_sync_state(move |state| {
            listener.on_sync_state_changed(state.into());
        });
        FfiSubscription::new(handle)
    }

    pub async fn stop_background_sync(&self) {
        self.inner.stop_background_sync().await;
    }

    pub async fn sync_once(&self) -> Result<(), FfiChatError> {
        self.inner.sync_once().await.map_err(Into::into)
    }

    pub fn e2ee_recovery_state(&self) -> String {
        self.inner.e2ee_recovery_state()
    }

    pub fn device_verification_state(&self) -> String {
        self.inner.device_verification_state()
    }

    pub async fn is_user_verified(&self, user_id: String) -> Result<bool, FfiChatError> {
        self.inner
            .is_user_verified(&user_id)
            .await
            .map_err(Into::into)
    }

    pub async fn request_self_verification(&self) -> Result<String, FfiChatError> {
        self.inner
            .request_self_verification()
            .await
            .map_err(Into::into)
    }

    pub async fn request_user_verification(&self, user_id: String) -> Result<String, FfiChatError> {
        self.inner
            .request_user_verification(&user_id)
            .await
            .map_err(Into::into)
    }

    pub async fn accept_verification(&self, flow_id: String) -> Result<(), FfiChatError> {
        self.inner
            .accept_verification(&flow_id)
            .await
            .map_err(Into::into)
    }

    pub async fn start_verification_sas(&self, flow_id: String) -> Result<(), FfiChatError> {
        self.inner
            .start_verification_sas(&flow_id)
            .await
            .map_err(Into::into)
    }

    pub async fn scan_verification_qr(
        &self,
        flow_id: String,
        qr_bytes: Vec<u8>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .scan_verification_qr(&flow_id, &qr_bytes)
            .await
            .map_err(Into::into)
    }

    pub async fn confirm_qr_verification(&self, flow_id: String) -> Result<(), FfiChatError> {
        self.inner
            .confirm_qr_verification(&flow_id)
            .await
            .map_err(Into::into)
    }

    pub async fn confirm_verification_emojis(&self, flow_id: String) -> Result<(), FfiChatError> {
        self.inner
            .confirm_verification_emojis(&flow_id)
            .await
            .map_err(Into::into)
    }

    pub async fn mismatch_verification_emojis(&self, flow_id: String) -> Result<(), FfiChatError> {
        self.inner
            .mismatch_verification_emojis(&flow_id)
            .await
            .map_err(Into::into)
    }

    pub async fn cancel_verification(&self, flow_id: String) -> Result<(), FfiChatError> {
        self.inner
            .cancel_verification(&flow_id)
            .await
            .map_err(Into::into)
    }

    pub async fn list_devices(&self) -> Result<Vec<FfiAccountDevice>, FfiChatError> {
        let devices = self.inner.list_devices().await?;
        Ok(devices.into_iter().map(Into::into).collect())
    }

    pub async fn rename_device(
        &self,
        device_id: String,
        display_name: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .rename_device(&device_id, &display_name)
            .await
            .map_err(Into::into)
    }

    pub async fn delete_device(
        &self,
        device_id: String,
        password: Option<String>,
    ) -> Result<FfiDeleteDeviceOutcome, FfiChatError> {
        self.inner
            .delete_device(&device_id, password.as_deref())
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn subscribe_verification_updates(
        &self,
        listener: Arc<dyn FfiVerificationListener>,
    ) -> Arc<FfiSubscription> {
        let update_listener = Arc::clone(&listener);
        let state_listener = listener;
        let handle = self.inner.subscribe_verification_updates(
            move |update| {
                update_listener.on_verification_update(update.into());
            },
            move |state| {
                state_listener.on_device_verification_state_changed(state);
            },
        );
        FfiSubscription::new(handle)
    }

    pub async fn enable_e2ee_recovery(&self) -> Result<String, FfiChatError> {
        self.inner.enable_e2ee_recovery().await.map_err(Into::into)
    }

    pub async fn recover_e2ee(&self, recovery_key: String) -> Result<(), FfiChatError> {
        self.inner
            .recover_e2ee(&recovery_key)
            .await
            .map_err(Into::into)
    }

    pub async fn create_room(&self, name: String, encrypted: bool) -> Result<String, FfiChatError> {
        self.inner
            .create_room(&name, encrypted)
            .await
            .map_err(Into::into)
    }

    pub async fn create_group_room(
        &self,
        name: String,
        topic: Option<String>,
        invite_user_ids: Vec<String>,
        encrypted: bool,
    ) -> Result<String, FfiChatError> {
        self.inner
            .create_group_room(&name, topic.as_deref(), &invite_user_ids, encrypted)
            .await
            .map_err(Into::into)
    }

    pub async fn search_user_directory(
        &self,
        search_term: String,
        limit: u32,
    ) -> Result<Vec<FfiDirectoryUser>, FfiChatError> {
        let users = self
            .inner
            .search_user_directory(&search_term, limit)
            .await?;
        Ok(users.into_iter().map(Into::into).collect())
    }

    pub async fn create_dm(&self, user_id: String) -> Result<String, FfiChatError> {
        self.inner.create_dm(&user_id).await.map_err(Into::into)
    }

    pub async fn invite_user(&self, room_id: String, user_id: String) -> Result<(), FfiChatError> {
        self.inner
            .invite_user(&room_id, &user_id)
            .await
            .map_err(Into::into)
    }

    pub async fn join_room(&self, room_id: String) -> Result<(), FfiChatError> {
        self.inner.join_room(&room_id).await.map_err(Into::into)
    }

    pub async fn get_room_details(&self, room_id: String) -> Result<FfiRoomDetails, FfiChatError> {
        self.inner
            .get_room_details(&room_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn get_own_profile(&self) -> Result<FfiOwnProfile, FfiChatError> {
        self.inner
            .get_own_profile()
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn set_own_display_name(&self, display_name: String) -> Result<(), FfiChatError> {
        self.inner
            .set_own_display_name(&display_name)
            .await
            .map_err(Into::into)
    }

    pub async fn upload_own_avatar(
        &self,
        file_path: String,
        mime_type: String,
    ) -> Result<String, FfiChatError> {
        self.inner
            .upload_own_avatar(Path::new(&file_path), &mime_type)
            .await
            .map_err(Into::into)
    }

    pub async fn remove_own_avatar(&self) -> Result<(), FfiChatError> {
        self.inner.remove_own_avatar().await.map_err(Into::into)
    }

    pub async fn upload_room_avatar(
        &self,
        room_id: String,
        file_path: String,
        mime_type: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .upload_room_avatar(&room_id, Path::new(&file_path), &mime_type)
            .await
            .map_err(Into::into)
    }

    pub async fn rename_room(
        &self,
        room_id: String,
        new_name: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .rename_room(&room_id, &new_name)
            .await
            .map_err(Into::into)
    }

    pub async fn set_room_topic(
        &self,
        room_id: String,
        new_topic: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .set_room_topic(&room_id, &new_topic)
            .await
            .map_err(Into::into)
    }

    pub async fn set_room_pinned(&self, room_id: String, pinned: bool) -> Result<(), FfiChatError> {
        self.inner
            .set_room_pinned(&room_id, pinned)
            .await
            .map_err(Into::into)
    }

    pub async fn set_room_muted(&self, room_id: String, muted: bool) -> Result<(), FfiChatError> {
        self.inner
            .set_room_muted(&room_id, muted)
            .await
            .map_err(Into::into)
    }

    pub async fn kick_member(
        &self,
        room_id: String,
        user_id: String,
        reason: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .kick_member(&room_id, &user_id, reason.as_deref())
            .await
            .map_err(Into::into)
    }

    pub async fn ban_member(
        &self,
        room_id: String,
        user_id: String,
        reason: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .ban_member(&room_id, &user_id, reason.as_deref())
            .await
            .map_err(Into::into)
    }

    pub async fn set_member_power_level(
        &self,
        room_id: String,
        user_id: String,
        power_level: i64,
    ) -> Result<(), FfiChatError> {
        self.inner
            .set_member_power_level(&room_id, &user_id, power_level)
            .await
            .map_err(Into::into)
    }

    pub async fn leave_room(&self, room_id: String) -> Result<(), FfiChatError> {
        self.inner.leave_room(&room_id).await.map_err(Into::into)
    }

    pub fn subscribe_typing(&self, listener: Arc<dyn FfiTypingListener>) -> Arc<FfiSubscription> {
        let handle = self.inner.subscribe_typing(move |room_id, names| {
            listener.on_typing_changed(room_id, names);
        });
        FfiSubscription::new(handle)
    }

    pub fn subscribe_room_list(&self, listener: Arc<dyn FfiRoomListListener>) -> Arc<FfiSubscription> {
        let handle = self.inner.subscribe_room_list(move |rooms, spaces| {
            let mapped_rooms: Vec<FfiRoomSummary> = rooms.into_iter().map(Into::into).collect();
            let mapped_spaces: Vec<FfiSpaceSummary> = spaces.into_iter().map(Into::into).collect();
            listener.on_rooms_updated(mapped_rooms, mapped_spaces);
        });
        FfiSubscription::new(handle)
    }

    pub async fn subscribe_timeline(
        &self,
        room_id: String,
        listener: Arc<dyn FfiTimelineListener>,
    ) -> Result<Arc<FfiSubscription>, FfiChatError> {
        let handle = self
            .inner
            .subscribe_timeline(&room_id, move |rows| {
                let mapped: Vec<FfiTimelineRow> = rows.into_iter().map(Into::into).collect();
                listener.on_timeline_updated(mapped);
            })
            .await?;
        Ok(FfiSubscription::new(handle))
    }

    pub async fn paginate_backwards(&self, room_id: String, limit: u16) -> Result<bool, FfiChatError> {
        self.inner
            .paginate_room_backwards(&room_id, limit)
            .await
            .map_err(Into::into)
    }

    pub async fn subscribe_thread_timeline(
        &self,
        room_id: String,
        thread_root_id: String,
        listener: Arc<dyn FfiTimelineListener>,
    ) -> Result<Arc<FfiSubscription>, FfiChatError> {
        let handle = self
            .inner
            .subscribe_thread_timeline(&room_id, &thread_root_id, move |rows| {
                let mapped: Vec<FfiTimelineRow> = rows.into_iter().map(Into::into).collect();
                listener.on_timeline_updated(mapped);
            })
            .await?;
        Ok(FfiSubscription::new(handle))
    }

    pub async fn paginate_thread_backwards(
        &self,
        room_id: String,
        thread_root_id: String,
        limit: u16,
    ) -> Result<bool, FfiChatError> {
        self.inner
            .paginate_thread_backwards(&room_id, &thread_root_id, limit)
            .await
            .map_err(Into::into)
    }

    pub async fn send_thread_text(
        &self,
        room_id: String,
        thread_root_id: String,
        body: String,
        reply_to_event_id: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_thread_text_message(
                &room_id,
                &thread_root_id,
                &body,
                reply_to_event_id.as_deref(),
            )
            .await
            .map_err(Into::into)
    }

    pub async fn toggle_thread_reaction(
        &self,
        room_id: String,
        thread_root_id: String,
        event_id: String,
        emoji: String,
    ) -> Result<bool, FfiChatError> {
        self.inner
            .toggle_thread_reaction(&room_id, &thread_root_id, &event_id, &emoji)
            .await
            .map_err(Into::into)
    }

    pub async fn edit_thread_text(
        &self,
        room_id: String,
        thread_root_id: String,
        event_id: String,
        new_body: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .edit_thread_text_message(&room_id, &thread_root_id, &event_id, &new_body)
            .await
            .map_err(Into::into)
    }

    pub async fn redact_thread_message(
        &self,
        room_id: String,
        thread_root_id: String,
        event_id: String,
        reason: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .redact_thread_message(&room_id, &thread_root_id, &event_id, reason.as_deref())
            .await
            .map_err(Into::into)
    }

    pub async fn send_poll(
        &self,
        room_id: String,
        question: String,
        options: Vec<String>,
        max_selections: u32,
        is_disclosed: bool,
        thread_root_id: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_poll(
                &room_id,
                &question,
                &options,
                max_selections,
                is_disclosed,
                thread_root_id.as_deref(),
            )
            .await
            .map_err(Into::into)
    }

    pub async fn vote_poll(
        &self,
        room_id: String,
        poll_start_event_id: String,
        selected_option_ids: Vec<String>,
        thread_root_id: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .vote_poll(
                &room_id,
                &poll_start_event_id,
                &selected_option_ids,
                thread_root_id.as_deref(),
            )
            .await
            .map_err(Into::into)
    }

    pub async fn end_poll(
        &self,
        room_id: String,
        poll_start_event_id: String,
        summary_text: String,
        thread_root_id: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .end_poll(
                &room_id,
                &poll_start_event_id,
                &summary_text,
                thread_root_id.as_deref(),
            )
            .await
            .map_err(Into::into)
    }

    pub async fn snapshot_rooms(&self) -> Result<Vec<FfiRoomSummary>, FfiChatError> {
        let rooms = self.inner.snapshot_rooms().await?;
        Ok(rooms.into_iter().map(Into::into).collect())
    }

    pub async fn snapshot_spaces(&self) -> Result<Vec<FfiSpaceSummary>, FfiChatError> {
        let spaces = self.inner.snapshot_spaces().await?;
        Ok(spaces.into_iter().map(Into::into).collect())
    }

    pub async fn load_timeline(
        &self,
        room_id: String,
        limit: u16,
    ) -> Result<Vec<FfiTimelineRow>, FfiChatError> {
        let rows = self.inner.load_room_timeline(&room_id, limit).await?;
        Ok(rows.into_iter().map(Into::into).collect())
    }

    pub async fn get_pinned_event_ids(&self, room_id: String) -> Result<Vec<String>, FfiChatError> {
        self.inner
            .get_pinned_event_ids(&room_id)
            .await
            .map_err(Into::into)
    }

    pub fn subscribe_pinned_events(
        &self,
        room_id: String,
        listener: Arc<dyn FfiPinnedEventsListener>,
    ) -> Result<Arc<FfiSubscription>, FfiChatError> {
        let cb_room_id = room_id.clone();
        let handle = self
            .inner
            .subscribe_pinned_events(&room_id, move |event_ids| {
                listener.on_pinned_events_changed(cb_room_id.clone(), event_ids);
            })?;
        Ok(FfiSubscription::new(handle))
    }

    pub async fn pin_message(
        &self,
        room_id: String,
        event_id: String,
    ) -> Result<Vec<String>, FfiChatError> {
        self.inner
            .pin_message(&room_id, &event_id)
            .await
            .map_err(Into::into)
    }

    pub async fn unpin_message(
        &self,
        room_id: String,
        event_id: String,
    ) -> Result<Vec<String>, FfiChatError> {
        self.inner
            .unpin_message(&room_id, &event_id)
            .await
            .map_err(Into::into)
    }

    pub async fn send_text(
        &self,
        room_id: String,
        body: String,
        reply_to_event_id: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_text_message(&room_id, &body, reply_to_event_id.as_deref())
            .await
            .map_err(Into::into)
    }

    pub async fn toggle_reaction(
        &self,
        room_id: String,
        event_id: String,
        emoji: String,
    ) -> Result<bool, FfiChatError> {
        self.inner
            .toggle_reaction(&room_id, &event_id, &emoji)
            .await
            .map_err(Into::into)
    }

    pub async fn edit_text(
        &self,
        room_id: String,
        event_id: String,
        new_body: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .edit_text_message(&room_id, &event_id, &new_body)
            .await
            .map_err(Into::into)
    }

    pub async fn redact_message(
        &self,
        room_id: String,
        event_id: String,
        reason: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .redact_message(&room_id, &event_id, reason.as_deref())
            .await
            .map_err(Into::into)
    }

    pub async fn mark_room_read(&self, room_id: String) -> Result<(), FfiChatError> {
        self.inner.mark_room_read(&room_id).await.map_err(Into::into)
    }

    pub async fn set_typing(&self, room_id: String, typing: bool) -> Result<(), FfiChatError> {
        self.inner
            .set_typing(&room_id, typing)
            .await
            .map_err(Into::into)
    }

    pub async fn send_attachment_file(
        &self,
        room_id: String,
        file_path: String,
        mime_type: String,
        caption: Option<String>,
        display_filename: Option<String>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_attachment_file(
                &room_id,
                Path::new(&file_path),
                &mime_type,
                caption.as_deref(),
                display_filename.as_deref(),
            )
            .await
            .map_err(Into::into)
    }

    pub async fn send_voice_note_file(
        &self,
        room_id: String,
        file_path: String,
        mime_type: String,
        duration_ms: u64,
        waveform: Vec<u8>,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_voice_note_file(
                &room_id,
                Path::new(&file_path),
                &mime_type,
                duration_ms,
                waveform,
            )
            .await
            .map_err(Into::into)
    }

    pub async fn send_video_note_file(
        &self,
        room_id: String,
        file_path: String,
        mime_type: String,
        duration_ms: u64,
        size_px: u32,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_video_note_file(
                &room_id,
                Path::new(&file_path),
                &mime_type,
                duration_ms,
                size_px,
            )
            .await
            .map_err(Into::into)
    }

    pub async fn fetch_link_preview(
        &self,
        url: String,
    ) -> Result<Option<FfiLinkPreview>, FfiChatError> {
        self.inner
            .fetch_link_preview(&url)
            .await
            .map(|opt| opt.map(Into::into))
            .map_err(Into::into)
    }

    pub async fn send_sticker_file(
        &self,
        room_id: String,
        body: String,
        file_path: String,
        mime_type: String,
        width: u32,
        height: u32,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_sticker_file(
                &room_id,
                &body,
                Path::new(&file_path),
                &mime_type,
                width,
                height,
            )
            .await
            .map_err(Into::into)
    }

    pub async fn upload_media_file(
        &self,
        file_path: String,
        mime_type: String,
    ) -> Result<String, FfiChatError> {
        self.inner
            .upload_media_file(Path::new(&file_path), &mime_type)
            .await
            .map_err(Into::into)
    }

    pub async fn send_sticker_mxc(
        &self,
        room_id: String,
        body: String,
        mxc_uri: String,
        mime_type: String,
        width: u32,
        height: u32,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_sticker_mxc(&room_id, &body, &mxc_uri, &mime_type, width, height)
            .await
            .map_err(Into::into)
    }

    pub async fn save_custom_stickers_json(&self, json_str: String) -> Result<(), FfiChatError> {
        self.inner
            .save_custom_stickers_json(&json_str)
            .await
            .map_err(Into::into)
    }

    pub async fn load_custom_stickers_json(&self) -> Result<Option<String>, FfiChatError> {
        self.inner
            .load_custom_stickers_json()
            .await
            .map_err(Into::into)
    }

    pub async fn list_matrix_sticker_packs(&self) -> Result<Vec<FfiStickerPack>, FfiChatError> {
        let packs = self.inner.list_matrix_sticker_packs().await?;
        Ok(packs.into_iter().map(Into::into).collect())
    }

    pub async fn fetch_livekit_join_info(
        &self,
        room_id: String,
    ) -> Result<FfiLiveKitJoinInfo, FfiChatError> {
        self.inner
            .fetch_livekit_join_info(&room_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn send_call_ring(
        &self,
        room_id: String,
        call_id: String,
        is_video: bool,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_call_ring(&room_id, &call_id, is_video)
            .await
            .map_err(Into::into)
    }

    pub async fn send_call_hangup(
        &self,
        room_id: String,
        call_id: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .send_call_hangup(&room_id, &call_id)
            .await
            .map_err(Into::into)
    }

    pub async fn join_call_membership(
        &self,
        room_id: String,
        call_id: String,
        is_video: bool,
    ) -> Result<(), FfiChatError> {
        self.inner
            .join_call_membership(&room_id, &call_id, is_video)
            .await
            .map_err(Into::into)
    }

    pub async fn leave_call_membership(&self, room_id: String) -> Result<(), FfiChatError> {
        self.inner
            .leave_call_membership(&room_id)
            .await
            .map_err(Into::into)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn distribute_call_key(
        &self,
        room_id: String,
        call_id: String,
        participant_id: String,
        key_index: u32,
        key_generation: u64,
        key_base64: String,
        target_participant_ids: Option<Vec<String>>,
    ) -> Result<u32, FfiChatError> {
        self.inner
            .distribute_call_key(
                &room_id,
                &call_id,
                &participant_id,
                key_index,
                key_generation,
                &key_base64,
                target_participant_ids.as_deref(),
            )
            .await
            .map_err(Into::into)
    }

    pub fn subscribe_call_signals(
        &self,
        listener: Arc<dyn FfiCallSignalListener>,
    ) -> Arc<FfiSubscription> {
        let handle = self.inner.subscribe_call_signals(move |event| {
            listener.on_call_signal(event.into());
        });
        FfiSubscription::new(handle)
    }

    pub fn subscribe_call_keys(
        &self,
        listener: Arc<dyn FfiCallKeyListener>,
    ) -> Arc<FfiSubscription> {
        let handle = self.inner.subscribe_call_keys(move |event| {
            listener.on_call_key(event.into());
        });
        FfiSubscription::new(handle)
    }

    pub fn subscribe_notifications(
        &self,
        listener: Arc<dyn FfiNotificationListener>,
    ) -> Arc<FfiSubscription> {
        let handle = self.inner.subscribe_incoming_notifications(move |notif| {
            listener.on_notification(notif.into());
        });
        FfiSubscription::new(handle)
    }

    pub async fn fetch_media_file(
        &self,
        mxc_uri: String,
        encrypted_file_json: Option<String>,
        thumbnail_width: Option<u32>,
        thumbnail_height: Option<u32>,
    ) -> Result<String, FfiChatError> {
        let path = self
            .inner
            .fetch_media_to_cache(
                &mxc_uri,
                encrypted_file_json.as_deref(),
                thumbnail_width,
                thumbnail_height,
            )
            .await?;
        Ok(path.to_string_lossy().to_string())
    }

    pub fn search_messages(
        &self,
        query: String,
        room_id: Option<String>,
        limit: u32,
    ) -> Result<Vec<FfiSearchHit>, FfiChatError> {
        let hits = self
            .inner
            .search_local(&query, room_id.as_deref(), limit)?;
        Ok(hits.into_iter().map(Into::into).collect())
    }

    pub async fn register_http_pusher(
        &self,
        push_key: String,
        app_id: String,
        endpoint_url: String,
        device_display_name: String,
    ) -> Result<String, FfiChatError> {
        self.inner
            .register_http_pusher(&push_key, &app_id, &endpoint_url, &device_display_name)
            .await
            .map_err(Into::into)
    }

    pub async fn unregister_http_pusher(
        &self,
        push_key: String,
        app_id: String,
    ) -> Result<(), FfiChatError> {
        self.inner
            .unregister_http_pusher(&push_key, &app_id)
            .await
            .map_err(Into::into)
    }

    pub async fn resolve_push_notification(
        &self,
        room_id: String,
        event_id: String,
    ) -> Result<Option<FfiPushNotification>, FfiChatError> {
        let resolved = self
            .inner
            .resolve_push_notification(&room_id, &event_id)
            .await?;
        Ok(resolved.map(Into::into))
    }
}

#[uniffi::export(async_runtime = "tokio")]
pub async fn ffi_discover_homeserver(raw_server: String) -> Result<FfiHomeserverInfo, FfiChatError> {
    LiveMatrixSession::discover_homeserver(&raw_server)
        .await
        .map(Into::into)
        .map_err(Into::into)
}

/// Active OIDC (`MSC3861`) browser authorization flow handle held across the browser redirect.
#[derive(Debug, uniffi::Object)]
pub struct FfiPendingOidcLogin {
    auth_url: String,
    inner: AsyncMutex<Option<PendingOidcLogin>>,
}

#[uniffi::export(async_runtime = "tokio")]
impl FfiPendingOidcLogin {
    pub fn auth_url(&self) -> String {
        self.auth_url.clone()
    }

    pub async fn matches_callback(&self, callback_url: String) -> bool {
        self.inner
            .lock()
            .await
            .as_ref()
            .is_some_and(|pending| pending.matches_callback(&callback_url))
    }

    pub async fn finish(&self, callback_url: String) -> Result<Arc<FfiMatrixSession>, FfiChatError> {
        let mut guard = self.inner.lock().await;
        let Some(ref pending_ref) = *guard else {
            return Err(FfiChatError::Core {
                reason: "Sign-in flow already completed or cancelled".to_string(),
            });
        };
        // Reject mismatched/spoofed callbacks BEFORE consuming the active flow
        if !pending_ref.matches_callback(&callback_url) {
            return Err(FfiChatError::Core {
                reason: "Sign-in callback did not match active session".to_string(),
            });
        }
        let pending = guard.take().ok_or_else(|| FfiChatError::Core {
            reason: "Sign-in flow already completed or cancelled".to_string(),
        })?;
        drop(guard);
        let session = pending.finish(&callback_url).await?;
        Ok(Arc::new(FfiMatrixSession { inner: session }))
    }

    pub async fn abort(&self) {
        if let Some(pending) = self.inner.lock().await.take() {
            pending.abort().await;
        }
    }
}

#[uniffi::export(async_runtime = "tokio")]
pub async fn ffi_start_oidc_login(
    homeserver_url: String,
    redirect_uri: String,
    data_dir: String,
    passphrase: Option<String>,
) -> Result<Arc<FfiPendingOidcLogin>, FfiChatError> {
    let pending = PendingOidcLogin::start(
        &homeserver_url,
        &redirect_uri,
        Path::new(&data_dir),
        passphrase.as_deref(),
    )
    .await?;
    let auth_url = pending.auth_url().to_string();
    Ok(Arc::new(FfiPendingOidcLogin {
        auth_url,
        inner: AsyncMutex::new(Some(pending)),
    }))
}

#[uniffi::export(async_runtime = "tokio")]
pub async fn ffi_search_gifs(
    endpoint_url: String,
    api_key: String,
    query: String,
    limit: u32,
) -> Result<Vec<FfiGifSearchItem>, FfiChatError> {
    let items = search_gifs(&endpoint_url, &api_key, &query, limit).await?;
    Ok(items.into_iter().map(Into::into).collect())
}

#[uniffi::export(async_runtime = "tokio")]
pub async fn ffi_download_gif_file(
    gif_url: String,
    dest_dir: String,
) -> Result<String, FfiChatError> {
    let path = download_gif_to_file(&gif_url, Path::new(&dest_dir)).await?;
    Ok(path.to_string_lossy().to_string())
}
