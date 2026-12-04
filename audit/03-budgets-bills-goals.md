# Audit 03 - Budgets, Planned Bills, Auto-Pay & Savings Goals

Branch `develop`, LedgerFlow v2.2.0. Read-only audit. Paths are relative to `android/app/src/main/java/com/ledgerflow/app/` unless noted.

## Scope & files read

- `ui/screens/BudgetsScreen.kt` (all 1552 lines): three tabs (Budgets / Goals / Planned), the new-budget, new-bill, goal-editor and add-funds dialogs, and the auto-pay decision dialog.
- `domain/PlannedSchedule.kt` (all).
- `domain/FinanceMath.kt`: `computeBudgets` (801), `computeTotalBudgetedSpent` (845), `computeTotalBudgetLimit` (875), `advanceDueDate` (1185), `anchorDayOf`, `computeMonthlyPlannedExpenseMinor`, `computeGoalProgress`.
- `domain/CashFlow.kt`, `domain/StatsScope.kt`, `domain/AnalyticsEngine.kt` (`CategoryHierarchy`), `domain/Forecast.kt` (budget and goal forecast), `domain/DueDates.kt`.
- `data/local/LedgerDatabase.kt`:
  - `executePlannedPaymentAtomic` (878)
  - `skipPlannedPaymentAtomic`
  - `processDueAutoPayPlannedPayments` (960)
  - `postPlannedOccurrenceLocked`
  - `recordWaitingPlannedAtomic` and `skipWaitingPlannedAtomic`
  - `moveBeyondLocked`
  - `addGoalContributionAtomic` (1335)
  - `updateSavingsGoalAtomic` (362)
  - `ensureLinkedBases`, `refreshLinkedRecords`, `goalStatus` (262)
  - category deletion and reassign (about 1620-1700)
- `ui/LedgerViewModel.kt`: budget, planned-payment and goal functions (872-1025, 1388-1419, 1674-1820), the auto-pay decision flow (191-230), month helpers (534-568), and the init/resume hooks.
- `LedgerFlowApplication.kt` (startup auto-pay), `ui/screens/HomeScreen.kt` (budgets, goals, waiting bills, "moved into goals"), `notify/NudgeWorker.kt` (budget input).
- Tests, read for coverage: `FinanceMathTest`, `LedgerDatabaseRobolectricTest`, `AuditRegressionTest` (waiting-bill test, about line 229), `FollowUpRegressionTest`, `LedgerInvariantTest`, `ForecastTest`, `MediumRegressionTest`.

## How it works (data flow)

**Budgets**
- `addBudget` writes a `BudgetEntity` with `period` always "MONTHLY", `categoryId` null meaning "overall", and the currency set to the base currency.
- Budgets can only be created or deleted. There is no edit.
- Scope: `computeBudgets` takes this month's EXPENSE rows that pass `CashFlow.counts`. That filter drops deleted rows, any row with a `linkType` (goal contributions, debts), pending rows without an account, and rows dated after today.
- A category budget matches a row through `allocateAcrossIds` over the row's assigned category ids. A split row gives each id an equal share, and the share counts if the id is the budget category or a descendant of it.
- The hero "Monthly Safe-to-Spend" uses `computeTotalBudgetLimit` and `computeTotalBudgetedSpent`.
- "Left per day" is `max(limit - spent, 0) / daysRemaining`. `daysRemaining` is `max - day`, floored at 1.
- Pace: `onTrack = ratio <= 1 && ratio <= dayOfMonth/daysInMonth + 0.10`.
- Home, `NudgeWorker` and the Budgets screen all call `computeBudgets`. `Forecast` has its own copy of the share logic.

**Planned bills**
- `PlannedPaymentEntity` holds `nextDueAtEpochMs`, `anchorDay`, `autoPay` and `accountId`.
- `PlannedSchedule.due` lists every due moment up to now (cap 600).
- Auto-pay runs `processDueAutoPayPlannedPayments`. It is called from `LedgerFlowApplication.onCreate`, `LedgerViewModel.init`, `onResume` (VM line 2835), and after add/toggle.
- Each occurrence gets a deterministic id: UUID of `autopay:<plannedId>:<dueMs>`. It posts through `recordTransactionAtomic`, which updates the account balance.
- If more than `AUTO_POST_LIMIT` (2) occurrences are due, auto-pay holds them. Home shows "waiting for your OK" and the Planned tab shows a button that opens the Record/Skip dialog.
- If the account is missing, auto-pay is switched off silently.
- Manual "Record" (`executePlannedPaymentAtomic`) posts one occurrence at `now` and advances one cycle. "Skip" advances one cycle.

