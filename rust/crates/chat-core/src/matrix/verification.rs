use std::collections::{HashMap, HashSet};
use std::pin::Pin;
use std::sync::{Arc, Mutex};
use std::time::{SystemTime, UNIX_EPOCH};

use futures_util::{Stream, StreamExt};
use matrix_sdk::Client;
use matrix_sdk::encryption::VerificationState;
use matrix_sdk::encryption::verification::{
    CancelInfo, SasState, SasVerification, Verification, VerificationRequest,
    VerificationRequestState,
};
use matrix_sdk::ruma::UserId;
use matrix_sdk::ruma::events::key::verification::VerificationMethod;
use matrix_sdk::ruma::events::key::verification::request::ToDeviceKeyVerificationRequestEvent;
use matrix_sdk::ruma::events::room::message::{MessageType, OriginalSyncRoomMessageEvent};
use tokio::sync::broadcast;
use tokio::task::JoinHandle;

use crate::error::{ChatError, ChatResult};

use super::LiveMatrixSession;

const MAX_INCOMING_VERIFICATION_AGE_MS: u64 = 120_000;

/// Single emoji entry in a 7-emoji Matrix SAS verification comparison.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VerificationEmoji {
    pub symbol: String,
    pub description: String,
}

/// High-level UI stage for an interactive SAS verification session.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VerificationStage {
    Requested,
    WaitingForOther,
    Ready,
    ShowingEmojis,
    Confirmed,
    Done,
    Cancelled,
}

/// Snapshot emitted whenever an active SAS verification changes state.
#[derive(Debug, Clone)]
pub struct VerificationUpdate {
    pub flow_id: String,
    pub other_user_id: String,
    pub other_display_name: String,
    pub is_self_verification: bool,
    pub is_incoming: bool,
    pub stage: VerificationStage,
    pub emojis: Vec<VerificationEmoji>,
    pub decimals: Vec<u16>,
    pub cancel_reason: Option<String>,
}

type ActiveSasStream = (SasVerification, Pin<Box<dyn Stream<Item = SasState> + Send>>);
type RequestChangeStream = Pin<Box<dyn Stream<Item = VerificationRequestState> + Send>>;

pub(super) struct ActiveVerification {
    pub(super) request: VerificationRequest,
    pub(super) sas: Option<SasVerification>,
}

struct VerificationHandlerGuard {
    client: Client,
    handles: Vec<matrix_sdk::event_handler::EventHandlerHandle>,
}

impl Drop for VerificationHandlerGuard {
    fn drop(&mut self) {
        for handle in self.handles.drain(..) {
            self.client.remove_event_handler(handle);
        }
    }
}

struct DriverContext {
    client: Client,
    active_map: Arc<tokio::sync::Mutex<HashMap<String, ActiveVerification>>>,
    locally_cancelled: Arc<Mutex<HashSet<String>>>,
    tasks_ref: Arc<Mutex<Vec<JoinHandle<()>>>>,
    tx: broadcast::Sender<VerificationUpdate>,
    rt_handle: tokio::runtime::Handle,
}

impl LiveMatrixSession {
    /// Returns the current device's cross-signing verification state:
    /// `"Verified"`, `"Unverified"`, or `"Unknown"`.
    pub fn device_verification_state(&self) -> String {
        format_verification_state(self.client.encryption().verification_state().get())
    }

    /// Returns whether the target Matrix user's cross-signing identity is verified by this account.
    pub async fn is_user_verified(&self, user_id_str: &str) -> ChatResult<bool> {
        let user_id = UserId::parse(user_id_str)
            .map_err(|e| ChatError::InvalidAddress(format!("invalid user id: {e}")))?;
        let identity = self
            .client
            .encryption()
            .get_user_identity(&user_id)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed checking user identity: {e}")))?;
        Ok(identity.is_some_and(|id| id.is_verified()))
    }

    /// Starts an interactive SAS emoji verification request with another of your own signed-in devices.
    pub async fn request_self_verification(&self) -> ChatResult<String> {
        let own_uid = self
            .client
            .user_id()
            .ok_or(ChatError::NotAuthenticated)?
            .to_owned();
        self.request_verification_for_user_id(&own_uid).await
    }

