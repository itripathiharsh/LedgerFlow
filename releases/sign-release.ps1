<#
.SYNOPSIS
  Signs the built "direct" release APK and writes the update manifest and README download details
  from the signed file. Nothing is uploaded, committed or pushed, and by default no tracked file changes.

.DESCRIPTION
  Build first (android\gradlew.bat assembleDirectRelease). apksigner asks for the keystore password
  itself, so the password is never stored in this script or the repository.

  Output goes to releases\dist\v<version>\ (ignored by git):
    PennyMere-v<version>.apk    the signed APK to attach to the GitHub Release
    update-manifest.json        attach to the same Release, and copy to the repository root for the `main` feed
    README-details.txt          the figures the README download table needs

  Pass -ApplyToWorkingTree to also rewrite update-manifest.json and README.md in the checked-out branch.
  Do that on `develop` (never on the locked `release` branch), then commit. See WORKFLOW.md.
#>
param(
    [string]$Keystore = 'D:\dev\keystores\ledgerflow-release.jks',
    [string]$KeyAlias = '',
    # Optional apksigner password source: "file:D:\path\to\file" or "env:NAME". Omit to be prompted.
    # A plain "pass:" value is refused because it would show up in the process list.
    [string]$KeystorePass = '',
    [string]$BuildTools = 'D:\dev\android-sdk\build-tools\36.0.0',
    # Installed apps only accept updates signed with this certificate. Default: the pin inside build.gradle.kts.
    [string]$ExpectedCertSha256 = '',
    [switch]$ApplyToWorkingTree,
    # Allows a version that is not newer than the one in update-manifest.json (a rebuild, a test run).
    [switch]$AllowSameVersion
)

$ErrorActionPreference = 'Stop'
$utf8 = [System.Text.UTF8Encoding]::new($false)
$root = Split-Path $PSScriptRoot -Parent
$unsigned = Join-Path $root 'android\app\build\outputs\apk\direct\release\app-direct-release-unsigned.apk'
if (-not (Test-Path $unsigned)) { throw "Release APK not found. Build it first: $unsigned" }
if (-not (Test-Path $Keystore)) { throw "Keystore not found: $Keystore" }
if ($KeystorePass -match '^pass:') { throw 'Use -KeystorePass "file:..." or "env:NAME", or omit it to be prompted: pass: shows the password in the process list.' }
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'D:\dev\jdk' }

# One source of truth for the certificate: the pin that is built into the APK.
if (-not $ExpectedCertSha256) {
    $gradle = [System.IO.File]::ReadAllText((Join-Path $root 'android\app\build.gradle.kts'), $utf8)
    $pin = [regex]::Match($gradle, '"EXPECTED_SIGNING_CERT_SHA256",\s*"([0-9a-f]{64})"')
    if (-not $pin.Success) { throw 'Could not read the certificate pin from build.gradle.kts. Pass -ExpectedCertSha256.' }
    $ExpectedCertSha256 = $pin.Groups[1].Value
}
$ExpectedCertSha256 = $ExpectedCertSha256.ToLowerInvariant()