**Goals**
- `savedAmountMinor` is derived: `unlinkedSavedMinor` plus the sum of LINK_GOAL transactions. `refreshLinkedRecords` recomputes it and sets the status (REACHED/ACTIVE).
- "Add Funds" with an account creates an EXPENSE transaction (`linkType=GOAL`). That moves the account balance, and `CashFlow` excludes it from spending and budgets. Without an account it only bumps `unlinkedSavedMinor`.
- Home shows the top 3 ACTIVE goals and a footnote "moved into goals X".

## Findings

| ID | Sev | Status | Location | Summary |
|---|---|---|---|---|
| B1 | Medium | CONFIRMED | `FinanceMath.kt:875-888` | Total limit counts parent and child budgets twice |
| B2 | Medium | CONFIRMED | `FinanceMath.kt:887` vs `BudgetsScreen.kt:181` | Hero ignores an overall cap when category budgets sum higher |
| B3 | Medium | CONFIRMED | `BudgetsScreen.kt:179-182,341` | "Safe-to-Spend" and "per day" ignore upcoming bills |
| P1 | Medium | CONFIRMED | `BudgetsScreen.kt:781,784`, `LedgerViewModel.kt:966-1000` | Double-tap on Record or Skip acts twice |
| P2 | Medium | CONFIRMED | `BudgetsScreen.kt:1089`, `LedgerFlowApplication.kt:71` | "Posts automatically when due date arrives" is not true; it posts when the app next runs |
| P3 | Medium | CONFIRMED | `BudgetsScreen.kt:1104-1108`, `LedgerDatabase.kt:960-985` | Due time-of-day is the creation time, so a bill due today may not post until later |
| G1 | Medium | CONFIRMED | `LedgerViewModel.kt:1814-1820`, `CashFlow.kt:19`, `HomeScreen.kt:203` | Deleting a goal strands its contributions |
| B4 | Low-Med | CONFIRMED | `FinanceMath.kt:810`, `CashFlow.kt:16-26` | Calendar object created per transaction in a hot path |
| B5 | Medium | CONFIRMED | `BudgetsScreen.kt` (no edit UI), `LedgerViewModel.kt:872` | Budgets cannot be edited; duplicates are allowed |
| B6 | Low | CONFIRMED | `Forecast.kt:292-296` vs `FinanceMath.kt:801` | Forecast and Budgets disagree on "spent" |
| P4 | Low | CONFIRMED | `LedgerDatabase.kt:970-976`, `BudgetsScreen.kt:1100-1121` | Auto-pay is switched off silently when a bill has no account |
| P5 | Low | CONFIRMED | `FinanceMath.kt:1222-1226` | Overdue bill counts once in "Bills" |
| S1 | Low | CONFIRMED | `LedgerViewModel.kt:1676-1819` | Goal writes do not enqueue sync |
| S2 | Low | CONFIRMED | `LedgerFlowApplication.kt:71`, `LedgerViewModel.kt:492,2835` | Auto-posted bills do not enqueue sync |
| G2 | Low | CONFIRMED | `LedgerDatabase.kt:1335-1385` | Contribution has no overdraft check; silent downgrade if the account vanished |
| U1 | Low | CONFIRMED | `FinanceMath.kt:830-836`, `BudgetsScreen.kt:423` | Pace flags lumpy categories early in the month |
| B7 | Low | SUSPECTED | `LedgerDatabase.kt:1620-1675` | Preserved budget loses children when the deleted category's children are re-parented |
| P6 | Nit | CONFIRMED | `LedgerViewModel.kt:988-996` | A manual Record on a bill with several overdue occurrences posts only one |

