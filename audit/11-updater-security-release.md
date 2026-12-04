# 11 - Self-updater, security and release engineering

Auditor slice: SELF-UPDATER, SECURITY & RELEASE ENGINEERING. Branch `develop` (HEAD f8b85ab) plus its uncommitted changes. Read-only audit; no builds were run.

## Scope & files read

Updater: `update/AppUpdateManager.kt` (incl. uncommitted diff), `update/UpdateInstallReceivers.kt`, `domain/AppUpdatePolicy.kt`, `work/UpdateCheckWorker.kt`, `ui/components/UpdateDialog.kt`, update wiring in `MainActivity.kt`, `LedgerViewModel.kt` (update/lock functions), `LedgerFlowApplication.kt`, `update-manifest.json`, `releases/sign-release.ps1`, `releases/release-notes-*`.
Release/build: `android/app/build.gradle.kts` (incl. diff), `proguard-rules.pro`, `src/playStore/AndroidManifest.xml`, `src/debug/res/values/strings.xml` (untracked), `.github/workflows/ci.yml` (incl. diff), `WORKFLOW.md` (untracked), `README.md` (incl. diff), `.gitignore`, `android/gradle.properties`, `backend/.env.example`, git hooks list.
Security: `security/VaultSecurity.kt`, `ui/components/AppLock.kt`, lock logic in `MainActivity.kt` and `LedgerViewModel.kt`, Settings "Privacy and security" group, `AndroidManifest.xml`, `res/xml/{data_extraction_rules,network_security_config,file_paths}.xml`, merged manifests under `app/build/intermediates/merged_manifests` (directRelease, directDebug, playStoreDebug), `ui/ads/OnlineAdBanner.kt`, `NudgeActionReceiver`, `WidgetShoppingActionReceiver`, `WidgetBootReceiver`, `SmartPasteTrampolineActivity` (lock handling), `Notifier` (PendingIntent flags, lock-screen visibility).
Tests read: `AppUpdateTest.kt` (incl. diff), the PIN lockout test in `CriticalRegressionTest.kt`.
Git history (read-only): file-name scan of all 23 commits for keystores, `.env`, `local.properties`, apk, pepk, credentials, and a content scan for key/password patterns.

## How it works (data flow)

**Update check.** `LedgerFlowApplication.onCreate` schedules `UpdateCheckWorker` (12 h periodic) unconditionally (line 90). The ViewModel also calls `maybeCheckForUpdatesSilently()` on every `onStart`. Both call `AppUpdateManager.checkForUpdate()`. That first checks `selfUpdateAllowed` (`BuildConfig.SELF_UPDATE && !devBuildBlocksUpdates`; uncommitted change), then fetches `releases/latest/download/update-manifest.json` and falls back to `raw.githubusercontent.com/.../main/update-manifest.json`. The result is evaluated by `AppUpdatePolicy.evaluateEligibility` (versionCode, HTTPS URL, SHA-256 shape, manifest cert vs installed/pinned cert, dismissed code). The vault stores `cachedUpdateJson` and `lastUpdateCheckEpochMs`. The ViewModel shows `AppUpdateDialog` (only when unlocked and online).

**Install.** "Update Now" asks for POST_NOTIFICATIONS, then `downloadVerifyAndInstall`. Steps: check `canRequestPackageInstalls` (otherwise open the Settings screen), check URL and SHA shape, reuse a cached verified APK or stream to `cache/updates/*.apk.part` (150 MB cap, space check), compare size and SHA-256, rename, then `verifyDownloadedApk` (package name, versionCode > installed and == manifest, signer set all inside the trusted set and equal to the manifest cert). It then sets `pendingUpdateRelaunch=true` and commits a `PackageInstaller` session. On exception it falls back to an ACTION_VIEW FileProvider intent. `UpdateInstallStatusReceiver` (not exported, mutable explicit PendingIntent) relays status through `UpdateEventBus` to the ViewModel. `AppReplacedReceiver` (MY_PACKAGE_REPLACED) clears the cache, resets flags, and relaunches the app or posts a notification.

**Vault.** `ledgerflow_vault.enc` holds the JSON `VaultSessionState` (tokens, PIN hash/salt, lockout counters, settings, base currency). It is encrypted with AES-256-GCM using a non-auth-bound AndroidKeyStore key. State is cached in a process-wide map. Writes are atomic through tmp-then-rename.

