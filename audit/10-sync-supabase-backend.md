# 10 - Cloud sync, Supabase & backend audit

Auditor slice: cloud sync client, sync repository, ID mapper, SyncWorker, auth/token handling, conflict resolution, Supabase migrations and RLS, Node backend.
Branch `develop`, app v2.2.0. Read-only audit; nothing was built or run. The live Supabase project was NOT inspected (no access), so migration status there is UNVERIFIED.

## Scope & files read
- `android/.../data/remote/SupabaseSyncClient.kt` (all)
- `android/.../data/sync/LedgerSyncRepository.kt` (all 1633 lines), `CloudIdMapper.kt`
- `android/.../work/SyncWorker.kt`, `LedgerFlowApplication.kt` (singleton wiring, periodic schedule)
- Auth/session: `LedgerViewModel.kt` (onboarding sign-up ~L640-700, `syncNow` L2656, `confirmAccountSwitch`, `signInSupabase`/`signUpSupabase`/`signOutSupabase` ~L2720-2790, `clearSelectedData` L2603), `security/VaultSecurity.kt` (token storage, `clearAuth`, `resetSyncAndCloudState`)
- `data/local/LedgerDaos.kt` (getDirty/markSynced), `LedgerDatabase.kt` (ensureOpeningBalances, recomputeBalances, refreshLinkedRecords, hasUserData, clearSelectedDataAtomic), `SeedData.kt` (fixed starter ids), `FinanceMath.kt` (FxConverter.updateRatesFromUsdBase, toSupabaseSafeType)
- `supabase/migrations/0001`-`0011`
- `backend/src/server.ts`, `fx.ts`, `enricher.ts`, `updates.ts`, `backend/.env.example`, `package.json`, test names in `backend/src/test/api.test.ts`
- Manifest `allowBackup`, `network_security_config.xml`, `data_extraction_rules.xml`, `.gitignore`, `build.gradle.kts` BuildConfig fields
- Tests: names of `SyncFidelityRegressionTest`, `SyncRepositoryIntegrationTest`; other tests that instantiate `SupabaseSyncClient` against an in-process fake server

## How it works (data flow)
- **Auth**: GoTrue REST (`/auth/v1/signup`, `/token?grant_type=password|refresh_token`) with the publishable key from `BuildConfig`. Access + refresh token and `userId` live in `VaultSessionState`, persisted as an AES-GCM blob (Android Keystore key), `allowBackup=false`, cloud-backup and device-transfer rules exclude everything.
- **Trigger points**: every ViewModel mutation calls `SyncWorker.enqueueWhenOnline` (unique work, `REPLACE`, network-connected); a 6-hour periodic job; explicit `syncNow()` after sign-in and from the UI.
- **`syncNow` (mutex-serialised, singleton repo)**: offline check -> FX refresh (2 possible HTTP calls) -> token/user check -> account-switch guard (`lastCloudUserId != userId`) -> **pull** 7 tables (`accounts, categories, transactions, budgets, planned_payments, holdings, magic_rules`) with `server_updated_at > cursor - 5 min`, 500-row pages ordered `(server_updated_at, id)` -> merge in ONE Room transaction (whole-row last-writer-wins on `client_updated_at`, local pending edits survive only if newer or equal) -> `ensureOpeningBalances` / `recomputeBalances` / debt+goal refresh -> **push** dirty rows per table in 500-row batches with schema downgrade ladder (v2 -> v1 -> v0 columns on PGRST204/42703) -> `markSynced(ids)` -> advance cursor to the max pulled `server_updated_at`.
- **Deletes**: soft-delete tombstones (`deleted_at`) are ordinary rows that get pushed/pulled; "clear data" with a linked account uses `markAllDeleted`/tombstones (`keepDeletionMarkers`).
- **IDs**: starter rows have identical fixed UUIDs on every install, so `CloudIdMapper` swaps them for `nameUUIDFromBytes("ledgerflow:<userId>:<id>")` on the way up/down (accounts, categories, tx account/category refs, parent ids, budgets, planned, rules, category CSV). Two phones of one user derive the same cloud ids, so they converge.
- **Server**: `ledgerflow_sync_stamp` BEFORE INSERT/UPDATE trigger (0011) assigns `server_updated_at := clock_timestamp()` and silently drops an UPDATE whose `client_updated_at` is older than the stored one (`RETURN NULL`). `set_updated_at` (0001) runs after it (alphabetical trigger order, verified: `sync_stamp` < `updated_at`).
- **Stays local**: debts, savings goals, shopping lists/items, reminders, UPI ids, notification-capture metadata, pending-review payments, FX cache, all settings. Tables `debts/savings_goals/shopping_*` exist in migrations 0005/0009 but the client never reads or writes them.
- **Backend** (Express, Render free tier): `/health`, `/v1/app/update` (manifest from env vars), `/v1/app/download/latest.apk`, `/v1/fx/rates` (Frankfurter proxy + 6 h cache + hardcoded fallback), `/v1/enrich`, `/v1/import/csv`. The Android app only calls `/v1/fx/rates` (and only when `RENDER_API_URL` is configured; default is empty). `/v1/enrich` and `/v1/import/csv` are not called from the app (grep of `android/app/src/main` finds no use).

