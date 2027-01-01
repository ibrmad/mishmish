#!/usr/bin/env bash
set -euo pipefail

# Mishmish Self-Hosted Server Check
# Validates shell scripts, JSON firewall rules, Caddy/LiveKit security invariants, and Compose config.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SERVER_DIR="${ROOT_DIR}/server"

echo "=== [server] Checking shell script syntax (bash -n) ==="
for script in "${SERVER_DIR}"/scripts/*.sh; do
  [[ -f "${script}" ]] || continue
  bash -n "${script}"
  echo "OK: $(basename "${script}")"
done

echo "=== [server] Checking firewall JSON syntax ==="
if [[ -f "${SERVER_DIR}/hetzner-firewall.rules.json" ]]; then
  python3 -m json.tool "${SERVER_DIR}/hetzner-firewall.rules.json" >/dev/null
  echo "OK: hetzner-firewall.rules.json"
fi

echo "=== [server] Checking Caddy, LiveKit & Compose security invariants ==="
python3 - "${SERVER_DIR}" <<'PY'
import os, re, sys

server_dir = sys.argv[1]
errors = []

caddy_tpl = os.path.join(server_dir, "config/Caddyfile.template")
if os.path.exists(caddy_tpl):
    text = open(caddy_tpl, encoding="utf-8").read()
    if re.search(r"handle_path\s+/_matrix/", text):
        errors.append("Caddyfile.template uses handle_path on /_matrix/* (strips prefix); use handle instead")
    if "handle /_synapse/admin/*" not in text:
        errors.append("Caddyfile.template must block public /_synapse/admin/* routes")

livekit_tpl = os.path.join(server_dir, "config/livekit.yaml.template")
if os.path.exists(livekit_tpl):
    text = open(livekit_tpl, encoding="utf-8").read()
    if "auto_create: false" not in text:
        errors.append("livekit.yaml.template must keep room.auto_create: false")

prod_compose = os.path.join(server_dir, "docker-compose.yml")
if os.path.exists(prod_compose):
    for i, line in enumerate(open(prod_compose, encoding="utf-8"), 1):
        if re.search(r"^\s*image:\s*\S+:latest\b", line):
            errors.append(f"docker-compose.yml:{i}: pin production image tag instead of :latest")

# Ensure no personal LAN IP (192.168.x.x) is hardcoded in tracked server files
lan_re = re.compile(r"\b192\.168\.\d{1,3}\.\d{1,3}\b")
for dp, dn, fn in os.walk(server_dir):
    dn[:] = [d for d in dn if d not in ("generated", "data", "backups")]
    for f in sorted(fn):
        if f == ".env":
            continue
        p = os.path.join(dp, f)
        try:
            content = open(p, encoding="utf-8").read()
        except UnicodeDecodeError:
            continue
        if lan_re.search(content):
            errors.append(f"{os.path.relpath(p, server_dir)}: hardcoded private 192.168.x.x IP")

if errors:
    print("Server invariant check failed:", file=sys.stderr)
    for err in errors:
        print(f"  - {err}", file=sys.stderr)
    sys.exit(1)

print("OK: Caddy, LiveKit, Compose pins, and portable IP invariants clean")
PY

if command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1 && [[ -f "${SERVER_DIR}/docker-compose.yml" ]]; then
  echo "=== [server] Validating docker-compose.yml & dev override syntax ==="
  docker compose --env-file "${SERVER_DIR}/.env.example" -f "${SERVER_DIR}/docker-compose.yml" config >/dev/null
  if [[ -f "${SERVER_DIR}/docker-compose.dev.yml" ]]; then
    docker compose --env-file "${SERVER_DIR}/.env.example" -f "${SERVER_DIR}/docker-compose.yml" -f "${SERVER_DIR}/docker-compose.dev.yml" config >/dev/null
  fi
  echo "OK: docker-compose.yml and dev override configs valid"
fi

echo "=== [server] All Server checks passed ==="
