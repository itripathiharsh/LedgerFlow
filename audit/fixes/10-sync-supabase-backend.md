# Fix report 10 - Cloud sync, Supabase & backend

Branch `fix/sync`. Source report: `audit/10-sync-supabase-backend.md` (S-01..S-23).
Regression tests: `SyncHardeningRegressionTest` (Android, new), `api.test.ts` (backend, extended); `FakeCloud` in
`SyncFidelityRegressionTest.kt` was extended to model migration 0012, `return=representation`, poison rows,
Content-Range, logout and `delete_my_account`.

## NEEDS-OWNER-ACTION (the repo never touches the live project)
1. Run `supabase/migrations/0012_sync_clock_clamp_and_account_deletion.sql` in the live project's SQL editor (after 0010 and 0011,
   which context.md says are not recorded as applied; the app still works without any of them). It clamps `client_updated_at`,
   heals rows already poisoned by a future time, and adds `delete_my_account()`. Until it runs, the in-app
   "Delete cloud account" button fails with a friendly message and the server-side half of S-01 is not active (the client half is).
2. Redeploy the backend (Render) for the FX / rate-limit / error-handler changes. Set nothing new; `ENABLE_LEGACY_ENDPOINTS=1` only if
   the unused `/v1/enrich` and `/v1/import/csv` are wanted back.

## Findings

| ID | Verdict | What changed (files) | Regression test | Notes |
|----|---------|----------------------|-----------------|-------|
| S-01 | FIXED (server part NEEDS-OWNER-ACTION) | Client never sends an edit time later than "now" (`IsoTime.editStamp` in `SupabaseSyncClient.kt`, used by every `toDto` in `LedgerSyncRepository.kt`). A synced (not pending) local row now always yields to the cloud copy (`shouldApplyRemote`), so a future-dated local row cannot out-rank other phones. Migration 0012 clamps in `ledgerflow_sync_stamp` and heals existing future-dated rows. | `futureDatedEditIsSentWithTheCurrentTime`, `cloudEditBeatsSyncedLocalRowWithFutureClock` | Server clamp has no automated test (no Postgres in the toolchain); the fake models it. |
| S-02 | FIXED | `pushDirtyTable` halves a refused batch until the bad row is alone (request-budgeted, 400/403/404/409/413/422 only), uploads the rest, keeps the bad row queued, reports "N change(s) ... refused (HTTP x)" as `SyncOutcome.Error` (worker retries) and stores it in `VaultSessionState.lastSyncIssue`, shown under "Sync now" in Settings. | `refusedRowDoesNotBlockTheOthers` | Id-collision from importing another account's backup is still not prevented at import time; it is now contained and visible. |
| S-03 | FIXED | Any non-cancellation exception (IOException, SerializationException, ...) is now `SyncOutcome.Error`, which `SyncWorker` retries. `LocalOnly` remains only for offline / not signed in. | `networkFailureIsAnErrorSoTheWorkerRetries` | A permanently undecodable row would retry with WorkManager backoff and now says "unexpected reply from the cloud". |
| S-04 | FIXED | `markSyncedAt(id, updatedAtEpochMs)` on all 7 DAOs (`LedgerDaos.kt`); push clears the dirty flag only for the version it sent. | `editDuringUploadStaysQueued` | Account balance adjustments that set `pendingSync` without bumping `updatedAt` stay cosmetic (balances are derived). |
| S-05 | FIXED | Upsert uses `Prefer: return=representation` + `select=id`; ids not echoed are "ignored by the server". They are counted (`PushReport.ignored`), reported in `lastSyncIssue`, `pushedCount` excludes them, and the cursor is reset so the next sync re-reads the newer cloud copy. | `ignoredEditIsReportedAndTriggersFullPull` | Older servers/fakes that return no body fall back to "all stored". |
| S-06 | DEFERRED | none | - | Whole-row LWW is the documented design. Sticky tombstones need a decision on "undo delete after sync"; per-field timestamps need a cloud + Room schema change and protocol bump. Loss windows were narrowed by S-01/S-04/S-05. Owner decision needed. |
| S-07 | FIXED | `syncNow` records `lastCloudUserId` right after the account-switch check, before the first pull can fail. | `firstSyncFailureStillGuardsAgainstAnotherAccount` | |
| S-08 | FIXED | Backend: `fetchFxRates` returns live rates or throws; `/v1/fx/rates` answers 503 when down; the marked table (`source: offline-fallback`, `stale: true`, `note`) is only served with `?allowFallback=1` and only for bases in the table; unknown bases are refused (no factor 1.0). Client: `LiveFxResponse.isOfflineFallback` is rejected (also on 200), `rateDate` reads `date` or `updatedAt`, a failed or rejected fetch never touches the cached rates; `cachedFxFetchedEpochMs`/`cachedFxSource` stored; `LedgerSyncRepository.fxStatus()` exposes source, date, fetched-at and freshness for the UI owner (01-F2). | `offlineFallbackRatesAreNotCachedOrLabelledLive`; backend `buildFallbackRates ...`, `fetchFxRates never invents rates`, `the rates route answers 503 ...` | UI display of `fxStatus()` belongs to the accounts/currency fixer (01-F2). |
| S-09 | FIXED (partly) | FX refresh is throttled (3 h after a good fetch, 15 min after an attempt; `refreshFxRatesIfOnline(force=false)`), so an edit no longer costs two HTTP calls. `SyncWorker.enqueueWhenOnline` now has a 3 s initial delay with `REPLACE`, so a burst of edits becomes one sync after the last. | FX throttle asserted in `offlineFallbackRatesAreNotCachedOrLabelledLive`; debounce has no unit test (WorkManager test artifact is not on the unit-test classpath) | "Skip the 7 pulls when nothing changed" not done: needs a cheap server head-check; the pulls are cursor-filtered and small. |
| S-10 | FIXED (server part NEEDS-OWNER-ACTION) | `SupabaseSyncClient.signOut` (`/auth/v1/logout?scope=global`, called from `signOutSupabase`), `deleteMyAccount` RPC, `LedgerSyncRepository.endServerSession/deleteCloudAccount`, `LedgerViewModel.deleteCloudAccount`, Settings row "Delete cloud account" + confirm dialog; migration 0012 `delete_my_account()`. Hindi added to `hi.tsv`. | `signOutAndAccountDeletionReachTheServer` | Works only after migration 0012 is applied. Local data is left untouched on purpose. |
| S-11 | FIXED (copy) | Settings now says which data is synced and that debts, goals, shopping lists and reminders stay on the phone (+ Hindi). Migrations 0005/0009 kept (they may be applied on live databases; dropping them is a destructive migration). | none (copy only) | Actually syncing those tables is a feature, out of scope. |
| S-12 | FIXED | `AuthResult.networkError/rateLimited`; the repository maps a refresh that never got an answer (or 429) to "Couldn't refresh your session right now; will retry." and only a real rejection to "Session expired; sign in again". | `tokenRefreshDistinguishesNetworkTroubleFromARevokedSession` | |
| S-13 | FIXED | Pull pages advance by rows received and use `Prefer: count=exact` + `Content-Range` total; falls back to the old short-page rule only if the header is missing. | `pullReadsEverythingWhenTheServerCapsPageSize` | Without a Content-Range header a capped project still cannot be detected. |
| S-14 | FIXED | A table truncated at `MAX_PULL_PAGES` no longer lets the cursor advance (`TablePage.truncated`, `PullResult.maxServerCursorMs = null`). | none (needs 200k rows) | |
| S-15 | FIXED (pushed count) | `SyncOutcome.Success.pushedCount` is now rows the cloud stored. `pulledCount` still includes re-read own rows: skipping them risks dropping a detail-column backfill; the re-apply is idempotent. | `pushedCountIsRowsActuallyStored` | |
| S-16 | DEFERRED | none | - | Tombstone purge needs a retention policy (a phone offline longer than the window would resurrect rows). Owner decision. |
| S-17 | FIXED | Schema level found for a table is reused for its next batches. | `olderCloudSchemaIsNegotiatedOncePerTable` | |
| S-18 | FIXED | Onboarding: email is lower-cased and checked with a real shape regex; when sign-up fails and sign-in is rejected for the password, a specific message appears instead of the vague one (+ Hindi). | none (ViewModel, no harness); logic is the `AuthResult` classification covered above | |
| S-19 | FIXED | `createRateLimiter`: evicts expired then oldest keys instead of `clear()`ing everyone; `/v1/fx/rates` has its own 20/min limit; failed upstream calls are remembered for 60 s; simultaneous requests for one base share a single upstream call. | backend `rate limiter evicts ...`, `fetchFxRates shares one upstream call ...`, `fetchFxRates never invents rates ...` | |
| S-20 | FIXED | `/v1/enrich` and `/v1/import/csv` are off unless `ENABLE_LEGACY_ENDPOINTS=1` / `createApp({legacyEndpoints:true})`; CSV scaling follows ISO minor units (0/2/3 decimals); merchant rules match whole words. | backend `legacy endpoints are off ...`, `enrichMerchant matches whole words only`, `CSV amounts follow each currency's minor units` | Endpoints kept (not deleted) because the owner may use them from scripts. |
| S-21 | FIXED | JSON 404 and error middleware (no stack traces); `NODE_ENV` defaults to production when run as the entry point (render.yaml already sets it). | backend `legacy endpoints are off ..., malformed bodies get JSON without a stack trace` | `cors()` left open: public data, no credentials. |
| S-22 | FIXED | `backend/.env.example` holds placeholders. | none (config) | The previously committed publishable key is public by design (it is in every APK); no rotation needed. |
| S-23 | FIXED | Auth errors are friendly: IOException -> "Can't reach the server. Check your connection.", 429 -> rate-limited message, no raw exception text. | `authErrorsAreFriendlyAndClassified` | |