## Findings

Severity counts: Critical 0, High 2, Medium 9, Low/Nit 12.

### High

**S-01 (High, CONFIRMED by code path) - A phone with a wrong or future clock silently wins forever and makes the server discard other phones' real edits.**
`0011_sync_versioning.sql:50-60` (stale-edit check trusts `client_updated_at` as sent, no clamp to server time); `LedgerSyncRepository.kt:580` and `:711-719` (client LWW trusts the same value); `:1303,:1347,...` (`clientUpdatedAt = IsoTime.format(updatedAtEpochMs)`, i.e. the phone's wall clock).
Scenario: Phone A's date is a month ahead (manual date, dead RTC after battery swap, timezone/date mistakes). A edits "Rent" budget -> `client_updated_at` = +1 month. Phone B (correct clock) edits the same budget tomorrow and pushes. Trigger sees `new.client_updated_at < old.client_updated_at` and returns NULL: the row is not updated, PostgREST still answers 2xx, B calls `markSynced`, B believes it synced. Next pull B gets A's row (remote "newer") and overwrites B's local edit. B's edit is lost with no error shown anywhere. The same applies to deletes (tombstone with real time is dropped by a future-dated edit). The poisoned row stays "newer" until real time catches up.
Fix: in `ledgerflow_sync_stamp` clamp `new.client_updated_at := least(new.client_updated_at, clock_timestamp())` (and optionally refuse > now + a few minutes), and have the client compare/echo server time for conflicts. Also surface "server ignored N rows" (see S-05).

**S-02 (High, CONFIRMED lack of isolation; trigger SUSPECTED) - One rejected row blocks that table's upload permanently, with no diagnostics.**
`LedgerSyncRepository.kt:436-447` (`pushDirtyTable`): a non-2xx result aborts the table (`return`) and only the first error code is kept; `SupabaseSyncClient.kt:337-340` reads the body only for 400+missing-column. A batch of up to 500 rows is all-or-nothing in PostgREST, so one bad row keeps all 500 dirty on every sync; later batches of that table are never attempted; the user only sees "Cloud push failed (HTTP 4xx)" and the worker retries forever with backoff.
Realistic triggers: (a) **id collision across accounts** - restoring a JSON backup or importing the app's own CSV export (id column is honoured, `importExternalDataOffline` L836, validated only as UUID shape) that was made under another cloud account while signed in as a different one. The rows keep their ids; upsert on `id` hits another user's row -> RLS 403 for the whole batch. Account-switch only clears data when `lastCloudUserId` differs, which does not cover files; (b) a value violating a CHECK constraint (account type/source/sync_status enums, `limit_minor >= 0`, cadence enum if a future local value is added: `FinanceMath.advanceDueDate` already handles DAILY/QUARTERLY that the cloud CHECK forbids); (c) un-applied migration 0003 for card subtypes (client maps them, fine today).
Fix: on a batch failure bisect or retry row-by-row, quarantine the offending id, store last error text per table, and show it in Settings > Cloud Sync. For id collisions, regenerate ids on import-with-replace when signed in, or key `on_conflict` on `(user_id,id)`.

### Medium

**S-03 (Medium, CONFIRMED) - Any transient failure is reported as `LocalOnly`, and the worker treats that as success, so it is not retried.**
`LedgerSyncRepository.kt:365-369` turns every non-cancellation exception (socket timeout, `SerializationException` from one odd row, `IOException` mid-page) into `SyncOutcome.LocalOnly`; `SyncWorker.kt:34` maps `LocalOnly` -> `Result.success()`. Only HTTP-status errors become `Error` -> `Result.retry()` (`:37`). A timeout during a 6-hour periodic run therefore waits another 6 h; an edit-triggered one-shot is not retried at all. A pull page with a row the DTO cannot decode (missing non-null `created_at`, wrong type) fails identically on every sync forever, with the generic message from the exception.
Fix: return `Error` (-> retry) for `IOException`/`SerializationException`, keep `LocalOnly` only for the "offline" and "not signed in" branches.

**S-04 (Medium, CONFIRMED mechanism) - `markSynced` clears the dirty flag of rows edited while the upload was in flight.**
Snapshot at `LedgerSyncRepository.kt:460/474-503` (`getDirty()`), upload, then `markSynced(batch.map(idOf))` at `:454` runs `UPDATE ... SET pendingSync = 0 WHERE id IN (...)` (`LedgerDaos.kt:49-50`, `:169-170`, same for the other 5 DAOs) with no `updatedAtEpochMs` guard. The sync mutex does not block UI writes.
Scenario: user opens a just-added transaction and re-categorises it while its batch is being sent (a 500-row first sync is many seconds). `pendingSync` is set to 1, then reset to 0 by `markSynced`. The cloud keeps the old category, no later sync resends it, the other phone never sees it; a later pull will not overwrite it either (local `updated_at` is newer), so the divergence is silent and permanent until that row is edited again. Account rows are hit constantly because `adjustBalance` sets `pendingSync=1` without bumping `updatedAt` (cosmetic there since balances are derived).
Fix: `markSynced(ids, uptoUpdatedAt)` or compare the pushed `updatedAtEpochMs` per row (`WHERE id=:id AND updatedAtEpochMs<=:pushedAt`), or a monotonically increasing local change counter.

**S-05 (Medium, CONFIRMED) - The client cannot know that the server rejected a stale edit.**
`SupabaseSyncClient.kt:333` uses `return=minimal`; the trigger `RETURN NULL` still yields 2xx. Together with S-01 and S-04 this means "synced" does not imply "stored". There is also no count or telemetry of ignored rows.
Fix: request `return=representation` (or `Prefer: count=exact`) for the affected ids and re-pull them, or record a cloud-side `rejected_edits` log.

**S-06 (Medium, CONFIRMED, design) - Whole-row last-writer-wins loses field-level concurrent edits.**
`mergePulledRows` (`LedgerSyncRepository.kt:721-750`) replaces the entire entity. Phone A fixes the amount of a transaction at 10:00 offline, phone B adds a note to the same transaction at 10:05 offline: after both sync, B's row (old amount + note) wins everywhere and A's amount fix is gone. Same for rename vs. balance-opening edit on accounts. Also a newer edit resurrects a record deleted earlier on another phone (delete at t1, trivial edit at t2 > t1). This is an accepted LWW trade-off, but it is not disclosed to the user and violates the "two phones, same books" expectation for amounts.
Fix (cheap): treat `deleted_at` as sticky (delete wins unless the user explicitly restores), and for transactions keep per-field timestamps for amount/account/date vs. descriptive fields; at minimum document it.

**S-07 (Medium, SUSPECTED) - The account-switch guard can be bypassed, merging one user's data into another account.**
`LedgerSyncRepository.kt:291` only checks when `lastCloudUserId` is non-blank, and `lastCloudUserId` is written only at the very end of a successful sync (`:353-355`). Scenario on a shared/handed-over phone: user A signs in, first sync fails (offline after sign-in, HTTP error, S-03), A signs out, user B signs in. `lastCloudUserId` is still null, so no `AccountSwitchRequired`; A's local transactions are then pushed into B's cloud account (and B's cloud data merged into A's local copy).
Fix: set `lastCloudUserId` (or a separate "local data owner") in `signInSupabase/signUp` before the first sync, and compare against it.

**S-08 (Medium, SUSPECTED; config dependent) - Hardcoded fallback FX rates can be accepted as "Live ECB" and cached over good rates.**
`backend/src/fx.ts:66-84` returns `buildFallbackRates` (hardcoded 12 currencies, e.g. INR 84.4) with HTTP 200 when Frankfurter is unreachable; `SupabaseSyncClient.kt:421-433` accepts any 200 with non-empty `rates` and ignores the `source` field (`LiveFxResponse` has `source` but is never checked). Render's payload has `updatedAt`, not `date`, so `LedgerSyncRepository.kt:250` labels it `Live ECB`, and `:262-267` stores it as `cachedFxRatesJson`. Scenario: `RENDER_API_URL` configured; Frankfurter down (or blocked on the phone's network while Render works... or both fail) -> stale made-up rates replace the last real ones, labelled live, and are cached across restarts. Also `buildFallbackRates` for an unknown base uses factor 1.0 (`fx.ts:35`) so `/v1/fx/rates?base=XYZ` returns USD-relative numbers labelled base XYZ (wrong money data if ever used).
Fix: reject `source == "offline-fallback"` on the client; make the backend return 503 (or omit rates) instead of fake rates, and only accept bases in the table.

