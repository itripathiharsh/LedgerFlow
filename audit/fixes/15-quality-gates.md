# Fix report 15 - quality gates (branch `fix/gates`)

Not a per-finding report: this branch makes sure the *classes* of bug the audit found cannot silently come back.
Every guard has a test or CI check, and every guard was shown to fail on a deliberately planted violation (table at the
end). How to use them: `docs/ENGINEERING.md`. Run everything CI runs: `bash scripts/verify.sh [step]` (or `verify.ps1`).

No UI screen or feature code was edited. The only non-test changes are CI/config/docs/scripts and `.gitattributes`
(`*.sh text eol=lf`, so the scripts keep LF on a Windows checkout).

## What each guard protects

| # | Guard | Where | Audit findings / themes it prevents | What it checks |
|---|---|---|---|---|
| 1a | English outside `tr()` | `ArchitectureGuardTest.noNewUntranslatedUserVisibleLiterals` (+ `SourceGuards.untranslatedLiterals`) | I18N-01/02 (data-layer/widget/notification messages English only); theme 9 | In every non-test source file: a literal given to `message =`, `_statusMessage.value =`, `contentDescription =`, `Text(...)`, `setContentTitle/Text/...`, `Toast.makeText`, `RemoteViews.setTextViewText/setContentDescription` must be inside `tr(...)`/`countOf(...)`. Enum codes (`PAUSED`), date patterns, lowercase ids and comparison operands are ignored. TranslationTest (untouched) still checks the Hindi side. |
| 1b | No floating-point money | `moneyIsNeverDoubleOrFloat`, `entitiesNeverHoldFloatingPointMoney`, `floatingPointUseDoesNotGrowInDomainAndDataCode` | rounding drift, theme 6 | A money-named value (`...Minor`, amount, balance, price, limit, fee...) typed Double/Float outside `ui/`; only `quantity`/`quantityValue` may be fractional in stored rows; per-file Double/Float counts outside `ui/` may only go down. |
| 1c | Multi-table writes are transactional | `multiTableWritesAreInsideATransaction` | DL-02, DL-04, F7 (lost updates, half-failures), theme 4 | A function that writes through two or more DAOs must contain `withTransaction`/`runInTransaction`/`@Transaction`, or be a private helper reached only from inside a transaction block (followed through helper chains). |
| 1d | Screens never move money directly | `screensAndReceiversNeverWriteMoneyDirectly` | DL-02/DL-03, W-01 class | `transactionDao()` writes and `accountDao().adjustBalance` are forbidden in `ui/ widget/ notify/ service/ work/ update/ security/`; they must call a `*Atomic` function. Empty baseline. |
| 1e | ViewModel coroutines are crash-safe | `viewModelsLaunchOnlyOnTheSafeScope` | DL-03, R-03, W-04 | In any `ViewModel`: no `GlobalScope`, `CoroutineScope(...)`, `MainScope()`, un-aliased lifecycle `viewModelScope` import, and the `withUiErrorHandler`-wrapped member must exist whenever `viewModelScope.launch` is used. |
| 1f | PendingIntents | `everyPendingIntentDecidesMutabilityAndHasADistinctRequestCode` | widget report 13, security hardening | Every `PendingIntent.get*` names `FLAG_IMMUTABLE`/`FLAG_MUTABLE` (directly or through a flags variable); no literal request code; no two `REQ_*` constants share a value; inside a function with an `appWidgetId`, an intent carrying the widget id needs a request code that includes it. Empty baseline. |
| 1g | Exported components | `ManifestAndSchemaGuardTest.manifestExposesNothingUnreviewed` | NAV-02, exported `WidgetBootReceiver`, SV-01 | `exported="true"` needs `android:permission`, or is `MainActivity` (allow-list), or a receiver whose only action is `APPWIDGET_UPDATE`; an `<intent-filter>` needs an explicit `exported`; `allowBackup=false`; no cleartext; `<queries>` lists `android.speech.RecognitionService`. |
| 2 | Schema / migration | `ManifestAndSchemaGuardTest.everySchemaVersionHasASchemaFileAMigrationAndAMigrationTest`, `theExportedSchemaListsEveryEntity`; `scripts/check-schema.sh`; existing `MigrationChainTest` | DL-16/DL-24 class: silent data loss on upgrade | Version N needs `schemas/.../1..N.json` (each internally consistent), `MIGRATION_k_k+1` for every step and listed in `addMigrations`, a `MigrationChainTest` case + `openThroughChain` entry for N-1 -> N, no `fallbackToDestructiveMigration`, exported JSON lists every entity. CI additionally fails if a released `N.json` is edited/deleted versus the base branch, or if the build regenerates a schema that differs from the committed one. |
| 3 | Two-phone convergence | `SyncConvergenceFuzzTest` (builds on `FakeCloud`) | S-01, S-02, S-03, S-04, S-07, DL-05 | 3 seeds x 8 rounds, phones with clocks 0/-3d, +2h/+40d, -5m/+3h; random budget/account/record edits and deletes, syncs skipped, offline (dead port) or with one row rejected by the server; every 4th round everything settles and both phones must hold identical budgets, accounts and records, the cloud must contain every budget ever created, `balance == opening + applied` must hold on every phone after every step. A second test pins S-01: an edit from a clock a month ahead must not beat a later real edit even with the server clamp off. ~12 s. |
| 4 | Money invariants | `MoneyInvariantPropertyTest` | theme 6 (F6, AN-2/AN-3), theme 4, P-series (pending rows moving balances) | Random add/edit/delete, transfers, balance adjustments, debts + repayments, goal contributions, bill payments, account removal with move, captured-payment pending + confirm, accounts excluded from stats: `balance == opening + applied` always; (one currency) also an independent recomputation from raw amounts; a pending captured payment applies nothing; net worth identical across `NetWorth`, Accounts, Home dashboard and Analytics even with excluded accounts. ~6 s. |
| 5 | CI, ownership | `.github/workflows/ci.yml`, `.github/CODEOWNERS`, `.github/pull_request_template.md`, `docs/ENGINEERING.md`, `CiParityGuardTest` | audit REL-1, theme 11 | Jobs: `branch-policy` (PR into `release` only from `develop`), `manifest`, **`schema`** (fast gate: guards + migrations + schema history), `android` (tests + lint + Play compile), `android-release` (R8), `backend`. Each job runs a step of `scripts/verify.sh`. PR template requires: regression test, Hindi added, no release-branch edits, schema/manifest checklist. |
| 6 | Local = CI | `scripts/verify.sh`, `scripts/verify.ps1`, `scripts/check-schema.sh` | | Same step names and gradle goals; `CiParityGuardTest` fails if CI, `.sh` and `.ps1` drift. |

