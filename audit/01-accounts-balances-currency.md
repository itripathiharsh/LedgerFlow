# Audit 01 - Accounts, balances and currency

Auditor slice: AccountsScreen, account types and credit limits, balance derivation, `StatsScope` ("exclude from stats"), per-account currencies, FX conversion and caching, transfers, net-worth inputs, onboarding wallet, seed data.
Read-only audit of branch `develop` (v2.2.0). No source was edited and no build or test was run.

## Scope & files read

Android (`android/app/src/main/java/com/ledgerflow/app/`):
- `ui/screens/AccountsScreen.kt` (all), `ui/screens/AccountEditorSheet.kt` (all)
- `ui/LedgerViewModel.kt`: `addAccount`, `updateAccount`, `updateAccountCreditLimit`, `setAccountExcludedFromStats`, `deleteAccount`, `repayDebtAccount`, `setBaseCurrency`, `completeOnboarding`, `addTransaction` (~725-815), `restoreAtStart`
- `domain/FinanceMath.kt`: `MoneyFormatter`, `FxConverter`, `AnalyticsCalculator.computeAccountSummary/computeDashboard`, `AccountTypeCatalog`
- `domain/StatsScope.kt`, `domain/CashFlow.kt`, `domain/AmountText.kt`, `domain/NameMatch.kt`, `domain/WidgetMetrics.kt`
- `domain/AnalyticsEngine.kt`: `computeAccountBalanceTrend`, `computeBalanceTrend`, `computeCreditAndDebt`, `computeFinancialHealth`
- `domain/Forecast.kt` (pool selection only)
- `data/local/LedgerDatabase.kt`: `recordTransactionAtomic`, `softDeleteTransactionAtomic`, `withAppliedAmounts`, `applyBalance`, `transactionTotalsByAccount`, `ensureOpeningBalances`, `recomputeBalances`, `restoreMissingAccounts`, `deleteAccountAtomic`, `inspectAccountDeletionImpact`, `confirmOrUpdateTransactionAtomic`, `upsertDetectedPaymentAtomic`, `importStatementAtomic`, `recordDebtRepaymentAtomic`, `clearSelectedDataAtomic`, `alignStarterWalletCurrencyIfEmpty`
- `data/local/Entities.kt`, `LedgerDaos.kt` (`AccountDao`), `SeedData.kt` (wallet and starter ids)
- `data/sync/LedgerSyncRepository.kt` (FX refresh ~229-270, account DTO mapping ~1285-1340, pull merge ~560-709, import ~800-910), `data/remote/SupabaseSyncClient.kt` (`SupabaseAccountDto`, `fetchLiveFxRatesOrNull`)
- `ui/screens/HomeScreen.kt` (net worth), `ui/screens/AnalyticsScreen.kt` (scoping), `ui/screens/AddTransactionSheet.kt` (currency and transfer), `ui/screens/OnboardingScreen.kt`, `SettingsScreen.kt` (currency list)
- `backend/src/fx.ts`, `backend/src/server.ts` (`/v1/fx/rates`), `supabase/migrations/0001`, `0003` (account_type check)
- Tests: `NewFeatureTest`, `FinanceMathTest`, `HighRegressionTest` (account removal), `AuditRegressionTest` (p12, p13), `LedgerInvariantTest` (names only), `LedgerDatabaseRobolectricTest` (names only)

## How it works (data flow)

- **Source of truth.** `AccountEntity.balanceMinor = openingBalanceMinor + sum(appliedMinor / appliedTransferMinor of live transactions)`. `appliedMinor` is the signed change in the account's own currency, frozen at record time using the FX rate then (`withAppliedAmounts`, `LedgerDatabase.kt:373`).
  - `recordTransactionAtomic` (`:137`) reverses the previous version's effect and applies the new one in one Room transaction.
  - An edit that moves no money keeps the stored applied amounts.
  - `softDeleteTransactionAtomic` reverses the effect.
  - `AccountDao.adjustBalance` leaves `updatedAt` alone so a balance never wins an edit conflict.
  - `recomputeBalances()` and `ensureOpeningBalances()` re-derive and repair after sync pull, restore and account removal.