**S-09 (Medium, CONFIRMED) - Every local edit starts a full sync including 2 FX HTTP calls; `REPLACE` cancels the in-flight one.**
`syncNow` always calls `refreshFxRatesIfOnline()` first (`LedgerSyncRepository.kt:279`; up to 3 s connect + 4 s read on each of two URLs, inside the mutex, also when not signed in) and then 7 pulls even when nothing changed. ~35 call sites enqueue `enqueueWhenOnline` with `ExistingWorkPolicy.REPLACE` (`SyncWorker.kt:66-70`), so rapid edits cancel the running sync repeatedly (starvation until quiet) and each sync costs 8-9 requests against the Supabase free tier.
Fix: debounce (`setInitialDelay` + `APPEND_OR_REPLACE`/`KEEP`), refresh FX at most every few hours independent of sync, skip pulls when the cursor is current and `Prefer`-style cheap "head" check says nothing changed.

**S-10 (Medium, CONFIRMED) - No account/cloud-data deletion and no server-side sign-out.**
Grep finds only ledger-account deletion (`deleteAccountAtomic`). `signOutSupabase` only clears local tokens (`VaultSecurity.clearAuth`, `LedgerViewModel.kt` ~L2790); the refresh token stays valid on the server and there is no `POST /auth/v1/logout`. The app creates cloud accounts (sign-up) but offers no way to delete the account or all cloud rows (the "Delete all data" path deletes cloud rows via tombstones only, never the user, and tombstones stay in the table). Google Play requires in-app account deletion for apps that allow account creation, and users cannot remove their financial data from Supabase.
Fix: add a Supabase edge function / RPC `delete_my_account()` (SECURITY DEFINER, deletes `auth.users` row; FK cascades already exist) and call `/auth/v1/logout?scope=global` on sign-out.

