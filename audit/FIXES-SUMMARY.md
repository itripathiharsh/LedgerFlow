# LedgerFlow audit fixes: summary

State: everything is committed on `develop` (head after this file). Nothing beyond the original `release`/`develop` push has been pushed.
`release` (v2.2.0) and `main` are untouched. Per-area detail: `audit/fixes/*.md`.

## Verification (last full run)
- 492 unit tests, 0 failures; `assembleDirectRelease` OK (unsigned); `compilePlayStoreDebugKotlin` OK; `lintDirectDebug` exit 0; backend `npm test` passes.
- Not run: anything on a real device. The auditors and fixers never ran the app.

## Verdicts (rows in the fix tables, which are the source of truth)
| Verdict | Rows |
|---|---|
| FIXED | 342 |
| NOT-A-BUG (evidence in fix files) | 14 |
| NEEDS-OWNER-ACTION | 4 |
| DEFERRED | 4 |
| OWNED-BY-OTHER (fixed in another area's file) | 3 |

## You must do (outside the code)
1. Supabase: apply `supabase/migrations/0012_sync_clock_clamp_and_account_deletion.sql` on the live project (after 0010 and 0011), then redeploy the backend (it now returns 503 instead of invented FX; `/v1/enrich` and `/v1/import/csv` are off unless `ENABLE_LEGACY_ENDPOINTS=1`).
2. Back up the release signing keystore and its password (steps: `audit/fixes/11-updater-security-release.md`, REL-3). Losing it means nobody can update in-app.
3. After each release upload, update `update-manifest.json` on `main` by hand (WORKFLOW.md step 4). Run `releases/sign-release.ps1` once end to end before the next release.
4. GitHub: turn on required status checks and Code Owners review; confirm the username in `.github/CODEOWNERS`.

## Decisions left to you
- Sync S-06 (per-field conflict resolution) and S-16 (tombstone purge): deferred, they are design changes.
- AN-15 (sub-cent prices) and the price-date field: need a Room migration plus a Supabase column.
- Tone of the "Wallet therapy" jokes in notifications.

## Needs a real device
UPI links without `mc`/`tr` on GPay/PhonePe/Paytm/BHIM (D20); SV-29, W-18; notification-listener rebind and clipboard read on Android 10+; search speed with 10k records (R-10); Android 12+ system splash follows phone night mode (THEME-01); P-11/P-17/P-18 partly (screenshot share unsupported, Smart Paste fallback has no dedupe). Untested paths: IE-05, IE-17, IE-25, IE-28, UPD-7/8/10, SEC-7, R-01/03/08/24/25 UI.

## Behaviour changes you will notice
New debts default to account "None"; rules match whole words; income without an income category is saved unfiled; backups are LFB2 (600k PBKDF2, password of at least 8 characters); Delete Everything needs typed "DELETE", saves no safety copy and purges backups; detection needs the notification disclosure accepted; captured payments do not move balances until confirmed; net worth is the sum of all active accounts everywhere; auto-pay runs via a 6-hourly worker; with "Immediately" auto-lock a file-picker trip tolerates up to 2 minutes.

## Keeping the bugs out (guards now in the repo)
`ArchitectureGuardTest`, `ManifestAndSchemaGuardTest`, `CiParityGuardTest`, `SyncConvergenceFuzzTest`, `MoneyInvariantPropertyTest`, `scripts/verify.sh|ps1`, `scripts/check-schema.sh`, CI jobs (branch-policy, manifest, schema, android, android-release, backend), PR template, `docs/ENGINEERING.md`.
