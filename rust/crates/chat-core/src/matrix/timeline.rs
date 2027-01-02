use std::collections::{HashMap, HashSet};
use std::fmt::Write as _;
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use futures_util::StreamExt;
use matrix_sdk::RoomMemberships;
use matrix_sdk::room::edit::EditedContent;
use matrix_sdk::ruma::api::client::receipt::create_receipt::v3::ReceiptType;
use matrix_sdk::ruma::events::poll::start::PollKind;
use matrix_sdk::ruma::events::poll::unstable_end::UnstablePollEndEventContent;
use matrix_sdk::ruma::events::poll::unstable_response::UnstablePollResponseEventContent;
use matrix_sdk::ruma::events::poll::unstable_start::{
    NewUnstablePollStartEventContent, UnstablePollAnswer, UnstablePollAnswers,
    UnstablePollStartContentBlock, UnstablePollStartEventContent,
};
use matrix_sdk::ruma::events::room::message::{
    MessageType, RoomMessageEventContent, RoomMessageEventContentWithoutRelation,
};
use matrix_sdk::ruma::{OwnedEventId, OwnedRoomId, UInt};
use matrix_sdk_ui::timeline::{
    EventSendState, MsgLikeKind, RoomExt, Timeline, TimelineDetails, TimelineEventItemId,
    TimelineFocus, TimelineItem, TimelineItemContent, TimelineReadReceiptTracking,
};
use tokio::sync::mpsc;
use tokio::task::JoinHandle;

use crate::album_reducer::reduce_timeline;
use crate::error::{ChatError, ChatResult};
use crate::markup::{
    escape_html, extract_spoiler_placeholders, inject_spoiler_spans, parse_matrix_html,
};
use crate::matrix::media::VIDEO_NOTE_FILENAME;
use crate::models::{
    MediaInfo, MessageContent, PollOption, RawTimelineMessage, ReactionBadge, ReadReceiptUser,
    ReplyPreview, SendState, SpanKind, StyledSpan, ThreadSummaryInfo, TimelineRow,
};
use crate::search::{IndexUpsert, SearchCommand};
use crate::stickers::classify_sticker_format;

use super::LiveMatrixSession;
use super::media::{extract_media_source, extract_sticker_source};

const MAX_TIMELINE_PAGE_LIMIT: u16 = 200;
const DIFF_COALESCE_WINDOW: Duration = Duration::from_millis(16);
const MAX_COALESCED_DIFF_BATCHES: usize = 8;
const MAX_READ_RECEIPT_USERS_PER_MESSAGE: usize = 50;
const MAX_CACHED_THREAD_TIMELINES: usize = 16;
const MAX_POLL_QUESTION_CHARS: usize = 300;
const MAX_POLL_OPTION_CHARS: usize = 200;
const MAX_POLL_OPTIONS: usize = 20;

type MemberProfileMap = HashMap<String, (String, Option<String>)>;
type ItemReceiptList = Vec<(String, Option<i64>)>;

struct ActiveRoomGuard {
    active: Arc<Mutex<Option<(String, u64)>>>,
    room_id: String,
    generation: u64,
}

impl Drop for ActiveRoomGuard {
    fn drop(&mut self) {
        if let Ok(mut g) = self.active.lock()
            && g.as_ref().is_some_and(|(rid, generation)| {
                rid == &self.room_id && *generation == self.generation
            })
        {
            *g = None;
        }
    }
}

/// Pointer-keyed cache of mapped `TimelineItem`s so unchanged items across persistent
/// `eyeball_im::Vector<Arc<TimelineItem>>` diffs never re-run HTML parsing or field mapping.
struct TimelineProjectionCache {
    is_encrypted_room: bool,
    entries: HashMap<usize, (Arc<TimelineItem>, Option<RawTimelineMessage>, ItemReceiptList)>,
}

impl TimelineProjectionCache {
    fn new(is_encrypted_room: bool) -> Self {
        Self {
            is_encrypted_room,
            entries: HashMap::new(),
        }
    }
}

impl LiveMatrixSession {
    /// Subscribes to a room's live `Timeline` stream with real-time local echoes, remote messages,
    /// reactions, edits, redactions, and automatic re-decryption when Megolm keys arrive.
    pub async fn subscribe_timeline<F>(
        &self,
        room_id_str: &str,
        on_update: F,
    ) -> ChatResult<JoinHandle<()>>
    where
        F: Fn(Vec<TimelineRow>) + Send + Sync + 'static,
    {
        if let Ok(parsed_room_id) = room_id_str.parse::<OwnedRoomId>() {
            self.sync_service
                .room_list_service()
                .set_room_subscriptions(&[&parsed_room_id])
                .await;
        }

        let room = self.get_joined_room(room_id_str)?;
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let (mut items, mut diff_stream) = timeline.subscribe().await;

        let own_user_id = self.client.user_id().map(ToString::to_string);
        let search_writer_tx = self.search_writer_tx.clone();
        let room_id_owned = room_id_str.to_string();
        let mut indexed_bodies: HashMap<String, String> = HashMap::new();
        let mut emitted_removals: HashSet<String> = HashSet::new();
        let mut proj_cache = TimelineProjectionCache::new(room.encryption_state().is_encrypted());

        let mut member_profiles = collect_room_member_profiles(&room).await;
        // Emit cached items immediately (<50ms) before any network pagination
        let (initial_rows, upserts, removals) = project_timeline_items(
            &items,
            own_user_id.as_deref(),
            &room_id_owned,
            room.encryption_state().is_encrypted(),
            &member_profiles,
            &mut indexed_bodies,
            &mut emitted_removals,
            &mut proj_cache,
        );
        let mut last_read_event_id = initial_rows.first().and_then(|r| r.event_id.clone());
        flush_search_deltas(&search_writer_tx, upserts, removals).await;
        on_update(initial_rows);

        // Mark room active with a unique generation token while holding the mutex, and construct
        // ActiveRoomGuard BEFORE spawning so even a pre-poll abort drops and cleans up active_room_id.
        let active_gen = if let Ok(mut active) = self.active_room_id.lock() {
            let next_gen = self.active_room_gen.fetch_add(1, Ordering::Relaxed) + 1;
            *active = Some((room_id_owned.clone(), next_gen));
            next_gen
        } else {
            self.active_room_gen.fetch_add(1, Ordering::Relaxed) + 1
        };
        let active_guard = ActiveRoomGuard {
            active: Arc::clone(&self.active_room_id),
            room_id: room_id_owned.clone(),
            generation: active_gen,
        };
        if let Ok(mut counts) = self.live_unread_counts.lock() {
            counts.remove(&room_id_owned);
        }
        self.unread_tx.send_modify(|v| *v = v.wrapping_add(1));

        // Mark room as read when opened so unread badges clear accurately
        {
            let tl_mark = Arc::clone(&timeline);
            self.rt_handle.spawn(async move {
                let _ = tl_mark.mark_as_read(ReceiptType::Read).await;
            });
        }

        // Kick off non-blocking backward pagination if local cache has few messages
        if items.len() < 30 {
            let tl_clone = Arc::clone(&timeline);
            self.rt_handle.spawn(async move {
                let _ = tl_clone.paginate_backwards(40).await;
            });
        }

        let tl_live = Arc::clone(&timeline);
        let handle = self.rt_handle.spawn(async move {
            let _guard = active_guard;

            while let Some(diffs) = diff_stream.next().await {
                for diff in diffs {
                    diff.apply(&mut items);
                }
                // Coalesce rapid diff bursts (<=16ms / 1 frame) to avoid redundant FFI projections
                for _ in 0..MAX_COALESCED_DIFF_BATCHES {
                    match tokio::time::timeout(DIFF_COALESCE_WINDOW, diff_stream.next()).await {
                        Ok(Some(more_diffs)) => {
                            for diff in more_diffs {
                                diff.apply(&mut items);
                            }
                        }
                        Ok(None) | Err(_) => break,
                    }
                }
                if has_unknown_receipt_reader(&items, own_user_id.as_deref(), &member_profiles) {
                    member_profiles = collect_room_member_profiles(&room).await;
                }
                let (rows, upserts, removals) = project_timeline_items(
                    &items,
                    own_user_id.as_deref(),
                    &room_id_owned,
                    room.encryption_state().is_encrypted(),
                    &member_profiles,
                    &mut indexed_bodies,
                    &mut emitted_removals,
                    &mut proj_cache,
                );
                flush_search_deltas(&search_writer_tx, upserts, removals).await;
                let newest_event_id = rows.first().and_then(|r| r.event_id.clone());
                on_update(rows);
                // Only send a read receipt when a genuinely new remote event arrives
                if newest_event_id.is_some() && newest_event_id != last_read_event_id {
                    last_read_event_id = newest_event_id;
                    let _ = tl_live.mark_as_read(ReceiptType::Read).await;
                }
            }
        });

        Ok(handle)
    }