**App lock.** `_isLocked` starts as `vault.appLockEnabled`. `onStop` records the time. `onStart` re-locks if `autoLockSeconds` has elapsed. `AppLockScreen` accepts the 4-6 digit PIN (through `attemptPin`) or BiometricPrompt (BIOMETRIC_WEAK | DEVICE_CREDENTIAL). `FLAG_SECURE` / `setRecentsScreenshotEnabled(false)` apply when the lock is on and "hide in recents" is set.

**Release.** `assembleDirectRelease` produces an unsigned APK. `releases/sign-release.ps1` zipaligns, signs with apksigner v2+v3 using the key in `D:\dev\keystores`, verifies the cert against the hard-coded expected value, and rewrites `update-manifest.json` and README fields. Upload and push are manual. CI runs unit tests, lint, and a Play-flavor compile on the debug variants only.

## Findings

Severity counts: Critical 0, High 1, Medium 4, Low 13, Nit 6.

### High

**SEC-1 [High, CONFIRMED code path; trigger likelihood SUSPECTED] Vault decrypt failure silently resets state, which switches the app lock off and is then persisted.** `security/VaultSecurity.kt:178-192` (`read`) and `:194-216` (`update`).
- On any exception while reading or decrypting the vault file, `read()` copies the blob to `.corrupt` and returns a default `VaultSessionState()`. It does not cache that default, and it does not mark the vault as broken.
- The next `update { }` calls `read()` again, gets the default, and encrypts and overwrites `ledgerflow_vault.enc` with default state plus the one changed field.
- The default state has `appLockEnabled=false`, `pinHash=null`, `onboardingCompleted=false`, `baseCurrency="USD"`, and no tokens.
- Scenario: a transient `KeyStoreException`/`ProviderException` (known on some OEMs after OTA, or after key invalidation/lock-screen change), or a torn write via the non-atomic fallback at `:202`. On the next background `update` (for example `UpdateCheckWorker` writing `lastUpdateCheckEpochMs`), the vault is permanently replaced. Effects:
  - The PIN lock disappears (fail-open: a locked app opens straight to the data).
  - The base currency becomes USD (wrong money display and conversion for every record).
  - The onboarding screen reappears.
  - The cloud session is lost.
  - Backup passphrase and folder settings are lost.
  - Per-vault settings such as the language reset.
- Fix: distinguish "no file" from "unreadable". On unreadable, do not write. Expose a `VaultState.Unreadable`, treat the app as locked and read-only, and offer an explicit "reset vault" action. Also keep the `.corrupt` copy only once, and never overwrite it.

### Medium

**SEC-2 [Medium, CONFIRMED] App lock can be disabled, and the PIN replaced, with no re-authentication.** `ui/screens/SettingsScreen.kt:361` calls `vm.disablePinLock()` (`LedgerViewModel.kt` ~2807), which also wipes the PIN hash. `configurePinLock` (~2803) overwrites the PIN without asking for the current one.
- Scenario: the owner hands over an already-unlocked phone, or the auto-lock window (default 10 s) has not yet expired. Anyone can switch the lock off in two taps. They can also replace the PIN to lock the owner out.
- Fix: require PIN or biometric before disabling or changing the lock. Also reset `pinFailedAttempts` on disable.

**UPD-1 [Medium, CONFIRMED] A cancelled fallback install leaves `pendingUpdateRelaunch=true` forever.** `AppUpdateManager.kt:488-510`, `LedgerFlowApplication.kt:63`, `UpdateInstallReceivers.kt:240`.
- `launchApkInstall` sets the flag before the commit. If the PackageInstaller session throws, the fallback ACTION_VIEW intent is used. That path returns no status callback, so nothing clears the flag when the user cancels the system installer. The flag is only cleared by `onInstallLaunchFailed`, by the status receiver (session path only), or on a package replace.
- Consequences:
  - `Application.onCreate` skips `cleanupUpdateCache` from then on (the downloaded APK stays in the cache).
  - The next unrelated `MY_PACKAGE_REPLACED` (adb or Play install of the same package) relaunches the app and posts a stale "updated to vX" notification, with `dismissedUpdateVersionCode` reset to 0.
