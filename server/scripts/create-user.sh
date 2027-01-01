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
  : "${MATRIX_HOST:=matrix.${MATRIX_DOMAIN}}"
  BASE_URL="https://${MATRIX_HOST}"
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
import hashlib, hmac, json, os, sys, urllib.error, urllib.parse, urllib.request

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
# Only set X-Forwarded-For when bypassing Caddy directly against loopback in local dev/smoke tests
if parsed.hostname in ("127.0.0.1", "localhost", "::1"):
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
