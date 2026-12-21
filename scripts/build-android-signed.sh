#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

# Builds a signed release APK of the TV app (apps/android-tv/, default), of the Fire TV app (apps/fire/) or of the phone app
# (apps/android/).
#   ./scripts/build-android-signed.sh [tv|fire|mobile]
# All apps are signed with the same key. The keystore defaults to release.keystore in the app's directory
# (PLYS_KEYSTORE_FILE to use another path).
case "${1:-tv}" in
  tv) dir=apps/android-tv service=android-build ;;
  fire) dir=apps/fire service=fire-build ;;
  mobile) dir=apps/android service=android-mobile-build ;;
  *) echo "Usage: $0 [tv|fire|mobile]" >&2; exit 1 ;;
esac
if [[ $# -gt 1 ]]; then
  echo "Usage: $0 [tv|fire|mobile]" >&2
  exit 1
fi

keystore="${PLYS_KEYSTORE_FILE:-$dir/release.keystore}"
if [[ ! -f "$keystore" || ! -r "$keystore" ]]; then
  echo "Keystore not found or not readable: $keystore" >&2
  exit 1
fi
keystore="$(realpath "$keystore")"
if [[ "$keystore" == *:* ]]; then
  echo "Keystore path cannot contain a colon: $keystore" >&2
  exit 1
fi

prompt_if_missing() {
  local name="$1" value="$2" prompt="$3" secret="${4:-false}"
  if [[ -z "$value" ]]; then
    if [[ ! -t 0 ]]; then
      echo "$name must be set when running non-interactively." >&2
      exit 1
    fi
    if [[ "$secret" == true ]]; then
      read -r -s -p "$prompt: " value
      echo
    else
      read -r -p "$prompt: " value
    fi
  fi
  if [[ -z "$value" ]]; then
    echo "$name cannot be empty." >&2
    exit 1
  fi
  REPLY="$value"
}

prompt_if_missing PLYS_KEY_ALIAS "${PLYS_KEY_ALIAS:-}" "Key alias"
export PLYS_KEY_ALIAS="$REPLY"
prompt_if_missing PLYS_KEYSTORE_PASSWORD "${PLYS_KEYSTORE_PASSWORD:-}" "Keystore password" true
export PLYS_KEYSTORE_PASSWORD="$REPLY"
prompt_if_missing PLYS_KEY_PASSWORD "${PLYS_KEY_PASSWORD:-}" "Key password" true
export PLYS_KEY_PASSWORD="$REPLY"

export PLYS_KEYSTORE=/run/plys-release.keystore
docker compose --profile android run --rm \
  -v "$keystore:$PLYS_KEYSTORE:ro" \
  -e PLYS_KEYSTORE -e PLYS_KEYSTORE_PASSWORD -e PLYS_KEY_ALIAS -e PLYS_KEY_PASSWORD \
  "$service" :app:assembleRelease

echo "Signed APK: $dir/app/build/outputs/apk/release/app-release.apk"