    /// Starts an interactive SAS emoji verification request with another Matrix user.
    pub async fn request_user_verification(&self, user_id_str: &str) -> ChatResult<String> {
        let user_id = UserId::parse(user_id_str)
            .map_err(|e| ChatError::InvalidAddress(format!("invalid user id: {e}")))?;
        self.request_verification_for_user_id(&user_id).await
    }

    async fn request_verification_for_user_id(&self, user_id: &UserId) -> ChatResult<String> {
        // Prevent duplicate concurrent verification requests which would auto-cancel both in SDK
        {
            let guard = self.active_verifications.lock().await;
            if guard
                .values()
                .any(|v| !v.request.is_done() && !v.request.is_cancelled())
            {
                return Err(ChatError::Protocol(
                    "a verification is already in progress".to_string(),
                ));
            }
        }

        let identity = match self
            .client
            .encryption()
            .get_user_identity(user_id)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed loading identity: {e}")))?
        {
            Some(id) => id,
            None => self
                .client
                .encryption()
                .request_user_identity(user_id)
                .await
                .map_err(|e| ChatError::Network(format!("failed fetching identity keys: {e}")))?
                .ok_or_else(|| {
                    ChatError::Protocol(
                        "user has no encryption identity ready to verify yet".to_string(),
                    )
                })?,
        };

        let request = identity
            .request_verification_with_methods(vec![VerificationMethod::SasV1])
            .await
            .map_err(|e| ChatError::Protocol(format!("failed starting verification: {e}")))?;

        let flow_id = request.flow_id().to_string();
        spawn_verification_driver(self.verification_driver_context(), request, false).await;
        Ok(flow_id)
    }

    /// Accepts an incoming verification request using SAS emoji comparison.
    pub async fn accept_verification(&self, flow_id: &str) -> ChatResult<()> {
        let request = {
            let guard = self.active_verifications.lock().await;
            guard.get(flow_id).map(|e| e.request.clone())
        }
        .ok_or_else(|| ChatError::Protocol("verification session no longer active".to_string()))?;

        if request.is_done() || request.is_cancelled() || request.is_passive() {
            return Err(ChatError::Protocol(
                "verification session is no longer available".to_string(),
            ));
        }

        if let Some(methods) = request.their_supported_methods()
            && !methods.is_empty()
            && !methods.contains(&VerificationMethod::SasV1)
        {
            let _ = request.cancel().await;
            return Err(ChatError::Protocol(
                "emoji verification is not supported by the other device".to_string(),
            ));
        }

        request
            .accept_with_methods(vec![VerificationMethod::SasV1])
            .await
            .map_err(|e| ChatError::Protocol(format!("failed accepting verification: {e}")))?;
        Ok(())
    }

    /// Confirms that the 7 displayed emojis match on both devices.
    pub async fn confirm_verification_emojis(&self, flow_id: &str) -> ChatResult<()> {
        let sas = {
            let guard = self.active_verifications.lock().await;
            guard.get(flow_id).and_then(|e| e.sas.clone())
        }
        .ok_or_else(|| ChatError::Protocol("emoji comparison is not ready yet".to_string()))?;

        sas.confirm()
            .await
            .map_err(|e| ChatError::Protocol(format!("failed confirming emojis: {e}")))?;
        Ok(())
    }

    /// Reports that the displayed emojis did NOT match and cancels the verification.
    pub async fn mismatch_verification_emojis(&self, flow_id: &str) -> ChatResult<()> {
        let entry = {
            let guard = self.active_verifications.lock().await;
            guard
                .get(flow_id)
                .map(|e| (e.request.clone(), e.sas.clone()))
        };
        if let Some((request, sas)) = entry {
            if let Some(sas_ver) = sas {
                sas_ver
                    .mismatch()
                    .await
                    .map_err(|e| ChatError::Protocol(format!("failed reporting mismatch: {e}")))?;
            } else {
                request
                    .cancel()
                    .await
                    .map_err(|e| ChatError::Protocol(format!("failed cancelling verification: {e}")))?;
            }
        }
        Ok(())
    }

    /// Cancels an active verification request or SAS comparison cleanly without re-opening the UI.
    pub async fn cancel_verification(&self, flow_id: &str) -> ChatResult<()> {
        if let Ok(mut cancelled) = self.locally_cancelled_verifications.lock() {
            cancelled.insert(flow_id.to_string());
        }
        let entry = {
            let mut guard = self.active_verifications.lock().await;
            guard.remove(flow_id)
        };
        if let Some(active) = entry {
            if let Some(sas) = active.sas {
                let _ = sas.cancel().await;
            } else {
                let _ = active.request.cancel().await;
            }
        }
        Ok(())
    }