    /// Requests older messages in a room; the active `subscribe_timeline` listener receives them automatically.
    pub async fn paginate_room_backwards(&self, room_id_str: &str, limit: u16) -> ChatResult<bool> {
        let clamped_limit = limit.clamp(1, MAX_TIMELINE_PAGE_LIMIT);
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        timeline
            .paginate_backwards(clamped_limit)
            .await
            .map_err(|e| ChatError::Network(e.to_string()))
    }

    /// One-shot timeline snapshot (used primarily by tests; live UI should use `subscribe_timeline`).
    pub async fn load_room_timeline(&self, room_id_str: &str, limit: u16) -> ChatResult<Vec<TimelineRow>> {
        let clamped_limit = limit.clamp(1, MAX_TIMELINE_PAGE_LIMIT);
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let (mut items, _) = timeline.subscribe().await;

        if items.len() < usize::from(clamped_limit) {
            let _ = timeline.paginate_backwards(clamped_limit).await;
            let (refreshed, _) = timeline.subscribe().await;
            items = refreshed;
        }

        let room = self.get_joined_room(room_id_str)?;
        let is_encrypted_room = room.encryption_state().is_encrypted();
        let own_user_id = self.client.user_id().map(ToString::to_string);
        let member_profiles = collect_room_member_profiles(&room).await;
        let mut indexed = HashMap::new();
        let mut emitted_removals = HashSet::new();
        let mut proj_cache = TimelineProjectionCache::new(is_encrypted_room);
        let (rows, upserts, removals) = project_timeline_items(
            &items,
            own_user_id.as_deref(),
            room_id_str,
            is_encrypted_room,
            &member_profiles,
            &mut indexed,
            &mut emitted_removals,
            &mut proj_cache,
        );
        if let Ok(mut guard) = self.search_index.lock()
            && let Err(err) = guard.apply_batch(&upserts, &removals)
        {
            tracing::warn!("in-memory FTS snapshot update failed: {err}");
        }
        Ok(rows)
    }

    pub(super) async fn get_or_create_timeline(&self, room_id_str: &str) -> ChatResult<Arc<Timeline>> {
        {
            let guard = self.timelines.lock().await;
            if let Some(existing) = guard.get(room_id_str) {
                return Ok(Arc::clone(existing));
            }
        }

        let room = self.get_joined_room(room_id_str)?;
        let timeline = Arc::new(
            room.timeline_builder()
                .with_focus(TimelineFocus::Live {
                    hide_threaded_events: true,
                })
                .track_read_marker_and_receipts(TimelineReadReceiptTracking::AllEvents)
                .build()
                .await
                .map_err(|e| ChatError::Protocol(e.to_string()))?,
        );

        let mut guard = self.timelines.lock().await;
        guard.insert(room_id_str.to_string(), Arc::clone(&timeline));
        Ok(timeline)
    }

    pub(super) async fn get_or_create_thread_timeline(
        &self,
        room_id_str: &str,
        thread_root_id_str: &str,
    ) -> ChatResult<Arc<Timeline>> {
        let key = (room_id_str.to_string(), thread_root_id_str.to_string());
        {
            let guard = self.thread_timelines.lock().await;
            if let Some(existing) = guard.get(&key) {
                return Ok(Arc::clone(existing));
            }
        }

        let thread_id: OwnedEventId = thread_root_id_str
            .parse()
            .map_err(|_| ChatError::Protocol(format!("invalid thread_root_id: {thread_root_id_str}")))?;
        let room = self.get_joined_room(room_id_str)?;
        let timeline = Arc::new(
            room.timeline_builder()
                .with_focus(TimelineFocus::Thread { thread_id })
                .track_read_marker_and_receipts(TimelineReadReceiptTracking::AllEvents)
                .build()
                .await
                .map_err(|e| ChatError::Protocol(e.to_string()))?,
        );

        let mut guard = self.thread_timelines.lock().await;
        if guard.len() >= MAX_CACHED_THREAD_TIMELINES
            && let Some(evict_key) = guard.keys().find(|k| *k != &key).cloned()
        {
            guard.remove(&evict_key);
        }
        guard.insert(key, Arc::clone(&timeline));
        Ok(timeline)
    }

    /// Subscribes to a specific thread's live `Timeline` stream (root message + threaded replies).
    pub async fn subscribe_thread_timeline<F>(
        &self,
        room_id_str: &str,
        thread_root_id_str: &str,
        on_update: F,
    ) -> ChatResult<JoinHandle<()>>
    where
        F: Fn(Vec<TimelineRow>) + Send + Sync + 'static,
    {
        let room = self.get_joined_room(room_id_str)?;
        let timeline = self
            .get_or_create_thread_timeline(room_id_str, thread_root_id_str)
            .await?;
        let (mut items, mut diff_stream) = timeline.subscribe().await;

        let own_user_id = self.client.user_id().map(ToString::to_string);
        let search_writer_tx = self.search_writer_tx.clone();
        let room_id_owned = room_id_str.to_string();
        let mut indexed_bodies: HashMap<String, String> = HashMap::new();
        let mut emitted_removals: HashSet<String> = HashSet::new();
        let mut proj_cache = TimelineProjectionCache::new(room.encryption_state().is_encrypted());

        let mut member_profiles = collect_room_member_profiles(&room).await;
        let (initial_rows, upserts, removals) = project_timeline_items(
            &items,
            own_user_id.as_deref(),
            &room_id_owned,
            room.encryption_state().is_encrypted(),
            &member_profiles,
            &mut indexed_bodies,
            &mut emitted_removals,
            &mut proj_cache,
        );
        flush_search_deltas(&search_writer_tx, upserts, removals).await;
        on_update(initial_rows);

        if items.len() < 20 {
            let tl_clone = Arc::clone(&timeline);
            self.rt_handle.spawn(async move {
                let _ = tl_clone.paginate_backwards(30).await;
            });
        }

        let handle = self.rt_handle.spawn(async move {
            while let Some(diffs) = diff_stream.next().await {
                for diff in diffs {
                    diff.apply(&mut items);
                }
                for _ in 0..MAX_COALESCED_DIFF_BATCHES {
                    match tokio::time::timeout(DIFF_COALESCE_WINDOW, diff_stream.next()).await {
                        Ok(Some(more_diffs)) => {
                            for diff in more_diffs {
                                diff.apply(&mut items);
                            }
                        }
                        Ok(None) | Err(_) => break,
                    }
                }
                if has_unknown_receipt_reader(&items, own_user_id.as_deref(), &member_profiles) {
                    member_profiles = collect_room_member_profiles(&room).await;
                }
                let (rows, upserts, removals) = project_timeline_items(
                    &items,
                    own_user_id.as_deref(),
                    &room_id_owned,
                    room.encryption_state().is_encrypted(),
                    &member_profiles,
                    &mut indexed_bodies,
                    &mut emitted_removals,
                    &mut proj_cache,
                );
                flush_search_deltas(&search_writer_tx, upserts, removals).await;
                on_update(rows);
            }
        });

        Ok(handle)
    }