- Fix: record a timestamp with the flag, and expire it (for example after 10 minutes), or clear it when the app returns to the foreground with the same installed version code.

**REL-1 [Medium, CONFIRMED] CI never builds the release variant, and the diff widens triggers to branches whose known-failing test will turn CI red.** `.github/workflows/ci.yml:5, 22` (run command), `WORKFLOW.md` last line.
- R8 shrinking and resource shrinking only run on `release` (`build.gradle.kts:72-77`). CI runs `testDirectDebugUnitTest lintDirectDebug compilePlayStoreDebugKotlin`, all with minify off. The `proguard-rules.pro` correctness (serialization keeps, PDFBox reflection, etc.) is therefore untested until someone signs a release. No manifest-vs-versionCode consistency check exists.
- The uncommitted change adds `develop` and `release` to push triggers. `WORKFLOW.md` says `LedgerInvariantTest.twoPhonesAlwaysEndUpWithTheSameBooks` already times out (also on v2.2.0). CI on those branches will fail or flake until it is fixed or excluded. I did not run it, so the timeout itself is unverified.
- Minor CI hygiene: `npm install` is used though `backend/package-lock.json` exists (use `npm ci`); actions are pinned by tag, not SHA; there is no Gradle wrapper validation step.
- Fix: add `assembleDirectRelease` (with a dummy `EXPECTED_SIGNING_CERT_SHA256`), a step that asserts `update-manifest.json` versionCode equals `build.gradle.kts`, and quarantine or fix the timing test.

**REL-2 [Medium, CONFIRMED] The update fallback points at branch `main`, which the workflow says will be retired, and the documented release flow never updates `main`.** `build.gradle.kts:43`, `WORKFLOW.md` branch table, `releases/sign-release.ps1` final message.
- Installed v2.2.0 apps hard-code `.../main/update-manifest.json` as the only fallback. The primary URL is `releases/latest/download/update-manifest.json` (needs the manifest attached to each GitHub Release by hand). `WORKFLOW.md` releases by fast-forwarding `release` and tagging, and calls `main` "legacy, will be retired".
- Result: after the first post-2.2.0 release, the fallback shows the 2.2.0 manifest, so it is useless. If `main` is deleted it 404s. A GitHub outage of the primary then means a missed update. The script's closing text still says "installed apps also read the manifest on main", contradicting the workflow.
- There is also a chicken-and-egg: the manifest's `sha256` is only known after signing, but the workflow ff-merges `develop` into the locked `release` branch before then. The signing script rewrites tracked files (`update-manifest.json`, `README.md`) in whatever branch is checked out, so the release tree is dirty after signing.
- Fix: keep `main` alive as the fallback pointer (or ship a new fallback URL in the next app release while keeping main until adoption is high), document who updates it, and decide the order (sign, then commit manifest on `develop`, then ff-merge to `release`).

**REL-3 [Medium, SUSPECTED, operational] A single release signing key with no documented backup or rotation.** `releases/sign-release.ps1` (default `D:\dev\keystores\ledgerflow-release.jks`), `build.gradle.kts:62-66`.
- The cert pin plus Android's own signer rule mean a lost or compromised key permanently breaks the in-app update path. Users would have to uninstall first. The app sets `allowBackup=false` and excludes all data from cloud and device-transfer backup, so reinstall wipes local-only data (debts, goals, shopping lists are not synced).
- I could not verify whether the keystore is backed up elsewhere. Recommend an offline encrypted copy plus a written rotation plan (v3 lineage via apksigner `--next-signer` is available since minSdk 26 is above 24). Note that `AppUpdatePolicy.trustedCertSet`/`extractCertDigests` use only current signers, so a rotated key would currently be rejected by `verifyArchiveTrust` until it is taught about lineage.

### Low

**UPD-2 [Low, CONFIRMED] Mutable PackageInstaller sessions are not abandoned on failure.** `AppUpdateManager.kt:521-549`. If `openWrite`/`commit` throws after `createSession`, the session is left open (the catch in `launchApkInstall` just falls back). Repeated retries accumulate orphan sessions. Fix: wrap in try/catch and call `installer.abandonSession(sessionId)`.