**S-11 (Medium, CONFIRMED, documented limitation) - Two phones do not share debts, goals, shopping lists or reminders, but the linked transactions do sync.**
Transactions carry `link_type/link_id` (`LedgerSyncRepository.kt:1371,1427-1428`) pointing at local-only debt/goal ids. On phone B a "repayment to Ravi" or "goal contribution" appears as an ordinary transaction that moves the account, with no debt/goal to attach to; the debt's remaining amount on A depends on those rows and B can delete/edit them. `refreshLinkedRecords`/`setDebtTotalLocked` are null-safe for a missing debt (`LedgerDatabase.kt:195`), so no crash. README discloses "not synced yet" but the Settings/Cloud copy was not checked here; the SQL tables from 0005/0009 are dead schema whose columns do not even match the Room entities (no `unlinked_paid_minor`, `upi_id`, shopping `quantity_*` beyond 0007/0008).
Fix: either sync them (new migration + DTOs) or mark such transactions clearly on other phones; delete or park 0005/0009 to avoid a false sense of cloud backup.

### Low / Nit

- **S-12 (Low, CONFIRMED)** `SupabaseSyncClient.refreshSession` returns `success=false` on any exception (`:308-310`), and `LedgerSyncRepository.kt:319,329` shows "Session expired; sign in again" for what may just be a network flake mid-refresh. Distinguish network error (retry) from 400 invalid_grant (clear tokens, ask to sign in).
- **S-13 (Low, SUSPECTED)** `fetchPages` assumes the server returns up to 500 rows (`SupabaseSyncClient.kt:383-406`). If the project's PostgREST `max-rows` is below 500, `items.size < pageSize` ends paging early; the cursor then advances (`:357-362`) and the missed rows are never pulled. Break on empty page instead, or lower page size to the documented max.
- **S-14 (Low, CONFIRMED)** The cursor is one value for all tables (max pulled `server_updated_at`); with `MAX_PULL_PAGES = 400` truncation (`:439`) a table with >200k rows would be skipped past by a newer row in another table. Unlikely for this app; note only.
- **S-15 (Low, CONFIRMED)** Pushed rows come back on the next pull (cursor only moves on pulled rows, overlap 5 min); they are re-applied and counted in `pulledCount` ("Synced (X up, Y down)" over-reports). Harmless to data (equal `client_updated_at` + not pending -> applied identically) but extra writes and a misleading count. `SyncOutcome.Success.pushedCount` is also the pre-sync dirty count, not rows actually accepted (`:364`).
- **S-16 (Low, CONFIRMED)** Tombstones are never purged (cloud or local), and soft-deleted rows are re-sent on schema backfill (`markRowsWithDetailDirty` marks all accounts dirty, `:531-548`).
- **S-17 (Low, CONFIRMED)** `pushDirtyTable` restarts at the top schema level for every 500-row batch, so on a cloud without 0010/0011 each batch costs up to 3 failing requests (`:437-443`).
- **S-18 (Low, CONFIRMED)** Onboarding sign-up silently falls back to `signIn` with the typed password when sign-up fails (`LedgerViewModel.kt:~674-681`); a wrong password for an existing email yields the vague "Cloud sign-up didn't work". Email check is only "contains @ and .", not trimmed to lower case for display. Password length 6 only (matches GoTrue default).
- **S-19 (Low, CONFIRMED)** Backend rate limiter (`server.ts:35-55`): the whole bucket map is `clear()`ed when it exceeds 2000 keys, so an attacker using many source addresses (or IPv6 rotation) resets everyone's counters; limit is the same 120/min for expensive routes. `/v1/fx/rates` with an invalid-but-3-letter base is never cached on failure (`fx.ts:76-83`) and each request waits up to 3.5 s on Frankfurter: a cheap amplification against the free upstream. There is no in-flight de-duplication.
- **S-20 (Low, CONFIRMED)** Two unauthenticated, unused endpoints (`/v1/enrich`, `/v1/import/csv`, `server.ts:100-120`) enlarge the attack surface of a public free-tier service; the CSV parser scales every currency except JPY by 100 (`enricher.ts:~160`) which is wrong for other zero-decimal currencies (KRW, VND...) and disagrees with the app's `MoneyFormatter.decimalPlaces`. Merchant regexes match substrings (`rent` in "Parent", `water` in "Waterstones", `mart` in "Smart") -> wrong categories. Remove or version them.
- **S-21 (Low, CONFIRMED)** No error/404 middleware; a malformed JSON body falls into Express's default handler, which prints a stack trace to the client unless `NODE_ENV=production` is set (not enforced in code or `package.json`). `cors()` allows every origin (acceptable: no cookies/credentials, public data).
- **S-22 (Nit, CONFIRMED)** `backend/.env.example:3` contains a real-looking `sb_publishable_...` key and `SUPABASE_*` vars that the backend never reads. Publishable keys are public by design (also in every APK), and `.env`/`local.properties` are gitignored, but the example should hold placeholders so a future secret is not pasted there by habit.
- **S-23 (Nit, CONFIRMED)** `SupabaseSyncClient.kt:311` `AuthResult.message` surfaces raw exception text ("Unable to resolve host ...") to the user; 429 rate-limit responses from GoTrue are not distinguished.

