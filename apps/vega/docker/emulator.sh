#!/usr/bin/env bash
# Runs the Vega Virtual Device in the foreground, on a virtual display.
set -euo pipefail

if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    echo "The Vega Virtual Device requires Linux with access to /dev/kvm (set KVM_GID to its group)." >&2
    exit 1
fi
install-vega-sdk

# The simulator's disk is in the SDK volume. Its own lock holds the PID of a process of the previous container, which
# may match an unrelated one here and block the start: drop it once no other container runs the simulator.
exec 8>"$HOME/vega/sdk/.emulator.lock"
if ! flock --nonblock 8; then
    echo "Another container already runs the Vega Virtual Device." >&2
    exit 1
fi
rm -f "$HOME"/vega/sdk/vega-sdk/main/*/vvd/instances/*/hardware-qemu.ini.lock

# With --no-gui, the simulator falls back to a renderer that leaves the screen black, so it gets a window on Xvfb.
export DISPLAY=:99
rm -f /tmp/.X99-lock /tmp/vvd-ready
Xvfb "$DISPLAY" -screen 0 1920x1080x24 +extension GLX &

trap 'vega virtual-device stop; exit 0' TERM INT
vega virtual-device start --gui --timeout 120
# Read by the health check of the compose service.
touch /tmp/vvd-ready
while vega virtual-device status | grep -q '"running":true'; do
    sleep 5 &
    wait $!
done
echo "The Vega Virtual Device stopped." >&2
exit 1
