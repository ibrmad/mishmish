#![cfg(feature = "matrix-live")]
#![allow(clippy::expect_used)]

use chat_core::matrix_client::LiveMatrixSession;

/// End-to-end smoke test against the local self-hosted Matrix 2.0 server (`http://127.0.0.1:8008`).
/// Run via: `cargo test -p chat-core --test live_server_e2e -- --ignored --nocapture`
#[tokio::test]
#[ignore = "requires local Matrix 2.0 Docker stack on 127.0.0.1:8008"]
async fn live_e2ee_login_sync_send_search_and_restore() {
    let homeserver = std::env::var("TEST_HOMESERVER")
        .unwrap_or_else(|_| "http://127.0.0.1:8008".to_string());
    let username = std::env::var("TEST_USER").unwrap_or_else(|_| "alice".to_string());
    let password = std::env::var("TEST_PASS").unwrap_or_else(|_| "DevPass_Matrix2026!".to_string());

    let info = LiveMatrixSession::discover_homeserver(&homeserver)
        .await
        .expect("discover homeserver");
    assert!(info.supports_sliding_sync);

    let temp_dir = std::env::temp_dir().join(format!(
        "chat_e2e_{}",
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map_or(0, |d| d.as_nanos())
    ));

    let session = LiveMatrixSession::login_password(
        &homeserver,
        &username,
        &password,
        &temp_dir,
        Some("test-keystore-passphrase"),
    )
    .await
    .expect("password login");

    assert!(session.user_id().is_some());
    let saved_json = session.export_session_json().expect("export session JSON");

    // Create an E2EE room, send an encrypted Markdown message, sync, and verify timeline + FTS5 search
    let room_id = session
        .create_room("E2EE Smoke Test", true)
        .await
        .expect("create encrypted room");

    session.sync_once().await.expect("initial sync");

    session
        .send_text_message(&room_id, "Hello **Matrix 2.0** from Rust `chat-core`!", None)
        .await
        .expect("send encrypted message");

    // Allow RoomSendQueue + sync to deliver the encrypted event
    tokio::time::sleep(std::time::Duration::from_millis(600)).await;
    session.sync_once().await.expect("post-send sync");

    let rooms = session.snapshot_rooms().await.expect("snapshot rooms");
    assert!(rooms.iter().any(|r| r.room_id == room_id && r.is_encrypted));

    let rows = session
        .load_room_timeline(&room_id, 20)
        .await
        .expect("load timeline");
    assert!(!rows.is_empty(), "expected decrypted message in timeline");

    let hits = session
        .search_local("Matrix", Some(&room_id), 10)
        .expect("FTS5 search");
    assert!(!hits.is_empty(), "expected FTS5 hit for decrypted E2EE message");

    // Verify cold session restore from saved JSON (simulating app relaunch)
    drop(session);
    let restored = LiveMatrixSession::restore_session(
        &saved_json,
        &temp_dir,
        Some("test-keystore-passphrase"),
    )
    .await
    .expect("restore persisted session");
    assert!(restored.user_id().is_some());

    let _ = std::fs::remove_dir_all(&temp_dir);
}
