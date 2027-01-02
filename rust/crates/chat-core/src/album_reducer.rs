use crate::models::{
    AlbumLayoutSlot, MediaAlbumItem, MediaInfo, MessageContent, RawTimelineMessage, TimelineRow,
};

/// Maximum time delta between consecutive media events from the same sender to auto-fold into an album.
pub const DEFAULT_ALBUM_WINDOW_MS: i64 = 5_000;
/// Maximum items grouped into a single Telegram-style photo mosaic bubble.
pub const MAX_ALBUM_ITEMS: usize = 10;

/// Transforms raw Matrix timeline events (chronological oldest -> newest) into UI-ready `TimelineRow`s:
/// - Folds consecutive `Image`/`Video` messages from the same sender into `MessageContent::MediaAlbum`
/// - Computes normalized mosaic geometry (`AlbumLayoutSlot`) off the UI thread
/// - Flags consecutive messages from the same sender to hide redundant sender headers
pub fn reduce_timeline(messages: &[RawTimelineMessage]) -> Vec<TimelineRow> {
    let mut rows: Vec<TimelineRow> = Vec::with_capacity(messages.len());
    let mut i = 0;

    while i < messages.len() {
        let current = &messages[i];

        if current.thread_summary.is_none()
            && let Some((first_media, first_is_video, first_caption)) =
                extract_albumable(&current.content)
        {
            let mut batch: Vec<(&RawTimelineMessage, MediaInfo, bool, Option<String>)> =
                vec![(current, first_media, first_is_video, first_caption)];

            let mut j = i + 1;
            while j < messages.len() && batch.len() < MAX_ALBUM_ITEMS {
                let candidate = &messages[j];
                if !can_join_album(batch[batch.len() - 1].0, candidate) {
                    break;
                }
                if let Some((media, is_video, caption)) = extract_albumable(&candidate.content) {
                    batch.push((candidate, media, is_video, caption));
                    j += 1;
                } else {
                    break;
                }
            }

            if batch.len() >= 2 {
                let show_header = should_show_sender_header(rows.last(), current);
                let (slots, aspect_ratio) = compute_mosaic_layout(batch.len());

                let items: Vec<MediaAlbumItem> = batch
                    .iter()
                    .zip(slots)
                    .map(|((msg, media, is_video, caption), slot)| MediaAlbumItem {
                        event_id: msg
                            .event_id
                            .clone()
                            .unwrap_or_else(|| msg.stable_id.clone()),
                        media: media.clone(),
                        is_video: *is_video,
                        caption: caption.clone(),
                        slot,
                    })
                    .collect();

                let last_msg = batch[batch.len() - 1].0;
                rows.push(TimelineRow {
                    stable_id: format!("album:{}", current.stable_id),
                    event_id: last_msg.event_id.clone(),
                    sender_id: current.sender_id.clone(),
                    sender_name: current.sender_name.clone(),
                    sender_avatar_mxc: current.sender_avatar_mxc.clone(),
                    is_own: current.is_own,
                    timestamp_ms: last_msg.timestamp_ms,
                    send_state: last_msg.send_state,
                    reply_to: current.reply_to.clone(),
                    thread_root_id: current.thread_root_id.clone(),
                    thread_summary: None,
                    reactions: last_msg.reactions.clone(),
                    read_by: last_msg.read_by.clone(),
                    show_sender_header: show_header,
                    content: MessageContent::MediaAlbum {
                        items,
                        aspect_ratio,
                    },
                });
                i = j;
                continue;
            }
        }

        let show_header = should_show_sender_header(rows.last(), current);
        rows.push(TimelineRow {
            stable_id: current.stable_id.clone(),
            event_id: current.event_id.clone(),
            sender_id: current.sender_id.clone(),
            sender_name: current.sender_name.clone(),
            sender_avatar_mxc: current.sender_avatar_mxc.clone(),
            is_own: current.is_own,
            timestamp_ms: current.timestamp_ms,
            send_state: current.send_state,
            reply_to: current.reply_to.clone(),
            thread_root_id: current.thread_root_id.clone(),
            thread_summary: current.thread_summary.clone(),
            reactions: current.reactions.clone(),
            read_by: current.read_by.clone(),
            show_sender_header: show_header,
            content: current.content.clone(),
        });
        i += 1;
    }

    rows
}

