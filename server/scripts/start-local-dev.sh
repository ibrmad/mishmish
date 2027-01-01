#!/usr/bin/env bash
set -euo pipefail

# Starts the pure-Rust Tuwunel + LiveKit + lk-jwt-service local development stack bound strictly
# to 127.0.0.1 (no TLS/domain required). Pair with `adb reverse` for Android emulator/device dev.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

"${SCRIPT_DIR}/bootstrap.sh" --allow-example

cd "${SERVER_DIR}"
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --wait

echo "=== Verifying Rust Tuwunel Local Server ==="
curl -fsS http://127.0.0.1:8008/_matrix/client/versions | head -c 400
echo ""
echo "Local Rust Matrix 2.0 server ready at http://127.0.0.1:8008 (LiveKit SFU on ws://127.0.0.1:7880, JWT on http://127.0.0.1:8082)"
echo "Tip: Create local test accounts with ./scripts/create-user.sh alice --admin"