    /// Subscribes to all incoming/outgoing interactive verification updates and reactive
    /// device verification state transitions (`Verified` / `Unverified` / `Unknown`).
    pub fn subscribe_verification_updates<F, S>(
        &self,
        on_update: F,
        on_device_state: S,
    ) -> JoinHandle<()>
    where
        F: Fn(VerificationUpdate) + Send + Sync + 'static,
        S: Fn(String) + Send + Sync + 'static,
    {
        let to_device_handler = self.install_to_device_verification_handler();
        let room_handler = self.install_room_verification_handler();

        // Construct handler guard before spawning so immediate abort still unregisters handlers
        let guard = VerificationHandlerGuard {
            client: self.client.clone(),
            handles: vec![to_device_handler, room_handler],
        };
        let mut rx = self.verification_tx.subscribe();
        let state_subscriber = self.client.encryption().verification_state();
        let initial_state = format_verification_state(state_subscriber.get());

        self.rt_handle.spawn(async move {
            let _guard = guard;
            on_device_state(initial_state);

            let mut state_stream = state_subscriber;
            loop {
                tokio::select! {
                    recv = rx.recv() => {
                        match recv {
                            Ok(update) => on_update(update),
                            Err(broadcast::error::RecvError::Lagged(_)) => {}
                            Err(broadcast::error::RecvError::Closed) => break,
                        }
                    }
                    next_state = state_stream.next() => {
                        if let Some(st) = next_state {
                            on_device_state(format_verification_state(st));
                        } else {
                            break;
                        }
                    }
                }
            }
        })
    }

    fn verification_driver_context(&self) -> DriverContext {
        DriverContext {
            client: self.client.clone(),
            active_map: Arc::clone(&self.active_verifications),
            locally_cancelled: Arc::clone(&self.locally_cancelled_verifications),
            tasks_ref: Arc::clone(&self.verification_tasks),
            tx: self.verification_tx.clone(),
            rt_handle: self.rt_handle.clone(),
        }
    }

    fn install_to_device_verification_handler(
        &self,
    ) -> matrix_sdk::event_handler::EventHandlerHandle {
        let ctx_client = self.client.clone();
        let active_map = Arc::clone(&self.active_verifications);
        let locally_cancelled = Arc::clone(&self.locally_cancelled_verifications);
        let tasks_ref = Arc::clone(&self.verification_tasks);
        let tx = self.verification_tx.clone();
        let rt_handle = self.rt_handle.clone();
        self.client
            .add_event_handler(move |ev: ToDeviceKeyVerificationRequestEvent| {
                let ctx = DriverContext {
                    client: ctx_client.clone(),
                    active_map: Arc::clone(&active_map),
                    locally_cancelled: Arc::clone(&locally_cancelled),
                    tasks_ref: Arc::clone(&tasks_ref),
                    tx: tx.clone(),
                    rt_handle: rt_handle.clone(),
                };
                async move {
                    let flow_id = ev.content.transaction_id.as_str();
                    if let Some(request) = ctx
                        .client
                        .encryption()
                        .get_verification_request(&ev.sender, flow_id)
                        .await
                    {
                        if request.is_done() || request.is_cancelled() || request.is_passive() {
                            return;
                        }
                        spawn_verification_driver(ctx, request, true).await;
                    }
                }
            })
    }

