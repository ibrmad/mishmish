#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ENV_FILE="${SERVER_DIR}/.env"
GEN_DIR="${SERVER_DIR}/generated"

if [[ ! -f "${ENV_FILE}" ]]; then
  cp "${SERVER_DIR}/.env.example" "${ENV_FILE}"
  echo "Created ${ENV_FILE} from .env.example."
fi
chmod 600 "${ENV_FILE}"

gen_secret() {
  openssl rand -hex 32
}

gen_api_key() {
  printf 'API%s' "$(openssl rand -hex 12)"
}

# Ensure every secret key exists and replace CHANGE_ME placeholders with strong random values
while IFS= read -r key; do
  if ! grep -q "^${key}=" "${ENV_FILE}"; then
    if [[ "${key}" == "LIVEKIT_API_KEY" ]]; then
      printf '%s=%s\n' "${key}" "$(gen_api_key)" >> "${ENV_FILE}"
    else
      printf '%s=%s\n' "${key}" "$(gen_secret)" >> "${ENV_FILE}"
    fi
  elif grep -q "^${key}=CHANGE_ME$" "${ENV_FILE}"; then
    if [[ "${key}" == "LIVEKIT_API_KEY" ]]; then
      secret="$(gen_api_key)"
    else
      secret="$(gen_secret)"
    fi
    sed -i.bak "s|^${key}=CHANGE_ME$|${key}=${secret}|" "${ENV_FILE}"
    rm -f "${ENV_FILE}.bak"
  fi
done <<'EOF'
TUWUNEL_REGISTRATION_SHARED_SECRET
LIVEKIT_API_KEY
LIVEKIT_API_SECRET
LIVEKIT_AS_TOKEN
LIVEKIT_HS_TOKEN
RESTIC_PASSWORD
EOF

# Load variables safely
set -a
# shellcheck source=/dev/null
source "${ENV_FILE}"
set +a

# Apply safe defaults for optional settings
: "${MATRIX_HOST:=matrix.${MATRIX_DOMAIN}}"
: "${RTC_HOST:=rtc.${MATRIX_DOMAIN}}"
: "${ALLOW_FEDERATION:=true}"
: "${MAX_UPLOAD_SIZE:=50 MiB}"
: "${R2_MEDIA_BUCKET:=mishmish-media}"
export MATRIX_HOST RTC_HOST ALLOW_FEDERATION MAX_UPLOAD_SIZE R2_MEDIA_BUCKET

if [[ "${MATRIX_DOMAIN:-example.com}" == "example.com" && "${1:-}" != "--allow-example" ]]; then
  echo "ERROR: MATRIX_DOMAIN is still set to 'example.com' in ${ENV_FILE}." >&2
  echo "Edit ${ENV_FILE} with your real domain, or pass --allow-example for dry-run rendering." >&2
  exit 1
fi

if [[ "${ALLOW_FEDERATION}" != "true" && "${ALLOW_FEDERATION}" != "false" ]]; then
  echo "ERROR: ALLOW_FEDERATION must be 'true' or 'false' (got '${ALLOW_FEDERATION}')." >&2
  exit 1
fi

mkdir -p \
  "${GEN_DIR}" \
  "${SERVER_DIR}/data/tuwunel" \
  "${SERVER_DIR}/data/tuwunel_backups" \
  "${SERVER_DIR}/data/sygnal" \
  "${SERVER_DIR}/data/caddy_data" \
  "${SERVER_DIR}/data/caddy_config"

# Restrict runtime data & generated configs to owner-only (prevents other local users from reading RocksDB/media)
chmod 700 \
  "${GEN_DIR}" \
  "${SERVER_DIR}/data" \
  "${SERVER_DIR}/data/tuwunel" \
  "${SERVER_DIR}/data/tuwunel_backups" \
  "${SERVER_DIR}/data/sygnal" \
  "${SERVER_DIR}/data/caddy_data" \
  "${SERVER_DIR}/data/caddy_config"

# Emit apex .well-known block only when delegating MATRIX_DOMAIN -> MATRIX_HOST.
# When MATRIX_DOMAIN == MATRIX_HOST, Tuwunel serves /.well-known/matrix/* directly.
if [[ "${MATRIX_DOMAIN}" != "${MATRIX_HOST}" ]]; then
  read -r -d '' CADDY_WELL_KNOWN_BLOCK <<EOF || true