- **New account.** `AccountEditorSheet` builds an `AccountForm`. `AccountTypeCatalog.normalizeOpeningBalanceMinor` forces a card or loan to a negative figure and an asset type to positive; OVERDRAFT is signed by the "overdrawn" check row. `vm.addAccount` re-normalises, upserts with `openingBalanceMinor = null` (derived on first need), and enqueues sync.
- **Types.** 9 creatable types, plus legacy CARD and SHARED. `isLiability` is only CREDIT_CARD and LOAN. `hasCreditLimit` is CREDIT_CARD, CARD and OVERDRAFT. `showsAsOwed` is a liability or OVERDRAFT below zero. Investment and insurance are long-term assets (excluded from liquid balance).
- **Net worth.** `computeAccountSummary` converts each active account's balance to the base currency at the live rate and classes it as asset or debt by the sign of the converted balance (not by type). Home and the Accounts screen use it over all active accounts. Analytics uses the same function but over `StatsScope.accounts(...)`.
- **Exclude from stats.** `StatsScope.transactions` drops records of excluded accounts and rewrites a transfer that crosses the boundary into a one-sided EXPENSE or INCOME tagged `linkType = OUT_OF_SCOPE`. `CashFlow.counts` ignores any row with a non-blank `linkType`, so the rewritten rows count only in the balance trend, not in income or spending. Consumers: Analytics, Home dashboard, widget, nudges, forecast.
- **FX.** `FxConverter` is a process-wide singleton holding a hard-coded 12-currency USD table. At app start (`LedgerViewModel.init`) and at the start of every `syncNow`, `refreshFxRatesIfOnline` fetches `api.frankfurter.dev/v1/latest?base=USD`, falling back to the Render backend `/v1/fx/rates`. The result is merged over the baseline and cached in the vault (`cachedFxRatesJson`). `restoreCachedFxRates` loads it at startup.
- **Transfers.** The UI enters an amount in the source account's currency. The destination is credited at the app rate (`appliedTransferMinor`).
- **Repay.** `repayDebtAccount` creates a TRANSFER from an asset account to the debt account in the payer's currency.
- **Delete.** `deleteAccountAtomic` either keeps history on a soft-deleted account (its balance leaves net worth, bills stop auto-paying) or merges records, balance, bills, debts and goals into another account, converting at today's rate.
- **Seed.** `SeedData.ensureMinimalSetup` creates one empty Cash Wallet with fixed id `ACC_CASH_CLEAN` only when the accounts table is empty. Onboarding re-currencies it via `alignStarterWalletCurrencyIfEmpty`.

## Findings

Legend: C = CONFIRMED (traced, concrete scenario), S = SUSPECTED.