**UPD-3 [Low, CONFIRMED] `.part` file is left behind on the size-limit abort.** `AppUpdateManager.kt:381-384` and `:368-371` return from inside `use {}` without deleting `partFile`. It stays (up to 150 MB) until the next attempt or cache cleanup (which UPD-1 can block).

**UPD-4 [Low, CONFIRMED] Manifest download is unbounded and the HTTP client has no overall deadline.** `AppUpdateManager.kt:266` (`resp.body?.string()` with no size cap), `:74-78` (connect 12 s, read 30 s, no `callTimeout`). A hostile or broken endpoint can feed a huge body or trickle bytes for a very long time. Fix: cap the manifest at e.g. 64 KB and set `callTimeout`.

**UPD-5 [Low, CONFIRMED by trace] Eligibility says "Available" but verification later rejects, with a misleading message, when the installed signer differs from the pinned cert.** `AppUpdatePolicy.kt:167-175`: `trustedCertSet` returns the empty intersection, and `:114` skips the manifest-cert check when the trusted set is empty, so the dialog shows. After downloading the whole APK, `verifyArchiveTrust` fails with "Unable to read installed app signing certificate" (`:154-156`). Scenario: someone runs a release APK signed with another key. Fix: reject in `evaluateEligibility` when the trusted set is empty and a pin exists, and reword the message.

**UPD-6 [Low, CONFIRMED] `mandatory` and `minSupportedVersionCode` do nothing.** `minSupportedVersionCode` (`AppUpdatePolicy.kt:13`) is never read. `mandatory` only bypasses the "dismissed" snooze (`:118`); the dialog still has a working "Later" button, so a mandatory update cannot be enforced. Either implement (block dialog dismissal, or a gate screen) or remove from the manifest and `sign-release.ps1`.

**UPD-7 [Low, CONFIRMED] `UpdateCheckWorker` produces no user-visible result.** `work/UpdateCheckWorker.kt:364-365` ignores the outcome and always returns success; it posts no notification. The only effect is writing `cachedUpdateJson` and `lastUpdateCheckEpochMs`, and `cachedUpdateJson` is only read by `resumePendingInstallIfPermitted`. README line 53 says "Checks on launch and every 12h via WorkManager", which overstates it: users only learn of an update when they open the app. It is also scheduled for the Play flavor and the dev build, where `checkForUpdate` returns "up to date" immediately (wasted job). Fix: schedule only when `selfUpdateAllowed`, and either notify or document it as a cache refresh.

**UPD-8 [Low, SUSPECTED] The installer-confirmation activity is started from the background receiver, which Android 10+ blocks.** `UpdateInstallReceivers.kt:207-210` (`context.startActivity` with `runCatching`). The event bus fallback only helps if the ViewModel is alive. If the process was killed after the session commit, the user never sees the system prompt and nothing records why; `pendingUpdateRelaunch` also stays set (see UPD-1). A notification with the confirm intent is the supported approach.

**UPD-9 [Low, CONFIRMED] "Later" is allowed during the `Installing` state and permanently snoozes that version.** `dismissUpdateForLater` (`LedgerViewModel.kt` ~2909-2925) only blocks Checking/Downloading/Verifying/AwaitingConfirmation, not `Installing`. `UpdateDialog.kt:73,296` leave the button enabled for `Installing`. Tapping Later while the OS is still installing (or after it silently failed) sets `dismissedUpdateVersionCode`, so the update is hidden on later automatic checks until a manual check. Fix: do not store the snooze if the state is `Installing`.

**UPD-10 [Low, CONFIRMED] `_updateCheckInProgress` can stick at `true`.** `LedgerViewModel.kt` ~2853-2893: the flag is reset only at the end of the launched block, with no `finally`. If `vault.update` inside `checkForUpdate` throws (disk full), manual and silent checks are ignored for the rest of the session.

**SEC-3 [Low, CONFIRMED, design] Device credential and weak biometrics also unlock the app.** `AppLock.kt:60-61` (`BIOMETRIC_WEAK or DEVICE_CREDENTIAL`), `:118` (auto-prompt). Anyone who knows the phone's screen-lock PIN or has a registered weak (face) biometric bypasses the separate app PIN; the app PIN is therefore weaker than advertised as "its own" lock. No `CryptoObject` is used, so success is not bound to a key (matters only on rooted/hooked devices). Copy ("PIN, fingerprint or screen lock") is honest, but consider a "strong biometric or app PIN only" option.