### B1 - Nested budgets inflate the total limit (Medium, CONFIRMED)
`computeTotalBudgetLimit` sums every category budget (`categorySum`) when there is no overall budget. `computeTotalBudgetedSpent` counts a row once if it matches any budgeted id, parent or child.
- Scenario: Food 10,000 and Groceries (child of Food) 4,000, with no overall budget. Limit shows 14,000 while the Groceries spend is already inside Food's. "Left" and "X/day" are overstated by 4,000. "Budget Scope (includes nested subcategories)" invites exactly this setup.
- Fix: when summing limits, skip any category budget whose category is a descendant of another budgeted category (or take the max of parent and child); treat nesting the way spent is treated.

### B2 - Overall budget can be silently exceeded (Medium, CONFIRMED)
`return if (overallSum > 0L) maxOf(overallSum, categorySum)`.
- Scenario: overall 50,000 plus category budgets totalling 80,000, with 60,000 spent. The overall budget card shows "10,000 over". The hero shows "20,000 left" and "Within monthly budget pace". The same screen contradicts itself.
- `FinanceMathTest` line 191 only tests overall greater than category sum.
- Fix: use `overallSum` as the cap when present, and show a hint if category budgets exceed it.

### B3 - "Safe-to-Spend" ignores bills (Medium UX/logic, CONFIRMED)
`BudgetsScreen.kt:179-182` sets `safeRemaining = limit - spent` and `dailySafe = safeRemaining / daysRemaining`. Upcoming planned bills (`totalPlanned`, line 176) are drawn in the bar (line 341: `sumAll = spent + planned + safe`) but never subtracted.
- Scenario: 20,000 left, rent of 15,000 due in 3 days. The card says "Safe 20,000" and about 800/day, but the true free amount is about 5,000.
- The bar can also sum past the limit.
- Either subtract the bills that fall in budgeted categories, or relabel the figure "Left in budgets".
- `daysRemaining` excludes today, except on the last day of the month, where the floor makes it 1. The per-day figure therefore means "from tomorrow". The card does not say so. There is no "left today" number.

### P1 - Double-tap duplicates money (Medium, CONFIRMED)
`payPlannedNow` (VM 966) and `skipPlannedPayment` (VM 990) launch a coroutine per tap with no in-flight guard or confirmation. The occurrence id comes from the bill's current `nextDue`. The second launch reads the already-advanced bill and posts the next occurrence.
- Scenario: double-tap "Record" on a monthly rent. The December and January occurrences are both posted, and the account is debited twice. Double-tap "Skip" skips two months.
- Fix: disable the buttons while a call is running, or pass the expected `nextDueAtEpochMs` and no-op if it changed. Consider an undo snackbar.

### P2 - Auto-pay copy is wrong (Medium, CONFIRMED)
The new-bill dialog says "Posts automatically when due date arrives" (`BudgetsScreen.kt:1089`).
- Auto-pay only runs when the app process starts or resumes (`LedgerFlowApplication.kt:71`, VM init and resume). There is no worker for it.
- It can run in the background only as a side effect: `NudgeWorker` starts the process, and then `Application.onCreate` runs it. That needs nudges enabled and notification permission.
- Scenario: nudges off, app unopened for two weeks. The rent shows as paid-on-time nowhere, no transaction exists, and the balance is stale.
- Fix: add a daily `CoroutineWorker` calling `processDueAutoPayPlannedPayments`, or change the copy to "recorded the next time you open LedgerFlow".

### P3 - Arbitrary time of day on due dates (Medium, CONFIRMED)
`firstDueMs` is `now`, `now + 7d`, `advanceDueDate(now)`, or the custom date with the time of day taken from the moment the dialog opened. `advanceDueDate` keeps that clock time every month.
- Scenario: a bill is created at 3:47pm for the 1st. On the 1st, opening the app at 9am shows "Due Today" and nothing is posted, because `nextDue > now`. Only a launch after 3:47pm posts it.
- Fix: normalise due dates to the start of the day when saving.

### G1 - Deleting a goal strands its money (Medium, CONFIRMED)
`deleteSavingsGoal` only soft-deletes the goal. Contribution transactions keep `linkType=GOAL` and a dangling `linkId`.
- `CashFlow.counts` excludes them from spending and budgets.
- Home's "moved into goals X" (`HomeScreen.kt:203`) keeps summing them for deleted goals.
- Scenario: save 50,000 toward "Trip" from the bank account, then delete the goal. The money is gone from the account. It is not spending, it is not savings, and Home permanently says "moved into goals 50,000" with no goal.
- The dialog text "Recorded contributions stay in your records" is accurate, but the user gets no option to turn them back into ordinary expenses or income.
- Fix: offer "Return funds to account" (an INCOME transaction) or clear `linkType` on delete. At minimum, filter Home's total to live goals.

