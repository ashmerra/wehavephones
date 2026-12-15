#!/usr/bin/env bash
set -euo pipefail

# Build the BCn decompression layer (libbcn_layer.so) that decodes BC textures
# on GPUs without them, such as Mali. Source: Pipetto-crypto/bcn_layer at the
# commit the inherited Winlator binary was built from, plus
# patches/bcn_layer/release-decode-resources.patch, which frees each decode's
# descriptor set and image view and fixes a dangling descriptor info. The
# unpatched layer kept both for good, so WoW grew by 8 to 12 MB a minute.
#
# Output: out/bcn-layer-build/libbcn_layer.so
#
# Usage:
#   scripts/build-bcn-layer.sh
#   scripts/build-bcn-layer.sh --update-assets   # also put it in app/src/main/assets/layers.tzst
#
# Needs git, make, xxd, zstd and the Android NDK in ANDROID_NDK_HOME
# (default: the project's NDK 22.1.7171670 under .tools/android-sdk).
# It fetches the pinned source and Vulkan headers from GitHub.

ROOT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${ROOT_DIR}"

REPO="https://github.com/Pipetto-crypto/bcn_layer.git"
COMMIT="923623132fbc83c072ef15747ab6e0a8de96cf8c"
PATCH="${ROOT_DIR}/patches/bcn_layer/release-decode-resources.patch"
# The layer uses Vulkan 1.3 names that NDK 22's headers lack.
HEADERS_REPO="https://github.com/KhronosGroup/Vulkan-Headers.git"
HEADERS_COMMIT="b379292b2ab6df5771ba9870d53cf8b2c9295daf" # v1.3.290
NDK="${ANDROID_NDK_HOME:-${ROOT_DIR}/.tools/android-sdk/ndk/22.1.7171670}"
WORK="${ROOT_DIR}/out/bcn-layer-build"
ASSET="${ROOT_DIR}/app/src/main/assets/layers.tzst"
UPDATE_ASSETS="0"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --update-assets) UPDATE_ASSETS="1"; shift ;;
    -h|--help) sed -n '3,18p' "$0"; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
  esac
done

BIN="${NDK}/toolchains/llvm/prebuilt/linux-x86_64/bin"
GLSLC_DIR="${NDK}/shader-tools/linux-x86_64"
for tool in "${BIN}/aarch64-linux-android26-clang++" "${BIN}/llvm-strip" "${GLSLC_DIR}/glslc"; do
  [[ -x "${tool}" ]] || { echo "Error: ${tool} not found. Set ANDROID_NDK_HOME." >&2; exit 1; }
done
for tool in git make xxd zstd; do
  command -v "${tool}" >/dev/null || { echo "Error: ${tool} is required." >&2; exit 1; }
done

src="${WORK}/src"
rm -rf "${src}"
mkdir -p "${WORK}"
git init -q "${src}"
git -C "${src}" fetch -q --depth 1 "${REPO}" "${COMMIT}"
git -C "${src}" checkout -q FETCH_HEAD
git -C "${src}" apply "${PATCH}"

headers="${WORK}/vulkan-headers"
if [[ "$(git -C "${headers}" rev-parse HEAD 2>/dev/null)" != "${HEADERS_COMMIT}" ]]; then
  rm -rf "${headers}"
  git init -q "${headers}"
  git -C "${headers}" fetch -q --depth 1 "${HEADERS_REPO}" "${HEADERS_COMMIT}"
  git -C "${headers}" checkout -q FETCH_HEAD
fi

# The upstream Makefile builds with g++ at -O0. The NDK build adds -O2, links
# libc++ statically and aligns segments for 16 KB page devices.
PATH="${GLSLC_DIR}:${PATH}" make -C "${src}" -j"$(nproc)" \
  CXX="${BIN}/aarch64-linux-android26-clang++" \
  CXXFLAGS="-std=c++17 -fPIC -O2 -include cstdio -isystem ${headers}/include" \
  LDFLAGS="-shared -static-libstdc++ -Wl,-z,max-page-size=16384"

"${BIN}/llvm-strip" -o "${WORK}/libbcn_layer.so" "${src}/libbcn_layer.so"
sha256sum "${WORK}/libbcn_layer.so"

if [[ "${UPDATE_ASSETS}" == "1" ]]; then
  # layers.tzst is extracted on every session start, so the patched layer
  # replaces the copy that extra_libs.tzst put in usr/lib.
  stage="${WORK}/layers"
  rm -rf "${stage}"
  mkdir -p "${stage}"
  tar --zstd -xf "${ASSET}" -C "${stage}"
  install -D -m 755 "${WORK}/libbcn_layer.so" "${stage}/usr/lib/libbcn_layer.so"
  (cd "${stage}" && tar --sort=name --owner=0 --group=0 --numeric-owner --mtime='2026-01-01 00:00Z' -cf - usr) \
    | zstd -q -19 -o "${ASSET}.new"
  mv "${ASSET}.new" "${ASSET}"
  echo "Updated ${ASSET#"${ROOT_DIR}/"}"
fi