**SEC-4 [Low, CONFIRMED] PBKDF2 uses only 10,000 iterations.** `VaultSecurity.kt:159`. The hash sits inside the Keystore-encrypted vault and is protected by escalating lockouts (`PinPolicy`: 5 free tries, then 30 s doubling to 15 min), so this is low risk. Raise to 100k+ or store an iteration count so it can be raised later.

**SEC-5 [Low, CONFIRMED] A vault write failure throws out of `update()`.** `VaultSecurity.kt:200-204` (`tmp.writeBytes`). Callers include receivers (`UpdateInstallStatusReceiver`, `AppReplacedReceiver`) and workers; a full disk crashes them instead of degrading.

**SEC-6 [Low, CONFIRMED] Ad-tech permissions remain in the merged manifest despite the privacy intent.** `AndroidManifest.xml:14-15` removes AD_ID and ACCESS_ADSERVICES_AD_ID, but `directRelease` merged manifest (lines 57-58) still contains `ACCESS_ADSERVICES_ATTRIBUTION` and `ACCESS_ADSERVICES_TOPICS` from play-services-ads. Ads are requested with `npa=1`, so add `tools:node="remove"` for consistency with the "never personalised" claim and the Play Data Safety form.

**SEC-7 [Low, CONFIRMED] Ad consent flow re-runs on every Home visit while consent is denied.** `OnlineAdBanner.kt:106-109`, `:149-158`: `gatherConsent` is called outside `initMutex`, and while `initialized` stays false (user declined) each Home composition triggers `requestConsentInfoUpdate` again, a network call. The form is only shown when required, but concurrent calls could show it twice. Fix: cache the "cannot request ads" result for the session and move the call under the mutex.

**REL-4 [Low, CONFIRMED] `sign-release.ps1` lacks safety checks.** It reads `versionCode`/`versionName` from the APK but never asserts: the package is `com.ledgerflow.app` (not `.dev`), the APK is not debuggable, the version is greater than the current `update-manifest.json`, the branch is `release` with a clean tree, or that README substitutions actually matched (the `-replace` calls silently do nothing if the README table changes). The cert default is duplicated in `build.gradle.kts:64`, the script parameter, and the manifest; a `local.properties` `EXPECTED_SIGNING_CERT_SHA256` also flows into the release build (`propOrDefault` reads it), so a stray value would bake a wrong pin into the shipped APK without any script check (the script only checks the signing cert, not the pin inside the APK). `--ks-pass` accepts `pass:` which would expose the password on the process list (docs suggest `file:`).

**REL-5 [Low, CONFIRMED] The untracked `src/debug/res/values/strings.xml` carries the "LedgerFlow Dev" label.** `git status` shows `android/app/src/debug/res/values/` as untracked. If the `.dev` applicationId change is committed without it, the dev app installs as "LedgerFlow" beside the real "LedgerFlow", which is exactly what the change is meant to avoid. Commit them together.

### Nit

- **N-1** `AppUpdateManager.devBuildBlocksUpdates` (`:99-101`) is a public mutable global used only to let tests bypass the dev guard, and `AppUpdateRobolectricTest` flips it in `@BeforeClass` without restoring it in `@AfterClass`. Order-dependent leakage between classes in one JVM. Prefer injecting a `selfUpdateEnabled` constructor parameter.
- **N-2** `allowCleartextLocal = BuildConfig.DEBUG` (`AppUpdateManager.kt:212,246,261,287,322,355,432`) is dead: `network_security_config.xml` forbids cleartext in all builds (no `debug-overrides`) and the dev build never self-updates, so `http://10.0.2.2` could never work anyway. Also means debug builds cannot be proxied with a user CA; fine, but the code claims otherwise.
- **N-3** `WidgetBootReceiver` is `exported="true"` (`AndroidManifest.xml:149-156`). It only handles BOOT_COMPLETED / MY_PACKAGE_REPLACED and just refreshes widgets, so harmless, but other apps can trigger refreshes by explicit intent. Exported is not needed for those system broadcasts.
- **N-4** `VaultSessionState.telemetryOptIn` and `LedgerViewModel.setTelemetryOptIn` (`:2794`) have no UI and no consumer (dead code and a data-model field that suggests telemetry exists).
- **N-5** `proguard-rules.pro` keeps are broader than needed (`androidx.activity.result.**`, `androidx.activity.compose.**`, `FileProvider { *; }` are already handled by manifest/consumer rules), costing shrink savings. No mapping-file archiving step exists in the release process (unreadable stack traces if a crash reporter is ever added).
- **N-6** `AppReplacedReceiver` creates the "App Updates" channel at IMPORTANCE_HIGH in the receiver rather than via `Notifier.ensureChannels`, and the content text ("reopen your updated financial vault") shows on the lock screen with default visibility (no sensitive data, so only a tone note).

