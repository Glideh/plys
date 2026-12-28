#!/usr/bin/env bash
# Installs the SDK version pinned in vega-sdk-requirements.json, unless the volume already holds it.
set -euo pipefail

version="$(jq -er .vegaSdkVersion /app/vega-sdk-requirements.json)"
sdk_dir="$HOME/vega/sdk"

# Two containers share the volume: the second one waits for the first download.
exec 9>"$sdk_dir/.install.lock"
flock 9
if ! jq -e --arg v "$version" '.installedComponents["vega-sdk"].channels.main.versions[$v]' \
    "$sdk_dir/components.json" >/dev/null 2>&1; then
    echo "Installing the Vega SDK $version (about 7 GB on disk, several minutes)."
    vega sdk install "$version" --non-interactive
fi
