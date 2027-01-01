# Self-Hosted Server Guidelines (`server/`)

Applies to Docker Compose files, templates, Caddy configs, systemd units, and shell scripts under `server/`.

## Stack & Security Invariants

- Production stack (`server/docker-compose.yml`): Tuwunel + LiveKit + `lk-jwt-service` + Caddy (+ optional Sygnal under `--profile push`).
- Pin explicit image versions in production `docker-compose.yml` (avoid floating `:latest` tags in prod).
- Never commit `server/.env`, `server/generated/`, `server/data/`, `server/backups/`, or TLS/signing keys.
- `server/scripts/bootstrap.sh` must generate distinct random secrets (never reuse one secret across unrelated roles), `chmod 600` rendered secret files, and refuse placeholder domains like `example.com`.
- Keep `room.auto_create: false` in `livekit.yaml.template` so only JWT-authorized Matrix users can open SFU rooms.
- Keep public open registration disabled by default (`registration.enable = false` unless token-gated with `TUWUNEL_REGISTRATION_TOKEN`).

## Reverse Proxy & Matrix Endpoints

- In `Caddyfile.template`, use `handle` (never `handle_path` on `/_matrix/*` routes where upstream expects the full path).
- Preserve `Authorization` headers on `/_matrix/client/v1/media/*` for `MSC3916` authenticated media.
- Serve valid `/.well-known/matrix/client` (with `m.homeserver` and `org.matrix.msc4143.rtc_foci`) and `/.well-known/matrix/server` JSON with CORS headers.

## Portable Defaults

- Never hardcode personal LAN IPs (e.g. `192.168.*`) or local user paths in tracked Compose files or templates; default local overrides to `127.0.0.1` via environment variables.

## Verification

Run `./scripts/check-server.sh` (shell syntax, JSON validation, Caddy/LiveKit security assertions, and Compose config check).
