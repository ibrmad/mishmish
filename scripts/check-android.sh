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
  SO_PATH="${ANDROID_DIR}/core-rust/src/main/jniLibs/arm64-v8a/libchat_ffi.so"
  if [[ -f "${SO_PATH}" ]]; then
    SO_BYTES="$(wc -c < "${SO_PATH}")"
    if (( SO_BYTES > 100000000 )); then
      echo "ERROR: ${SO_PATH} is $((SO_BYTES / 1048576)) MB (> 100 MB). Rebuild with ./scripts/build-android-rust.sh release before shipping a release APK." >&2
      exit 1
    fi
    echo "OK: release libchat_ffi.so size is $((SO_BYTES / 1048576)) MB"
  fi
fi

if [[ "${SKIP_GRADLE}" == "1" ]]; then
  echo "=== [android] Fast static checks passed (Gradle skipped) ==="
  exit 0
fi

echo "=== [android] Running unit tests and compilation ==="
TASKS=(:core-rust:testDebugUnitTest :feature-calls:testDebugUnitTest :app:testDebugUnitTest :app:compileDebugKotlin)
if [[ "${CHECK_RELEASE}" == "1" ]]; then
  TASKS=(:core-rust:testDebugUnitTest :feature-calls:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease)
fi

(
  cd "${ANDROID_DIR}"
  ./gradlew "${TASKS[@]}" --console=plain
)

echo "=== [android] All Android checks passed ==="