| ID | Sev | Status | Where | Summary |
|---|---|---|---|---|
| F1 | Medium | C | `LedgerSyncRepository.kt:245-270`, `SupabaseSyncClient.kt:415-435`, `backend/src/fx.ts:80-82` | Backend's offline fallback rates are cached as "Live ECB", overwriting good cached rates |
| F2 | Medium | C | `FinanceMath.kt:163`, `:144-157` | The user is never told which FX rates are in use or how old they are |
| F3 | Medium | C | `AddTransactionSheet.kt:114-115,335-350`, `LedgerDatabase.kt:373-387` | A cross-currency transfer cannot record the amount actually received |
| F4 | Low | C | `AccountsScreen.kt:830-843`, `LedgerViewModel.kt:1308-1344` | Cross-currency card repayment never lands exactly on zero |
| F5 | Medium | C | `AccountEditorSheet.kt:90`, `LedgerViewModel.kt:1098-1136` | Opening balance, currency and type cannot be corrected after creation, and there is no "adjust balance" |
| F6 | Medium | C | `AnalyticsScreen.kt:106` vs `HomeScreen.kt:149-155`, `AccountsScreen.kt:272`, `AccountEditorSheet.kt:252` | Net worth differs between Home/Accounts and Analytics once any account is excluded; the copy implies the balance is excluded everywhere |
| F7 | Medium | S | `LedgerViewModel.kt:1083-1092, 1112-1132, 1349-1357` | Read-modify-write of whole `AccountEntity` outside a transaction can drop a concurrent balance change |
| F8 | Low | C | `AccountsScreen.kt:359,736-745,830-835`, `LedgerViewModel.kt:1314` | "Repay" appears on any negative account, and can pick the account itself as the payer |
| F9 | Low | C | `AccountsScreen.kt:763-768` | Detail-sheet per-transaction amounts use live FX, not the applied amounts that moved the balance |
| F10 | Low | C | `AccountsScreen.kt:619-623,756` | "Recent Activity (N)" shows at most 15 and calls it a count |
| F11 | Low | C | `AccountsScreen.kt:727-735, 908-920` | The "Limit" dialog says "card" for overdraft accounts |
| F12 | Low | C | `FinanceMath.kt:188-201`, `LedgerViewModel.kt:611-622, 1045` | Unknown currency silently converts at rate 1.0; base/account currency accepts any 3 letters |
| F13 | Low | C | `Entities.kt:78-79`, `LedgerViewModel.kt:758-773` | `convertedMinor` / `convertedCurrency` are written and synced but never read |
| F14 | Low | C | `AccountsScreen.kt:157-163`, `LedgerDatabase.kt:487-566` | "Move everything" can fold a debt into an asset account, converts currency at today's rate, and changes exclusion, with none of that said |
| F15 | Low | C | `OnboardingScreen.kt:87`, `SettingsScreen.kt:219` vs `FinanceMath.kt:144-157` | Base-currency pickers offer 8 currencies; the account picker offers 12 |
| F16 | Low | C | `AddTransactionSheet.kt:306` | Empty-state copy points to a "Hub tab" that no longer exists |
| F17 | Low | S | `AccountsScreen.kt:616-618`, `AnalyticsEngine.kt:569-587` | 30-day trend is computed on the main thread over the full transaction list |
| F18 | Low | C | `LedgerViewModel.kt:1098-1136` vs `:1347-1366` | Editing "exclude from statistics" via the editor sheet does not refresh the widget; the detail-sheet toggle does |
| F19 | Low | C | `AccountsScreen.kt:401-411, 436-437` | An overpaid card shows as a plain positive balance; utilisation is capped at 150% |
| F20 | Nit | C | `FinanceMath.kt:1396,1404`, `LedgerViewModel.kt:1040,1330-1331`, `LedgerDatabase.kt:457` | Odd alias "LOAD", unknown type falls back to CHECKING (an asset), English literals persisted in data |
| F21 | Low | C | `FinanceMath.kt:171-181` | Rate update accepts any value greater than 0 (including Infinity) and keeps baseline entries upstream no longer publishes |

### Detail

**F1 (Medium, CONFIRMED) - stale fallback rates are cached as live.**
`fetchLiveFxRatesOrNull` tries frankfurter.dev first, then `$renderUrl/v1/fx/rates`. The backend (`fx.ts:80-82`) answers any upstream failure with `buildFallbackRates` (source `"offline-fallback"`, hard-coded 2024 baseline). `LiveFxResponse` decodes `source` but nobody checks it, and the backend sends `updatedAt` while the client reads `date`, so the date comes back blank.
`refreshFxRatesIfOnline` therefore labels it "Live ECB", calls `updateRatesFromUsdBase`, and writes the baseline table into the vault.
Scenario: the phone had real ECB rates cached. The user is on a network where frankfurter.dev is blocked or slow but the Render backend is reachable, and the backend's own upstream call times out (3.5 s) or errors. The cached live rates are replaced with the baseline, labelled live, and survive restarts.
Fix: reject `source == "offline-fallback"` on the client (or have the backend return 503). Also stamp the cache with the fetch time.