### Baselines (existing violations tolerated, nothing new allowed)
`android/app/src/test/guard-baselines/`: `i18n-literals.txt` (19 entries), `float-usage.txt` (per-file counts),
`float-money.txt` (1), `multi-table-writes.txt` (0), `money-write-layer.txt`, `pending-intents.txt` (empty = strict).
A fixed violation is removed by deleting its line.

## Violations the guards found that I did NOT fix (findings for the owner)

1. **Data-layer messages still English-only** (`i18n-literals.txt`): `SupabaseSyncClient.kt` auth results ("Can't reach the
   server...", "Too many attempts...", "Supabase key missing in config", "Account created; check email...",
   "Something went wrong talking to the server.") and `LedgerSyncRepository.kt` import outcomes ("Selected file is empty.",
   "Create an account first before importing.", "Imported N transactions...", "Nothing imported: ...", the backup summary).
   This is I18N-01 still open in code; needs `tr()` + Hindi lines, and callers/tests that compare the English text must
   keep working. UI fixer or owner.
2. `notify/Notifier.kt` `"LedgerFlow"` notification title (brand name; probably fine to allow) and two `Text` with
   `String.format`/`countOf` composition in `ui/screens/analytics/CashFlowSection.kt` and `ui/components/Charts.kt`
   (percent / chart caption built with `String.format`, not `tr`).
3. `domain/HoldingMath.isBelowMinorUnit(price: Double, ...)` takes a *typed* price in major units as Double (transient parse
   value, never stored). Left in `float-money.txt`; a `BigDecimal` version would remove the baseline entry.