    fn install_room_verification_handler(&self) -> matrix_sdk::event_handler::EventHandlerHandle {
        let ctx_client = self.client.clone();
        let active_map = Arc::clone(&self.active_verifications);
        let locally_cancelled = Arc::clone(&self.locally_cancelled_verifications);
        let tasks_ref = Arc::clone(&self.verification_tasks);
        let tx = self.verification_tx.clone();
        let own_uid = self.client.user_id().map(ToString::to_string);
        let rt_handle = self.rt_handle.clone();
        self.client
            .add_event_handler(move |ev: OriginalSyncRoomMessageEvent| {
                let ctx = DriverContext {
                    client: ctx_client.clone(),
                    active_map: Arc::clone(&active_map),
                    locally_cancelled: Arc::clone(&locally_cancelled),
                    tasks_ref: Arc::clone(&tasks_ref),
                    tx: tx.clone(),
                    rt_handle: rt_handle.clone(),
                };
                let own_uid = own_uid.clone();
                async move {
                    if !matches!(ev.content.msgtype, MessageType::VerificationRequest(_)) {
                        return;
                    }
                    if own_uid.as_deref() == Some(ev.sender.as_str()) {
                        return;
                    }
                    let ev_ts_ms = u64::from(ev.origin_server_ts.get());
                    let now_ms = SystemTime::now()
                        .duration_since(UNIX_EPOCH)
                        .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(u64::MAX));
                    if now_ms > 0
                        && now_ms.saturating_sub(ev_ts_ms) > MAX_INCOMING_VERIFICATION_AGE_MS
                    {
                        return;
                    }
                    let flow_id = ev.event_id.as_str();
                    if let Some(request) = ctx
                        .client
                        .encryption()
                        .get_verification_request(&ev.sender, flow_id)
                        .await
                    {
                        if request.is_done() || request.is_cancelled() || request.is_passive() {
                            return;
                        }
                        spawn_verification_driver(ctx, request, true).await;
                    }
                }
            })
    }
}

async fn spawn_verification_driver(
    ctx: DriverContext,
    request: VerificationRequest,
    is_incoming: bool,
) {
    let flow_id = request.flow_id().to_string();
    {
        let mut map = ctx.active_map.lock().await;
        if map.contains_key(&flow_id) {
            return;
        }
        map.insert(
            flow_id.clone(),
            ActiveVerification {
                request: request.clone(),
                sas: None,
            },
        );
    }

    // Subscribe to request.changes() BEFORE any .await or reading request.state() so no
    // intermediate transition can ever be missed.
    let req_changes: RequestChangeStream = Box::pin(request.changes());
    let other_user_id = request.other_user_id().to_string();
    let is_self = request.is_self_verification();
    let other_display_name =
        resolve_peer_display_name(&ctx.client, request.other_user_id(), is_self).await;

    let active_map = Arc::clone(&ctx.active_map);
    let locally_cancelled = Arc::clone(&ctx.locally_cancelled);
    let tx = ctx.tx.clone();

    let handle = ctx.rt_handle.spawn(async move {
        let emit = |stage: VerificationStage,
                    emojis: Vec<VerificationEmoji>,
                    decimals: Vec<u16>,
                    cancel_reason: Option<String>| {
            if stage == VerificationStage::Cancelled
                && locally_cancelled
                    .lock()
                    .is_ok_and(|set| set.contains(&flow_id))
            {
                return;
            }
            let _ = tx.send(VerificationUpdate {
                flow_id: flow_id.clone(),
                other_user_id: other_user_id.clone(),
                other_display_name: other_display_name.clone(),
                is_self_verification: is_self,
                is_incoming,
                stage,
                emojis,
                decimals,
                cancel_reason,
            });
        };

        run_verification_loop(&request, req_changes, &flow_id, &active_map, &emit).await;

        active_map.lock().await.remove(&flow_id);
        if let Ok(mut cancelled) = locally_cancelled.lock() {
            cancelled.remove(&flow_id);
        }
    });

    if let Ok(mut list) = ctx.tasks_ref.lock() {
        list.retain(|h| !h.is_finished());
        list.push(handle);
    }
}

async fn run_verification_loop<F>(
    request: &VerificationRequest,
    mut req_changes: RequestChangeStream,
    flow_id: &str,
    active_map: &Arc<tokio::sync::Mutex<HashMap<String, ActiveVerification>>>,
    emit: &F,
) where
    F: Fn(VerificationStage, Vec<VerificationEmoji>, Vec<u16>, Option<String>),
{
    let mut active_sas: Option<ActiveSasStream> = None;
    let mut started_sas = false;

    // Drive initial request state and then select concurrently over request.changes() and
    // active sas.changes() so simultaneous start_sas tie-breakers (`replace_sas`) are handled.
    let initial_state = request.state();
    let mut done = handle_request_state(
        request,
        initial_state,
        flow_id,
        active_map,
        &mut started_sas,
        &mut active_sas,
        emit,
    )
    .await;

    while !done {
        if let Some((ref sas, ref mut sas_stream)) = active_sas {
            let sas_clone = sas.clone();
            tokio::select! {
                next_req = req_changes.next() => {
                    let Some(state) = next_req else { break };
                    done = handle_request_state(
                        request,
                        state,
                        flow_id,
                        active_map,
                        &mut started_sas,
                        &mut active_sas,
                        emit,
                    ).await;
                }
                next_sas = sas_stream.next() => {
                    match next_sas {
                        Some(sas_state) => {
                            done = handle_sas_state(&sas_clone, sas_state, emit).await;
                        }
                        None => {
                            active_sas = None;
                        }
                    }
                }
            }
        } else {
            let Some(state) = req_changes.next().await else {
                break;
            };
            done = handle_request_state(
                request,
                state,
                flow_id,
                active_map,
                &mut started_sas,
                &mut active_sas,
                emit,
            )
            .await;
        }
    }
}