    /// Requests older messages inside a thread.
    pub async fn paginate_thread_backwards(
        &self,
        room_id_str: &str,
        thread_root_id_str: &str,
        limit: u16,
    ) -> ChatResult<bool> {
        let clamped_limit = limit.clamp(1, MAX_TIMELINE_PAGE_LIMIT);
        let timeline = self
            .get_or_create_thread_timeline(room_id_str, thread_root_id_str)
            .await?;
        timeline
            .paginate_backwards(clamped_limit)
            .await
            .map_err(|e| ChatError::Network(e.to_string()))
    }

    /// Sends a text message inside a thread (`m.thread` relation handled natively by `matrix-sdk-ui`).
    pub async fn send_thread_text_message(
        &self,
        room_id_str: &str,
        thread_root_id_str: &str,
        body: &str,
        reply_to_event_id: Option<&str>,
    ) -> ChatResult<()> {
        let timeline = self
            .get_or_create_thread_timeline(room_id_str, thread_root_id_str)
            .await?;

        if let Some(reply_id_str) = reply_to_event_id
            && let Ok(reply_event_id) = reply_id_str.parse::<OwnedEventId>()
        {
            let content = build_markdown_reply_content(body);
            timeline
                .send_reply(content, reply_event_id)
                .await
                .map_err(|e| ChatError::Protocol(e.to_string()))?;
            return Ok(());
        }

        let content = build_markdown_message_content(body);
        timeline
            .send(content.into())
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    /// Toggles an emoji reaction on an event inside a thread.
    pub async fn toggle_thread_reaction(
        &self,
        room_id_str: &str,
        thread_root_id_str: &str,
        event_id_str: &str,
        emoji: &str,
    ) -> ChatResult<bool> {
        let timeline = self
            .get_or_create_thread_timeline(room_id_str, thread_root_id_str)
            .await?;
        let event_id: OwnedEventId = event_id_str
            .parse()
            .map_err(|_| ChatError::Protocol(format!("invalid event_id: {event_id_str}")))?;
        let item_id = TimelineEventItemId::EventId(event_id);
        timeline
            .toggle_reaction(&item_id, emoji)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))
    }

    /// Edits an existing text message inside a thread (`m.replace` relation).
    pub async fn edit_thread_text_message(
        &self,
        room_id_str: &str,
        thread_root_id_str: &str,
        event_id_str: &str,
        new_body: &str,
    ) -> ChatResult<()> {
        let timeline = self
            .get_or_create_thread_timeline(room_id_str, thread_root_id_str)
            .await?;
        let event_id: OwnedEventId = event_id_str
            .parse()
            .map_err(|_| ChatError::Protocol(format!("invalid event_id: {event_id_str}")))?;
        let item_id = TimelineEventItemId::EventId(event_id);
        let content = build_markdown_reply_content(new_body);
        timeline
            .edit(&item_id, EditedContent::RoomMessage(content))
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to edit thread message: {e}")))
    }

    /// Redacts a message inside a thread.
    pub async fn redact_thread_message(
        &self,
        room_id_str: &str,
        thread_root_id_str: &str,
        event_id_str: &str,
        reason: Option<&str>,
    ) -> ChatResult<()> {
        let timeline = self
            .get_or_create_thread_timeline(room_id_str, thread_root_id_str)
            .await?;
        let event_id: OwnedEventId = event_id_str
            .parse()
            .map_err(|_| ChatError::Protocol(format!("invalid event_id: {event_id_str}")))?;
        let item_id = TimelineEventItemId::EventId(event_id);
        timeline
            .redact(&item_id, reason)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to delete message: {e}")))
    }

    /// Sends a Matrix poll (`org.matrix.msc3381.poll.start`) to the room or inside a thread.
    pub async fn send_poll(
        &self,
        room_id_str: &str,
        question: &str,
        options: &[String],
        max_selections: u32,
        is_disclosed: bool,
        thread_root_id: Option<&str>,
    ) -> ChatResult<()> {
        let clean_question: String = question.trim().chars().take(MAX_POLL_QUESTION_CHARS).collect();
        if clean_question.is_empty() {
            return Err(ChatError::Protocol("Poll question cannot be empty".to_string()));
        }
        let clean_options: Vec<String> = options
            .iter()
            .map(|opt| opt.trim().chars().take(MAX_POLL_OPTION_CHARS).collect::<String>())
            .filter(|opt| !opt.is_empty())
            .take(MAX_POLL_OPTIONS)
            .collect();
        if clean_options.len() < 2 {
            return Err(ChatError::Protocol(
                "Poll needs at least two options".to_string(),
            ));
        }

        let answers_vec: Vec<UnstablePollAnswer> = clean_options
            .iter()
            .enumerate()
            .map(|(idx, text)| UnstablePollAnswer::new(format!("opt_{}", idx + 1), text.clone()))
            .collect();
        let answers = UnstablePollAnswers::try_from(answers_vec)
            .map_err(|e| ChatError::Protocol(format!("invalid poll answers: {e}")))?;

        let clamped_max = max_selections
            .clamp(1, u32::try_from(clean_options.len()).unwrap_or(1));
        let mut block = UnstablePollStartContentBlock::new(clean_question.clone(), answers);
        block.kind = if is_disclosed {
            PollKind::Disclosed
        } else {
            PollKind::Undisclosed
        };
        block.max_selections = UInt::from(clamped_max);

        let mut fallback = clean_question;
        for (idx, opt) in clean_options.iter().enumerate() {
            let _ = write!(fallback, "\n{}. {opt}", idx + 1);
        }

        let content = UnstablePollStartEventContent::New(
            NewUnstablePollStartEventContent::plain_text(fallback, block),
        );

        let timeline = if let Some(root_id) = thread_root_id {
            self.get_or_create_thread_timeline(room_id_str, root_id).await?
        } else {
            self.get_or_create_timeline(room_id_str).await?
        };
        timeline
            .send(content.into())
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to send poll: {e}")))?;
        Ok(())
    }

    /// Sends a poll vote response (`org.matrix.msc3381.poll.response`), replacing any previous vote.
    pub async fn vote_poll(
        &self,
        room_id_str: &str,
        poll_start_event_id: &str,
        selected_option_ids: &[String],
        thread_root_id: Option<&str>,
    ) -> ChatResult<()> {
        let poll_event_id: OwnedEventId = poll_start_event_id.parse().map_err(|_| {
            ChatError::Protocol(format!("invalid poll event id: {poll_start_event_id}"))
        })?;
        let clean_ids: Vec<String> = selected_option_ids
            .iter()
            .map(|id| id.trim().to_string())
            .filter(|id| !id.is_empty())
            .take(MAX_POLL_OPTIONS)
            .collect();
        let content = UnstablePollResponseEventContent::new(clean_ids, poll_event_id);
        let timeline = if let Some(root_id) = thread_root_id {
            self.get_or_create_thread_timeline(room_id_str, root_id).await?
        } else {
            self.get_or_create_timeline(room_id_str).await?
        };
        timeline
            .send(content.into())
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to vote in poll: {e}")))?;
        Ok(())
    }

    /// Ends a poll (`org.matrix.msc3381.poll.end`) so no further votes are counted and undisclosed results reveal.
    pub async fn end_poll(
        &self,
        room_id_str: &str,
        poll_start_event_id: &str,
        summary_text: &str,
        thread_root_id: Option<&str>,
    ) -> ChatResult<()> {
        let poll_event_id: OwnedEventId = poll_start_event_id.parse().map_err(|_| {
            ChatError::Protocol(format!("invalid poll event id: {poll_start_event_id}"))
        })?;
        let fallback = if summary_text.trim().is_empty() {
            "The poll has ended.".to_string()
        } else {
            summary_text.trim().chars().take(500).collect()
        };
        let content = UnstablePollEndEventContent::new(fallback, poll_event_id);
        let timeline = if let Some(root_id) = thread_root_id {
            self.get_or_create_thread_timeline(room_id_str, root_id).await?
        } else {
            self.get_or_create_timeline(room_id_str).await?
        };
        timeline
            .send(content.into())
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to end poll: {e}")))?;
        Ok(())
    }

    /// Sends a Markdown/spoiler/plain text message via `Timeline::send` / `Timeline::send_reply`
    /// (`RoomSendQueue`), producing an instant, non-disappearing local echo that smoothly
    /// transitions `Sending -> Sent` and merges with the remote echo.
    pub async fn send_text_message(
        &self,
        room_id_str: &str,
        body: &str,
        reply_to_event_id: Option<&str>,
    ) -> ChatResult<()> {
        let timeline = self.get_or_create_timeline(room_id_str).await?;

        if let Some(reply_id_str) = reply_to_event_id
            && let Ok(reply_event_id) = reply_id_str.parse::<OwnedEventId>()
        {
            let content = build_markdown_reply_content(body);
            timeline
                .send_reply(content, reply_event_id)
                .await
                .map_err(|e| ChatError::Protocol(e.to_string()))?;
            return Ok(());
        }

        let content = build_markdown_message_content(body);
        timeline
            .send(content.into())
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    /// Toggles (adds or redacts) an emoji reaction via `Timeline::toggle_reaction`.
    pub async fn toggle_reaction(
        &self,
        room_id_str: &str,
        event_id_str: &str,
        emoji: &str,
    ) -> ChatResult<bool> {
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let event_id: OwnedEventId = event_id_str
            .parse()
            .map_err(|_| ChatError::Protocol(format!("invalid event_id: {event_id_str}")))?;
        let item_id = TimelineEventItemId::EventId(event_id);
        timeline
            .toggle_reaction(&item_id, emoji)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))
    }

    /// Edits an existing text message sent by the current user (`m.replace` relation).
    pub async fn edit_text_message(
        &self,
        room_id_str: &str,
        event_id_str: &str,
        new_body: &str,
    ) -> ChatResult<()> {
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let event_id: OwnedEventId = event_id_str
            .parse()
            .map_err(|_| ChatError::Protocol(format!("invalid event_id: {event_id_str}")))?;
        let item_id = TimelineEventItemId::EventId(event_id);
        let content = build_markdown_reply_content(new_body);
        timeline
            .edit(&item_id, EditedContent::RoomMessage(content))
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to edit message: {e}")))
    }

    /// Deletes (redacts) an existing message in the room (`m.room.redaction`).
    pub async fn redact_message(
        &self,
        room_id_str: &str,
        event_id_str: &str,
        reason: Option<&str>,
    ) -> ChatResult<()> {
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let event_id: OwnedEventId = event_id_str
            .parse()
            .map_err(|_| ChatError::Protocol(format!("invalid event_id: {event_id_str}")))?;
        let item_id = TimelineEventItemId::EventId(event_id);
        timeline
            .redact(&item_id, reason)
            .await
            .map_err(|e| ChatError::Protocol(format!("failed to delete message: {e}")))
    }

    /// Marks the room's latest message as read (sends a Matrix `m.read` receipt).
    pub async fn mark_room_read(&self, room_id_str: &str) -> ChatResult<()> {
        let timeline = self.get_or_create_timeline(room_id_str).await?;
        let _ = timeline
            .mark_as_read(ReceiptType::Read)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))?;
        Ok(())
    }

    /// Broadcasts typing state (`m.typing`) to the room.
    pub async fn set_typing(&self, room_id_str: &str, typing: bool) -> ChatResult<()> {
        let room = self.get_joined_room(room_id_str)?;
        room.typing_notice(typing)
            .await
            .map_err(|e| ChatError::Protocol(e.to_string()))
    }
}

