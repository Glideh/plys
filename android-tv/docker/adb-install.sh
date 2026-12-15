#!/usr/bin/env bash
set -euo pipefail

device="$1"
apk="$2"
adb_args=()
if [[ -n "$device" ]]; then
    adb_args=(-s "$device")
    if [[ "$device" == *:* ]]; then
        echo "Connecting to $device. Approve the ADB authorization on the device if prompted."
        if ! timeout 30s adb connect "$device"; then
            echo "ADB connection failed or timed out after 30 seconds. Check the address and port and approve any authorization prompt on the TV. Wireless debugging requires 'adb pair' first, using its pairing port, then connection using its separate connection port." >&2
            exit 1
        fi
    fi
fi

if ! timeout 60s adb "${adb_args[@]}" wait-for-device || ! adb "${adb_args[@]}" get-state >/dev/null; then
    echo "No authorized ADB device found. Check the connection and authorize this container's ADB key, then retry." >&2
    exit 1
fi

if ! adb "${adb_args[@]}" install -r "$apk"; then
    echo "Installation failed. An existing app must have the same signing key and a compatible version code." >&2
    exit 1
fi