## Verified RLS and anon-key exposure
- `0002`: RLS enabled on `profiles, accounts, categories, transactions, budgets, planned_payments, holdings, magic_rules`; every policy is `TO authenticated` with `(select auth.uid()) = user_id` (profiles: `= id`) in both USING and WITH CHECK, so users cannot read, insert or re-assign rows to another user; `anon` has no policy -> denied. Verified correct for all 8 tables.
- `0005`/`0009` enable RLS + owner policies for `debts, savings_goals, shopping_lists, shopping_items`; correct. `0005` also enables RLS inside the same file, so a fresh database is never exposed. `context.md` says only 0001/0002 are recorded as applied on the live project, so whether 0009/0010/0011 exist live is UNVERIFIED; the client degrades gracefully without them (S-17).
- Every synced table has an owner policy; no table in the sync set lacks RLS. `user_id` has `on delete cascade` on the 8 core tables; 0005 tables have no FK to `auth.users` (orphan rows possible after account deletion once S-10 exists).
- RLS does not validate that `account_id/category_id/...` inside a row belong to the same user (no FKs, by design); harmless because ids are random UUIDs.
- The 0011 trigger is `SECURITY INVOKER`, `search_path=''`, and also overrides any client-supplied `server_updated_at`; `client_updated_at` is client-controlled (S-01).
- The publishable key in the APK can only act as `anon` until a user signs in; with the policies above, that exposes nothing except sign-up/sign-in endpoints (subject to GoTrue rate limits and the email-confirmation setting, which cannot be checked from the repo).
- Tokens: stored encrypted (Keystore AES-GCM), excluded from backups, HTTPS-only (`cleartextTrafficPermitted=false`), no HTTP logging interceptor found; refresh-token rotation is serialised by the sync mutex. Backup JSON does not contain tokens (it contains the cloud `user_id` in DTOs).

