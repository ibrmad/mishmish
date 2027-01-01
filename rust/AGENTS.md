# Rust Core Guidelines (`rust/`)

Applies to `rust/crates/chat-core` and `rust/crates/chat-ffi`.

## Lints & Safety

- Maintain workspace lints: `unsafe_code = "forbid"`, `unwrap_used = "deny"`, `expect_used = "deny"`, and `clippy::pedantic` clean under `cargo clippy --workspace -- -D warnings`.
- Keep all heavy work off the caller's thread: run synchronous SQLite/decompression work via `spawn_blocking` or dedicated channels, never blocking Tokio worker threads.

## Matrix, TLS & Security Invariants

- **HTTP / TLS:** Build every `reqwest::Client` through `build_http_client()` in `chat-core/src/matrix/mod.rs` (`rustls-webpki` + `webpki-root-certs`). Never instantiate a raw default `reqwest::Client`.
- **HTTPS-only:** Reject plaintext `http://` and `ws://` URLs outside `#[cfg(debug_assertions)]` loopback (`127.0.0.1` / `localhost`).
- **Room encryption:** Include `m.room.encryption` directly in `CreateRoomRequest.initial_state` when creating encrypted rooms or DMs. Never rely on post-creation `let _ = room.enable_encryption().await`.
- **Calls (SFrame):** Refuse to transmit call key material in unencrypted rooms. Validate LiveKit WebSocket URLs before returning join info.
- **Sync lifecycle:** Always store and abort background sync supervisor handles on stop and `Drop`, and never auto-restart after an explicit stop request.
- **Search & Media:** Keep the FTS5 search index strictly in volatile RAM (`open_in_memory()`), update/delete entries on edits and redactions, write cached media atomically with `0o600` permissions, and enforce the LRU cache cap.

## UniFFI & Android Native Builds

- Export FFI symbols with UniFFI proc-macros (`#[uniffi::export]`); keep `chat-ffi` thin and pass coarse-grained immutable records.
- Whenever any public `chat-ffi` signature changes, regenerate Kotlin bindings via `./scripts/build-android-rust.sh debug`.
- Every `arm64-v8a` `libchat_ffi.so` must pass 16 KB ELF page alignment (`0x4000` on every `LOAD` segment).

## Verification

Run `./scripts/check-rust.sh` (Clippy `-D warnings`, workspace unit tests, and 16 KB ELF alignment check if `.so` is present).