**F2 (Medium, CONFIRMED) - FX provenance invisible.**
`FxConverter.lastRatesSource` exists ("Offline baseline" / "ECB (date)") but a grep shows its only reader is a test. Every "≈ base" figure on the Accounts screen, net worth, Analytics and Home is therefore presented without saying that a never-synced install uses hard-coded numbers (for example INR 84.4). Rates are refreshed only at launch and at the start of a sync, never on a schedule of their own.
Fix: show source and date near net worth or in Settings, and mark "approximate, offline rates" when the label is the baseline or the cache is older than N days.

**F3 (Medium, CONFIRMED) - no "received amount" on cross-currency transfers.**
`AddTransactionSheet` takes the amount in the source account's currency (`currency` is derived from the selected account, line 115). The destination credit is computed in `withAppliedAmounts` (`LedgerDatabase.kt:385`) with the app's rate. Real bank transfers carry a spread and fees, so balances drift from the bank and there is no field to enter what actually arrived. The only repair is deleting the transfer or adding a fake income or expense.
Fix: optional "received amount" for transfers between different currencies, stored as `appliedTransferMinor`.

**F4 (Low, CONFIRMED) - repayment leaves a residue.**
The repay dialog preloads `convert(owed, debtCurrency -> payCurrency)` (`AccountsScreen.kt:839`), the transfer is stored in pay currency, and the card is credited `convert(pay -> debtCurrency)`. The two roundings do not cancel. Example: owed ₹1,000.00, paying from a USD account at 84.4 gives $11.85, which converts back to ₹1,000.14 (card goes positive) or short by a paisa for other amounts. The card never reads "Settled" for a cross-currency full repayment. Same-currency repayments are exact.

**F5 (Medium, CONFIRMED) - no way to correct an account.**
The editor says "type, currency and balance are set only when adding" (`AccountEditorSheet.kt:90`; `vm.updateAccount` has no balance, type or currency parameter). A wrong opening balance, a wrong currency or a CHECKING that should be a CREDIT_CARD can only be fixed by removing the account (moving history to another account) or by adding a counter-entry that then shows as income or spending. Only statement import `MATCH_STATEMENT` can rebase an opening balance (`LedgerDatabase.kt:1237-1250`). There is no reconcile or adjust-balance action anywhere in `ui/` (verified by grep).
Fix: an "Adjust balance" action that rewrites `openingBalanceMinor` (the machinery exists) or posts a tagged adjustment excluded from cash flow.

**F6 (Medium, CONFIRMED) - two net worths.**
Home says in its own comment "Net worth counts every account" (`HomeScreen.kt:149`). The Accounts screen does the same. `AnalyticsScreen.kt:106` feeds only `StatsScope.accounts(...)` into `computeFullAnalytics`, so Analytics' "Net worth" omits excluded accounts. The existing test `p13_homeAndAnalyticsAgreeOnNetWorth` uses no excluded account, so nothing guards this.
The editor copy says "Its balance and records stay out of Analytics, reports and spending summaries", which is true for Analytics but not for Home or Accounts net worth, and budgets still count its spending (`HomeScreen.kt:156` passes the unscoped list; `StatsScope` documents that budgets are unaffected).
Scenario: the user excludes a savings account holding 90,000. Home shows 97,000; Analytics shows 7,000 with no explanation unless they read the "excluded count" banner.
Fix: pick one rule, or label each figure ("excluding N accounts"), and make the copy list exactly what is affected, including that budgets and net worth on Home still count it.

**F7 (Medium, SUSPECTED) - lost balance update.**
`updateAccount`, `updateAccountCreditLimit` and `setAccountExcludedFromStats` do `getById` then `upsert(existing.copy(...))` with no `withTransaction`. `upsert` is REPLACE of the whole row, including `balanceMinor` and `openingBalanceMinor`. If a notification capture, auto-pay or widget quick-add calls `adjustBalance` for that account between the read and the write, the user's edit silently reverts that delta. The balance then disagrees with opening + transactions until the next `recomputeBalances` (which only runs on sync pull). The window is milliseconds, so it needs a race to reproduce, hence SUSPECTED.
Fix: add a DAO `@Query UPDATE` for the edited columns, or wrap in `db.withTransaction`.

