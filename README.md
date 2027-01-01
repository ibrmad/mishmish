# Mishmish

> **Status: Alpha (Under Active Development).** Mishmish is still under development, has not undergone an independent security audit, and is still missing some daily-driver features (such as FCM push and QR code verification). Expect breaking changes.

A native Android Matrix 2.0 messenger backed by a shared Rust core (`matrix-sdk 0.21` + UniFFI) and a self-hosted Matrix server stack (`mishmi.sh`).

## Repository Layout

- `rust/`: Shared Rust engine (`chat-core`, `chat-ffi`) handling Matrix Sliding Sync (`MSC4186`), Megolm E2EE, encrypted SQLite storage, RAM-only FTS5 search, HTML/spoiler parsing, media caching, sticker packs, and LiveKit JWT/signaling. Workspace lints enforce `unsafe_code = "forbid"`, `unwrap_used = "deny"`, and `expect_used = "deny"`.
- `android/`: Native Jetpack Compose + Material 3 Android client (`sh.mishmi.app`, `minSdk 29`, 16 KB ELF page-aligned native libs) with light and dark themes, encrypted DMs and groups, replies, reactions, edits/deletes, photo/video/voice notes, custom stickers, key backup/restore, and LiveKit SFrame voice/video calls.
- `server/`: Self-hosted Docker Compose stack (Tuwunel, LiveKit, `lk-jwt-service`, Caddy, optional Cloudflare R2 media and encrypted restic backups) plus a local development stack.
- `scripts/`: Portable Android Rust cross-compilation and UniFFI binding generation script.
- `docs/`: [Architecture](docs/ARCHITECTURE.md), [Design System](docs/DESIGN.md), and brand SVGs (`docs/brand/`).

## Building the Android App

### Prerequisites

- Rust (`rustup`, Edition 2024 / Rust 1.96+) with the Android ARM64 target:
  ```bash
  rustup target add aarch64-linux-android
  ```
- Android SDK + NDK 28 (`ANDROID_HOME` or `ANDROID_NDK_HOME`)
- JDK 17+

### 1. Build the Rust Core and Kotlin Bindings

Debug library and Kotlin bindings:
```bash
./scripts/build-android-rust.sh debug
```

Release library (`arm64-v8a`, LTO + stripped, 16 KB page-aligned) and Kotlin bindings:
```bash
./scripts/build-android-rust.sh release
```

### 2. Build the Android APK

Debug build (permits `http://127.0.0.1:8008` for local development):
```bash
cd android
./gradlew :app:assembleDebug
```

Release build (HTTPS-only, R8 minified and resource shrunk):
```bash
cd android
MISHMISH_KEYSTORE_PATH=/path/to/release.jks \
MISHMISH_KEYSTORE_PASSWORD=... \
MISHMISH_KEY_ALIAS=... \
MISHMISH_KEY_PASSWORD=... \
./gradlew :app:assembleRelease
```

If `MISHMISH_KEYSTORE_PATH` is unset, `assembleRelease` produces an unsigned APK unless you explicitly pass `MISHMISH_ALLOW_DEBUG_RELEASE_SIGNING=1` for local device testing.

### Running Tests

```bash
# Rust lints & unit tests
cd rust
cargo clippy --workspace -- -D warnings
cargo test --workspace

# Android unit tests
cd ../android
./gradlew :core-rust:testDebugUnitTest
```

## Self-Hosting the Server

See [server/README.md](server/README.md) for production deployment (Tuwunel + LiveKit + Caddy) and local development setup.

## Status and Security Notes

Mishmish is in **alpha** and has not had an independent security audit. See [SECURITY.md](SECURITY.md) for a plain-English overview of what Mishmish protects, what is not hidden, and how to report vulnerabilities. Known gaps in progress:

- **Push notifications:** UnifiedPush (`event_id_only` + `MessagingStyle` quick-reply + `CallStyle` incoming calls) is implemented; install a UnifiedPush distributor such as ntfy or Sunup for background wake-ups. FCM via Sygnal is still on the roadmap.
- **Background call lifecycle:** Voice and video calls use LiveKit with fail-closed per-participant SFrame E2EE (ephemeral keys exchanged exclusively via Olm-encrypted to-device events with automatic rotation on peer departure and periodic intervals), Android Core Telecom (`CallsManager.addCall`) for OS audio routing and hold/disconnect sync, and an Android 14+ foreground call service (`phoneCall|microphone|camera`) with ongoing `CallStyle` controls.
- **Verification:** Chat key backup/restore and interactive 7-emoji SAS device and contact verification work in-app; QR code scanning is on the roadmap.

## License

Licensed under the [Apache License, Version 2.0](LICENSE).
