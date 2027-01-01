#!/usr/bin/env bash
set -euo pipefail

# Cross-compiles chat-ffi for Android using portable NDK 28 clang linkers (16 KB ELF page aligned)
# and regenerates Kotlin UniFFI bindings into android/core-rust.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUST_DIR="${ROOT_DIR}/rust"
ANDROID_JNI_DIR="${ROOT_DIR}/android/core-rust/src/main/jniLibs"
ANDROID_KOTLIN_DIR="${ROOT_DIR}/android/core-rust/src/main/kotlin"

PROFILE="${1:-debug}" # debug | release
TARGETS="${2:-aarch64-linux-android}" # e.g. "aarch64-linux-android x86_64-linux-android"

resolve_ndk_home() {
  if [[ -n "${ANDROID_NDK_HOME:-}" && -d "${ANDROID_NDK_HOME}" ]]; then
    echo "${ANDROID_NDK_HOME}"
    return
  fi
  local sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
  if [[ -d "${sdk_root}/ndk/28.2.13676358" ]]; then
    echo "${sdk_root}/ndk/28.2.13676358"
    return
  fi
  local latest
  latest="$(find "${sdk_root}/ndk" -maxdepth 1 -mindepth 1 -type d 2>/dev/null | sort -V | tail -n 1 || true)"
  if [[ -n "${latest}" ]]; then
    echo "${latest}"
    return
  fi
  echo "ERROR: Android NDK not found. Set ANDROID_NDK_HOME or install NDK 28 in ANDROID_HOME." >&2
  exit 1
}

NDK_HOME="$(resolve_ndk_home)"
HOST_OS="$(uname -s)"
case "${HOST_OS}" in
  Darwin) HOST_TAG="darwin-x86_64" ;;
  Linux)  HOST_TAG="linux-x86_64" ;;
  *)
    echo "ERROR: Unsupported host OS for NDK toolchain: ${HOST_OS}" >&2
    exit 1
    ;;
esac

TOOLCHAIN="${NDK_HOME}/toolchains/llvm/prebuilt/${HOST_TAG}/bin"
if [[ ! -d "${TOOLCHAIN}" ]]; then
  echo "ERROR: Android NDK toolchain not found at ${TOOLCHAIN}" >&2
  exit 1
fi

CARGO_PROFILE_FLAG=()
TARGET_SUBDIR="debug"
if [[ "${PROFILE}" == "release" ]]; then
  CARGO_PROFILE_FLAG=(--release)
  TARGET_SUBDIR="release"
fi

CARGO_NET_FLAG=()
if [[ "${CARGO_OFFLINE:-0}" == "1" ]]; then
  CARGO_NET_FLAG=(--offline)
fi

if [[ "${HOST_OS}" == "Darwin" ]]; then
  export DEVELOPER_DIR="${DEVELOPER_DIR:-/Library/Developer/CommandLineTools}"
fi

verify_16kb_alignment() {
  local so_path="$1"
  local load_lines
  load_lines="$("${TOOLCHAIN}/llvm-readelf" -l "${so_path}" | grep -E "^\s*LOAD\s")"
  if [[ -z "${load_lines}" ]]; then
    echo "ERROR: No ELF LOAD segments found in ${so_path}" >&2
    exit 1
  fi
  echo "${load_lines}"
  if echo "${load_lines}" | grep -qvE "0x4000\s*$"; then
    echo "ERROR: 16 KB ELF page alignment check FAILED for ${so_path} (expected 0x4000 on every LOAD segment)" >&2
    exit 1
  fi
}

FIRST_SO=""
for target in ${TARGETS}; do
  case "${target}" in
    aarch64-linux-android)
      ABI="arm64-v8a"
      export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="${TOOLCHAIN}/aarch64-linux-android29-clang"
      export CARGO_TARGET_AARCH64_LINUX_ANDROID_AR="${TOOLCHAIN}/llvm-ar"
      export CC_aarch64_linux_android="${TOOLCHAIN}/aarch64-linux-android29-clang"
      export CXX_aarch64_linux_android="${TOOLCHAIN}/aarch64-linux-android29-clang++"
      export AR_aarch64_linux_android="${TOOLCHAIN}/llvm-ar"
      export RANLIB_aarch64_linux_android="${TOOLCHAIN}/llvm-ranlib"
      ;;
    x86_64-linux-android)
      ABI="x86_64"
      export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="${TOOLCHAIN}/x86_64-linux-android29-clang"
      export CARGO_TARGET_X86_64_LINUX_ANDROID_AR="${TOOLCHAIN}/llvm-ar"
      export CC_x86_64_linux_android="${TOOLCHAIN}/x86_64-linux-android29-clang"
      export CXX_x86_64_linux_android="${TOOLCHAIN}/x86_64-linux-android29-clang++"
      export AR_x86_64_linux_android="${TOOLCHAIN}/llvm-ar"
      export RANLIB_x86_64_linux_android="${TOOLCHAIN}/llvm-ranlib"
      ;;
    *)
      echo "Unsupported Android Rust target: ${target}" >&2
      exit 1
      ;;
  esac

  echo "=== Building libchat_ffi.so (${PROFILE}) for ${target} (${ABI}) ==="
  (
    cd "${RUST_DIR}"
    cargo build --locked -p chat-ffi --lib --target "${target}" "${CARGO_PROFILE_FLAG[@]}" "${CARGO_NET_FLAG[@]}"
  )

  SRC_SO="${RUST_DIR}/target/${target}/${TARGET_SUBDIR}/libchat_ffi.so"
  DST_DIR="${ANDROID_JNI_DIR}/${ABI}"
  mkdir -p "${DST_DIR}"
  cp "${SRC_SO}" "${DST_DIR}/libchat_ffi.so"

  echo "Verifying 16 KB ELF page alignment (0x4000) for ${ABI}:"
  verify_16kb_alignment "${DST_DIR}/libchat_ffi.so"

  if [[ -z "${FIRST_SO}" ]]; then
    FIRST_SO="${DST_DIR}/libchat_ffi.so"
  fi
done

echo "=== Generating UniFFI Kotlin bindings ==="
BINDGEN_LIB="${FIRST_SO}"
if [[ "${PROFILE}" == "release" ]]; then
  # [profile.release] sets strip = "symbols" for small APKs, which strips the UniFFI metadata
  # symbols needed by uniffi-bindgen; build the host debug cdylib solely for metadata extraction.
  HOST_LIB_EXT="so"
  [[ "${HOST_OS}" == "Darwin" ]] && HOST_LIB_EXT="dylib"
  (
    cd "${RUST_DIR}"
    cargo build --locked -p chat-ffi --lib "${CARGO_NET_FLAG[@]}"
  )
  BINDGEN_LIB="${RUST_DIR}/target/debug/libchat_ffi.${HOST_LIB_EXT}"
fi
(
  cd "${RUST_DIR}"
  cargo run --locked -p chat-ffi --bin uniffi-bindgen "${CARGO_NET_FLAG[@]}" -- generate \
    --library "${BINDGEN_LIB}" \
    --language kotlin \
    --out-dir "${ANDROID_KOTLIN_DIR}"
)

echo "Success! Native libs -> ${ANDROID_JNI_DIR} and Kotlin bindings -> ${ANDROID_KOTLIN_DIR}/uniffi/chat_ffi/"