## Design/UX notes
- Failure text is raw ("Cloud pull failed (HTTP 500)", "Cloud push failed (HTTP 403)"); users get no actionable guidance (S-02, S-03, S-12).
- No visible "last error" or "N rows not uploaded" indicator; `SyncBadge` can say synced while the server dropped rows (S-05).
- Account-switch dialog and device backup are good (data safety), but the prompt wording should say that the previous account's local data is replaced, and the guard is bypassable (S-07).
- "Delete all data" correctly offers to keep the cloud copy and says what happened (`LedgerViewModel.kt:2627-2640`).
- Verification flow: sign-up with email confirmation returns success with no session; the user must come back and sign in manually from Settings.
- Restoring a backup while signed in replaces data on every phone via tombstones; confirm the dialog says so (only `restorePrompt` text from `importExternalDataOffline` was read, it describes the backup but not the cloud propagation).

## Test coverage gaps
Covered (by names and an in-process fake cloud): second user with shared starter ids, local detail kept across schema levels, new device not overwritten by starter rows, detail backfill after schema gains columns, account switch, pull 500 does not advance cursor, newer local dirty edit kept, backup round trips.
Missing:
- Server trigger behaviour (stale-edit `RETURN NULL`, clock clamp), RLS, and the real GoTrue/PostgREST error shapes: the fake server is hand-written, so migration 0011 SQL is untested. A pgTAP or Supabase-local test would catch S-01/S-05.
- Concurrent edit during push (S-04), batch rejection/poison row (S-02), exception -> `LocalOnly` -> worker result (S-03), `SyncWorker` outcomes, token refresh paths (401 on push, refresh failure, network error during refresh), clock skew (S-01), id collision from backup/CSV import across accounts, `max-rows` truncation (S-13), FX fallback acceptance (S-08), `lastCloudUserId` bypass (S-07).
- Backend: tests cover enrich/csv/fallback/update-manifest; nothing for the rate limiter (including the clear-all branch), cache eviction, invalid base, or error responses.