4. `AnalyticsEngine` (57 mentions) and `FinanceMath` (26) use Float/Double for ratios and percentages (never stored
   amounts). They are ratcheted in `float-usage.txt`, not reviewed one by one.
5. `LedgerInvariantTest.twoPhonesAlwaysEndUpWithTheSameBooks` (known timeout) is still part of the `android` job; the sync
   fixer owns it. The new `schema` job and `SyncConvergenceFuzzTest` do not depend on it.
6. Guard limits are listed in `docs/ENGINEERING.md` ("Known limits"). They are text rules, not a compiler.
7. Owner actions on GitHub (cannot be done from the repo): enable branch protection on `release` and `main`, require
   "Review from Code Owners", and make the `schema`, `android`, `android-release`, `backend`, `manifest` checks required.
   CODEOWNERS names the repository owner taken from the update URL in `build.gradle.kts`; change it if wrong.

## Proof that each guard fails on a planted violation

Two layers. (a) Permanent: every rule has a `...CatchesPlantedViolations` unit test in the same class with a snippet that
breaks the rule (and one that must stay clean). (b) One-off real-tree plants, run through gradle and reverted (nothing
planted is committed):

| Plant | Result (excerpt of the failing assertion) |
|---|---|
| `ui/ZzPlanted.kt`: `GlobalScope.launch`, raw lifecycle `viewModelScope` | `viewmodel-scope: 4 new violation(s) ... GlobalScope escapes the ViewModel's lifecycle and error handler` |
| same file: `db.accountDao().upsert(a); db.transactionDao().upsert(t)` | `multi-table-tx: ... fun moveMoney writes [accountDao, transactionDao] outside withTransaction` and `money-write-layer: ... 'transactionDao().upsert(' outside the data layer` |
| same file: `message = "Planted English message nobody translated"` | `i18n: 1 new violation(s) ... English literal not wrapped in tr()` |
| same file: `PendingIntent.getBroadcast(context, 5, intent, FLAG_UPDATE_CURRENT)` | `pending-intent: PendingIntent flags ... do not choose FLAG_IMMUTABLE or FLAG_MUTABLE` and `literal request code 5` |
| `domain/ZzPlantedMoney.kt`: `val totalPrice = prices.sum().toDouble()` | `float-money: 'totalPrice' holds money as Double/Float` and `Double/Float use grew ... baseline 0` |
| manifest: `UpdateInstallStatusReceiver` set to `exported="true"` | `receiver .update.UpdateInstallStatusReceiver is exported without android:permission and is not on the allow-list` |
| `LedgerDatabase` `version = 11` with no migration | `no Migration(10, 11)`, `MIGRATION_10_11 is not passed to addMigrations(...)`, `MigrationChainTest has no test for 10 -> 11` |
| `IsoTime.editStamp` no longer clamps a future time | `SyncConvergenceFuzzTest.aMonthAheadClockNeverBeatsALaterRealEdit: real lost the later real edit expected:<edited later on the right clock> but was:<edited on the fast clock>` |
| `softDeleteTransactionAtomic` stops reversing the balance | `MoneyInvariantPropertyTest ... step 7 after [edit, edit, addAccount, record, adjust, delete]: balance of Account ... expected:<1150886> but was:<1126421>` (both single- and mixed-currency tests) |
| `AnalyticsEngine` net worth uses the stats-scoped account list | `MoneyInvariantPropertyTest ... Analytics net worth (excluded accounts must still count) expected:<750000> but was:<500000>` |

Not planted for real: the convergence fuzz's own failure path (offline/rejected rows) and `check-schema.sh`'s history
check (needs a git base; it is exercised by CI on pull requests). The fuzz's settle assertions were verified by the S-01
plant only.

## Test status
New: `ArchitectureGuardTest` (15), `ManifestAndSchemaGuardTest` (5), `CiParityGuardTest` (3),
`MoneyInvariantPropertyTest` (3), `SyncConvergenceFuzzTest` (2). Whole new set runs in about 25 s of test time.