# The APK must be built from committed work, so the tag and the file say the same thing.
$dirty = & git -C $root status --porcelain --untracked-files=no
if ($dirty) { throw "Uncommitted changes in tracked files. Commit them first, then build and sign:`n$($dirty -join "`n")" }
$commit = (& git -C $root rev-parse --short HEAD).Trim()

$aapt2 = Join-Path $BuildTools 'aapt2.exe'
$zipalign = Join-Path $BuildTools 'zipalign.exe'
$apksigner = Join-Path $BuildTools 'apksigner.bat'

$dump = & $aapt2 dump badging $unsigned
$badging = ($dump | Select-String '^package:').Line
if ($badging -notmatch "name='([^']+)' versionCode='(\d+)' versionName='([^']+)'") { throw 'Could not read the APK version.' }
$packageName = $Matches[1]
$versionCode = [int]$Matches[2]
$versionName = $Matches[3]
if ($packageName -ne 'com.ledgerflow.app') { throw "Package is '$packageName', expected com.ledgerflow.app (is this the dev build?)." }
if ($versionName -match '-dev') { throw "Version '$versionName' is a dev build." }
if ($dump | Select-String 'application-debuggable') { throw 'The APK is debuggable. Build assembleDirectRelease.' }

# The pin that ships inside the APK must be the one the signature is checked against below.
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($unsigned)
$pinFound = $false
try {
    foreach ($entry in ($zip.Entries | Where-Object { $_.FullName -match '^classes\d*\.dex$' })) {
        $ms = [System.IO.MemoryStream]::new()
        $stream = $entry.Open()
        try { $stream.CopyTo($ms) } finally { $stream.Dispose() }
        if ([System.Text.Encoding]::Latin1.GetString($ms.ToArray()).Contains($ExpectedCertSha256)) { $pinFound = $true; break }
    }
}
finally { $zip.Dispose() }
if (-not $pinFound) { throw 'The expected certificate pin is not inside the APK. A stray EXPECTED_SIGNING_CERT_SHA256 in local.properties or the environment may have been baked in.' }

$manifestPath = Join-Path $root 'update-manifest.json'
if ((Test-Path $manifestPath) -and -not $AllowSameVersion) {
    $current = [System.IO.File]::ReadAllText($manifestPath, $utf8) | ConvertFrom-Json
    if ($versionCode -le [int]$current.versionCode) {
        throw "versionCode $versionCode is not newer than update-manifest.json ($($current.versionCode)). Bump it, or pass -AllowSameVersion."
    }
}

$notesFile = Join-Path $PSScriptRoot "release-notes-v$versionName.txt"
if (-not (Test-Path $notesFile)) { throw "Release notes not found: $notesFile" }
$notes = @([System.IO.File]::ReadAllLines($notesFile, $utf8) | Where-Object { $_.Trim() })

$distDir = Join-Path $PSScriptRoot "dist\v$versionName"
$null = New-Item -ItemType Directory -Force $distDir
$apkName = "PennyMere-v$versionName.apk"
$signed = Join-Path $distDir $apkName
if (Test-Path $signed) { throw "$signed already exists. Move or delete it before signing again." }
$aligned = Join-Path $distDir "PennyMere-v$versionName-aligned.tmp.apk"

try {
    & $zipalign -f -P 16 4 $unsigned $aligned
    if ($LASTEXITCODE -ne 0) { throw 'zipalign failed.' }

    $signArgs = @('sign', '--ks', $Keystore, '--v1-signing-enabled', 'false', '--v2-signing-enabled', 'true',
        '--v3-signing-enabled', 'true', '--v4-signing-enabled', 'false', '--out', $signed)
    if ($KeyAlias) { $signArgs += @('--ks-key-alias', $KeyAlias) }
    if ($KeystorePass) { $signArgs += @('--ks-pass', $KeystorePass) }
    & $apksigner @signArgs $aligned
    if ($LASTEXITCODE -ne 0) { throw 'Signing failed.' }
}
finally {
    Remove-Item $aligned -ErrorAction SilentlyContinue
}

$certs = & $apksigner verify --print-certs $signed
if ($LASTEXITCODE -ne 0) { Remove-Item $signed; throw 'The signed APK did not verify.' }
$certLine = ($certs | Select-String 'certificate SHA-256 digest:\s*([0-9a-f]{64})' | Select-Object -First 1)
$cert = if ($certLine) { $certLine.Matches[0].Groups[1].Value } else { '' }
if ($cert -ne $ExpectedCertSha256) {
    Remove-Item $signed
    throw "Signed with the wrong key (certificate '$cert'). Installed apps would reject this update."
}

$sha = (Get-FileHash $signed -Algorithm SHA256).Hash.ToLowerInvariant()
$size = (Get-Item $signed).Length
$baseUrl = 'https://github.com/itripathiharsh/LedgerFlow/releases/download'

$manifest = [ordered]@{
    versionCode             = $versionCode
    versionName             = $versionName
    minSupportedVersionCode = 1
    releasedAt              = (Get-Date).ToString('yyyy-MM-ddTHH:mm:sszzz', [cultureinfo]::InvariantCulture)
    apkUrl                  = "$baseUrl/v$versionName/$apkName"
    apkSizeBytes            = $size
    sha256                  = $sha
    signingCertSha256       = $cert
    releaseNotes            = $notes
    mandatory               = $false
}
$manifestText = (($manifest | ConvertTo-Json -Depth 4) + "`n")
[System.IO.File]::WriteAllText((Join-Path $distDir 'update-manifest.json'), $manifestText, $utf8)

$mib = ($size / 1MB).ToString('0.00', [cultureinfo]::InvariantCulture)
$bytes = $size.ToString('N0', [cultureinfo]::InvariantCulture)
$details = @(
    "Version   : $versionName (versionCode: $versionCode)  built from commit $commit",
    "APK file  : $apkName",
    "Size      : $bytes bytes (~$mib MiB)",
    "SHA-256   : $sha",
    "Cert      : $cert"
)
[System.IO.File]::WriteAllLines((Join-Path $distDir 'README-details.txt'), $details, $utf8)

if ($ApplyToWorkingTree) {
    $branch = (& git -C $root rev-parse --abbrev-ref HEAD).Trim()
    if ($branch -eq 'release') { throw 'Refusing to rewrite tracked files on the locked release branch. Check out develop.' }
    [System.IO.File]::WriteAllText($manifestPath, $manifestText, $utf8)

    $readmePath = Join-Path $root 'README.md'
    $readme = [System.IO.File]::ReadAllText($readmePath, $utf8)
    # Every rule must match, or the README would silently keep describing the old release.
    $rules = @(
        @('(LedgerFlow|PennyMere)-v\d+\.\d+\.\d+\.apk', $apkName),
        @('releases/download/v\d+\.\d+\.\d+/', "releases/download/v$versionName/"),
        @('\(`v\d+\.\d+\.\d+`\)', "(``v$versionName``)"),
        @('(\| Version \| )`[^`]+` \(`versionCode: \d+`\)', "`${1}``$versionName`` (``versionCode: $versionCode``)"),
        @('(\| APK File Size \| )[^|]+\|', "`${1}``$bytes`` bytes (~``$mib MiB``) |"),
        @('(\| APK SHA-256 \| )`[0-9a-f]+`', "`${1}``$sha``"),
        @('(# Expected: )[0-9a-f]+', "`${1}$sha")
    )
    foreach ($rule in $rules) {
        if ($readme -notmatch $rule[0]) { throw "README.md has nothing matching '$($rule[0])'. Update the script or the README table." }
        $readme = $readme -replace $rule[0], $rule[1]
    }
    [System.IO.File]::WriteAllText($readmePath, $readme, $utf8)
}

Write-Host ''
Write-Host "Signed   : $signed"
Write-Host "Size     : $bytes bytes"
Write-Host "SHA-256  : $sha"
Write-Host "Cert     : $cert"
Write-Host "Output   : $distDir"
if ($ApplyToWorkingTree) { Write-Host 'Updated  : update-manifest.json and README.md in the working tree (commit them on develop)' }
Write-Host ''
Write-Host 'Next (details in WORKFLOW.md):'
Write-Host "  1. Create GitHub release v$versionName and attach $apkName and update-manifest.json from the output folder."
Write-Host '  2. Only after the upload: put the same update-manifest.json on the `main` branch (the fallback feed that installed apps read).'
Write-Host '  3. Commit the manifest and README on develop, then fast-forward `release` and tag.'
