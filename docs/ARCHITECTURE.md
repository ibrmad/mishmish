# Mishmish Architecture

Mishmish splits protocol logic and UI cleanly across a shared Rust core (`rust/`) and a native Android Jetpack Compose client (`android/`), paired with a self-hosted Matrix 2.0 server stack (`server/`).

## Repository Layout

```text
├── rust/
│   └── crates/
│       ├── chat-core/      # Matrix SDK facade, sync, E2EE, search, media, stickers, RTC
│       └── chat-ffi/       # Thin UniFFI bindings (cdylib/staticlib) for Kotlin (and future Swift)
├── android/
│   ├── app/                # Application entry, navigation, MainActivity, ProGuard/R8 rules
│   ├── core-design/        # Warm Tactile Surface theme, Figtree typography, motion, shared widgets
│   ├── core-rust/          # ChatRepository, Keystore session storage, media/sticker stores, UniFFI glue
│   ├── feature-auth/       # Welcome, homeserver discovery, sign-in, invite-code signup
│   ├── feature-roomlist/   # Chats, folder filters, global search, calls list, settings & key backup
│   ├── feature-timeline/   # Chat timeline, composer, replies, reactions, voice notes, stickers, media viewer
│   └── feature-calls/      # LiveKit SFrame voice/video calls, Core Telecom audio routing & incoming ringing
├── server/                 # Tuwunel + LiveKit + lk-jwt-service + Caddy + R2 backups
├── scripts/                # Portable Android Rust cross-compilation & 16 KB alignment check
└── docs/                   # Architecture, design tokens, and brand SVG assets
```

## Shared Rust Core (`rust/`)

- **Matrix 2.0 SDK:** Built on `matrix-sdk 0.21` and `matrix-sdk-ui 0.21` with `SyncService` (Simplified Sliding Sync, `MSC4186`), `RoomSendQueue` for offline-capable local echoes, and encrypted SQLite crypto/state storage.
- **TLS & Networking:** All HTTP clients (`discover_homeserver`, `matrix-sdk`, and LiveKit JWT requests) use `rustls-webpki` with Mozilla's compiled-in root CAs (`webpki-root-certs`). Plaintext `http://` is rejected outside loopback debug builds.
- **Safety Invariants:** Workspace lints enforce `unsafe_code = "forbid"`, `unwrap_used = "deny"`, and `expect_used = "deny"`.
- **In-Memory Search:** Decrypted message indexing (`search.rs`) runs in a volatile RAM-only SQLite FTS5 instance fed asynchronously off the UI thread. No plaintext search index is written to disk.
- **Media Cache (`matrix/media.rs`):** Handles `MSC3916` authenticated media and E2EE decryption into an app-private cache (`0o600` file permissions, atomic writes, 250 MB LRU eviction).
- **Markup, Stickers & GIFs:** Matrix HTML and spoilers are parsed in Rust (`markup.rs`). Sticker pack parsing (`MSC2545` / `im.ponies.room_emotes` & `im.ponies.user_emotes`) and size-capped `.tgs` decompression live in `stickers.rs`; opt-in GIF catalog search and hardened magic-byte-verified GIF downloads live in `matrix/gif.rs`.
- **Spaces, Mute & OIDC:** `matrix/rooms.rs` projects joined Matrix Spaces into folder tabs, syncs room mute states via Matrix push rules, and deduplicates 1:1 encrypted DMs. `matrix/auth.rs` supports password login, invite-token registration, and OAuth 2.0 / OIDC (`MSC3861`) browser sign-in with persisted token refresh.
- **UniFFI Boundary (`chat-ffi`):** Uses UniFFI proc-macros (`#[uniffi::export]`) with Tokio async bridging and cancellable `FfiSubscription` handles that abort background tasks on drop.

## Android Client (`android/`)

- **UI & Performance:** Jetpack Compose (`minSdk 29`, `targetSdk 37`), edge-to-edge insets, `@Immutable` UI models with `kotlinx.collections.immutable`, custom draw-phase spring feedback, and 16 KB ELF page-aligned `arm64-v8a` native libraries.
- **Secure Storage (`SecureSessionStore.kt`):** Encrypts the persisted session JSON, SQLite store passphrase, recovery key, muted room list, saved stickers/GIFs library, and opt-in GIF search preferences using AES-256-GCM backed by Android Keystore. Sign-out wipes both encrypted preferences and local cache/store directories.
- **Media, Stickers & Audio:** Coil 3 with a custom `MatrixMediaFetcher` backed by Rust's decrypted media cache and a `RemoteGifPreviewFetcher` gated on explicit GIF search opt-in, native Lottie rendering for `.tgs` vector stickers, SHA-256 bounded video thumbnail cache (50 MB LRU), and a shared Media3 `ExoPlayer` for voice notes and inline video playback.
- **Calls (`feature-calls` + `OngoingCallService`):** Exchanges Matrix OpenID tokens with `lk-jwt-service` for LiveKit room JWTs, then connects with fail-closed per-participant SFrame E2EE (`BaseKeyProvider(enableSharedKey = false)` + `E2EEOptions`). Each participant generates an ephemeral 256-bit key distributed exclusively over Olm-encrypted Matrix to-device events (`sh.mishmi.call.sframe_key`, never written to room timeline history) with automatic key rotation on peer departure and on a 5-minute interval. Missing or invalid E2EE setup aborts the call rather than falling back to unencrypted media. Active calls register with Android Core Telecom (`CallsManager.addCall`) for OS audio routing (Bluetooth, headset, speaker, earpiece) and GSM call interruption handling, backed by an Android 14+ `phoneCall|microphone|camera` foreground service with a persistent `CallStyle` notification.

## Known Gaps & Roadmap

- **Push Notifications:** UnifiedPush (`event_id_only` Matrix pushers + `NotificationClient` decryption + Android `MessagingStyle` quick-reply & `CallStyle` alerts) is implemented; FCM via Sygnal is on the roadmap.
- **Verification & Calls:** Interactive 7-emoji SAS verification (both self-verification across devices and user-to-user verification), SSSS key backup/restore, and per-participant Olm to-device SFrame call key rotation are implemented; QR code scanning and multi-device session management are on the roadmap.
- **iOS Client:** Native SwiftUI frontend reusing `chat-core` and `chat-ffi`.
