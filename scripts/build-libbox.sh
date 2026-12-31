#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SING_BOX_VERSION="${SING_BOX_VERSION:-v1.14.12}"
BUILD_DIR="${ROOT_DIR}/.build-tmp/sing-box"
OUT_DIR="${ROOT_DIR}/android/app/libs"
TAGS="${SING_BOX_TAGS:-with_gvisor,with_openvpn,with_utls,with_quic,with_wireguard,with_clash_api,with_dhcp}"

echo "=== OpenBox libbox.aar builder ==="
echo "sing-box version : ${SING_BOX_VERSION}"
echo "build tags       : ${TAGS}"
echo "output           : ${OUT_DIR}/libbox.aar"

mkdir -p "${ROOT_DIR}/.build-tmp" "${OUT_DIR}"

if [[ -z "${ANDROID_HOME:-}" ]]; then
  echo "ERROR: ANDROID_HOME is not set." >&2
  exit 1
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  if [[ -d "${ANDROID_HOME}/ndk" ]]; then
    LATEST_NDK="$(ls -1 "${ANDROID_HOME}/ndk" | sort -V | tail -n 1)"
    export ANDROID_NDK_HOME="${ANDROID_HOME}/ndk/${LATEST_NDK}"
  else
    echo "ERROR: ANDROID_NDK_HOME is not set and no NDK found under ${ANDROID_HOME}/ndk" >&2
    exit 1
  fi
fi

echo "ANDROID_HOME     : ${ANDROID_HOME}"
echo "ANDROID_NDK_HOME : ${ANDROID_NDK_HOME}"

if [[ ! -d "${BUILD_DIR}/.git" ]]; then
  git clone --depth 1 --branch "${SING_BOX_VERSION}" https://github.com/SagerNet/sing-box.git "${BUILD_DIR}"
else
  git -C "${BUILD_DIR}" fetch --depth 1 origin "refs/tags/${SING_BOX_VERSION}:refs/tags/${SING_BOX_VERSION}" || true
  git -C "${BUILD_DIR}" checkout "${SING_BOX_VERSION}"
fi

cd "${BUILD_DIR}"

echo "Inspecting sing-box build tooling..."
ls -la cmd/internal 2>/dev/null || true
grep -n "lib_android\|build_libbox\|sing-ffi" Makefile 2>/dev/null | head -n 20 || true

GOMOBILE_VER="$(grep 'github.com/sagernet/gomobile ' go.mod | awk '{print $2}' || true)"
GOMOBILE_VER="${GOMOBILE_VER:-latest}"
echo "Installing github.com/sagernet/gomobile@${GOMOBILE_VER} & gobind..."
go install "github.com/sagernet/gomobile/cmd/gomobile@${GOMOBILE_VER}"
go install "github.com/sagernet/gomobile/cmd/gobind@${GOMOBILE_VER}"
export PATH="$(go env GOPATH)/bin:${PATH}"
which gomobile gobind
gomobile init

if [[ -f "cmd/internal/build_libbox/main.go" ]]; then
  echo "=== cmd/internal/build_libbox/main.go tags check ==="
  grep -n "with_openvpn\|sharedTags\|defaultTags\|-tags" cmd/internal/build_libbox/main.go cmd/internal/build_shared/*.go 2>/dev/null | head -n 30 || true
  echo "Building via sing-box cmd/internal/build_libbox..."
  go run ./cmd/internal/build_libbox -target android
  FOUND_AAR="$(find "${BUILD_DIR}" -name "libbox.aar" -type f | head -n 1)"
  if [[ -n "${FOUND_AAR}" ]]; then
    cp -f "${FOUND_AAR}" "${OUT_DIR}/libbox.aar"
  fi
elif grep -q "lib_android:" Makefile 2>/dev/null && command -v make >/dev/null 2>&1; then
  echo "Building via make lib_android..."
  OUT="${OUT_DIR}" make lib_android
  if [[ ! -f "${OUT_DIR}/libbox.aar" ]]; then
    FOUND_AAR="$(find "${BUILD_DIR}" -name "libbox.aar" -type f | head -n 1)"
    if [[ -n "${FOUND_AAR}" ]]; then
      cp -f "${FOUND_AAR}" "${OUT_DIR}/libbox.aar"
    fi
  fi
else
  echo "Building via sagernet/gomobile bind..."
  gomobile bind -v \
    -target="android/arm64,android/arm,android/amd64" \
    -androidapi 24 \
    -tags="${TAGS}" \
    -o "${OUT_DIR}/libbox.aar" \
    ./experimental/libbox
fi

if [[ ! -f "${OUT_DIR}/libbox.aar" ]]; then
  echo "ERROR: libbox.aar was not produced. Check build logs above." >&2
  exit 1
fi

ls -lh "${OUT_DIR}/libbox.aar"
echo "Done! Gradle will automatically enable the libbox engine on next build."
