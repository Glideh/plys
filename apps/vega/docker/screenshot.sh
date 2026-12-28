#!/usr/bin/env bash
# Writes a PNG of the simulator's screen to the standard output.
set -euo pipefail

directory="$(mktemp -d)"
trap 'rm -rf "$directory"' EXIT
exec 3<>/dev/tcp/127.0.0.1/5554
printf 'auth %s\nscreenrecord screenshot %s\nquit\n' "$(cat "$HOME/.emulator_console_auth_token")" "$directory" >&3
timeout 10 cat <&3 >/dev/null
cat "$directory"/*.png