**F8 (Low, CONFIRMED) - Repay on non-debt accounts.**
`isDebtType = isLiability || balance < 0` (`AccountsScreen.kt:359,615`), and the Repay button is shown when `isDebtType && balance < 0 && assetAccounts.isNotEmpty()`. So a negative CASH, CHECKING, SAVINGS or OVERDRAFT account gets "Repay". `assetAccounts` is "not a liability", so for such an account the payer list includes the account itself, and the default payer is the first asset account, which may be it. `repayDebtAccount` rejects `from == to` (`LedgerViewModel.kt:1314`), but the dialog has already closed (`:883-884`), leaving only a snackbar. Default payer can also be an INVESTMENT or INSURANCE account.
Fix: show Repay only for liabilities (or overdraft), exclude the target and long-term assets from payer chips.

**F9 (Low, CONFIRMED) - detail amounts do not reconcile.**
Rows convert with the live `FxConverter` (`AccountsScreen.kt:763-768`), while the balance used the frozen `appliedMinor` / `appliedTransferMinor`. After a rate move, the listed amounts no longer sum to the balance change. Use the stored applied amounts when present.

**F10 (Low, CONFIRMED).** `accountTxs` is `.take(15)` and the heading prints its size, so an account with 400 records says "Recent Activity (15)". There is no way to see more from this sheet.

**F11 (Low, CONFIRMED).** `isCreditCard` is really `hasCreditLimit`, which includes OVERDRAFT and CARD. The dialog title "Credit Limit", the text "the card's total credit limit" and the bar label "Credit Used" are wrong for an overdraft (the editor uses "Overdraft limit").

**F12 (Low, CONFIRMED).** `convertMinor` uses `usdRates[x] ?: 1.0`, so a currency without a rate is treated as USD (amounts silently wrong). Imports guard this with `hasRate` (`LedgerSyncRepository.kt:841`, test p12), and Analytics shows a warning for `withoutRate`, but `addAccount` (`LedgerViewModel.kt:1045`) and `setBaseCurrency` (`:613`) only check length 3. Today the UI only offers supported codes, so this is reachable only via restore or sync from a different build. Prefer failing loudly or returning null.

**F13 (Low, CONFIRMED).** `convertedMinor` / `convertedCurrency` are computed at entry (`LedgerViewModel.kt:758-773`, `PayAndTrackCapture.kt:137`, widget overlay) and synced, but no code reads them (grep). They go stale when the base currency changes and add payload and migration surface for nothing. Remove or document.

**F14 (Low, CONFIRMED).** The dialog promises "The balance, records and bills carry over". In `deleteAccountAtomic` the balance and the stored applied amounts are converted at today's rate (`:507-508, 510`), a credit card's negative balance is added to the target (so a checking account silently loses the debt amount), and the records take on the target's `excludeFromStats`. Add a one-line preview, "Savings will become ₹X after merging", and warn on liability-into-asset.

**F15 (Low, CONFIRMED).** Onboarding and Settings list INR, USD, EUR, GBP, JPY, CAD, AUD, SGD. The account picker also offers CHF, CZK, PLN, AED. A user whose home currency is CHF or AED cannot set it as base but can hold accounts in it.

**F16 (Low, CONFIRMED).** "add an account in the Hub tab" is the only "Hub" in the Kotlin sources. Navigation moved to a drawer in v1.4.0 (commit ae743f4).

**F17 (Low, SUSPECTED).** `computeAccountBalanceTrend` runs inside `remember(detailAccount, transactions)` on the composition thread. It performs up to 8 passes over every transaction touching the account, each with a `BigDecimal` conversion. With tens of thousands of records on one account, opening the sheet, or any transaction change while it is open, may stutter.