## Design/UX notes

- Update dialog: the security banner ("Verified HTTPS download + SHA-256 & APK signing key check before install") is accurate for what the code does. "Awaiting OS..." has no timeout or hint if the system installer never appears (see UPD-8). The "Later" button is disabled while awaiting confirmation, and back is blocked, which is right; the combined effect of UPD-9 is the only dead end.
- Error text from the updater (for example "Release certificate does not match trusted publisher key", "APK package ID mismatch (a vs b)") is developer wording shown directly to users.
- The dev build blank Supabase config yields "Supabase key missing in config" on sign-up and sign-in, which is developer jargon for a tester. Sync work keeps being scheduled and no-ops.
- Lock screen: "Forgot PIN?" leads to a confirm dialog that wipes all app data (`clearApplicationUserData`). The copy is accurate (it says what is lost), but note a thief holding the phone can use it to destroy the owner's local data; it does not expose data.
- Settings "Hide in recent apps" subtitle correctly warns that older Android also blocks screenshots.

## Test coverage gaps

Existing coverage is decent for policy and receivers: `verifyArchiveTrust` (forged signer, downgrade, package swap), cached-APK corruption rejection, `AppReplacedReceiver` relaunch-only-when-pending, status receiver clearing flags, offline check, dismissal persistence, check cooldown, PIN lockout including clock changes.
Missing:
1. `downloadVerifyAndInstall` end to end with a mock web server: SHA mismatch, size mismatch, oversize body, non-HTTPS redirect, HTTP error, truncated stream, `.part` cleanup (UPD-3).
2. The ACTION_VIEW fallback leaving `pendingUpdateRelaunch` set (UPD-1) and the PackageInstaller session leak (UPD-2).
3. `VaultStore.read()` on a corrupt or undecryptable blob followed by `update` (SEC-1) - no test pins the fail-open behaviour.
4. `evaluateEligibility` with pinned cert not equal to installed cert (UPD-5), malformed cert digests, and rotated certs.
5. Lock flows: `disablePinLock`/`configurePinLock` authorization (SEC-2), auto-lock timing with `onStop`/`onStart`, and `LockGate` for widget activities.
6. Manifest parsing bounds and `mandatory`/`minSupportedVersionCode` semantics.
7. A release-variant (R8) smoke test of serialization of `UpdateManifest`/`VaultSessionState` and PDF import (REL-1).
8. `sign-release.ps1` has no tests (for example a dry-run mode that verifies the README/manifest rewrites).

## Cross-feature risks

- **Vault reset (SEC-1)** touches every feature that stores settings in the vault: base currency (all money screens, FX conversion, widgets), cloud session and sync cursors (a reset cursor makes the next sync re-pull and re-push everything), backup folder/passphrase (auto-backup silently stops), language, notification (nudge) settings, forecast `seenStories`, and onboarding state.
- **`.dev` application id** is safe for FileProvider authorities, the WorkManager initializer, and Keystore alias scoping (all derived from the package name or `${applicationId}`), and gives the dev build its own database and vault. Both installed apps will each register a NotificationListenerService, so with Notification Access granted to both, both record the same payments into their separate databases. Widgets from the two apps are separate providers; no clash found.
- **Dev build sync disabled by blank BuildConfig:** `SupabaseSyncClient` guards on `publishableKey.isBlank()` (lines 271, 326, 382). `RENDER_API_URL` blank is also handled (line 419). Verified no crash path in the files read.
- **Debug and playStore variants** inherit `src/playStore` manifest overlay (verified: REQUEST_INSTALL_PACKAGES is removed in the `playStoreDebug` merged manifest), so Play review risk from that permission is already handled.
- **Lock gate versus updater:** the update dialog only renders when unlocked, but the `LaunchedEffect` that opens the unknown-sources Settings screen or the system installer (`MainActivity.kt` ~200-240) runs regardless of lock state. If a user left the install flow pending and the app auto-locked, the Settings screen or installer prompt can still be launched while locked. No data is exposed, but the flow is confusing.
- **Release flow versus branch lock:** `WORKFLOW.md`'s local-only hooks (`pre-push`, `reference-transaction`) do not protect against a different clone; GitHub branch protection is noted as a recommendation there and is not verifiable here.

