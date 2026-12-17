#!/usr/bin/env bash
# Tests check-generated-site.sh against small catalogs. Usage: check-generated-site-test.sh
set -uo pipefail

CHECK="$(dirname "$0")/check-generated-site.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
failures=0

# alias SCENARIO: an alias with one chart copy
alias_json() {
  echo "{\"link\":\"spring-quarkus-perf-comparison/$1/latest/\",\"copies\":[{\"path\":\"/spring-quarkus-perf-comparison/$1/latest/chart.svg\",\"from\":\"/unused\"}]}"
}

# expect NAME EXPECTED_EXIT CATALOG_JSON [files to create in the site]
expect() {
  local name="$1" expected="$2" catalog="$3"
  shift 3
  rm -rf "$WORK/site" && mkdir -p "$WORK/site"
  for file in "$@"; do
    mkdir -p "$WORK/site/$(dirname "$file")" && touch "$WORK/site/$file"
  done
  echo "$catalog" > "$WORK/charts.json"
  "$CHECK" "$WORK/site" "$WORK/charts.json" > /dev/null 2>&1
  local actual=$?
  if [[ "$actual" -ne "$expected" ]]; then
    echo "FAIL: $name (exit $actual, expected $expected)"
    failures=$((failures + 1))
  else
    echo "ok: $name"
  fi
}

TUNED=spring-quarkus-perf-comparison/tuned/latest/chart.svg
OOTB=spring-quarkus-perf-comparison/ootb/latest/chart.svg

expect "both scenarios, all files written" 0 "[$(alias_json tuned),$(alias_json ootb)]" "$TUNED" "$OOTB"
expect "empty catalog" 1 "[]"
expect "no ootb alias" 1 "[$(alias_json tuned)]" "$TUNED"
expect "no tuned alias" 1 "[$(alias_json ootb)]" "$OOTB"
expect "ootb alias without charts" 1 \
  "[$(alias_json tuned),{\"link\":\"spring-quarkus-perf-comparison/ootb/latest/\",\"copies\":[]}]" "$TUNED"
expect "a chart copy was not written" 1 "[$(alias_json tuned),$(alias_json ootb)]" "$TUNED"

exit "$failures"
