#!/usr/bin/env bash
# Checks the repository can be released and prints the version: VERSION holds x.y.z with numbers below 1000 (the
# phone apps derive their version code from it), both Android apps, the iOS app and the Vega OS app carry it (scripts/bump.sh writes
# it), and the README embeds the two deploy Compose files verbatim (its first and second YAML blocks).
set -euo pipefail
cd "$(dirname "$0")/../.."

version="$(tr -d '[:space:]' < VERSION)"
if [[ ! "$version" =~ ^[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}$ ]]; then
  echo "VERSION must contain x.y.z with numbers below 1000, got '$version'" >&2
  exit 1
fi

for pair in "versionName:apps/android-tv/app/build.gradle.kts" "val appVersion:apps/android/app/build.gradle.kts"; do
  if ! grep -Eq "^ *${pair%%:*} = \"${version//./\\.}\"$" "${pair#*:}"; then
    echo "${pair#*:} does not carry version $version: run scripts/bump.sh." >&2
    exit 1
  fi
done

if ! grep -Eq "^    MARKETING_VERSION: \"${version//./\\.}\"$" apps/ios/project.yml; then
  echo "apps/ios/project.yml does not carry version $version: run scripts/bump.sh." >&2
  exit 1
fi

if ! grep -Eq "^version = \"${version//./\\.}\"$" apps/vega/manifest.toml; then
  echo "apps/vega/manifest.toml does not carry version $version: run scripts/bump.sh." >&2
  exit 1
fi

readme_block() { awk -v n="$1" '/^```yaml$/{c++; f=(c==n); next} /^```$/{f=0} f' README.md; }
for pair in "1:docker/compose.minimal.yaml" "2:docker/compose.prod.yaml"; do
  if [[ "$(readme_block "${pair%%:*}")" != "$(cat "${pair#*:}")" ]]; then
    echo "The compose file in README.md differs from ${pair#*:}: update the README." >&2
    exit 1
  fi
done

echo "$version"
