#[cfg(feature = "matrix-live")]
use std::sync::Arc;
use std::sync::Mutex;

use crate::types::{
    FfiCallKeyEvent, FfiCallSignalEvent, FfiPushNotification, FfiRoomSummary, FfiSpaceSummary,
    FfiSyncState, FfiTimelineRow, FfiVerificationUpdate,
};

/// Cancellable handle returned by real-time `UniFFI` stream subscriptions (`subscribe_room_list`, `subscribe_timeline`).
#[derive(Debug, uniffi::Object)]
pub struct FfiSubscription {
    handle: Mutex<Option<tokio::task::JoinHandle<()>>>,
}

#[cfg(feature = "matrix-live")]
impl FfiSubscription {
    pub(crate) fn new(handle: tokio::task::JoinHandle<()>) -> Arc<Self> {
        Arc::new(Self {
            handle: Mutex::new(Some(handle)),
        })
    }
}

impl Drop for FfiSubscription {
    fn drop(&mut self) {
        if let Ok(mut guard) = self.handle.lock()
            && let Some(h) = guard.take()
        {
            h.abort();
        }
    }
}

#[uniffi::export]
impl FfiSubscription {
    pub fn cancel(&self) {
        if let Ok(mut guard) = self.handle.lock()
            && let Some(h) = guard.take()
        {
            h.abort();
        }
    }
}

#[uniffi::export(with_foreign)]
pub trait FfiRoomListListener: Send + Sync {
    fn on_rooms_updated(&self, rooms: Vec<FfiRoomSummary>, spaces: Vec<FfiSpaceSummary>);
}

#[uniffi::export(with_foreign)]
pub trait FfiSessionChangeListener: Send + Sync {
    fn on_tokens_refreshed(&self, session_json: String);
    fn on_session_invalidated(&self);
}

#[uniffi::export(with_foreign)]
pub trait FfiTimelineListener: Send + Sync {
    fn on_timeline_updated(&self, rows: Vec<FfiTimelineRow>);
}

#[uniffi::export(with_foreign)]
pub trait FfiPinnedEventsListener: Send + Sync {
    fn on_pinned_events_changed(&self, room_id: String, event_ids: Vec<String>);
}

#[uniffi::export(with_foreign)]
pub trait FfiSyncStateListener: Send + Sync {
    fn on_sync_state_changed(&self, state: FfiSyncState);
}

#[uniffi::export(with_foreign)]
pub trait FfiCallSignalListener: Send + Sync {
    fn on_call_signal(&self, event: FfiCallSignalEvent);
}

#[uniffi::export(with_foreign)]
pub trait FfiCallKeyListener: Send + Sync {
    fn on_call_key(&self, event: FfiCallKeyEvent);
}

#[uniffi::export(with_foreign)]
pub trait FfiTypingListener: Send + Sync {
    fn on_typing_changed(&self, room_id: String, typing_names: Vec<String>);
}

#[uniffi::export(with_foreign)]
pub trait FfiNotificationListener: Send + Sync {
    fn on_notification(&self, notification: FfiPushNotification);
}

#[uniffi::export(with_foreign)]
pub trait FfiVerificationListener: Send + Sync {
    fn on_verification_update(&self, update: FfiVerificationUpdate);
    fn on_device_verification_state_changed(&self, state: String);
}
