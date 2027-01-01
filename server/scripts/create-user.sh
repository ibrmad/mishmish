#!/usr/bin/env bash
set -euo pipefail

# Provision a Matrix user on the running Tuwunel server via shared-secret registration
# (keeps public registration.enable = false at all times).
# Secrets are passed to Python over stdin (never CLI argv) so they never appear in `ps`.
#
# Usage:
#   ./scripts/create-user.sh <username> [--admin] [--url https://matrix.example.com]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ENV_FILE="${SERVER_DIR}/.env"

if [[ $# -lt 1 ]]; then
  echo "Usage: $0 <username> [--admin] [--url <homeserver_base_url>]" >&2
  exit 1
fi

USERNAME="$1"
shift

IS_ADMIN="false"
BASE_URL=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --admin)
      IS_ADMIN="true"
      shift
      ;;
    --url)
      BASE_URL="${2:?Missing value for --url}"
      shift 2
      ;;
    *)
      echo "Unknown argument: $1" >&2
      exit 1
      ;;
  esac
done

if [[ ! -f "${ENV_FILE}" ]]; then
  echo "ERROR: ${ENV_FILE} not found. Run ./scripts/bootstrap.sh first." >&2
  exit 1
fi

set -a
# shellcheck source=/dev/null
source "${ENV_FILE}"
set +a

if [[ -z "${TUWUNEL_REGISTRATION_SHARED_SECRET:-}" || "${TUWUNEL_REGISTRATION_SHARED_SECRET}" == "CHANGE_ME" ]]; then
  echo "ERROR: TUWUNEL_REGISTRATION_SHARED_SECRET is not set in ${ENV_FILE}." >&2
  exit 1
fi

if [[ -z "${BASE_URL}" ]]; then
  # Caddy blocks /_synapse/admin/* publicly. Prefer local loopback (dev) or the running
  # Tuwunel container's internal Docker bridge IP (Linux VPS).
  if curl -fsS --max-time 2 http://127.0.0.1:8008/_matrix/client/versions >/dev/null 2>&1; then
    BASE_URL="http://127.0.0.1:8008"
  elif command -v docker >/dev/null 2>&1; then
    CONTAINER_ID="$(cd "${SERVER_DIR}" && docker compose ps -q tuwunel 2>/dev/null | head -n 1 || true)"
    if [[ -n "${CONTAINER_ID}" ]]; then
      CONTAINER_IP="$(docker inspect -f '{{range .NetworkSettings.Networks}}{{println .IPAddress}}{{end}}' "${CONTAINER_ID}" 2>/dev/null | awk 'NF{print; exit}' || true)"
      if [[ -n "${CONTAINER_IP}" ]]; then
        BASE_URL="http://${CONTAINER_IP}:8008"
      fi
    fi
  fi
fi
if [[ -z "${BASE_URL}" ]]; then
  echo "ERROR: Could not reach local Tuwunel on 127.0.0.1:8008 or Docker bridge. Start Tuwunel or pass --url." >&2
  exit 1
fi
BASE_URL="${BASE_URL%/}"

# Prompt securely for password (never passed on CLI / shell history / process argv)
read -r -s -p "Password for @${USERNAME}:${MATRIX_DOMAIN}: " PASSWORD
echo ""
read -r -s -p "Confirm password: " PASSWORD_CONFIRM
echo ""
if [[ -z "${PASSWORD}" ]]; then
  echo "ERROR: Password cannot be empty." >&2
  exit 1
fi
if [[ "${PASSWORD}" != "${PASSWORD_CONFIRM}" ]]; then
  echo "ERROR: Passwords do not match." >&2
  exit 1
fi

python3 - "${BASE_URL}" "${USERNAME}" "${IS_ADMIN}" <<'PY' 3<<EOF
import hashlib, hmac, ipaddress, json, os, sys, urllib.error, urllib.parse, urllib.request

base_url, username, is_admin_str = sys.argv[1:4]
is_admin = is_admin_str == "true"

with os.fdopen(3, "r", encoding="utf-8") as secret_stream:
    lines = secret_stream.read().splitlines()
if len(lines) < 2:
    print("ERROR: Missing credentials on secure input descriptor.", file=sys.stderr)
    sys.exit(1)
password, secret = lines[0], lines[1]

endpoint = f"{base_url}/_synapse/admin/v1/register"
parsed = urllib.parse.urlparse(base_url)
headers = {"Accept": "application/json"}
# Set X-Forwarded-For when connecting directly to Tuwunel on loopback or Docker bridge (bypassing Caddy)
host = parsed.hostname or ""
is_local_or_private = host == "localhost"
if not is_local_or_private:
    try:
        ip = ipaddress.ip_address(host)
        is_local_or_private = ip.is_loopback or ip.is_private
    except ValueError:
        pass
if is_local_or_private:
    headers["X-Forwarded-For"] = "127.0.0.1"

try:
    req = urllib.request.Request(endpoint, headers=headers, method="GET")
    with urllib.request.urlopen(req, timeout=15) as resp:
        nonce = json.loads(resp.read().decode("utf-8"))["nonce"]
except Exception as exc:
    print(f"ERROR: Failed to fetch registration nonce from {endpoint}: {exc}", file=sys.stderr)
    sys.exit(1)

mac = hmac.new(secret.encode("utf-8"), digestmod=hashlib.sha1)
mac.update(nonce.encode("utf-8"))
mac.update(b"\x00")
mac.update(username.encode("utf-8"))
mac.update(b"\x00")
mac.update(password.encode("utf-8"))
mac.update(b"\x00")
mac.update(b"admin" if is_admin else b"notadmin")

payload = json.dumps({
    "nonce": nonce,
    "username": username,
    "password": password,
    "admin": is_admin,
    "mac": mac.hexdigest(),
}).encode("utf-8")

post_headers = dict(headers)
post_headers["Content-Type"] = "application/json"

try:
    post_req = urllib.request.Request(endpoint, data=payload, headers=post_headers, method="POST")
    with urllib.request.urlopen(post_req, timeout=15) as resp:
        result = json.loads(resp.read().decode("utf-8"))
        print(f"Created user: {result.get('user_id', username)} (admin={is_admin})")
except urllib.error.HTTPError as err:
    body = err.read().decode("utf-8", errors="replace")
    print(f"ERROR: Registration failed ({err.code}): {body}", file=sys.stderr)
    sys.exit(1)
PY
${PASSWORD}
${TUWUNEL_REGISTRATION_SHARED_SECRET}
EOF