fn render_markdown_with_spoilers(body: &str) -> Option<String> {
    let (with_tokens, prefix, spoilers) = extract_spoiler_placeholders(body);
    if spoilers.is_empty() {
        return None;
    }
    let rendered_outer = match RoomMessageEventContent::text_markdown(&with_tokens).msgtype {
        MessageType::Text(t) => t
            .formatted
            .map_or_else(|| escape_html(&with_tokens).replace('\n', "<br>"), |f| f.body),
        _ => escape_html(&with_tokens).replace('\n', "<br>"),
    };
    let rendered_spoilers: Vec<String> = spoilers
        .iter()
        .map(|inner| escape_html(inner).replace('\n', "<br>"))
        .collect();
    Some(inject_spoiler_spans(
        &rendered_outer,
        &prefix,
        &spoilers,
        &rendered_spoilers,
    ))
}

fn build_markdown_message_content(body: &str) -> RoomMessageEventContent {
    if let Some(html) = render_markdown_with_spoilers(body) {
        RoomMessageEventContent::text_html(body, html)
    } else {
        RoomMessageEventContent::text_markdown(body)
    }
}

fn build_markdown_reply_content(body: &str) -> RoomMessageEventContentWithoutRelation {
    if let Some(html) = render_markdown_with_spoilers(body) {
        RoomMessageEventContentWithoutRelation::text_html(body, html)
    } else {
        RoomMessageEventContentWithoutRelation::text_markdown(body)
    }
}

async fn flush_search_deltas(
    search_writer_tx: &mpsc::Sender<SearchCommand>,
    upserts: Vec<IndexUpsert>,
    removals: Vec<String>,
) {
    if upserts.is_empty() && removals.is_empty() {
        return;
    }
    if search_writer_tx
        .send(SearchCommand::Batch { upserts, removals })
        .await
        .is_err()
    {
        tracing::warn!("in-memory FTS writer channel closed; search delta not applied");
    }
}

async fn collect_room_member_profiles(room: &matrix_sdk::Room) -> MemberProfileMap {
    let mut profiles = HashMap::new();
    if let Ok(members) = room.members_no_sync(RoomMemberships::JOIN).await {
        for member in members {
            let uid = member.user_id().to_string();
            let display_name = member
                .display_name()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map_or_else(|| fallback_receipt_display_name(&uid), ToString::to_string);
            let avatar = member.avatar_url().map(ToString::to_string);
            profiles.insert(uid, (display_name, avatar));
        }
    }
    profiles
}

fn fallback_receipt_display_name(user_id: &str) -> String {
    user_id
        .trim()
        .trim_start_matches('@')
        .split(':')
        .next()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map_or_else(|| user_id.to_string(), ToString::to_string)
}

