#!/usr/bin/env bash
# Runs the exact commands the CI jobs run (.github/workflows/ci.yml calls this script, one step per job), so
# "green locally" and "green in CI" mean the same thing.
#
#   scripts/verify.sh                  every step (slow: ~15 minutes on a laptop)
#   scripts/verify.sh schema           only the fast guards (~2 minutes)
#   scripts/verify.sh android backend  chosen steps
#
# Steps: manifest | schema | android | release | backend | all
# Environment: VERIFY_JVMARGS (Gradle heap, default -Xmx3500m), VERIFY_OFFLINE=1 (Gradle --offline),
#              VERIFY_RELEASE=1 (manifest check for the release branch), SCHEMA_BASE_REF (history check base).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JVMARGS="${VERIFY_JVMARGS:--Xmx3500m -Dfile.encoding=UTF-8}"
GRADLE=(bash gradlew --no-daemon --stacktrace "-Dorg.gradle.jvmargs=${JVMARGS}")
if [ -n "${VERIFY_OFFLINE:-}" ]; then GRADLE+=(--offline); fi

step_manifest() {
  # The update feed must agree with the app's version before anything is built.
  (cd "$ROOT" && bash releases/check-manifest.sh ${VERIFY_RELEASE:+--release})
}

step_schema() {
  # Fast gate: schema history, version/migration/schema-file consistency, architecture guards, real migrations.
  bash "$ROOT/scripts/check-schema.sh"
  (cd "$ROOT/android" && "${GRADLE[@]}" kspDirectDebugKotlin testDirectDebugUnitTest \
    --tests 'com.ledgerflow.app.guards.*' --tests 'com.ledgerflow.app.MigrationChainTest')
  # The build regenerates the exported schema; it must equal what is committed.
  # (status, not diff: a brand-new N.json that was never `git add`ed must fail too)
  if [ -n "$(cd "$ROOT" && git status --porcelain -- android/app/schemas)" ]; then
    echo "verify: android/app/schemas differs from what is committed after the build. Commit the regenerated schema (and its migration)."
    (cd "$ROOT" && git status --short -- android/app/schemas)
    exit 1
  fi
}

step_android() {
  # Tests are never skipped.
  (cd "$ROOT/android" && "${GRADLE[@]}" testDirectDebugUnitTest lintDirectDebug compilePlayStoreDebugKotlin)
}

step_release() {
  # R8 and resource shrinking only run on the release variant. Unsigned: no secrets needed.
  (cd "$ROOT/android" && "${GRADLE[@]}" assembleDirectRelease "-Dorg.gradle.jvmargs=${VERIFY_RELEASE_JVMARGS:--Xmx3g -Dfile.encoding=UTF-8}")
  local apk
  apk="$(ls "$ROOT"/android/app/build/outputs/apk/direct/release/*.apk | head -1)"
  local aapt2=""
  if [ -n "${ANDROID_HOME:-}" ]; then aapt2="$(ls "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1 || true)"; fi
  if [ -z "$aapt2" ]; then echo "verify: aapt2 not found (set ANDROID_HOME); skipping the APK identity check."; return 0; fi
  local badging
  badging="$("$aapt2" dump badging "$apk")"
  echo "$badging" | grep -q "^package: name='com.ledgerflow.app' " || { echo "Wrong package id"; exit 1; }
  if echo "$badging" | grep -q "application-debuggable"; then echo "Release APK is debuggable"; exit 1; fi
}

step_backend() {
  (cd "$ROOT/backend" && npm ci --no-audit --no-fund && npm run build && npm test)
}

steps=("$@")
if [ "${#steps[@]}" -eq 0 ] || [ "${steps[0]}" = "all" ]; then steps=(manifest schema android release backend); fi
for s in "${steps[@]}"; do
  case "$s" in
    manifest|schema|android|release|backend) echo "=== verify: $s ==="; "step_$s" ;;
    *) echo "unknown step '$s' (manifest|schema|android|release|backend|all)"; exit 2 ;;
  esac
done
echo "verify: all requested steps passed."
