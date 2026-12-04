#!/usr/bin/env bash
# Checks that update-manifest.json agrees with the app's version. Run by CI and before a release.
#   check-manifest.sh            manifest must not be AHEAD of build.gradle.kts (it lags while work is in progress)
#   check-manifest.sh --release  manifest must match build.gradle.kts exactly (use on the release branch)
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
gradle="$root/android/app/build.gradle.kts"
manifest="$root/update-manifest.json"

app_code=$(grep -E '^\s*versionCode\s*=' "$gradle" | head -1 | sed -E 's/[^0-9]*([0-9]+).*/\1/')
app_name=$(grep -E '^\s*versionName\s*=' "$gradle" | head -1 | sed -E 's/.*"([^"]+)".*/\1/')
man_code=$(grep -E '"versionCode"' "$manifest" | head -1 | sed -E 's/[^0-9]*([0-9]+).*/\1/')
man_name=$(grep -E '"versionName"' "$manifest" | head -1 | sed -E 's/.*: *"([^"]+)".*/\1/')
man_url=$(grep -E '"apkUrl"' "$manifest" | head -1 | sed -E 's/.*: *"([^"]+)".*/\1/')
man_sha=$(grep -E '"sha256"' "$manifest" | head -1 | sed -E 's/.*: *"([^"]+)".*/\1/')

fail() { echo "check-manifest: $*" >&2; exit 1; }

[ -n "$app_code" ] && [ -n "$man_code" ] || fail "could not read a versionCode"
[[ "$man_sha" =~ ^[0-9a-f]{64}$ ]] || fail "manifest sha256 is not 64 lowercase hex characters"
[[ "$man_url" == https://* ]] || fail "manifest apkUrl must be https"
[[ "$man_url" == *"/v${man_name}/"* ]] || fail "apkUrl does not point at release v${man_name}"
[ "$man_code" -le "$app_code" ] || fail "manifest versionCode $man_code is ahead of the app's $app_code"
if [ "${1:-}" = "--release" ]; then
  [ "$man_code" -eq "$app_code" ] || fail "manifest versionCode $man_code != app versionCode $app_code"
  [ "$man_name" = "$app_name" ] || fail "manifest versionName $man_name != app versionName $app_name"
fi
echo "check-manifest: ok (app $app_name/$app_code, manifest $man_name/$man_code)"
