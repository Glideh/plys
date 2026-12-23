#!/usr/bin/env bash
# Deletes the Actions caches of the current ref whose key starts with PREFIX, except KEEP (the key just saved).
# A Gradle cache key changes with the Gradle files; the entry it replaces (~600 MB) would otherwise stay until it has
# gone unused for 7 days, which is enough to fill the repository's 10 GB cache quota.
# Usage: prune-caches.sh PREFIX KEEP (needs GH_TOKEN with actions: write, and GITHUB_REF).
set -euo pipefail

prefix="$1"
keep="$2"
if [[ "$keep" != "$prefix"* ]]; then
  echo "Key '$keep' does not start with '$prefix'." >&2
  exit 1
fi

gh cache list --ref "$GITHUB_REF" --key "$prefix" --limit 100 --json id,key --jq '.[] | "\(.id) \(.key)"' |
  while read -r id key; do
    if [[ "$key" != "$keep" ]]; then
      echo "Deleting superseded cache $key"
      gh cache delete "$id"
    fi
  done