#[allow(clippy::too_many_arguments)]
async fn handle_request_state<F>(
    request: &VerificationRequest,
    state: VerificationRequestState,
    flow_id: &str,
    active_map: &Arc<tokio::sync::Mutex<HashMap<String, ActiveVerification>>>,
    started_sas: &mut bool,
    active_sas: &mut Option<ActiveSasStream>,
    emit: &F,
) -> bool
where
    F: Fn(VerificationStage, Vec<VerificationEmoji>, Vec<u16>, Option<String>),
{
    match state {
        VerificationRequestState::Created { .. } => {
            emit(VerificationStage::WaitingForOther, Vec::new(), Vec::new(), None);
            false
        }
        VerificationRequestState::Requested { .. } => {
            emit(VerificationStage::Requested, Vec::new(), Vec::new(), None);
            false
        }
        VerificationRequestState::Ready { .. } => {
            emit(VerificationStage::Ready, Vec::new(), Vec::new(), None);
            if !*started_sas {
                *started_sas = true;
                match request.start_sas().await {
                    Ok(Some(sas)) => {
                        return attach_sas_stream(sas, flow_id, active_map, active_sas, emit).await;
                    }
                    Ok(None) => {
                        let _ = request.cancel().await;
                        emit(
                            VerificationStage::Cancelled,
                            Vec::new(),
                            Vec::new(),
                            Some("Emoji verification isn't supported by the other device".to_string()),
                        );
                        return true;
                    }
                    Err(_) => {
                        let _ = request.cancel().await;
                        emit(
                            VerificationStage::Cancelled,
                            Vec::new(),
                            Vec::new(),
                            Some("Couldn't start emoji check".to_string()),
                        );
                        return true;
                    }
                }
            }
            false
        }
        VerificationRequestState::Transitioned { verification } => {
            if let Verification::SasV1(sas) = verification {
                return attach_sas_stream(sas, flow_id, active_map, active_sas, emit).await;
            }
            false
        }
        VerificationRequestState::Done => {
            emit(VerificationStage::Done, Vec::new(), Vec::new(), None);
            true
        }
        VerificationRequestState::Cancelled(info) => {
            emit(
                VerificationStage::Cancelled,
                Vec::new(),
                Vec::new(),
                Some(format_cancel_reason(&info)),
            );
            true
        }
    }
}

async fn attach_sas_stream<F>(
    sas: SasVerification,
    flow_id: &str,
    active_map: &Arc<tokio::sync::Mutex<HashMap<String, ActiveVerification>>>,
    active_sas: &mut Option<ActiveSasStream>,
    emit: &F,
) -> bool
where
    F: Fn(VerificationStage, Vec<VerificationEmoji>, Vec<u16>, Option<String>),
{
    // Subscribe to sas.changes() BEFORE calling sas.accept() or reading sas.state()
    let sas_stream: Pin<Box<dyn Stream<Item = SasState> + Send>> = Box::pin(sas.changes());
    {
        let mut map = active_map.lock().await;
        if let Some(entry) = map.get_mut(flow_id) {
            entry.sas = Some(sas.clone());
        }
    }

    if !sas.we_started() && sas.accept().await.is_err() {
        let _ = sas.cancel().await;
        emit(
            VerificationStage::Cancelled,
            Vec::new(),
            Vec::new(),
            Some("Couldn't start emoji check".to_string()),
        );
        return true;
    }

    let current_state = sas.state();
    *active_sas = Some((sas.clone(), sas_stream));
    handle_sas_state(&sas, current_state, emit).await
}

