#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

variant=debug
if [[ "${1:-}" == "--release" ]]; then
  variant=release
  shift
fi
if [[ $# -gt 1 || "${1:-}" == -* ]]; then
  echo "Usage: $0 [--release] [DEVICE_SERIAL]" >&2
  exit 1
fi

device="${1:-${ANDROID_SERIAL:-}}"

if [[ "$variant" == release ]]; then
  bash scripts/build-android-signed.sh
  apk=/workspace/app/build/outputs/apk/release/app-release.apk
else
  docker compose --profile android run --rm android-build :app:assembleDebug
  apk=/workspace/app/build/outputs/apk/debug/app-debug.apk
fi

usb_args=()
if [[ "$device" != *:* && -d /dev/bus/usb ]]; then
  usb_args=(--device /dev/bus/usb:/dev/bus/usb)
  for group in $(id -G); do
    usb_args+=(--group-add "$group")
  done
fi

# HOME points at the android-home volume so that the ADB key, once authorized on the TV, is reused by later runs.
docker compose --profile android run --rm "${usb_args[@]}" \
  --user "$(id -u):$(id -g)" -e HOME=/root --entrypoint /bin/bash android-build \
  /workspace/docker/adb-install.sh "$device" "$apk"