#!/usr/bin/env bash
set -euo pipefail

# Automated online backup for Tuwunel RocksDB + media + configs.
#
# 1. Sends SIGUSR2 to the running Tuwunel container to trigger a consistent hot
#    RocksDB backup (`admin.signal_execute = ["server backup-database"]`).
# 2. If Cloudflare R2 backup credentials are configured in .env (and `restic` is
#    installed), pushes an encrypted, deduplicated snapshot to Cloudflare R2 and
#    prunes old snapshots (7 daily / 4 weekly / 3 monthly).
# 3. Otherwise creates a local chmod 600 .tar.gz archive in server/backups/.
#
# Usage:
#   ./scripts/backup.sh [--local-only] [--skip-snapshot]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ENV_FILE="${SERVER_DIR}/.env"

LOCAL_ONLY="false"
SKIP_SNAPSHOT="false"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --local-only)
      LOCAL_ONLY="true"
      shift
      ;;
    --skip-snapshot)
      SKIP_SNAPSHOT="true"
      shift
      ;;
    *)
      echo "Unknown argument: $1" >&2
      echo "Usage: $0 [--local-only] [--skip-snapshot]" >&2
      exit 1
      ;;
  esac
done

if [[ ! -f "${ENV_FILE}" ]]; then
  echo "ERROR: ${ENV_FILE} not found." >&2
  exit 1
fi

set -a
# shellcheck source=/dev/null
source "${ENV_FILE}"
set +a

BACKUP_DIR="${SERVER_DIR}/data/tuwunel_backups"
META_DIR="${BACKUP_DIR}/meta"
mkdir -p "${BACKUP_DIR}"

latest_backup_id() {
  if [[ -d "${META_DIR}" ]]; then
    ls -1 "${META_DIR}" 2>/dev/null | grep -E '^[0-9]+$' | sort -n | tail -n 1 || true
  fi
}

# Step 1: Trigger hot online RocksDB backup via SIGUSR2
if [[ "${SKIP_SNAPSHOT}" != "true" ]]; then
  if command -v docker >/dev/null 2>&1 && (cd "${SERVER_DIR}" && docker compose ps --status running --services | grep -qx "tuwunel"); then
    BEFORE_ID="$(latest_backup_id)"
    echo "Triggering hot RocksDB backup via SIGUSR2 (previous id: ${BEFORE_ID:-none})..."
    (cd "${SERVER_DIR}" && docker compose kill -s SIGUSR2 tuwunel)

    READY="false"
    for _ in $(seq 1 45); do
      AFTER_ID="$(latest_backup_id)"
      if [[ -n "${AFTER_ID}" && "${AFTER_ID}" != "${BEFORE_ID}" ]]; then
        # Brief settle for metadata flush
        sleep 2
        echo "RocksDB online backup completed (id: ${AFTER_ID})."
        READY="true"
        break
      fi
      sleep 1
    done

    if [[ "${READY}" != "true" ]]; then
      echo "ERROR: Timed out waiting for new RocksDB backup ID; refusing to upload a stale snapshot. Check 'docker compose logs --tail 30 tuwunel'." >&2
      exit 1
    fi
  else
    echo "INFO: Tuwunel container not running locally; skipping SIGUSR2 trigger."
  fi
fi

if [[ -z "$(latest_backup_id)" ]]; then
  echo "ERROR: No valid RocksDB backup ID found in ${META_DIR}; refusing to upload an empty backup." >&2
  exit 1
fi

# Collect paths to back up (always include .env, generated/, and hot RocksDB backups;
# include local media dir if present for pre-R2 files)
BACKUP_PATHS=(
  "${SERVER_DIR}/.env"
  "${SERVER_DIR}/generated"
  "${BACKUP_DIR}"
)
if [[ -d "${SERVER_DIR}/data/tuwunel/media" ]]; then
  BACKUP_PATHS+=("${SERVER_DIR}/data/tuwunel/media")
fi

# Step 2: Encrypted off-site backup to Cloudflare R2 via restic
if [[ "${LOCAL_ONLY}" != "true" && -n "${R2_ACCOUNT_ID:-}" && -n "${R2_BACKUP_ACCESS_KEY_ID:-}" && -n "${R2_BACKUP_SECRET_ACCESS_KEY:-}" ]]; then
  if ! command -v restic >/dev/null 2>&1; then
    echo "ERROR: 'restic' is not installed. Install with: sudo apt install -y restic" >&2
    exit 1
  fi
  if [[ -z "${RESTIC_PASSWORD:-}" || "${RESTIC_PASSWORD}" == "CHANGE_ME" ]]; then
    echo "ERROR: RESTIC_PASSWORD must be set in ${ENV_FILE} (run ./scripts/bootstrap.sh)." >&2
    exit 1
  fi

  : "${R2_BACKUP_BUCKET:=mishmish-backups}"
  export RESTIC_REPOSITORY="s3:https://${R2_ACCOUNT_ID}.r2.cloudflarestorage.com/${R2_BACKUP_BUCKET}"
  export AWS_ACCESS_KEY_ID="${R2_BACKUP_ACCESS_KEY_ID}"
  export AWS_SECRET_ACCESS_KEY="${R2_BACKUP_SECRET_ACCESS_KEY}"
  export RESTIC_PASSWORD

  if ! restic snapshots >/dev/null 2>&1; then
    echo "Initializing new encrypted restic repository in R2 bucket '${R2_BACKUP_BUCKET}'..."
    restic init
  fi

  echo "Uploading encrypted snapshot to Cloudflare R2 (${R2_BACKUP_BUCKET})..."
  restic backup \
    --host "${MATRIX_DOMAIN:-mishmish}" \
    --tag tuwunel \
    "${BACKUP_PATHS[@]}"

  echo "Applying retention policy (7 daily / 4 weekly / 3 monthly)..."
  restic forget \
    --host "${MATRIX_DOMAIN:-mishmish}" \
    --keep-daily 7 \
    --keep-weekly 4 \
    --keep-monthly 3 \
    --prune

  echo "Verifying repository metadata..."
  restic check

  echo "Off-site R2 backup complete."
  exit 0
fi

# Fallback: local tarball archive
OUT_DIR="${SERVER_DIR}/backups"
STAMP="$(date -u +%Y%m%d-%H%M%SZ)"
ARCHIVE="${OUT_DIR}/tuwunel-backup-${STAMP}.tar.gz"
mkdir -p "${OUT_DIR}"
chmod 700 "${OUT_DIR}"

REL_PATHS=(.env generated data/tuwunel_backups)
if [[ -d "${SERVER_DIR}/data/tuwunel/media" ]]; then
  REL_PATHS+=(data/tuwunel/media)
fi

tar -czf "${ARCHIVE}" -C "${SERVER_DIR}" "${REL_PATHS[@]}"
chmod 600 "${ARCHIVE}"
echo "Local backup archive created: ${ARCHIVE}"
echo "Tip: Set R2_ACCOUNT_ID + R2_BACKUP_ACCESS_KEY_ID + R2_BACKUP_SECRET_ACCESS_KEY in .env for automatic encrypted Cloudflare R2 uploads."