## What is solid

- **Update trust chain.** HTTPS-only (including post-redirect URL check), SHA-256 compared with `MessageDigest.isEqual`, exact size check, and `verifyArchiveTrust` requiring package name, `versionCode == manifest` and `> installed`, and every APK signer inside the trusted set. The manifest cert must also match. Android's own installer enforces same-signer on top. Downgrade and package-swap are covered by tests. Cached APKs are re-verified before reuse.
- **Installer plumbing.** `UpdateInstallStatusReceiver` is not exported and uses an explicit-package mutable PendingIntent (correct for installer status). FileProvider is not exported with scoped `exports/`, `backups/`, `updates/` paths. All other app PendingIntents are `FLAG_IMMUTABLE`. `NudgeActionReceiver`/`WidgetShoppingActionReceiver` are not exported, and the "file under" notification action requires device unlock when the lock is on (API 31+, otherwise the action is withheld).
- **Vault crypto.** AES-256-GCM with a Keystore key, random 12-byte IV from the provider (`setRandomizedEncryptionRequired(true)`), 128-bit tag, IV-length validation on decrypt, atomic tmp+rename writes, a process-wide lock around read/modify/write (no lost updates across workers/receivers). PIN uses a random 16-byte salt, PBKDF2-HMAC-SHA256, constant-time compare, escalating lockout timed on `elapsedRealtime` so changing the date does not help (and a reboot restarts the wait rather than clearing it).
- **Manifest hygiene.** `allowBackup=false` plus data-extraction rules excluding every domain for cloud backup and device transfer; cleartext denied globally; no `usesCleartextTraffic`; widget providers are the only intentionally exported receivers (plus MainActivity and the notification listener, protected by `BIND_NOTIFICATION_LISTENER_SERVICE`); AD_ID removed; REQUEST_INSTALL_PACKAGES removed from the Play flavor; lock-screen notifications use `VISIBILITY_PRIVATE` with a public redacted version. Shared text arriving through the exported SEND filter is not recorded until the user confirms after unlock.
- **Secrets hygiene.** `.gitignore` covers `local.properties`, `*.jks`, `*.keystore`, `*.pepk`, `*.apk/aab`, `.env*`. History scan of all 23 commits: no keystore, no `.env`, no `local.properties`, no apk was ever committed; the only matches were Google's public AdMob test IDs and the `--ks-pass` script parameter name. The Supabase URL and publishable key in `build.gradle.kts` defaults and `backend/.env.example` are publishable (anon-equivalent) values, which is acceptable only as long as Row-Level Security is enforced on the server (out of my slice). `git ls-files` confirms no secrets or release APKs are tracked.
- **AdMob gating.** Release builds show no ads unless a non-sample banner unit is configured (`build.gradle.kts:67-71` plus `OnlineAdBanner.kt:59-64`), consent via UMP is gathered before initialization, requests carry `npa=1`, the banner is only composed on the unlocked Home screen, nothing is requested offline, and the privacy-options entry appears only when the regulation requires it.
- **Dev/prod separation (uncommitted change).** `applicationIdSuffix=.dev`, `-dev` version, `DEV_BUILD=true`, blank Supabase/Render config, and `selfUpdateAllowed` gating `loadCachedEligibleManifest`, `checkForUpdate`, and the Settings row. Update checking cannot reach the production manifest from the dev app, and it cannot overwrite the real app (different package).
- **Release script integrity checks.** The SHA-256 and size are computed after signing, the signed APK is verified with apksigner, and the certificate digest is compared to the expected one (the output is deleted on mismatch). Refusing to overwrite an existing signed file, a prompt-based keystore password, and a zipalign step that handles 16 KB page alignment are all good.
