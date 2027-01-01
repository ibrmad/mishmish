#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

"${SCRIPT_DIR}/bootstrap.sh"

set -a
# shellcheck source=/dev/null
source "${SERVER_DIR}/.env"
set +a

render_local() {
  local src="$1"
  local dst="$2"
  python3 - "$src" "$dst" <<'PY'
import os, re, sys
src, dst = sys.argv[1], sys.argv[2]
with open(src, "r", encoding="utf-8") as f:
    content = f.read()
rendered = re.sub(r"\$\{([A-Z0-9_]+)\}", lambda m: os.environ.get(m.group(1), m.group(0)), content)
with open(dst, "w", encoding="utf-8") as f:
    f.write(rendered)
PY
  chmod 600 "$dst"
}

mkdir -p "${SERVER_DIR}/data/local_postgres" "${SERVER_DIR}/data/local_synapse_media"
render_local "${SERVER_DIR}/config/homeserver.local.yaml.template" "${SERVER_DIR}/generated/homeserver.local.yaml"
render_local "${SERVER_DIR}/config/livekit.local.yaml.template" "${SERVER_DIR}/generated/livekit.local.yaml"

cd "${SERVER_DIR}"
docker compose -f docker-compose.local.yml up -d --wait

echo "=== Verifying Matrix 2.0 Local Server ==="
curl -fsS http://127.0.0.1:8008/_matrix/client/versions | head -c 400
echo ""
echo "Local Matrix 2.0 server ready at http://127.0.0.1:8008 (LiveKit SFU on ws://127.0.0.1:7880, JWT on http://127.0.0.1:8082)"
