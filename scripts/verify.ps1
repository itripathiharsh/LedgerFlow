<#
Runs the exact commands the CI jobs run (see scripts/verify.sh, which .github/workflows/ci.yml calls).
  powershell scripts/verify.ps1                 every step (slow)
  powershell scripts/verify.ps1 schema          only the fast guards
  powershell scripts/verify.ps1 android backend chosen steps
Steps: manifest | schema | android | release | backend | all
Environment: VERIFY_JVMARGS (default -Xmx3500m), VERIFY_OFFLINE=1, VERIFY_RELEASE=1, SCHEMA_BASE_REF.
A CI parity test (CiParityGuardTest) fails if this file and verify.sh drift apart.
#>
param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Steps)
$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$JvmArgs = if ($env:VERIFY_JVMARGS) { $env:VERIFY_JVMARGS } else { '-Xmx3500m -Dfile.encoding=UTF-8' }
$GradleArgs = @('gradlew', '--no-daemon', '--stacktrace', "-Dorg.gradle.jvmargs=$JvmArgs")
if ($env:VERIFY_OFFLINE) { $GradleArgs += '--offline' }

function Invoke-Checked([string]$Dir, [scriptblock]$Command) {
    Push-Location $Dir
    try { & $Command; if ($LASTEXITCODE -ne 0) { throw "command failed with exit code $LASTEXITCODE" } } finally { Pop-Location }
}

function Step-Manifest {
    $extra = if ($env:VERIFY_RELEASE) { @('--release') } else { @() }
    Invoke-Checked $Root { bash releases/check-manifest.sh @extra }
}

function Step-Schema {
    Invoke-Checked $Root { bash scripts/check-schema.sh }
    Invoke-Checked "$Root/android" {
        bash @GradleArgs kspDirectDebugKotlin testDirectDebugUnitTest --tests 'com.ledgerflow.app.guards.*' --tests 'com.ledgerflow.app.MigrationChainTest'
    }
    Push-Location $Root
    try {
        $changed = git status --porcelain -- android/app/schemas
        if ($changed) { Write-Host $changed; throw 'verify: android/app/schemas differs from what is committed after the build. Commit the regenerated schema (and its migration).' }
    } finally { Pop-Location }
}

function Step-Android {
    Invoke-Checked "$Root/android" { bash @GradleArgs testDirectDebugUnitTest lintDirectDebug compilePlayStoreDebugKotlin }
}

function Step-Release {
    $releaseJvm = if ($env:VERIFY_RELEASE_JVMARGS) { $env:VERIFY_RELEASE_JVMARGS } else { '-Xmx3g -Dfile.encoding=UTF-8' }
    Invoke-Checked "$Root/android" { bash @GradleArgs assembleDirectRelease "-Dorg.gradle.jvmargs=$releaseJvm" }
    $apk = Get-ChildItem "$Root/android/app/build/outputs/apk/direct/release/*.apk" | Select-Object -First 1
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    $aapt2 = if ($sdk) { Get-ChildItem "$sdk/build-tools/*/aapt2*" -ErrorAction SilentlyContinue | Sort-Object FullName | Select-Object -Last 1 }
    if (-not $aapt2) { Write-Host 'verify: aapt2 not found (set ANDROID_HOME); skipping the APK identity check.'; return }
    $badging = & $aapt2.FullName dump badging $apk.FullName
    if (-not ($badging -match "^package: name='com.ledgerflow.app' ")) { throw 'Wrong package id' }
    if ($badging -match 'application-debuggable') { throw 'Release APK is debuggable' }
}

function Step-Backend {
    Invoke-Checked "$Root/backend" { npm ci --no-audit --no-fund; if ($LASTEXITCODE -ne 0) { throw 'npm ci failed' }; npm run build; if ($LASTEXITCODE -ne 0) { throw 'npm run build failed' }; npm test }
}

if (-not $Steps -or $Steps[0] -eq 'all') { $Steps = @('manifest', 'schema', 'android', 'release', 'backend') }
foreach ($s in $Steps) {
    switch ($s) {
        'manifest' { Write-Host '=== verify: manifest ==='; Step-Manifest }
        'schema'   { Write-Host '=== verify: schema ===';   Step-Schema }
        'android'  { Write-Host '=== verify: android ===';  Step-Android }
        'release'  { Write-Host '=== verify: release ===';  Step-Release }
        'backend'  { Write-Host '=== verify: backend ===';  Step-Backend }
        default    { Write-Host "unknown step '$s' (manifest|schema|android|release|backend|all)"; exit 2 }
    }
}
Write-Host 'verify: all requested steps passed.'