#[allow(clippy::too_many_arguments)]
fn project_timeline_items(
    items: &matrix_sdk_ui::eyeball_im::Vector<Arc<TimelineItem>>,
    own_user_id: Option<&str>,
    room_id: &str,
    is_encrypted_room: bool,
    member_profiles: &MemberProfileMap,
    indexed_bodies: &mut HashMap<String, String>,
    emitted_removals: &mut HashSet<String>,
    cache: &mut TimelineProjectionCache,
) -> (Vec<TimelineRow>, Vec<IndexUpsert>, Vec<String>) {
    if cache.is_encrypted_room != is_encrypted_room {
        cache.is_encrypted_room = is_encrypted_room;
        cache.entries.clear();
    }

    let mut raw_messages: Vec<(usize, RawTimelineMessage)> = Vec::with_capacity(items.len());
    let mut upserts = Vec::new();
    let mut removals = Vec::new();
    let mut next_cache = HashMap::with_capacity(items.len());
    let mut last_remote_read_idx: Option<usize> = None;
    let mut remote_read_watermarks: HashMap<String, (usize, Option<i64>)> = HashMap::new();

    for (item_idx, item) in items.iter().enumerate() {
        let ptr_key = Arc::as_ptr(item) as usize;
        let (mapped, item_receipts) = match cache.entries.get(&ptr_key) {
            Some((cached_arc, cached_val, cached_receipts)) if Arc::ptr_eq(cached_arc, item) => {
                (cached_val.clone(), cached_receipts.clone())
            }
            _ => (
                map_timeline_item(item, own_user_id, is_encrypted_room),
                extract_remote_read_receipts(item, own_user_id),
            ),
        };
        if !item_receipts.is_empty() {
            last_remote_read_idx = Some(item_idx);
            for (reader_id, ts_ms) in &item_receipts {
                remote_read_watermarks.insert(reader_id.clone(), (item_idx, *ts_ms));
            }
        }
        if let Some(ref raw) = mapped {
            record_search_delta(
                raw,
                room_id,
                indexed_bodies,
                emitted_removals,
                &mut upserts,
                &mut removals,
            );
            raw_messages.push((item_idx, raw.clone()));
        }
        next_cache.insert(ptr_key, (Arc::clone(item), mapped, item_receipts));
    }
    cache.entries = next_cache;

    apply_read_receipt_watermark(&mut raw_messages, last_remote_read_idx);
    apply_group_read_receipts(&mut raw_messages, &remote_read_watermarks, member_profiles);
    let ordered_messages: Vec<RawTimelineMessage> =
        raw_messages.into_iter().map(|(_, msg)| msg).collect();
    let mut rows = reduce_timeline(&ordered_messages);
    // Reverse so index 0 is newest for Android LazyColumn(reverseLayout = true)
    rows.reverse();
    (rows, upserts, removals)
}

fn extract_remote_read_receipts(
    item: &TimelineItem,
    own_user_id: Option<&str>,
) -> ItemReceiptList {
    let Some(me) = own_user_id else {
        return Vec::new();
    };
    let Some(ev) = item.as_event() else {
        return Vec::new();
    };
    ev.read_receipts()
        .iter()
        .filter(|(uid, _)| uid.as_str() != me)
        .map(|(uid, receipt)| {
            let ts_ms = receipt.ts.map(|ts| i64::from(ts.get()));
            (uid.to_string(), ts_ms)
        })
        .collect()
}

fn has_unknown_receipt_reader(
    items: &matrix_sdk_ui::eyeball_im::Vector<Arc<TimelineItem>>,
    own_user_id: Option<&str>,
    profiles: &MemberProfileMap,
) -> bool {
    let Some(me) = own_user_id else {
        return false;
    };
    items.iter().any(|item| {
        item.as_event().is_some_and(|ev| {
            ev.read_receipts()
                .keys()
                .any(|uid| uid.as_str() != me && !profiles.contains_key(uid.as_str()))
        })
    })
}

/// Promotes our own `Sent` messages at or before `last_remote_read_idx` to `SendState::Read`.
fn apply_read_receipt_watermark(
    messages: &mut [(usize, RawTimelineMessage)],
    last_remote_read_idx: Option<usize>,
) {
    let Some(watermark) = last_remote_read_idx else {
        return;
    };
    for (item_idx, msg) in messages {
        if *item_idx <= watermark && msg.is_own && msg.send_state == SendState::Sent {
            msg.send_state = SendState::Read;
        }
    }
}

/// Populates `read_by` on each timeline message with every remote user whose read-receipt
/// watermark is at or after that message (excluding the message's own sender).
fn apply_group_read_receipts(
    messages: &mut [(usize, RawTimelineMessage)],
    watermarks: &HashMap<String, (usize, Option<i64>)>,
    member_profiles: &MemberProfileMap,
) {
    if watermarks.is_empty() {
        return;
    }
    let mut ordered_readers: Vec<(&String, usize, Option<i64>)> = watermarks
        .iter()
        .map(|(uid, (idx, ts))| (uid, *idx, *ts))
        .collect();
    ordered_readers.sort_by(|a, b| b.2.cmp(&a.2).then_with(|| a.0.cmp(b.0)));

    for (item_idx, msg) in messages {
        if msg.event_id.is_none()
            || matches!(msg.send_state, SendState::Sending | SendState::Failed)
            || matches!(msg.content, MessageContent::Redacted)
        {
            msg.read_by.clear();
            continue;
        }
        let mut readers = Vec::new();
        for (uid, reader_watermark, ts_ms) in &ordered_readers {
            if *item_idx > *reader_watermark || uid.as_str() == msg.sender_id.as_str() {
                continue;
            }
            let (display_name, avatar_mxc) = member_profiles.get(uid.as_str()).map_or_else(
                || (fallback_receipt_display_name(uid), None),
                |(name, avatar)| (name.clone(), avatar.clone()),
            );
            readers.push(ReadReceiptUser {
                user_id: (*uid).clone(),
                display_name,
                avatar_mxc,
                timestamp_ms: *ts_ms,
            });
            if readers.len() >= MAX_READ_RECEIPT_USERS_PER_MESSAGE {
                break;
            }
        }
        msg.read_by = readers;
    }
}

fn record_search_delta(
    raw: &RawTimelineMessage,
    room_id: &str,
    indexed_bodies: &mut HashMap<String, String>,
    emitted_removals: &mut HashSet<String>,
    upserts: &mut Vec<IndexUpsert>,
    removals: &mut Vec<String>,
) {
    let Some(event_id) = raw.event_id.as_ref() else {
        return;
    };
    match &raw.content {
        MessageContent::Text { plain_body, .. } => {
            emitted_removals.remove(event_id);
            let needs_upsert = indexed_bodies
                .get(event_id)
                .is_none_or(|prev| prev != plain_body);
            if needs_upsert {
                indexed_bodies.insert(event_id.clone(), plain_body.clone());
                upserts.push(IndexUpsert {
                    room_id: room_id.to_string(),
                    event_id: event_id.clone(),
                    sender_name: raw.sender_name.clone(),
                    timestamp_ms: raw.timestamp_ms,
                    body: plain_body.clone(),
                });
            }
        }
        MessageContent::Poll {
            question, answers, ..
        } => {
            emitted_removals.remove(event_id);
            let mut searchable = question.clone();
            for ans in answers {
                searchable.push(' ');
                searchable.push_str(&ans.text);
            }
            let needs_upsert = indexed_bodies
                .get(event_id)
                .is_none_or(|prev| prev != &searchable);
            if needs_upsert {
                indexed_bodies.insert(event_id.clone(), searchable.clone());
                upserts.push(IndexUpsert {
                    room_id: room_id.to_string(),
                    event_id: event_id.clone(),
                    sender_name: raw.sender_name.clone(),
                    timestamp_ms: raw.timestamp_ms,
                    body: searchable,
                });
            }
        }
        MessageContent::Redacted => {
            // Always emit a removal on first sight per subscription so redactions arriving after
            // unsubscribe/resubscribe still purge rows indexed by an earlier subscription.
            indexed_bodies.remove(event_id);
            if emitted_removals.insert(event_id.clone()) {
                removals.push(event_id.clone());
            }
        }
        _ => {}
    }
}