fn should_show_sender_header(prev: Option<&TimelineRow>, current: &RawTimelineMessage) -> bool {
    if current.is_own {
        return false;
    }
    match prev {
        None => true,
        Some(prev_row) => {
            prev_row.sender_id != current.sender_id
                || (current.timestamp_ms - prev_row.timestamp_ms).abs() > 300_000
        }
    }
}

fn extract_albumable(content: &MessageContent) -> Option<(MediaInfo, bool, Option<String>)> {
    match content {
        MessageContent::Image { media, caption } => Some((media.clone(), false, caption.clone())),
        MessageContent::Video { media, caption } => Some((media.clone(), true, caption.clone())),
        _ => None,
    }
}

fn can_join_album(prev: &RawTimelineMessage, next: &RawTimelineMessage) -> bool {
    if prev.sender_id != next.sender_id {
        return false;
    }
    if next.reply_to.is_some()
        || prev.thread_summary.is_some()
        || next.thread_summary.is_some()
        || prev.thread_root_id != next.thread_root_id
    {
        return false;
    }
    if let (Some(a), Some(b)) = (&prev.album_group_id, &next.album_group_id) {
        return a == b;
    }
    let delta = next.timestamp_ms.saturating_sub(prev.timestamp_ms);
    (0..=DEFAULT_ALBUM_WINDOW_MS).contains(&delta)
}