/// Returns `true` when the SAS verification reached a terminal state (`Done` or `Cancelled`).
async fn handle_sas_state<F>(sas: &SasVerification, state: SasState, emit: &F) -> bool
where
    F: Fn(VerificationStage, Vec<VerificationEmoji>, Vec<u16>, Option<String>),
{
    match state {
        SasState::Created { .. } | SasState::Accepted { .. } => {
            emit(VerificationStage::WaitingForOther, Vec::new(), Vec::new(), None);
            false
        }
        SasState::Started { .. } => {
            if !sas.we_started() && sas.accept().await.is_err() {
                let _ = sas.cancel().await;
                emit(
                    VerificationStage::Cancelled,
                    Vec::new(),
                    Vec::new(),
                    Some("Couldn't start emoji check".to_string()),
                );
                return true;
            }
            emit(VerificationStage::WaitingForOther, Vec::new(), Vec::new(), None);
            false
        }
        SasState::KeysExchanged { emojis, decimals } => {
            let mapped_emojis: Vec<VerificationEmoji> = emojis
                .map(|e| {
                    e.emojis
                        .into_iter()
                        .map(|em| VerificationEmoji {
                            symbol: em.symbol.to_string(),
                            description: em.description.to_string(),
                        })
                        .collect()
                })
                .unwrap_or_default();
            let mapped_decimals = vec![decimals.0, decimals.1, decimals.2];
            emit(
                VerificationStage::ShowingEmojis,
                mapped_emojis,
                mapped_decimals,
                None,
            );
            false
        }
        SasState::Confirmed => {
            emit(VerificationStage::Confirmed, Vec::new(), Vec::new(), None);
            false
        }
        SasState::Done { .. } => {
            emit(VerificationStage::Done, Vec::new(), Vec::new(), None);
            true
        }
        SasState::Cancelled(info) => {
            emit(
                VerificationStage::Cancelled,
                Vec::new(),
                Vec::new(),
                Some(format_cancel_reason(&info)),
            );
            true
        }
    }
}

fn format_verification_state(state: VerificationState) -> String {
    match state {
        VerificationState::Verified => "Verified".to_string(),
        VerificationState::Unverified => "Unverified".to_string(),
        VerificationState::Unknown => "Unknown".to_string(),
    }
}

async fn resolve_peer_display_name(client: &Client, user_id: &UserId, is_self: bool) -> String {
    if is_self {
        return "your other device".to_string();
    }
    for room in client.joined_rooms() {
        if let Ok(Some(member)) = room.get_member_no_sync(user_id).await
            && let Some(name) = member.display_name()
            && !name.trim().is_empty()
        {
            return name.trim().to_string();
        }
    }
    fallback_localpart(user_id.as_str())
}

fn fallback_localpart(user_id: &str) -> String {
    user_id
        .trim()
        .trim_start_matches('@')
        .split(':')
        .next()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map_or_else(|| "Contact".to_string(), ToString::to_string)
}

fn format_cancel_reason(info: &CancelInfo) -> String {
    format_cancel_code(info.cancel_code().as_str())
}

fn format_cancel_code(code: &str) -> String {
    match code {
        "m.timeout" => "Verification timed out".to_string(),
        "m.mismatched_sas" => "Emojis did not match".to_string(),
        "m.accepted" => "Accepted on another device".to_string(),
        "m.key_mismatch" | "m.mismatched_commitment" | "m.mismatched_keys" => {
            "Security keys did not match".to_string()
        }
        _ => "Verification cancelled".to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_matrix_cancel_codes_to_plain_english() {
        assert_eq!(format_cancel_code("m.timeout"), "Verification timed out");
        assert_eq!(format_cancel_code("m.mismatched_sas"), "Emojis did not match");
        assert_eq!(format_cancel_code("m.accepted"), "Accepted on another device");
        assert_eq!(format_cancel_code("m.user"), "Verification cancelled");
        assert_eq!(format_cancel_code("m.unknown_code"), "Verification cancelled");
    }

    #[test]
    fn extracts_clean_localpart_fallback() {
        assert_eq!(fallback_localpart("@alice:mishmi.sh"), "alice");
        assert_eq!(fallback_localpart("@:mishmi.sh"), "Contact");
        assert_eq!(fallback_localpart(""), "Contact");
    }
}
