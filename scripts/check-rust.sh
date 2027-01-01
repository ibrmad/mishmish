#!/usr/bin/env bash
set -euo pipefail

# Mishmish Rust Core Check
# Verifies lints, TLS client invariants, unit tests, and 16 KB Android ELF alignment.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUST_DIR="${ROOT_DIR}/rust"
SO_PATH="${ROOT_DIR}/android/core-rust/src/main/jniLibs/arm64-v8a/libchat_ffi.so"

CARGO_NET_FLAG=()
if [[ "${CARGO_OFFLINE:-0}" == "1" ]]; then
  CARGO_NET_FLAG=(--offline)
fi

if [[ "$(uname -s)" == "Darwin" ]]; then
  export DEVELOPER_DIR="${DEVELOPER_DIR:-/Library/Developer/CommandLineTools}"
fi

echo "=== [rust] Checking raw reqwest::Client invariant ==="
RAW_REQWEST="$(grep -rnE "reqwest::Client::(new|builder)\(" "${RUST_DIR}/crates" | grep -v "chat-core/src/matrix/mod.rs" || true)"
if [[ -n "${RAW_REQWEST}" ]]; then
  echo "ERROR: Build all HTTP clients through build_http_client() in chat-core/src/matrix/mod.rs (webpki-root-certs):" >&2
  echo "${RAW_REQWEST}" >&2
  exit 1
fi

echo "=== [rust] Checking workspace lints (clippy -D warnings) ==="
(
  cd "${RUST_DIR}"
  cargo clippy --workspace --locked "${CARGO_NET_FLAG[@]}" -- -D warnings
)

echo "=== [rust] Running unit tests ==="
(
  cd "${RUST_DIR}"
  cargo test --workspace --locked "${CARGO_NET_FLAG[@]}"
)

if [[ -f "${SO_PATH}" ]]; then
  NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}/ndk/28.2.13676358}"
  HOST_TAG="linux-x86_64"
  [[ "$(uname -s)" == "Darwin" ]] && HOST_TAG="darwin-x86_64"
  READELF="${NDK_HOME}/toolchains/llvm/prebuilt/${HOST_TAG}/bin/llvm-readelf"

  if [[ -x "${READELF}" ]]; then
    echo "=== [rust] Verifying 16 KB ELF page alignment (0x4000) ==="
    LOAD_LINES="$("${READELF}" -l "${SO_PATH}" | grep -E "^\s*LOAD\s" || true)"
    if [[ -z "${LOAD_LINES}" ]] || echo "${LOAD_LINES}" | grep -qvE "0x4000\s*$"; then
      echo "ERROR: 16 KB ELF page alignment failed for ${SO_PATH}" >&2
      echo "${LOAD_LINES}" >&2
      exit 1
    fi
    echo "OK: all LOAD segments are 16 KB aligned (0x4000)"
  fi
fi

echo "=== [rust] All Rust checks passed ==="