# Apex / server_name domain: serves Matrix client & server delegation (.well-known)
${MATRIX_DOMAIN} {
    import security_headers

    handle /.well-known/matrix/server {
        header Content-Type application/json
        respond \`{"m.server": "${MATRIX_HOST}:443"}\` 200
    }

    handle /.well-known/matrix/client {
        header Content-Type application/json
        header Access-Control-Allow-Origin *
        respond \`{"m.homeserver":{"base_url":"https://${MATRIX_HOST}"},"org.matrix.msc4143.rtc_foci":[{"type":"livekit","livekit_service_url":"https://${RTC_HOST}/livekit/jwt"}]}\` 200
    }
}
EOF
else
  CADDY_WELL_KNOWN_BLOCK="# Single-subdomain mode (MATRIX_DOMAIN == MATRIX_HOST): Tuwunel serves /.well-known/matrix/* directly."
fi
export CADDY_WELL_KNOWN_BLOCK

# Optional invite-code self-signup (safe by default: disabled unless TUWUNEL_REGISTRATION_TOKEN is non-empty)
if [[ -n "${TUWUNEL_REGISTRATION_TOKEN:-}" ]]; then
  read -r -d '' TUWUNEL_REGISTRATION_CONFIG <<EOF || true
# Token-gated self-signup enabled (only users with this invite code can register).
# grant_admin_to_first_user is disabled so an invite registrant can never become admin;
# provision the operator admin explicitly via ./scripts/create-user.sh <user> --admin.
enable = true
token = "${TUWUNEL_REGISTRATION_TOKEN}"
grant_admin_to_first_user = false
EOF
  SIGNUP_STATUS="invite-code self-signup enabled (TUWUNEL_REGISTRATION_TOKEN set; first-user auto-admin disabled)"
else
  TUWUNEL_REGISTRATION_CONFIG="# Public self-signup disabled (set TUWUNEL_REGISTRATION_TOKEN in .env to enable invite-only signup)
enable = false
grant_admin_to_first_user = true"
  SIGNUP_STATUS="disabled (admin-only via ./scripts/create-user.sh)"
fi
export TUWUNEL_REGISTRATION_CONFIG

# Optional Cloudflare R2 media provider (new uploads -> R2; older local files remain readable via fallback)
if [[ -n "${R2_ACCOUNT_ID:-}" && -n "${R2_MEDIA_ACCESS_KEY_ID:-}" && -n "${R2_MEDIA_SECRET_ACCESS_KEY:-}" ]]; then
  read -r -d '' TUWUNEL_R2_MEDIA_BLOCK <<EOF || true
[global.media]
storage_providers = ["media", "r2_media"]
store_on_providers = ["r2_media"]

[global.storage_provider.r2_media.s3]
url = "https://${R2_ACCOUNT_ID}.r2.cloudflarestorage.com/${R2_MEDIA_BUCKET}"
key = "${R2_MEDIA_ACCESS_KEY_ID}"
secret = "${R2_MEDIA_SECRET_ACCESS_KEY}"
startup_check = true
EOF
  R2_MEDIA_STATUS="enabled (https://${R2_ACCOUNT_ID}.r2.cloudflarestorage.com/${R2_MEDIA_BUCKET})"
else
  TUWUNEL_R2_MEDIA_BLOCK="# Media storage: local disk (/var/lib/tuwunel/media). Set R2_ACCOUNT_ID + R2_MEDIA_ACCESS_KEY_ID + R2_MEDIA_SECRET_ACCESS_KEY in .env to enable Cloudflare R2."
  R2_MEDIA_STATUS="local disk (set R2_MEDIA_* in .env to enable Cloudflare R2)"
fi
export TUWUNEL_R2_MEDIA_BLOCK

render_template() {
  local src="$1"
  local dst="$2"
  python3 - "$src" "$dst" <<'PY'
import os, re, sys
src, dst = sys.argv[1], sys.argv[2]
with open(src, "r", encoding="utf-8") as f:
    content = f.read()
def repl(m):
    key = m.group(1)
    return os.environ.get(key, m.group(0))
rendered = re.sub(r"\$\{([A-Z0-9_]+)\}", repl, content)
with open(dst, "w", encoding="utf-8") as f:
    f.write(rendered)
PY
  chmod 600 "$dst"
}

render_template "${SERVER_DIR}/config/tuwunel.toml.template" "${GEN_DIR}/tuwunel.toml"
render_template "${SERVER_DIR}/config/livekit.yaml.template" "${GEN_DIR}/livekit.yaml"
render_template "${SERVER_DIR}/config/Caddyfile.template" "${GEN_DIR}/Caddyfile"
render_template "${SERVER_DIR}/config/sygnal.yaml.template" "${GEN_DIR}/sygnal.yaml"

echo "Rendered Tuwunel + LiveKit + Caddy configs into ${GEN_DIR}/"
echo "  MATRIX_DOMAIN: ${MATRIX_DOMAIN}"
echo "  MATRIX_HOST:   ${MATRIX_HOST}"
echo "  RTC_HOST:      ${RTC_HOST}"
echo "  SIGNUP:        ${SIGNUP_STATUS}"
echo "  R2 MEDIA:      ${R2_MEDIA_STATUS}"
echo ""
echo "Next steps:"
echo "  1. Start/reload:  docker compose up -d --force-recreate tuwunel"
echo "  2. Create admin:  ./scripts/create-user.sh <username> --admin"
