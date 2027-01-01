#!/usr/bin/env bash
set -euo pipefail

# Mishmish Global Check Runner
# Usage:
#   ./scripts/check.sh              # Run hygiene + rust + android + server checks
#   ./scripts/check.sh --fast       # Fast static & hygiene checks (skips Gradle & Rust tests)
#   ./scripts/check.sh --release    # Full suite including Android R8 release build
#   ./scripts/check.sh hygiene|rust|android|server

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TARGET="all"
FAST=0
RELEASE=0

for arg in "$@"; do
  case "${arg}" in
    --fast)    FAST=1 ;;
    --release) RELEASE=1 ;;
    all|hygiene|rust|android|server) TARGET="${arg}" ;;
    *)
      echo "Usage: $0 [all|hygiene|rust|android|server] [--fast] [--release]" >&2
      exit 2
      ;;
  esac
done

run_hygiene() {
  echo "=== [global] Checking repository secrets, personal paths & doc hygiene ==="
  python3 - "${ROOT_DIR}" <<'PY'
import os, re, subprocess, sys

root = sys.argv[1]
errors = []

env = dict(os.environ, GIT_CONFIG_GLOBAL="/dev/null")
if os.path.exists(os.path.join(root, ".git")):
    out = subprocess.check_output(
        ["git", "-C", root, "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
        env=env,
    )
    rel_files = [f.decode("utf-8", errors="ignore") for f in out.split(b"\0") if f]
else:
    rel_files = []
    skip_dirs = {".git", "target", "build", ".gradle", "generated", "data", "backups", ".impeccable", ".cloudflare", "jniLibs", "uniffi"}
    for dp, dn, fn in os.walk(root):
        dn[:] = [d for d in dn if d not in skip_dirs]
        for f in fn:
            rel_files.append(os.path.relpath(os.path.join(dp, f), root))

secret_file_re = re.compile(r"(^|/)(\.env(\.local)?|google-services\.json)$|\.(jks|keystore|pem|key)$", re.IGNORECASE)
secret_content_re = re.compile(r"-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----|AKIA[0-9A-Z]{16}|ghp_[a-zA-Z0-9]{20}")
personal_path_re = re.compile(r"/Users/[a-zA-Z0-9._-]+/")
lan_ip_re = re.compile(r"\b192\.168\.\d{1,3}\.\d{1,3}\b")

for rel in sorted(rel_files):
    norm = rel.replace("\\", "/")
    if norm.endswith(".env.example"):
        continue
    if secret_file_re.search(norm):
        errors.append(f"Sensitive file is not gitignored: {norm}")
        continue

    full = os.path.join(root, rel)
    if not os.path.isfile(full) or os.path.getsize(full) > 2_000_000:
        continue
    try:
        text = open(full, encoding="utf-8").read()
    except UnicodeDecodeError:
        continue

    # Ignore detector regex definitions inside our own check/hook scripts
    is_guard_script = norm in (
        "scripts/check.sh",
        "scripts/check-android.sh",
        "scripts/check-server.sh",
        ".agents/hooks/pre_tool_guard.py",
    )

    if not is_guard_script and secret_content_re.search(text):
        errors.append(f"Secret/private key pattern found in {norm}")
    if not is_guard_script and personal_path_re.search(text):
        errors.append(f"Hardcoded macOS user path (/Users/...) found in {norm}")
    if not is_guard_script and lan_ip_re.search(text):
        errors.append(f"Hardcoded private LAN IP (192.168.x.x) found in {norm}")

    if norm.endswith(".md") and not norm.endswith("AGENTS.md"):
        if "—" in text or "–" in text:
            errors.append(f"Em-dash or en-dash found in documentation file: {norm}")

if errors:
    print("Global hygiene check failed:", file=sys.stderr)
    for err in errors:
        print(f"  - {err}", file=sys.stderr)
    sys.exit(1)

print(f"OK: {len(rel_files)} repo files passed secret, path, IP, and doc checks")
PY
}

case "${TARGET}" in
  hygiene)
    run_hygiene
    ;;
  rust)
    "${ROOT_DIR}/scripts/check-rust.sh"
    ;;
  android)
    ANDROID_FLAGS=()
    [[ "${FAST}" == "1" ]] && ANDROID_FLAGS+=(--fast)
    [[ "${RELEASE}" == "1" ]] && ANDROID_FLAGS+=(--release)
    "${ROOT_DIR}/scripts/check-android.sh" "${ANDROID_FLAGS[@]}"
    ;;
  server)
    "${ROOT_DIR}/scripts/check-server.sh"
    ;;
  all)
    run_hygiene
    "${ROOT_DIR}/scripts/check-server.sh"
    if [[ "${FAST}" == "1" ]]; then
      "${ROOT_DIR}/scripts/check-android.sh" --fast
    else
      "${ROOT_DIR}/scripts/check-rust.sh"
      if [[ "${RELEASE}" == "1" ]]; then
        "${ROOT_DIR}/scripts/check-android.sh" --release
      else
        "${ROOT_DIR}/scripts/check-android.sh"
      fi
    fi
    ;;
esac

echo "=== All requested Mishmish checks passed ==="
