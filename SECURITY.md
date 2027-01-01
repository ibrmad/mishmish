# Security

Mishmish is in **alpha** and has not yet been audited by an independent third-party security firm. We design for private, fail-closed defaults and test security invariants in CI, but you should not rely on Mishmish for high-risk or life-critical communications until an independent audit is completed.

## How your data is protected

- **Chats and media:** Direct messages and encrypted groups are end-to-end encrypted before leaving your device. Encrypted chats refuse to downgrade to unencrypted messages or unencrypted media, and media files are verified against their decryption keys before display.
- **Voice and video calls:** Calls in encrypted rooms are end-to-end encrypted between participants, using temporary per-participant keys shared privately device-to-device and never written into chat history. Keys rotate when someone leaves a group call and on a regular schedule. Calls never silently fall back to unencrypted audio or video.
- **On your phone:** Session credentials, database passphrases, and saved recovery keys are encrypted using Android Keystore and excluded from Android cloud backups. Message search lives only in memory (never written to disk as plaintext) and clears when you leave a room, delete a message, or sign out. Signing out wipes local chat storage, caches, notifications, and rotates the local database key.
- **Network traffic:** Release builds require HTTPS everywhere (including native connections), refuse insecure redirects, and block plaintext traffic. Invites require explicit confirmation before joining a room.
- **Self-hosted server and backups:** The default server stack keeps public registration closed (or invite-code only), blocks admin routes from the public internet, runs containers with dropped Linux capabilities, and supports encrypted off-site backups.

## What is not hidden

Like any Matrix client, end-to-end encryption protects message content, not all metadata:

- **Server metadata:** Your homeserver can see who you are, which rooms you belong to, and when messages are sent. Federated servers participating in a shared room see the same room metadata.
- **Push notifications:** Push wake-ups only notify your device that a new event arrived (message text is fetched and decrypted on your phone), so your push provider sees timing, not message content.
- **Unencrypted rooms:** If you explicitly create or join an unencrypted group chat, the server can read messages in that room.
- **Device access:** Anyone who unlocks your phone can read open chats, just like any messaging app without a separate app lock.

## If you self-host

- Keep public open registration off, or protect it with a strong invite code (`TUWUNEL_REGISTRATION_TOKEN`).
- Always use a real HTTPS domain and keep container images pinned and updated.
- Enable encrypted off-site backups (`restic` to R2 or similar) and store your backup password and chat recovery key in a password manager.
- Verify contacts and your own devices using the in-app emoji verification check.

## Reporting a vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Instead, report issues privately using **GitHub Security Advisories** (the **Security -> Report a vulnerability** button on this repository). Please include:

- A short description of the issue and what is affected (Android app, Rust core, or server stack).
- Steps to reproduce it (dummy accounts or local test fixtures are ideal).
- Any suggested fix if you have one.

We will acknowledge reports promptly and coordinate a fix before public disclosure.