**F18 (Low, CONFIRMED).** `setAccountExcludedFromStats` calls `LedgerWidgetCoordinator.requestRefresh`. `updateAccount` (used by the editor's own exclude checkbox) does not, although the widget uses `StatsScope.transactions`. The widget stays stale until its next refresh.

**F19 (Low, CONFIRMED).** A credit card with a positive balance (overpaid) renders as an ordinary positive amount with no "in credit" wording (`showsAsOwed` is false), and `isDebtType` is false so "Settled" is not shown either. Utilisation shows `coerceIn(0, 1.5)`, so 300% used reads "150% used".

**F20 (Nit).**
- `normalize` maps the typo "LOAD" to LOAN.
- Any unknown type string becomes CHECKING (an asset), so an unrecognised loan subtype from a newer build would show as an asset.
- `displayLabel`'s `else -> accountType` is unreachable.
- Persisted English strings are not translated: "Cash Wallet", "Removed account", "Repay <name>", "<type> repayment".
- `freshWallet` institution "Primary Wallet" differs from what `updateAccount` writes for CASH ("").

**F21 (Low, CONFIRMED).** `updateRatesFromUsdBase` guards `v > 0.0` only (NaN fails, Infinity passes). Because it merges over the baseline, a currency the provider no longer returns keeps the stale hard-coded rate with no signal. AED is not published by ECB at all and always uses the baseline (acceptable, it is pegged).

## Design/UX notes

- Assets vs Debt on the Accounts card is decided by the sign of the converted balance, not by type: an overdrawn checking account counts as Debt and an overpaid card counts as Asset. Reasonable, but it differs from `computeCreditAndDebt` (type-based) and may confuse.
- Grouping covers every normalised type, so no account can be orphaned from the list.
- The delete flow is good: nothing is preselected, it shows balance, record and bill counts, and the confirm button stays disabled until a choice is made. Missing: say what happens to debts and goals (they follow a move but stay pointing at a removed account on "keep history"; the code tolerates that).
- Deleting the only account leaves zero accounts (the seed recreates one only when the table is totally empty). Quick-add and Add Transaction then show an empty state. Consider blocking, or auto-creating a wallet.
- The detail sheet applies "Exclude from statistics" instantly, and the editor sheet exposes the same switch. Two entry points, one confirmation-free: fine, but copy should be identical and exact (see F6).
- The transfer picker's default target is simply the first other account, including liabilities and long-term assets. No guard against an accidental transfer into the account's own currency twin.
- Accessibility: list rows are clickable cards with a decorated chevron; balances rely on colour plus the "Owed" text, which is adequate. The delete icon has a content description. The repay payer chips lack the currency in their semantics (it is in the label text).
- Credit limit bar: thresholds 30% and 70% are reasonable; there is no "available credit" figure on this screen (it exists in Analytics).

## Test coverage gaps

Covered well: account removal with move (same currency) and keep-history, opening-balance derivation and recompute, randomised invariant tests across currencies (`LedgerInvariantTest`), starter wallet alignment, type catalog flags, `StatsScope` for the included-to-excluded transfer, unknown-currency import guard, Home vs Analytics net worth (without exclusions).

Missing:
1. `StatsScope.transactions` branch where the **source** is excluded and the destination is counted, and both excluded.
2. Home vs Analytics net worth with an excluded account (F6).
3. JPY (0-decimal) conversion in `convertMinor`, and `formatMinor`, `parseDecimalToMinor` and `sanitizeDecimalInput` round trips for JPY in the repay and limit dialogs (the dialogs have their own JPY branches, `AccountsScreen.kt:837,895`).
4. `refreshFxRatesIfOnline` with the backend fallback payload (`source: offline-fallback`, no `date`), and `updateRatesFromUsdBase` with bad values (F1, F21). Only the happy path is asserted (`SyncRepositoryIntegrationTest:342`).
5. Cross-currency repayment residue and cross-currency `deleteAccountAtomic` (the existing test is INR to INR).
6. `repayDebtAccount` itself (no test), including `from == to`.
7. Concurrency of `updateAccount*` against `adjustBalance` (F7).
8. `setBaseCurrency` with an unsupported code, and `addAccount` currency validation.
9. No UI or Compose tests for `AccountsScreen` or `AccountEditorSheet`: overdrawn check, per-type copy, limit-dialog parsing in comma-decimal locales (the dialog preloads `"%.2f"` with `Locale.US`; `normalizeTyped` accepts that, so it works, but it is untested).
10. `computeAccountBalanceTrend` is only exercised indirectly. Nothing covers future-dated or pending-review records, or cross-currency accounts.

## Cross-feature risks

- **Sync.** Balance is derived (`opening + applied`) and pushed along with `opening_balance_minor`. The pending-review special case in the pull merge (`LedgerSyncRepository.kt:589-611`) exists because pending payments move balances but are never synced. Any change to when pending rows apply to balances must be made together with that code. FX fallback bug F1 also feeds back into every device's displayed totals after a sync.
- **Analytics, Home, widget, nudges, forecast.** All consume `StatsScope`, `CashFlow.counts` and `FxConverter`. Anything reading `linkType` as "debt or goal link" (the `refreshLinkedRecords` path uses `getLinked()`) must keep treating `OUT_OF_SCOPE` as synthetic: it only ever exists on in-memory copies produced by `StatsScope`, never persisted. Verified no write path stores it.
- **Debts and goals.** `deleteAccountAtomic` repoints `debts.accountId` and `savings_goals.linkedAccountId` on move; on "keep history" it leaves them pointing at the removed account. Debt repayment and goal contribution code tolerates a deleted account (`takeIf { deletedAtEpochMs == null }`), falling back to "no ledger record". Planned-payment resolution (`resolveActiveAccountForPlannedLocked`) deliberately returns null for a removed preferred account.
- **Import and backup.** Import creates accounts with `importedAccount(name, draft.currency, ...)` and relies on `hasRate`; backup restore sets base currency from the file (fallback "INR" for a blank value, `LedgerViewModel.kt:2402`). Both belong to other slices but share `FxConverter`.
- **Budgets, goals, holdings, debts** each store their own currency and call `FxConverter` at read time. A bad rate (F1) shifts all of them at once.
- **Shopping prices** are converted when base currency changes (`convertShoppingPrices`), but accounts, budgets, debts and goals keep their own currency (by design).

## What is solid

- Balance bookkeeping: apply and reverse in one transaction, frozen per-account applied amounts so rate changes do not move old balances, transfers credit the destination in its own currency, soft delete reverses, and edits that move no money keep the original applied amounts (`LedgerDatabase.kt:137-173, 373-437`).
- Opening balance machinery: `ensureOpeningBalances` plus `recomputeBalances` repair drift after sync, restore and merge; account merge absorbs rounding into the opening balance so the combined balance is exactly the sum (`:546-564`).
- Sign handling at creation: cards and loans always negative, assets positive, overdraft explicit, `abs` used consistently when applying, so a negative amount in data cannot flip a direction.
- `FxConverter.convertMinor` handles different minor-unit counts correctly (USD to JPY shifts by 2 places) with `BigDecimal` and HALF_UP; `parseDecimalToMinor` uses `BigDecimal`, HALF_UP, overflow cap and `longValueExact`. Comma and dot decimals are normalised in `AmountText`.
- `StatsScope` design: the one-sided rewrite is consistent with `CashFlow.counts` (rows with a `linkType` never count as income or spending) and with the net-worth trend, which treats the counted side only. Removed accounts' flags still apply to old records.
- Account removal dialog gates the destructive button behind an explicit choice, and the move path deletes self-transfers between merged accounts rather than leaving zero-sum noise.
- Seed: the wallet uses a fixed starter id that is in `fixedStarterIds` (remapped for cloud) and `isUntouchedStarterWallet` lets a cloud copy replace an untouched one; `alignStarterWalletCurrencyIfEmpty` only changes a truly empty wallet.
- Account grouping covers every normalised type, so no account can be hidden by the list logic.