## Cross-feature risks
- Balances (slice owners of ledger/accounts): `recomputeBalances` after each pull marks accounts dirty (`pendingSync=1`) and overwrites `balanceMinor` with opening + applied; any local feature that writes `balanceMinor` directly without `openingBalanceMinor` is silently reverted on the next sync.
- Debts/goals (linked records): see S-11; `refreshLinkedRecords` runs inside the pull transaction and can flip debt status on a phone using stale local-only inputs.
- Backup/restore: replace-restore tombstones every missing row and propagates to all phones (`removeRowsMissingFrom`, `LedgerSyncRepository.kt:1083-1145`); `restoreVaultBackupOffline` stamps `updatedAt = now` so it beats the cloud copy. Intended, but combined with S-02 id collisions it is the main way a user can break their own sync.
- FX: sync owns `refreshFxRatesIfOnline`; S-08 can corrupt conversion rates used by analytics, budgets and transaction `converted_minor`; `converted_minor/currency` (phone A's base currency) is synced to phone B whose base currency may differ (verify analytics slice honours `convertedCurrency` before using `convertedMinor`; grep shows writers only, no reader checking it outside sync).
- Pending-review (notification capture) payments never sync but move local balances; `pendingAmountsByAccount` compensates only for the opening-balance double count case. Reviewed rows later become dirty and sync.
- VaultStore: a decrypt failure resets `VaultSessionState()` (tokens, PIN, `lastCloudUserId`) and the next `update()` persists it; after a Keystore key loss the user is silently signed out and the PIN is cleared (security slice).

## What is solid
- Pull-before-push ordering, single Room transaction for the pulled set, cursor only advanced after a fully successful pull+push, 5-minute cursor overlap, fail-closed on non-2xx before advancing, 401 refresh-and-retry on both pull and push.
- Server-assigned `server_updated_at` with a covering `(user_id, server_updated_at, id)` index per table; trigger order verified so a rejected edit changes nothing (including `updated_at`).
- Per-user cloud id derivation (`CloudIdMapper`) is deterministic, symmetric, covers every id-bearing column that is synced (account/category/parent/CSV ids), and leaves random ids alone; verified no synced FK-like column is left unmapped except `link_id` (which points at local-only ids).
- Account-switch protection with confirmation and a device backup, and tombstone-based "clear data" for linked accounts.
- Pending-review and unassigned transactions are excluded from upload and from the dirty count; deleted pending drafts are marked synced without leaking.
- RLS coverage is complete and correctly shaped for every synced table (see above); no service-role key or secret is present in the repo; HTTPS enforced; tokens encrypted at rest and excluded from backups.
- Backend: input validation with zod limits, base-currency regex before URL construction (no SSRF; fixed upstream host), body size caps, `helmet`, fixed-path APK serving (path comes from env, not request), update manifest validates sha256/versionCode before serving.