### B4 - Allocation in hot loops (Low-Medium, CONFIRMED by code, impact needs measuring)
`CashFlow.counts` calls `endOfDay`, which creates a `Calendar`, for every transaction. `computeBudgets` and `computeTotalBudgetedSpent` run `CashFlow.counts` first and check the cheap month bound last (`FinanceMath.kt:810`). Both run on the main thread inside `remember` on the Budgets screen, and `computeBudgets` also runs on Home, on every transaction change.
- With tens of thousands of rows this is tens of thousands of `Calendar` allocations per recomposition.
- Fix: compute the end-of-day once per call, and test `occurredAt >= monthStart` first.

### B5 - No edit, no duplicate guard (Medium UX, CONFIRMED)
To change a limit the user must delete and recreate. Nothing blocks two budgets on the same category, or two overall budgets. Both overall budgets would show the full spend, and `overallSum` would add their limits.

### B6 - Forecast and Budgets disagree (Low, CONFIRMED)
`Forecast.kt:294` applies `StatsScope.transactions`, so rows from excluded accounts are removed. `computeBudgets` on Home, Budgets and `NudgeWorker` does not use it. `StatsScope` states budgets are unaffected.
- Scenario: a budget can show over-limit on Budgets while the Home story says it will not be crossed.
- The forecast also adds upcoming bills; the hero does not (see B3).
- Pick one definition.

### P4 - Silent auto-pay switch-off (Low, CONFIRMED)
`addPlannedPayment` accepts a null account when the user has none (`selectedAccountId` can be null, Save is still enabled). Later `processDue` flips `autoPay` to false without a message. The bill's list row shows "No account. Choose one", but no notification is raised.
- Only the group of more than 2 waiting items appears on Home.

### P5 - Overdue bill counted once (Low, CONFIRMED)
`computeMonthlyPlannedExpenseMinor` counts a bill with `nextDue < monthStart` once and skips later occurrences this month. A weekly overdue bill therefore under-counts "Bills".

### S1/S2 - Missing sync nudges (Low, CONFIRMED)
`addSavingsGoal`, `setGoalPaused` and `deleteSavingsGoal` do not call `SyncWorker.enqueueWhenOnline`. `addGoalFunds` enqueues only when `deductFromAccount && accountId != null`; a progress-only contribution is not enqueued. Auto-posted bills at app start and resume don't enqueue either. `pendingSync` is set, so these changes upload on the next sync, but the delay is open-ended.

### G2 - Contribution edge cases (Low, CONFIRMED)
- `addGoalContributionAtomic` has no balance check, so a contribution can overdraw a bank account. The user is not warned.
- If `deductFromAccount` is true but the account was deleted or is blank, the code silently credits the goal without any money movement (`recordsMoney=false`). The user sees "Contribution added to goal".
- Over-target contributions are allowed with no note. Display is capped at 100% on the bar and 999% in text.

### U1 - Pace rule (Low, CONFIRMED)
`ratio <= monthFraction + 0.10`. On day 1 of a 30-day month the allowance is about 13%. A rent or EMI category will read "Ahead of pace" every month until about day 20, and the hero pill changes with it. Consider a pace check only for non-lumpy categories, or soften the wording.

### B7 - Preserved budget and re-parented children (Low, SUSPECTED)
With `PRESERVE_HISTORICAL_REFERENCE`, the budget keeps `categoryId` of the soft-deleted category. If the deletion also moves children to the grandparent (the `MOVE_CHILDREN...` strategy), `isDescendantOrSelf` no longer reaches them. The budget silently stops counting their spend. Needs a device or test to confirm.

### P6 - Manual record with several overdue occurrences (Nit, CONFIRMED)
The "Record" button posts one occurrence at `now` and advances a single cycle (`executePlannedPaymentAtomic`). For a bill many cycles overdue the user must press repeatedly. Skip behaves the same. The "waiting for your OK" dialog only appears for auto-pay bills.

## Design/UX notes

