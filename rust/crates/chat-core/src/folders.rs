use crate::models::{FolderId, FolderSummary, RoomSummary};

/// Deterministic Telegram-style room sorting: pinned rooms first, then newest activity descending.
pub fn sort_rooms(rooms: &mut [RoomSummary]) {
    rooms.sort_by(|a, b| {
        b.is_pinned
            .cmp(&a.is_pinned)
            .then_with(|| b.last_activity_ts_ms.cmp(&a.last_activity_ts_ms))
            .then_with(|| a.room_id.cmp(&b.room_id))
    });
}

/// Returns whether a room belongs in the requested folder tab.
pub fn matches_folder(room: &RoomSummary, folder: &FolderId) -> bool {
    match folder {
        FolderId::All => true,
        FolderId::Direct => room.is_direct,
        FolderId::Groups => !room.is_direct,
        FolderId::Unread => room.unread_count > 0 || room.highlight_count > 0,
        FolderId::Space(space_id) => room.parent_space_ids.iter().any(|id| id == space_id),
        FolderId::Custom(custom_id) => room.custom_folder_ids.iter().any(|id| id == custom_id),
    }
}

/// Filters and sorts rooms for a specific folder tab.
pub fn filter_rooms_for_folder(rooms: &[RoomSummary], folder: &FolderId) -> Vec<RoomSummary> {
    let mut filtered: Vec<RoomSummary> = rooms
        .iter()
        .filter(|room| matches_folder(room, folder))
        .cloned()
        .collect();
    sort_rooms(&mut filtered);
    filtered
}

/// Computes folder tab summaries with unread room & mention counters.
pub fn build_folder_summaries(
    rooms: &[RoomSummary],
    spaces: &[(String, String)],
    custom_folders: &[(String, String)],
) -> Vec<FolderSummary> {
    let mut folders = vec![
        (FolderId::All, "All".to_string()),
        (FolderId::Direct, "Direct".to_string()),
        (FolderId::Groups, "Groups".to_string()),
        (FolderId::Unread, "Unread".to_string()),
    ];

    for (space_id, title) in spaces {
        folders.push((FolderId::Space(space_id.clone()), title.clone()));
    }
    for (folder_id, title) in custom_folders {
        folders.push((FolderId::Custom(folder_id.clone()), title.clone()));
    }

    folders
        .into_iter()
        .map(|(id, title)| {
            let mut unread_rooms = 0_u32;
            let mut unread_mentions = 0_u32;
            for room in rooms.iter().filter(|r| matches_folder(r, &id)) {
                if !room.is_muted && (room.unread_count > 0 || room.highlight_count > 0) {
                    unread_rooms = unread_rooms.saturating_add(1);
                }
                unread_mentions = unread_mentions.saturating_add(room.highlight_count);
            }
            FolderSummary {
                id,
                title,
                unread_rooms,
                unread_mentions,
            }
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_room(id: &str, direct: bool, pinned: bool, ts: i64, unread: u32) -> RoomSummary {
        RoomSummary {
            room_id: id.to_string(),
            display_name: id.to_string(),
            avatar_mxc: None,
            is_direct: direct,
            is_encrypted: true,
            is_invited: false,
            is_pinned: pinned,
            is_muted: false,
            parent_space_ids: vec!["!space1:example.com".to_string()],
            custom_folder_ids: vec![],
            unread_count: unread,
            highlight_count: 0,
            last_message_preview: None,
            last_message_sender: None,
            last_activity_ts_ms: ts,
            active_call_participants: 0,
        }
    }

    #[test]
    fn sorts_pinned_first_then_newest_activity() {
        let rooms = vec![
            sample_room("!a:ex", true, false, 300, 0),
            sample_room("!b:ex", true, true, 100, 2),
            sample_room("!c:ex", false, false, 500, 1),
        ];

        let all = filter_rooms_for_folder(&rooms, &FolderId::All);
        assert_eq!(all[0].room_id, "!b:ex");
        assert_eq!(all[1].room_id, "!c:ex");
        assert_eq!(all[2].room_id, "!a:ex");
    }

    #[test]
    fn computes_folder_unread_counts_accurately() {
        let mut muted = sample_room("!m:ex", false, false, 100, 5);
        muted.is_muted = true;
        let rooms = vec![
            sample_room("!dm:ex", true, false, 200, 3),
            sample_room("!grp:ex", false, false, 150, 0),
            muted,
        ];

        let summaries = build_folder_summaries(
            &rooms,
            &[("!space1:example.com".to_string(), "Work".to_string())],
            &[],
        );
        assert_eq!(summaries[0].unread_rooms, 1); // All (muted excluded)
        assert_eq!(summaries[1].unread_rooms, 1); // Direct
        assert_eq!(summaries[2].unread_rooms, 0); // Groups (muted excluded)
        assert_eq!(summaries[4].title, "Work");
    }
}
