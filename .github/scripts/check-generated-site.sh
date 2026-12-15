#!/usr/bin/env bash
# Checks Roq wrote everything the chart aliases need into the generated site, before it is deployed.
#
# The URLs the aliases serve are tested by the site's tests (ChartUrlsTest), against the running site, from sample runs.
# This checks the output: that every chart copy data/charts.json lists was written.
#
# Usage: check-generated-site.sh [site directory] [charts.json]
#   site directory: the generated site (default: site/target/roq)
#   charts.json: the aliases the site was built with (default: site/data/charts.json)
# Needs jq, which the GitHub runners have.
set -euo pipefail

SITE="${1:-site/target/roq}"
CHARTS="${2:-site/data/charts.json}"

aliases=$(jq 'length' "$CHARTS")
if [[ "$aliases" -eq 0 ]]; then
  echo "No chart aliases in $CHARTS" >&2
  exit 1
fi

missing=0
checked=0
# The copies of the aliases' charts (paths are relative to the site root)
while IFS= read -r path; do
  checked=$((checked + 1))
  if [[ ! -f "$SITE/$path" ]]; then
    echo "Missing: $path" >&2
    missing=$((missing + 1))
  fi
done < <(jq -r '.[].copies[].path | ltrimstr("/")' "$CHARTS")

echo "Checked $checked files of $aliases chart aliases in $SITE: $missing missing"
[[ "$missing" -eq 0 ]]
