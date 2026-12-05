#!/usr/bin/env bash
# Room schema history guard (fast, no Gradle).
#   scripts/check-schema.sh [base-ref]
# A released schema file (android/app/schemas/**/N.json) is history: it is the source of truth that
# MigrationChainTest rebuilds old databases from. Editing or deleting one that already exists on the base
# branch would make the migration tests pass against a rewritten past. Adding a new version is fine.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

base="${1:-${SCHEMA_BASE_REF:-}}"
if [ -z "$base" ]; then
  for candidate in "origin/${GITHUB_BASE_REF:-develop}" origin/develop develop; do
    if git rev-parse --verify -q "$candidate" >/dev/null; then base="$candidate"; break; fi
  done
fi
if [ -z "$base" ]; then
  echo "check-schema: no base ref found; skipping the history check (the version/migration checks run as unit tests)."
  exit 0
fi

# merge-base diff: only what this branch changed. Without a merge base (shallow clone) we cannot tell.
if ! changes=$(git diff --name-status --no-renames "$base"...HEAD -- android/app/schemas 2>/dev/null); then
  echo "check-schema: cannot diff against $base (shallow clone?); skipping the history check."
  exit 0
fi

bad=0
while IFS=$'\t' read -r status file; do
  [ -z "${status:-}" ] && continue
  if [ "$status" != "A" ]; then
    echo "check-schema: $file was changed or deleted ($status). Released schema versions are immutable; add a new version + migration instead."
    bad=1
  fi
done <<< "$changes"
[ "$bad" -eq 0 ] && echo "check-schema: schema history intact against $base."
exit "$bad"