#[allow(clippy::too_many_lines)]
fn map_timeline_item(
    item: &TimelineItem,
    own_user_id: Option<&str>,
    is_encrypted_room: bool,
) -> Option<RawTimelineMessage> {
    let event = item.as_event()?;

    let sender_id = event.sender().to_string();
    let sender_name = match event.sender_profile() {
        TimelineDetails::Ready(profile) => profile
            .display_name
            .clone()
            .unwrap_or_else(|| sender_id.clone()),
        _ => sender_id.clone(),
    };
    let sender_avatar_mxc = match event.sender_profile() {
        TimelineDetails::Ready(profile) => profile.avatar_url.as_ref().map(ToString::to_string),
        _ => None,
    };

    let reactions: Vec<ReactionBadge> = event
        .reactions()
        .iter()
        .map(|(key, senders)| ReactionBadge {
            key: key.clone(),
            count: u32::try_from(senders.len()).unwrap_or(u32::MAX),
            includes_me: own_user_id
                .is_some_and(|me| senders.keys().any(|uid| uid.as_str() == me)),
        })
        .collect();

    let (content, reply_to, thread_root_id, thread_summary) = match event.content() {
        TimelineItemContent::MsgLike(msg_like) => {
            let reply_preview = msg_like.in_reply_to.as_ref().map(|reply| {
                let (replied_sender, snippet) = match &reply.event {
                    TimelineDetails::Ready(embedded) => {
                        let r_sender = match &embedded.sender_profile {
                            TimelineDetails::Ready(p) => p
                                .display_name
                                .clone()
                                .unwrap_or_else(|| embedded.sender.to_string()),
                            _ => embedded.sender.to_string(),
                        };
                        let r_body = preview_for_embedded_content(&embedded.content);
                        (r_sender, r_body)
                    }
                    _ => ("Reply".to_string(), "Original message".to_string()),
                };
                ReplyPreview {
                    event_id: reply.event_id.to_string(),
                    sender_name: replied_sender,
                    body_preview: snippet,
                }
            });

            let thread_root = msg_like.thread_root.as_ref().map(ToString::to_string);
            let thread_summary = msg_like.thread_summary.as_ref().and_then(|summary| {
                if summary.num_replies == 0 {
                    return None;
                }
                let (latest_sender_name, latest_body_preview) = match &summary.latest_event {
                    TimelineDetails::Ready(embedded) => {
                        let s_name = match &embedded.sender_profile {
                            TimelineDetails::Ready(p) => p
                                .display_name
                                .clone()
                                .unwrap_or_else(|| embedded.sender.to_string()),
                            _ => embedded.sender.to_string(),
                        };
                        (s_name, preview_for_embedded_content(&embedded.content))
                    }
                    _ => (String::new(), String::new()),
                };
                Some(ThreadSummaryInfo {
                    reply_count: summary.num_replies,
                    latest_sender_name,
                    latest_body_preview,
                })
            });

            let require_encrypted_media = is_encrypted_room && event.event_id().is_some();
            let mapped = match &msg_like.kind {
                MsgLikeKind::Message(msg) => {
                    map_message_type(msg.msgtype(), msg.is_edited(), require_encrypted_media)
                }
                MsgLikeKind::Sticker(sticker) => {
                    let s = sticker.content();
                    let (mxc_uri, encrypted_file_json) = extract_sticker_source(&s.source);
                    if require_encrypted_media && encrypted_file_json.is_none() {
                        blocked_unencrypted_media_placeholder()
                    } else {
                        let mime = s
                            .info
                            .mimetype
                            .clone()
                            .unwrap_or_else(|| "image/webp".to_string());
                        let format = classify_sticker_format(&mime);
                        MessageContent::Sticker {
                            body: s.body.clone(),
                            media: MediaInfo {
                                mxc_uri,
                                encrypted_file_json,
                                mime_type: mime,
                                width: s.info.width.and_then(|u| u32::try_from(u).ok()),
                                height: s.info.height.and_then(|u| u32::try_from(u).ok()),
                                size_bytes: s.info.size.map(u64::from),
                                blurhash: s.info.blurhash.clone(),
                                thumbnail_mxc: None,
                                duration_ms: None,
                            },
                            format,
                            pack_room_id: None,
                        }
                    }
                }
                MsgLikeKind::Poll(poll_state) => {
                    let res = poll_state.results();
                    let is_disclosed = matches!(res.kind, PollKind::Disclosed);
                    let is_ended = res.end_time.is_some();
                    let show_counts = is_disclosed || is_ended;
                    let mut unique_voters: HashSet<&str> = HashSet::new();
                    let answers: Vec<PollOption> = res
                        .answers
                        .iter()
                        .map(|ans| {
                            let voters = res.votes.get(&ans.id);
                            let selected_by_me = own_user_id.is_some_and(|me| {
                                voters.is_some_and(|vs| vs.iter().any(|u| u.as_str() == me))
                            });
                            if show_counts
                                && let Some(vs) = voters
                            {
                                for u in vs {
                                    unique_voters.insert(u.as_str());
                                }
                            }
                            let vote_count = if show_counts {
                                voters.map_or(0, |vs| u32::try_from(vs.len()).unwrap_or(u32::MAX))
                            } else {
                                0
                            };
                            PollOption {
                                id: ans.id.clone(),
                                text: ans.text.clone(),
                                vote_count,
                                selected_by_me,
                            }
                        })
                        .collect();
                    let total_votes = if show_counts {
                        u32::try_from(unique_voters.len()).unwrap_or(u32::MAX)
                    } else {
                        0
                    };
                    MessageContent::Poll {
                        question: res.question,
                        is_disclosed,
                        max_selections: u32::try_from(res.max_selections).unwrap_or(1).max(1),
                        answers,
                        total_votes,
                        is_ended,
                        is_edited: res.has_been_edited,
                    }
                }
                MsgLikeKind::Redacted => MessageContent::Redacted,
                MsgLikeKind::UnableToDecrypt(_) => MessageContent::UnableToDecrypt,
                _ => return None,
            };
            (mapped, reply_preview, thread_root, thread_summary)
        }
        _ => return None,
    };

    let ts_ms = i64::from(event.timestamp().get());
    let event_id = event.event_id().map(ToString::to_string);
    let send_state = match event.send_state() {
        Some(EventSendState::NotSentYet { .. }) => SendState::Sending,
        Some(EventSendState::SendingFailed { .. }) => SendState::Failed,
        Some(EventSendState::Sent { .. }) | None => SendState::Sent,
    };

    Some(RawTimelineMessage {
        stable_id: item.unique_id().0.clone(),
        event_id,
        sender_id,
        sender_name,
        sender_avatar_mxc,
        is_own: event.is_own(),
        timestamp_ms: ts_ms,
        send_state,
        reply_to,
        thread_root_id,
        thread_summary,
        reactions,
        read_by: Vec::new(),
        album_group_id: None,
        content,
    })
}

fn preview_for_embedded_content(content: &TimelineItemContent) -> String {
    match content {
        TimelineItemContent::MsgLike(m) => match &m.kind {
            MsgLikeKind::Message(inner) => inner.body().to_string(),
            MsgLikeKind::Sticker(s) => s.content().body.clone(),
            MsgLikeKind::Poll(p) => format!("Poll: {}", p.results().question),
            MsgLikeKind::Redacted => "Deleted message".to_string(),
            MsgLikeKind::UnableToDecrypt(_) => "Encrypted message".to_string(),
            _ => "Message".to_string(),
        },
        _ => "Message".to_string(),
    }
}