## Known-failing `LedgerInvariantTest.twoPhonesAlwaysEndUpWithTheSameBooks`
Cause: every `syncNow()` first called `refreshFxRatesIfOnline()`, which went to the real `api.frankfurter.dev` (3 s connect + 4 s read
timeouts) on every one of the test's several hundred syncs, so the run could not finish inside `runTest`'s default 60 s wall-clock
timeout (reproduced even on v2.2.0; the test logic itself was never failing). Fix: (1) production: FX refresh is throttled
(S-09) and the Frankfurter URL is injectable; (2) test: the client is built with `frankfurterUrl = ""` and `runTest(timeout = 20.minutes)`
so a slow machine cannot trip it. It now passes in about 35 s.

## Changes outside my area (minimal)
`VaultSecurity.kt` (4 new defaulted fields in `VaultSessionState`: `cachedFxFetchedEpochMs`, `cachedFxSource`, `lastFxAttemptEpochMs`,
`lastSyncIssue`; `lastSyncIssue` cleared by `resetSyncAndCloudState`), `LedgerDaos.kt` (`markSyncedAt` x7), `LedgerViewModel.kt`
(sign-out calls server logout, `deleteCloudAccount`, onboarding messages), `SettingsScreen.kt` (issue text, delete-account row/dialog,
sync-scope caption), `hi.tsv` (9 appended lines). No Room schema change.