- The three tabs use "Planned" while the section header says "Scheduled bills and income". The new-bill dialog title is "New Scheduled Payment" and the empty-state button is "Add Planned Bill". Pick one term.
- Cadence chips show raw "WEEKLY / MONTHLY / YEARLY" (BudgetsScreen:1048); these are not localized.
- "Linked Account" on a goal only chooses the default source for contributions. It does not link balances. "Default source account" would be accurate.
- Goal target date: nothing on this screen shows "needed per month". `Forecast` computes it for Stories, but a user on Budgets cannot see it.
- Past target dates are accepted in the custom picker.
- Delete, Skip and Record on bills have no undo. Delete has a confirm; Skip and Record do not.
- Quarterly and daily cadences exist in `advanceDueDate`, but the UI offers three, so they are dead on the UI side.
- The "waiting for your OK" Home card is good, but it only appears for auto-pay bills.
- The Budgets empty state tells the user to "track daily safe spend", which depends on B3.
- Accessibility: the auto-pay row uses `toggleable` with `Role.Switch` and a 48dp minimum height. The delete icons have content descriptions. The goal accent chip colours have no label for screen readers; only the check mark in the selected one.

## Test coverage gaps

Existing coverage is good for the DB layer: catch-up posting, idempotency, waiting records, and goal invariants (`LedgerInvariantTest`). Gaps:
- No test for nested parent+child budgets in `computeTotalBudgetLimit`, nor for overall vs category sum when the category sum is larger (B1, B2).
- The hero math (`dailySafe`, `daysRemaining`, pace) lives inline in the composable or ViewModel and is untested. `daysRemainingInMonth` on the last day and month boundaries has no test.
- No ViewModel-level tests for `togglePlannedAutoPay`, `addPlannedPayment` with `alreadyMissed`, `payPlannedNow` double invocation, or `deleteSavingsGoal` effects on contributions.
- No test for due-date time-of-day behaviour, DST, or non-default time zones.
- No test of goals deleted while contributions exist (G1), or of `deductFromAccount` with a missing account.
- No test that `Forecast`, `NudgeWorker` and the Budgets screen agree on budget "spent" (B6).
- No test for `PlannedSchedule.MAX_OCCURRENCES` (600) behaviour.

## Cross-feature risks

- Auto-pay calls `recordTransactionAtomic`: balances, credit-card limits, widgets (`invalidationTracker`), and statements are affected, and in the background only when the nudge worker boots the process (P2).
- Sync: occurrence ids are deterministic (good); `processDue` stamps `updatedAtEpochMs + 1` on the bill and `updatedAtMs = dueMs` on the transaction. Another phone's concurrent edit wins by design. I did not trace the server-side merge, so any cursor-based pull of back-dated `updatedAt` values is SUSPECTED, not confirmed.
- Category deletion: reassign or preserve rewrites budgets and bills. See B7.
- Goal-linked transactions are excluded from stats by `linkType`. If another slice changes `CashFlow` or `StatsScope`, goals and budgets change with it. Deleting a goal leaves hidden transactions (G1).
- `StatsScope.planned` exists, but `totalPlanned` on the Budgets screen does not use it (intended per the doc comment, but worth confirming).
- Base-currency change: new budgets and goals use the new base. Old ones stay in the old currency and are converted live.

## What is solid

- Per-occurrence idempotent ids (`plannedOccurrenceId`) and the `withTransaction` wrapper mean concurrent auto-pay runs cannot double-post. A deleted occurrence is also not re-created.
- `advanceDueDate` with `anchorDay` correctly returns to the 31st after short months and handles Feb 29. Weekly ignores the anchor.
- The "waiting" mechanism stops a big backlog from posting unasked; enabling auto-pay on a bill with earlier missed dates asks first (`missed()` uses start of today).
- Auto-pay never charges a different account than the one chosen; the manual Record path refuses to pick a default account.
- Goal saved amount is derived from linked records plus a base, so edits and deletes of contribution transactions cannot leave a stale number. `goalStatus` flips REACHED back to ACTIVE.
- Budget math is allocation-safe: split transactions do not inflate totals, budget scope uses the category tree including soft-deleted categories (`categoriesIncludingDeleted`), and goal and debt links are excluded from spending.
- Delete confirmations exist for budgets, bills and goals. The goal editor's saved/target fields validate positive amounts.
- Date picker keeps the time of day correctly and does not shift days across time zones.
