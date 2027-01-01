use std::sync::Arc;
use std::sync::atomic::Ordering;
use std::time::Duration;

use matrix_sdk::config::SyncSettings;
use matrix_sdk_ui::sync_service::State as SyncState;
use tokio::task::JoinHandle;

use crate::error::{ChatError, ChatResult};

use super::LiveMatrixSession;

/// High-level live connection state of `SyncService` exposed to native UI banners.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum SyncConnectionState {
    Idle,
    Running,
    Offline,
    Error(String),
    Terminated,
}

impl LiveMatrixSession {
    /// Starts unified `SyncService` (MSC4186 Simplified Sliding Sync + `EncryptionSyncService`)
    /// with automatic offline recovery and an exponential-backoff error supervisor.
    /// Idempotent: calling multiple times (e.g. on `onResume`) never spawns duplicate loops.
    pub fn start_background_sync(&self) -> ChatResult<()> {
        self.sync_stop_requested.store(false, Ordering::SeqCst);
        let sync_service = Arc::clone(&self.sync_service);

        if self.sync_started.swap(true, Ordering::SeqCst) {
            // Already supervised; immediately nudge start() if Idle, Offline, Terminated, or Error
            let stop_requested = Arc::clone(&self.sync_stop_requested);
            self.rt_handle.spawn(async move {
                if !stop_requested.load(Ordering::SeqCst)
                    && !matches!(sync_service.state().get(), SyncState::Running)
                {
                    sync_service.start().await;
                }
            });
            return Ok(());
        }

        let stop_requested = Arc::clone(&self.sync_stop_requested);
        let handle = self.rt_handle.spawn(async move {
            if stop_requested.load(Ordering::SeqCst) {
                return;
            }
            sync_service.start().await;
            let mut state_stream = sync_service.state();
            let mut backoff_secs = 2_u64;
            while let Some(state) = state_stream.next().await {
                if stop_requested.load(Ordering::SeqCst) {
                    break;
                }
                match state {
                    SyncState::Running => {
                        backoff_secs = 2;
                    }
                    SyncState::Error(_) | SyncState::Terminated => {
                        if !should_restart_sync(true, stop_requested.load(Ordering::SeqCst)) {
                            break;
                        }
                        tokio::time::sleep(Duration::from_secs(backoff_secs)).await;
                        if stop_requested.load(Ordering::SeqCst) {
                            break;
                        }
                        backoff_secs = (backoff_secs * 2).min(30);
                        sync_service.start().await;
                    }
                    _ => {}
                }
            }
        });

        if let Ok(mut guard) = self.sync_supervisor_handle.lock()
            && let Some(prev) = guard.replace(handle)
        {
            prev.abort();
        }
        Ok(())
    }

    /// Subscribes to live `SyncService` connection transitions so native UI can immediately show
    /// Offline / Reconnecting banners (e.g., if mobile network or `adb reverse` drops).
    pub fn subscribe_sync_state<F>(&self, on_state: F) -> JoinHandle<()>
    where
        F: Fn(SyncConnectionState) + Send + Sync + 'static,
    {
        let sync_service = Arc::clone(&self.sync_service);
        self.rt_handle.spawn(async move {
            let mut state_stream = sync_service.state();
            on_state(map_sync_state(&state_stream.get()));
            while let Some(next) = state_stream.next().await {
                on_state(map_sync_state(&next));
            }
        })
    }

    /// Stops background synchronization permanently (e.g., when signing out) and aborts the
    /// supervisor task so `SyncState::Terminated` never triggers a restart.
    pub async fn stop_background_sync(&self) {
        self.sync_stop_requested.store(true, Ordering::SeqCst);
        self.sync_started.store(false, Ordering::SeqCst);
        if let Ok(mut guard) = self.sync_supervisor_handle.lock()
            && let Some(handle) = guard.take()
        {
            handle.abort();
        }
        self.sync_service.stop().await;
    }

    /// Runs a single synchronous sync pass (useful in integration tests).
    pub async fn sync_once(&self) -> ChatResult<()> {
        self.client
            .sync_once(SyncSettings::default())
            .await
            .map_err(|e| ChatError::Network(e.to_string()))?;
        Ok(())
    }
}

const fn should_restart_sync(is_error_or_terminated: bool, stop_requested: bool) -> bool {
    is_error_or_terminated && !stop_requested
}

fn map_sync_state(state: &SyncState) -> SyncConnectionState {
    match state {
        SyncState::Idle => SyncConnectionState::Idle,
        SyncState::Running => SyncConnectionState::Running,
        SyncState::Offline => SyncConnectionState::Offline,
        SyncState::Error(e) => SyncConnectionState::Error(e.to_string()),
        SyncState::Terminated => SyncConnectionState::Terminated,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn supervisor_never_restarts_after_stop_requested() {
        assert!(should_restart_sync(true, false));
        assert!(!should_restart_sync(true, true));
        assert!(!should_restart_sync(false, false));
    }
}