/// Computes Telegram-inspired normalized mosaic rectangles `(slots, overall_aspect_ratio)`.
pub fn compute_mosaic_layout(count: usize) -> (Vec<AlbumLayoutSlot>, f32) {
    match count {
        0 => (vec![], 1.0),
        1 => (
            vec![AlbumLayoutSlot {
                x: 0.0,
                y: 0.0,
                width: 1.0,
                height: 1.0,
            }],
            1.0,
        ),
        2 => (
            vec![
                AlbumLayoutSlot { x: 0.0, y: 0.0, width: 0.5, height: 1.0 },
                AlbumLayoutSlot { x: 0.5, y: 0.0, width: 0.5, height: 1.0 },
            ],
            1.35,
        ),
        3 => (
            vec![
                AlbumLayoutSlot { x: 0.0, y: 0.0, width: 0.62, height: 1.0 },
                AlbumLayoutSlot { x: 0.62, y: 0.0, width: 0.38, height: 0.5 },
                AlbumLayoutSlot { x: 0.62, y: 0.5, width: 0.38, height: 0.5 },
            ],
            1.15,
        ),
        4 => (
            vec![
                AlbumLayoutSlot { x: 0.0, y: 0.0, width: 0.5, height: 0.5 },
                AlbumLayoutSlot { x: 0.5, y: 0.0, width: 0.5, height: 0.5 },
                AlbumLayoutSlot { x: 0.0, y: 0.5, width: 0.5, height: 0.5 },
                AlbumLayoutSlot { x: 0.5, y: 0.5, width: 0.5, height: 0.5 },
            ],
            1.0,
        ),
        n => {
            // Balanced multi-row mosaic: top row 2 large items, remaining rows 3 items each
            let top_count = 2_usize;
            let rest = n - top_count;
            let bottom_rows = rest.div_ceil(3);
            let total_rows = 1 + bottom_rows;
            let top_h = 0.48_f32;
            let bottom_row_h = (1.0 - top_h) / (bottom_rows as f32);

            let mut slots = Vec::with_capacity(n);
            slots.push(AlbumLayoutSlot { x: 0.0, y: 0.0, width: 0.5, height: top_h });
            slots.push(AlbumLayoutSlot { x: 0.5, y: 0.0, width: 0.5, height: top_h });

            let mut placed = 0_usize;
            for r in 0..bottom_rows {
                let remaining = rest - placed;
                let cols = remaining.min(3);
                let w = 1.0 / (cols as f32);
                let y = top_h + (r as f32) * bottom_row_h;
                for c in 0..cols {
                    slots.push(AlbumLayoutSlot {
                        x: (c as f32) * w,
                        y,
                        width: w,
                        height: bottom_row_h,
                    });
                    placed += 1;
                }
            }

            let aspect = if total_rows <= 2 { 1.0 } else { 0.85 };
            (slots, aspect)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::SendState;

    fn img_msg(id: &str, sender: &str, ts: i64) -> RawTimelineMessage {
        RawTimelineMessage {
            stable_id: id.to_string(),
            event_id: Some(format!("${id}")),
            sender_id: sender.to_string(),
            sender_name: sender.to_string(),
            sender_avatar_mxc: None,
            is_own: false,
            timestamp_ms: ts,
            send_state: SendState::Sent,
            reply_to: None,
            thread_root_id: None,
            thread_summary: None,
            reactions: vec![],
            read_by: vec![],
            album_group_id: None,
            content: MessageContent::Image {
                media: MediaInfo {
                    mxc_uri: format!("mxc://example.com/{id}"),
                    encrypted_file_json: None,
                    mime_type: "image/jpeg".to_string(),
                    width: Some(1200),
                    height: Some(900),
                    size_bytes: Some(120_000),
                    blurhash: None,
                    thumbnail_mxc: None,
                    duration_ms: None,
                },
                caption: None,
            },
        }
    }

    #[test]
    fn groups_consecutive_sender_images_into_mosaic_album() {
        let msgs = vec![
            img_msg("1", "@alice:ex", 10_000),
            img_msg("2", "@alice:ex", 11_200),
            img_msg("3", "@alice:ex", 12_500),
            img_msg("4", "@bob:ex", 13_000),
        ];

        let rows = reduce_timeline(&msgs);
        assert_eq!(rows.len(), 2);
        match &rows[0].content {
            MessageContent::MediaAlbum { items, .. } => {
                assert_eq!(items.len(), 3);
                assert!((items[0].slot.width - 0.62).abs() < f32::EPSILON);
            }
            other => panic!("expected MediaAlbum, got {other:?}"),
        }
        assert!(matches!(rows[1].content, MessageContent::Image { .. }));
    }

    #[test]
    fn does_not_group_images_outside_window() {
        let msgs = vec![
            img_msg("1", "@alice:ex", 10_000),
            img_msg("2", "@alice:ex", 25_000),
        ];
        let rows = reduce_timeline(&msgs);
        assert_eq!(rows.len(), 2);
        assert!(matches!(rows[0].content, MessageContent::Image { .. }));
        assert!(matches!(rows[1].content, MessageContent::Image { .. }));
    }

    #[test]
    fn does_not_group_image_with_thread_summary_into_album() {
        let mut first = img_msg("1", "@alice:ex", 10_000);
        first.thread_summary = Some(crate::models::ThreadSummaryInfo {
            reply_count: 2,
            latest_sender_name: "Bob".to_string(),
            latest_body_preview: "Nice shot!".to_string(),
        });
        let second = img_msg("2", "@alice:ex", 11_000);
        let rows = reduce_timeline(&[first, second]);
        assert_eq!(rows.len(), 2);
        assert!(matches!(rows[0].content, MessageContent::Image { .. }));
        assert!(rows[0].thread_summary.is_some());
        assert!(matches!(rows[1].content, MessageContent::Image { .. }));
    }

    #[test]
    fn does_not_group_thread_root_image_with_thread_reply_image() {
        let root = img_msg("1", "@alice:ex", 10_000);
        let mut reply = img_msg("2", "@alice:ex", 11_000);
        reply.thread_root_id = Some("$1".to_string());
        let rows = reduce_timeline(&[root, reply]);
        assert_eq!(rows.len(), 2);
        assert!(matches!(rows[0].content, MessageContent::Image { .. }));
        assert!(matches!(rows[1].content, MessageContent::Image { .. }));
    }
}
