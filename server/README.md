# Self-Hosted Matrix 2.0 Server Stack

Single-VPS Docker Compose stack for Mishmish:

- **Tuwunel (`v2.1.1`):** Rust Matrix homeserver with embedded RocksDB (~50-200 MB RAM), Simplified Sliding Sync (`MSC4186`), Authenticated Media (`MSC3916`), MatrixRTC (`MSC4140`/`MSC4143`/`MSC4354`/`MSC4502`), and online `SIGUSR2` RocksDB snapshots.
- **LiveKit (`v1.14.1`) + `lk-jwt-service`:** SFrame E2EE voice/video calls with `room.auto_create: false`, ICE over UDP/TCP, and embedded STUN/TURN.
- **Caddy (`2.11.9-alpine`):** Automatic Let's Encrypt HTTPS, HTTP/3, `.well-known` delegation, WebSocket proxying, and hardened security headers.
- **Sygnal (`--profile push`, optional):** FCM v1 push gateway reserved for background notifications.

## 1. VPS Prep & Firewall

Recommended minimum: Ubuntu 24.04 LTS or Debian 12, 2 vCPU, 2-4 GB RAM, 40+ GB NVMe SSD, static public IPv4 (IPv6 optional).

```bash
sudo apt update && sudo apt upgrade -y
sudo apt install -y ca-certificates curl ufw openssl python3 unattended-upgrades

curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker "$USER"
# Log out and back in so the docker group takes effect

sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow 22/tcp            # SSH
sudo ufw allow 80/tcp            # HTTP / ACME
sudo ufw allow 443/tcp           # HTTPS (Client API, Federation, LiveKit WSS)
sudo ufw allow 443/udp           # HTTP/3
sudo ufw allow 8448/tcp          # Matrix federation fallback
sudo ufw allow 3478/udp          # LiveKit STUN/TURN
sudo ufw allow 7881/tcp          # LiveKit ICE TCP fallback
sudo ufw allow 50000:50200/udp   # LiveKit WebRTC media
sudo ufw enable
```

## 2. DNS Records

Point `A` (and optional `AAAA`) records to your VPS IP before starting Caddy:

| Record | Target | Purpose |
| :--- | :--- | :--- |
| `@` (`yourdomain.com`) | `<VPS_IP>` | User IDs (`@you:yourdomain.com`) and `/.well-known/matrix/*` |
| `matrix` (`matrix.yourdomain.com`) | `<VPS_IP>` | Tuwunel API and federation |
| `rtc` (`rtc.yourdomain.com`) | `<VPS_IP>` | LiveKit SFU (`/livekit/sfu`) and JWT service (`/livekit/jwt`) |

If your apex domain already hosts a website, either set `MATRIX_DOMAIN=matrix.yourdomain.com` (`bootstrap.sh` skips the apex Caddy block), or serve `/.well-known/matrix/client` and `/.well-known/matrix/server` from your existing site.

Note: `MATRIX_DOMAIN` (`server_name`) is permanent once Tuwunel initializes its database.

## 3. Deploy

Copy `server/` to `/opt/mishmish` on your VPS:

```bash
cd /opt/mishmish
cp .env.example .env
chmod 600 .env
nano .env   # Set MATRIX_DOMAIN, MATRIX_HOST, RTC_HOST, and optional R2_* keys

./scripts/bootstrap.sh
sudo chmod 700 /opt/mishmish /opt/mishmish/data /opt/mishmish/data/*
docker compose up -d
docker compose ps
```

## 4. Create Users (or Enable Invite-Code Signup)

Public open registration stays disabled. You have two options:

- **CLI provisioning:**
  ```bash
  ./scripts/create-user.sh alice --admin   # First user joins #admins
  ./scripts/create-user.sh bob
  ```
- **In-app invite-code signup:** Set `TUWUNEL_REGISTRATION_TOKEN` in `.env`, re-run `./scripts/bootstrap.sh`, and restart Tuwunel. Users can then tap **Create account** in Mishmish with that invite code.

## 5. Verify Endpoints

```bash
curl -fsS https://matrix.yourdomain.com/_matrix/client/versions
curl -fsS https://yourdomain.com/.well-known/matrix/client
curl -fsS https://yourdomain.com/.well-known/matrix/server
```

## 6. Backups, R2 Media & Upgrades

- **Nightly encrypted backups (Cloudflare R2 + `restic`):** Set `R2_ACCOUNT_ID`, `R2_BACKUP_*`, and `RESTIC_PASSWORD=CHANGE_ME` in `.env`, run `./scripts/bootstrap.sh`, install `restic`, and enable `systemd/mishmish-backup.timer` (runs at `03:15 UTC`, retaining 7 daily / 4 weekly / 3 monthly snapshots). Save `RESTIC_PASSWORD` in your password manager.
- **Cloudflare R2 media storage (optional):** Set `R2_MEDIA_*` in `.env`, re-run `./scripts/bootstrap.sh`, and recreate `tuwunel`.
- **Upgrades:** Update `TUWUNEL_IMAGE` in `.env`, run `./scripts/backup.sh`, then run `docker compose pull && docker compose up -d`. Do not interrupt Tuwunel during startup while RocksDB migrations run.

## Local Development

Pure-Rust local stack (`Tuwunel + LiveKit + lk-jwt-service`, bound strictly to `127.0.0.1`):

```bash
cd server
./scripts/start-local-dev.sh
adb reverse tcp:8008 tcp:8008
adb reverse tcp:7880 tcp:7880
adb reverse tcp:8082 tcp:8082
```
