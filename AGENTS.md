# Mishmish Global Agent Guidelines

Mishmish (`mishmi.sh`, Android `sh.mishmi.app`) is a native Matrix 2.0 messenger backed by a shared Rust core and a self-hosted Matrix server stack.

## Component Boundaries

- `rust/`: Protocol logic, Sliding Sync (`MSC4186`), Megolm E2EE, media cache, RAM-only search, markup/sticker parsing, and LiveKit signaling. See `rust/AGENTS.md`.
- `android/`: Native Jetpack Compose + Material 3 client. No Matrix protocol logic or crypto on the JVM. See `android/AGENTS.md`.
- `server/`: Self-hosted Tuwunel + LiveKit + `lk-jwt-service` + Caddy stack and ops scripts. See `server/AGENTS.md`.
- `docs/`: Concise, code-accurate `ARCHITECTURE.md`, `DESIGN.md`, and `brand/` SVGs.

## Non-Negotiable Rules

1. **No hacky workarounds:** Fix root causes cleanly. Never silence errors with empty catch blocks or fail open on security checks.
2. **Privacy & secrets:** Never commit `.env`, `server/generated/`, `server/data/`, signing keys, private LAN IPs (`192.168.*`), or machine-specific paths (`/Users/...`).
3. **Fail-closed E2EE:** Never downgrade encrypted rooms or SFrame calls to plaintext. Never write decrypted message search indices to disk in plaintext.
4. **Human UI copy:** Keep user-facing strings short, direct, and plain English. Never use em-dashes (`—`) or en-dashes (`–`) in UI strings, avoid protocol jargon (Sliding Sync, MatrixRTC, SFrame, Megolm, LiveKit SFU), and avoid repetitive encryption labels.
5. **Truthful docs:** Never document unimplemented crates, flags, or features as if they exist. Mark unfinished work clearly as roadmap.
6. **Verify before finishing:** Run the matching component check (`./scripts/check.sh rust|android|server` or `./scripts/check.sh`) after edits and confirm builds/tests pass.
7. **Fresh reviewer pass:** After completing any non-trivial feature, security change, or refactor, launch a fresh read-only reviewer subagent on the changed files / `git diff` to check for root-cause bugs, security regressions, lifecycle leaks, R8/ProGuard issues, and guideline violations before committing or reporting done.
