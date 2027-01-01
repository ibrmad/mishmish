#!/usr/bin/env bash
set -euo pipefail

# Mishmish Android Client Check
# Verifies UI copy hygiene, security config invariants, unit tests, and Gradle compilation.
# Pass --release to also verify R8 release packaging and release native library size.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="${ROOT_DIR}/android"
CHECK_RELEASE=0
SKIP_GRADLE=0

for arg in "$@"; do
  case "${arg}" in
    --release) CHECK_RELEASE=1 ;;
    --fast)    SKIP_GRADLE=1 ;;
    *)
      echo "Usage: $0 [--fast] [--release]" >&2
      exit 2
      ;;
  esac
done

echo "=== [android] Checking UI copy, security & hygiene invariants ==="
python3 - "${ANDROID_DIR}" <<'PY'
import os, re, sys

android_dir = sys.argv[1]
errors = []

str_re = re.compile(r'"([^"\\]*(?:\\.[^"\\]*)*)"')
jargon_re = re.compile(
    r'\b(MatrixRTC|LiveKit SFU|Sliding Sync|Volatile RAM|Sunlit Sandstone|Basalt Hearth)\b'
)
lan_ip_re = re.compile(r'\b192\.168\.\d{1,3}\.\d{1,3}\b')

for dp, dn, fn in os.walk(android_dir):
    dn[:] = [d for d in dn if d not in ("build", "uniffi", ".gradle", "test", "androidTest")]
    for f in sorted(fn):
        if not f.endswith(".kt"):
            continue
        p = os.path.join(dp, f)
        rel = os.path.relpath(p, android_dir)
        with open(p, encoding="utf-8") as fh:
            for idx, line in enumerate(fh, 1):
                s = line.strip()
                if s.startswith("//") or s.startswith("*") or s.startswith("/*") or "Log." in s:
                    continue
                for m in str_re.finditer(line):
                    lit = m.group(1)
                    if "—" in lit or "–" in lit:
                        errors.append(f"{rel}:{idx}: em/en-dash in UI string: \"{lit[:60]}\"")
                    if jargon_re.search(lit):
                        errors.append(f"{rel}:{idx}: protocol/theme jargon in UI string: \"{lit[:60]}\"")
                    if lan_ip_re.search(lit):
                        errors.append(f"{rel}:{idx}: hardcoded private LAN IP: \"{lit[:60]}\"")

# Verify release network_security_config.xml stays strictly HTTPS-only
nsc = os.path.join(android_dir, "app/src/main/res/xml/network_security_config.xml")
if os.path.exists(nsc):
    text = open(nsc, encoding="utf-8").read()
    if 'cleartextTrafficPermitted="true"' in text:
        errors.append("app/src/main/res/xml/network_security_config.xml must not permit cleartext traffic in release")

# Verify applicationId stays sh.mishmi.app
app_gradle = os.path.join(android_dir, "app/build.gradle.kts")
if os.path.exists(app_gradle):
    text = open(app_gradle, encoding="utf-8").read()
    if 'applicationId = "sh.mishmi.app"' not in text:
        errors.append('app/build.gradle.kts must set applicationId = "sh.mishmi.app"')

if errors:
    print("Android invariant check failed:", file=sys.stderr)
    for err in errors:
        print(f"  - {err}", file=sys.stderr)
    sys.exit(1)

print("OK: UI copy, release HTTPS config, and brand invariants clean")
PY

if [[ "${CHECK_RELEASE}" == "1" ]]; then
  JNI_DIR="${ANDROID_DIR}/core-rust/src/main/jniLibs"
  ARM64_SO="${JNI_DIR}/arm64-v8a/libchat_ffi.so"
  if [[ ! -f "${ARM64_SO}" ]]; then
    echo "ERROR: ${ARM64_SO} is missing. Build it with ./scripts/build-android-rust.sh release before assembling a release APK." >&2
    exit 1
  fi
  for SO_PATH in "${JNI_DIR}"/*/libchat_ffi.so; do
    [[ -f "${SO_PATH}" ]] || continue
    SO_BYTES="$(wc -c < "${SO_PATH}")"
    if (( SO_BYTES > 100000000 )); then
      echo "ERROR: ${SO_PATH} is $((SO_BYTES / 1048576)) MB (> 100 MB). Rebuild with ./scripts/build-android-rust.sh release before shipping a release APK." >&2
      exit 1
    fi
    python3 - "${SO_PATH}" <<'PY'
import sys

data = open(sys.argv[1], "rb").read()
has_debug = b"MISHMISH_PROFILE=debug" in data
has_release = b"MISHMISH_PROFILE=release" in data
if has_debug or not has_release:
    print(
        f"ERROR: {sys.argv[1]} is not a verified Rust release library "
        f"(has_release={has_release}, has_debug={has_debug}). "
        "Rebuild with ./scripts/build-android-rust.sh release so debug_assertions are disabled.",
        file=sys.stderr,
    )
    sys.exit(1)
PY
    echo "OK: release $(basename "$(dirname "${SO_PATH}")")/libchat_ffi.so verified (profile=release, size=$((SO_BYTES / 1048576)) MB)"
  done
fi

if [[ "${SKIP_GRADLE}" == "1" ]]; then
  echo "=== [android] Fast static checks passed (Gradle skipped) ==="
  exit 0
fi

echo "=== [android] Running unit tests and compilation ==="
TASKS=(:core-rust:testDebugUnitTest :feature-timeline:testDebugUnitTest :feature-calls:testDebugUnitTest :app:testDebugUnitTest :app:compileDebugKotlin)
if [[ "${CHECK_RELEASE}" == "1" ]]; then
  TASKS=(:core-rust:testDebugUnitTest :feature-timeline:testDebugUnitTest :feature-calls:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease)
fi

(
  cd "${ANDROID_DIR}"
  ./gradlew "${TASKS[@]}" --console=plain
)

echo "=== [android] All Android checks passed ==="