fn blocked_unencrypted_media_placeholder() -> MessageContent {
    let text = "Unencrypted media blocked in this private chat".to_string();
    MessageContent::Text {
        plain_body: text.clone(),
        spans: vec![StyledSpan {
            text,
            kind: SpanKind::Plain,
            href: None,
        }],
        is_edited: false,
    }
}

#[allow(clippy::too_many_lines)]
fn map_message_type(
    msgtype: &MessageType,
    is_edited: bool,
    require_encrypted_media: bool,
) -> MessageContent {
    match msgtype {
        MessageType::Text(t) => {
            let spans = t.formatted.as_ref().map_or_else(
                || {
                    vec![StyledSpan {
                        text: t.body.clone(),
                        kind: SpanKind::Plain,
                        href: None,
                    }]
                },
                |fmt| parse_matrix_html(&fmt.body),
            );
            MessageContent::Text {
                plain_body: t.body.clone(),
                spans,
                is_edited,
            }
        }
        MessageType::Notice(n) => MessageContent::Text {
            plain_body: n.body.clone(),
            spans: vec![StyledSpan {
                text: n.body.clone(),
                kind: SpanKind::Plain,
                href: None,
            }],
            is_edited,
        },
        MessageType::Image(img) => {
            let (mxc_uri, encrypted_file_json) = extract_media_source(&img.source);
            if require_encrypted_media && encrypted_file_json.is_none() {
                return blocked_unencrypted_media_placeholder();
            }
            MessageContent::Image {
                media: MediaInfo {
                    mxc_uri,
                    encrypted_file_json,
                    mime_type: img
                        .info
                        .as_ref()
                        .and_then(|i| i.mimetype.clone())
                        .unwrap_or_else(|| "image/jpeg".to_string()),
                    width: img
                        .info
                        .as_ref()
                        .and_then(|i| i.width)
                        .and_then(|u| u32::try_from(u).ok()),
                    height: img
                        .info
                        .as_ref()
                        .and_then(|i| i.height)
                        .and_then(|u| u32::try_from(u).ok()),
                    size_bytes: img.info.as_ref().and_then(|i| i.size).map(u64::from),
                    blurhash: img.info.as_ref().and_then(|i| i.blurhash.clone()),
                    thumbnail_mxc: None,
                    duration_ms: None,
                },
                caption: Some(img.body.clone()),
            }
        }
        MessageType::Video(vid) => {
            let (mxc_uri, encrypted_file_json) = extract_media_source(&vid.source);
            if require_encrypted_media && encrypted_file_json.is_none() {
                return blocked_unencrypted_media_placeholder();
            }
            let width = vid
                .info
                .as_ref()
                .and_then(|i| i.width)
                .and_then(|u| u32::try_from(u).ok());
            let height = vid
                .info
                .as_ref()
                .and_then(|i| i.height)
                .and_then(|u| u32::try_from(u).ok());
            let duration_ms = vid
                .info
                .as_ref()
                .and_then(|i| i.duration)
                .and_then(|d| u32::try_from(d.as_millis()).ok());
            let media = MediaInfo {
                mxc_uri,
                encrypted_file_json,
                mime_type: vid
                    .info
                    .as_ref()
                    .and_then(|i| i.mimetype.clone())
                    .unwrap_or_else(|| "video/mp4".to_string()),
                width,
                height,
                size_bytes: vid.info.as_ref().and_then(|i| i.size).map(u64::from),
                blurhash: vid.info.as_ref().and_then(|i| i.blurhash.clone()),
                thumbnail_mxc: None,
                duration_ms,
            };
            let is_video_note = (vid.filename() == VIDEO_NOTE_FILENAME
                || vid.body == VIDEO_NOTE_FILENAME)
                && duration_ms.is_none_or(|d| d <= 65_000)
                && match (width, height) {
                    (Some(w), Some(h)) => w == h,
                    _ => true,
                };
            if is_video_note {
                MessageContent::VideoNote { media }
            } else {
                MessageContent::Video {
                    media,
                    caption: Some(vid.body.clone()),
                }
            }
        }
        MessageType::Audio(aud) => {
            let (mxc_uri, encrypted_file_json) = extract_media_source(&aud.source);
            if require_encrypted_media && encrypted_file_json.is_none() {
                return blocked_unencrypted_media_placeholder();
            }
            let duration_ms = aud
                .info
                .as_ref()
                .and_then(|i| i.duration)
                .and_then(|d| u32::try_from(d.as_millis()).ok())
                .or_else(|| {
                    aud.audio
                        .as_ref()
                        .and_then(|a| u32::try_from(a.duration.as_millis()).ok())
                });
            let waveform = aud
                .audio
                .as_ref()
                .map(|a| {
                    a.waveform
                        .iter()
                        .map(|b| {
                            let pct = (u64::from(b.get()) * 100) / 1024;
                            u8::try_from(pct.clamp(10, 100)).unwrap_or(50)
                        })
                        .collect::<Vec<u8>>()
                })
                .filter(|v| !v.is_empty())
                .unwrap_or_else(|| vec![30, 55, 80, 45, 70, 90, 60, 40, 65, 85, 50, 35]);

            MessageContent::VoiceNote {
                media: MediaInfo {
                    mxc_uri,
                    encrypted_file_json,
                    mime_type: aud
                        .info
                        .as_ref()
                        .and_then(|i| i.mimetype.clone())
                        .unwrap_or_else(|| "audio/mp4".to_string()),
                    width: None,
                    height: None,
                    size_bytes: aud.info.as_ref().and_then(|i| i.size).map(u64::from),
                    blurhash: None,
                    thumbnail_mxc: None,
                    duration_ms,
                },
                waveform,
            }
        }
        MessageType::File(file) => {
            let (mxc_uri, encrypted_file_json) = extract_media_source(&file.source);
            if require_encrypted_media && encrypted_file_json.is_none() {
                return blocked_unencrypted_media_placeholder();
            }
            MessageContent::File {
                filename: file.filename.clone().unwrap_or_else(|| file.body.clone()),
                media: MediaInfo {
                    mxc_uri,
                    encrypted_file_json,
                    mime_type: file
                        .info
                        .as_ref()
                        .and_then(|i| i.mimetype.clone())
                        .unwrap_or_else(|| "application/octet-stream".to_string()),
                    width: None,
                    height: None,
                    size_bytes: file.info.as_ref().and_then(|i| i.size).map(u64::from),
                    blurhash: None,
                    thumbnail_mxc: None,
                    duration_ms: None,
                },
            }
        }
        _ => MessageContent::Text {
            plain_body: msgtype.body().to_string(),
            spans: vec![StyledSpan {
                text: msgtype.body().to_string(),
                kind: SpanKind::Plain,
                href: None,
            }],
            is_edited,
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::search::LocalSearchIndex;
    use matrix_sdk::ruma::events::room::message::ImageMessageEventContent;
    use matrix_sdk::ruma::OwnedMxcUri;

    fn sample_raw(event_id: &str, content: MessageContent) -> RawTimelineMessage {
        RawTimelineMessage {
            stable_id: event_id.to_string(),
            event_id: Some(event_id.to_string()),
            sender_id: "@alice:mishmi.sh".to_string(),
            sender_name: "Alice".to_string(),
            sender_avatar_mxc: None,
            is_own: false,
            timestamp_ms: 1_000,
            send_state: SendState::Sent,
            reply_to: None,
            thread_root_id: None,
            thread_summary: None,
            reactions: vec![],
            read_by: vec![],
            album_group_id: None,
            content,
        }
    }

    #[test]
    fn redaction_after_resubscribe_purges_previously_indexed_message() {
        let mut idx = LocalSearchIndex::open_in_memory().unwrap();

        // Subscription 1 indexes the message
        let mut sub1_bodies = HashMap::new();
        let mut sub1_removals = HashSet::new();
        let mut upserts = Vec::new();
        let mut removals = Vec::new();
        let msg = sample_raw(
            "$e1",
            MessageContent::Text {
                plain_body: "secret meeting passphrase".to_string(),
                spans: vec![],
                is_edited: false,
            },
        );
        record_search_delta(
            &msg,
            "!room:mishmi.sh",
            &mut sub1_bodies,
            &mut sub1_removals,
            &mut upserts,
            &mut removals,
        );
        idx.apply_batch(&upserts, &removals).unwrap();
        assert_eq!(idx.search("passphrase", None, 10).unwrap().len(), 1);

        // Subscription 2 starts with fresh maps and sees the event redacted
        let mut sub2_bodies = HashMap::new();
        let mut sub2_removals = HashSet::new();
        let mut upserts2 = Vec::new();
        let mut removals2 = Vec::new();
        let redacted = sample_raw("$e1", MessageContent::Redacted);
        record_search_delta(
            &redacted,
            "!room:mishmi.sh",
            &mut sub2_bodies,
            &mut sub2_removals,
            &mut upserts2,
            &mut removals2,
        );
        assert_eq!(removals2, vec!["$e1".to_string()]);
        idx.apply_batch(&upserts2, &removals2).unwrap();
        assert!(idx.search("passphrase", None, 10).unwrap().is_empty());

        // Subsequent diffs in the same subscription do not repeatedly emit redundant removals
        let mut removals3 = Vec::new();
        record_search_delta(
            &redacted,
            "!room:mishmi.sh",
            &mut sub2_bodies,
            &mut sub2_removals,
            &mut upserts2,
            &mut removals3,
        );
        assert!(removals3.is_empty());
    }

    #[test]
    fn encrypted_room_blocks_plain_media_source() {
        let plain_img = MessageType::Image(ImageMessageEventContent::plain(
            "photo.jpg".to_string(),
            OwnedMxcUri::from("mxc://mishmi.sh/plain123"),
        ));
        let blocked = map_message_type(&plain_img, false, true);
        assert!(matches!(blocked, MessageContent::Text { .. }));

        let allowed_in_plain_room = map_message_type(&plain_img, false, false);
        assert!(matches!(allowed_in_plain_room, MessageContent::Image { .. }));
    }

    #[test]
    fn read_receipt_watermark_promotes_only_own_sent_messages_up_to_watermark() {
        let mut own_old = sample_raw("$e1", MessageContent::Redacted);
        own_old.is_own = true;
        own_old.send_state = SendState::Sent;

        let mut remote_mid = sample_raw("$e2", MessageContent::Redacted);
        remote_mid.is_own = false;
        remote_mid.send_state = SendState::Sent;

        let mut own_at_watermark = sample_raw("$e3", MessageContent::Redacted);
        own_at_watermark.is_own = true;
        own_at_watermark.send_state = SendState::Sent;

        let mut own_sending = sample_raw("$e4", MessageContent::Redacted);
        own_sending.is_own = true;
        own_sending.send_state = SendState::Sending;

        let mut own_after = sample_raw("$e5", MessageContent::Redacted);
        own_after.is_own = true;
        own_after.send_state = SendState::Sent;

        let mut msgs = vec![
            (0, own_old),
            (1, remote_mid),
            (2, own_at_watermark),
            (3, own_sending),
            (5, own_after),
        ];

        apply_read_receipt_watermark(&mut msgs, Some(3));

        assert_eq!(msgs[0].1.send_state, SendState::Read);
        assert_eq!(msgs[1].1.send_state, SendState::Sent);
        assert_eq!(msgs[2].1.send_state, SendState::Read);
        assert_eq!(msgs[3].1.send_state, SendState::Sending);
        assert_eq!(msgs[4].1.send_state, SendState::Sent);
    }

    #[test]
    fn group_read_receipts_propagate_per_user_watermark_and_exclude_sender() {
        let text_content = |body: &str| MessageContent::Text {
            plain_body: body.to_string(),
            spans: vec![],
            is_edited: false,
        };
        let mut msg1 = sample_raw("$e1", text_content("hello"));
        msg1.sender_id = "@alice:mishmi.sh".to_string();
        let mut msg2 = sample_raw("$e2", text_content("world"));
        msg2.sender_id = "@bob:mishmi.sh".to_string();
        let mut failed_msg = sample_raw("$e3", text_content("failed"));
        failed_msg.sender_id = "@alice:mishmi.sh".to_string();
        failed_msg.send_state = SendState::Failed;
        let mut redacted_msg = sample_raw("$e4", MessageContent::Redacted);
        redacted_msg.sender_id = "@alice:mishmi.sh".to_string();

        let mut msgs = vec![(0, msg1), (1, failed_msg), (2, redacted_msg), (3, msg2)];
        let mut watermarks = HashMap::new();
        watermarks.insert("@bob:mishmi.sh".to_string(), (2, Some(100)));
        watermarks.insert("@carol:mishmi.sh".to_string(), (4, Some(200)));

        let mut profiles = HashMap::new();
        profiles.insert(
            "@bob:mishmi.sh".to_string(),
            ("Bob".to_string(), Some("mxc://mishmi.sh/bob".to_string())),
        );
        profiles.insert("@carol:mishmi.sh".to_string(), ("Carol".to_string(), None));

        apply_group_read_receipts(&mut msgs, &watermarks, &profiles);

        assert_eq!(msgs[0].1.read_by.len(), 2);
        assert_eq!(msgs[0].1.read_by[0].display_name, "Carol");
        assert_eq!(msgs[0].1.read_by[1].display_name, "Bob");
        assert!(msgs[1].1.read_by.is_empty());
        assert!(msgs[2].1.read_by.is_empty());
        assert_eq!(msgs[3].1.read_by.len(), 1);
        assert_eq!(msgs[3].1.read_by[0].display_name, "Carol");
    }

    #[test]
    fn poll_content_is_indexed_for_search_and_removed_on_redaction() {
        let mut idx = LocalSearchIndex::open_in_memory().unwrap();
        let mut bodies = HashMap::new();
        let mut removed = HashSet::new();
        let mut upserts = Vec::new();
        let mut removals = Vec::new();

        let poll = sample_raw(
            "$poll1",
            MessageContent::Poll {
                question: "Dinner tonight?".to_string(),
                is_disclosed: true,
                max_selections: 1,
                answers: vec![
                    PollOption {
                        id: "opt_1".to_string(),
                        text: "Falafel".to_string(),
                        vote_count: 2,
                        selected_by_me: true,
                    },
                    PollOption {
                        id: "opt_2".to_string(),
                        text: "Ramen".to_string(),
                        vote_count: 1,
                        selected_by_me: false,
                    },
                ],
                total_votes: 3,
                is_ended: false,
                is_edited: false,
            },
        );
        record_search_delta(
            &poll,
            "!room:mishmi.sh",
            &mut bodies,
            &mut removed,
            &mut upserts,
            &mut removals,
        );
        idx.apply_batch(&upserts, &removals).unwrap();
        assert_eq!(idx.search("Falafel", None, 10).unwrap().len(), 1);
        assert_eq!(idx.search("Dinner", None, 10).unwrap().len(), 1);

        let mut upserts2 = Vec::new();
        let mut removals2 = Vec::new();
        let redacted = sample_raw("$poll1", MessageContent::Redacted);
        record_search_delta(
            &redacted,
            "!room:mishmi.sh",
            &mut bodies,
            &mut removed,
            &mut upserts2,
            &mut removals2,
        );
        idx.apply_batch(&upserts2, &removals2).unwrap();
        assert!(idx.search("Falafel", None, 10).unwrap().is_empty());
    }
}
