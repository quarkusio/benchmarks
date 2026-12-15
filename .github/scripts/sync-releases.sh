#!/usr/bin/env bash
# Copies the Quarkus release list from quarkus.io into the site's data, keeping only what the site uses.
# The site uses it to work out which chart aliases (3.40, latest-lts, ...) exist and what they fall back to.
#
# Usage: sync-releases.sh [source] [target]
#   source: a URL or a local releases.yaml (default: the quarkus.io main branch)
#   target: where to write the trimmed copy (default: site/data/releases.yaml)
# Needs yq (mikefarah), which the GitHub runners have.
set -euo pipefail

SOURCE="${1:-https://raw.githubusercontent.com/quarkusio/quarkusio.github.io/main/_data/releases.yaml}"
TARGET="${2:-site/data/releases.yaml}"

TMP="$(mktemp)"
trap 'rm -f "$TMP"' EXIT

if [[ "$SOURCE" == http* ]]; then
  curl -fsSL "$SOURCE" -o "$TMP"
else
  cp "$SOURCE" "$TMP"
fi

# A truncated or reshaped download must not wipe the site's data
if ! yq -e '.releases | length > 0' "$TMP" > /dev/null 2>&1; then
  echo "No releases found in $SOURCE" >&2
  exit 1
fi

# Micros, dates and support details change often and the site does not need them, so they are left out:
# that way the copy only changes when a minor is added, released, or made an LTS.
# Versions are quoted so that 3.40 stays a string and does not become the number 3.4.
{
  echo "# Synced from https://github.com/quarkusio/quarkusio.github.io/blob/main/_data/releases.yaml"
  echo "# by .github/workflows/sync-releases.yml. Do not edit by hand: changes are overwritten."
  yq '{"releases": [.releases[] | {"version": (.version | . style="double"), "lts": (.lts // false), "upcoming": (.upcoming // false)}]}' "$TMP"
} > "$TARGET"
