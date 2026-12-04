# 04 — Debts, Split-a-bill & UPI audit

Auditor slice: DebtsScreen, debt creation/repayment ledger effects, closing/settling, due dates, split-a-bill, UPI deep links, QR, UPI intent validation.
Branch `develop`, v2.2.0. Read-only audit; nothing was built or run.

## Scope & files read

Android root: `android/app/src/main/java/com/ledgerflow/app/`

- `ui/screens/DebtsScreen.kt` (all 1006 lines: list, editor sheet, repayment sheet, dialog wiring)
- `ui/screens/SplitBillSheet.kt` (all)
- `ui/components/UpiUi.kt` (`PayWithUpiDialog`, `AskToPayDialog`, `shareRequest`)
- `domain/SplitAndUpi.kt` (`BillSplit`, `UpiLink`)
- `util/QrImage.kt`, `util/ExportCache.kt`, `res/xml/file_paths.xml`, `AndroidManifest.xml` (`<queries>`, configChanges)
- `ui/LedgerViewModel.kt` lines ~1520-1672 (`addDebt`, `updateDebt`, `recordDebtRepayment`, `splitBill`, `saveDebtUpiId`, `saveMyUpiId`, `deleteDebt`)
- `data/local/LedgerDatabase.kt`: `recordTransactionAtomic`, `ensureLinkedBases`, `refreshLinkedRecords`, `updateDebtAtomic`, `createDebtAtomic`, `splitBillAtomic`, `setDebtUpiIdAtomic`, `recordDebtRepaymentAtomic`
- `data/local/Entities.kt` (`DebtEntity`), `LedgerDaos.kt` (`DebtDao`)
- `domain/DueDates.kt`, `domain/Forecast.kt` (debt events), `domain/CashFlow.kt`, `domain/StatsScope.kt`, `domain/FinanceMath.kt` (`computeDebtSummary`, `MoneyFormatter`), `domain/AmountText.kt`, `domain/PickerDates.kt`, `ui/components/DateTimeField.kt`
- `ui/screens/HomeScreen.kt` net-worth footnote, `data/sync/LedgerSyncRepository.kt` (`VaultDebtDto`)
- Tests: `SplitAndUpiTest.kt`, and debt-related parts of `AuditRegressionTest`, `FollowUpRegressionTest`, `HighRegressionTest`, `LedgerDatabaseRobolectricTest`, `LedgerInvariantTest`, `FinanceMathTest`.

Not verified (no device): real behaviour of UPI apps with these links, and Android chooser behaviour with no handler. Those are marked SUSPECTED.

## How it works (data flow)

**Debt model.** `DebtEntity` holds total, remaining, direction (`LENT`/`BORROWED`), currency, optional `accountId`, optional `dueAtEpochMs`, status, `unlinkedPaidMinor`, `upiId`. Remaining is derived: `remaining = total - (unlinkedPaid + sum of linked DEBT_REPAYMENT transactions)`, recomputed by `refreshLinkedRecords()` (LedgerDatabase.kt:238) after any linked transaction change.

**Create.** UI sheet -> `vm.addDebt` -> `createDebtAtomic`. Optionally posts a `DEBT_OPEN` transaction (LENT = EXPENSE, BORROWED = INCOME) on the account, so balances match cash. The linked transactions are excluded from spending/income stats by `CashFlow.counts` (`linkType.isBlank()`), so lending and repayments do not pollute spending. Net worth leaves debts out and says so in a footnote (HomeScreen.kt:200-213).

**Repay.** `DebtRepaymentBottomSheet` or `PayWithUpiDialog` -> `vm.recordDebtRepayment` -> `recordDebtRepaymentAtomic`. The amount is capped to remaining. If a ledger record is wanted and an account resolves, a `DEBT_REPAYMENT` transaction is posted (LENT = INCOME, BORROWED = EXPENSE); otherwise `unlinkedPaid` grows. Then `refreshLinkedRecords()` closes the debt when remaining hits 0.

**Edit.** `updateDebtAtomic` edits fields and moves or resizes the opening transaction. Direction swap is blocked once anything is repaid.

**Delete.** `vm.deleteDebt` soft-deletes the debt only. Linked transactions stay.

**Due dates.** `dueAtEpochMs` is chosen in the editor (+7, +30, custom date, keep, none). `DueDates.collect` turns active debts with a due date into PAY_DEBT / COLLECT_DEBT items for the Dates screen, nudges and Forecast. The day arithmetic is timezone-safe (`daysBetween` on local dates; `PickerDates` converts UTC-midnight picker values correctly).

**Split.** `SplitBillSheet` computes shares in the composable, validates with `BillSplit.problem`, then `splitBillAtomic` posts, in one DB transaction, one expense for the user's share (with category) and one LENT debt plus `DEBT_OPEN` transaction per friend, all from the chosen account. Only the user's share is spending (confirmed by `SplitAndUpiTest.aSplitBillCountsOnlyMyShareAsSpending`).

**UPI.**
- Pay (BORROWED debts): `UpiLink.build` creates `upi://pay?pa=&pn=&am=&cu=INR&tn=`. `Intent.ACTION_VIEW` is launched through a chooser with `StartActivityForResult`. When the activity returns (any result code), the dialog asks "Did the payment go through?". Only "Yes, record it" calls `onPaid`. Nothing is recorded before that. This matches the "nothing recorded until the user confirms" requirement.
- Ask (LENT debts): the user's own UPI ID is turned into a QR (`QrImage`, ZXing) and shared as PNG plus text via `FileProvider`. Nothing is recorded; the user records the repayment manually later.
- UPI IDs are validated by a strict regex, and the fields never get URL-encoded ID text (the regex excludes `&`, `?`, `=`, `%`), so parameter injection through the ID is blocked. The unit test covers this.

## Findings

| ID | Sev | Status | Where | Summary |
|---|---|---|---|---|
| D1 | Medium | CONFIRMED | DebtsScreen.kt:871-876 | Repayment sheet defaults to an account and "Update account balance" ON even when the debt was created with "None / Don't affect balance" |
| D2 | Medium | CONFIRMED | DebtsScreen.kt:996-997, LedgerDatabase.kt:1282, LedgerViewModel.kt:1614-1629 | Over-repayment is silently truncated; no error and a normal success message |
| D3 | Medium | CONFIRMED | DebtsScreen.kt:531, LedgerDatabase.kt:317-319 | Direction toggle on a part-repaid debt discards the whole edit after the sheet has closed |
| D4 | Medium | CONFIRMED | LedgerDatabase.kt:335-345, DebtsScreen.kt:716-721 | Choosing "None / Don't affect balance" on an existing debt leaves the opening transaction in place |
| D5 | Medium | SUSPECTED | UpiUi.kt:76-78, 159-161 | No-UPI-app path shows "Did the payment go through?" and `onNoApp` never fires |
| D6 | Low | CONFIRMED | LedgerViewModel.kt:1665-1671 | `deleteDebt` never calls `SyncWorker.enqueueWhenOnline` (every other debt mutation does) |
| D7 | Low | SUSPECTED | DebtsScreen.kt:995-1000, UpiUi.kt:96-100, SplitBillSheet.kt:251-257 | No double-tap protection: duplicate repayments, duplicate split bills |
| D8 | Low | CONFIRMED | LedgerDatabase.kt:320-331, 354 | Lowering the total below what was repaid silently closes the debt |
| D9 | Low | CONFIRMED | UpiUi.kt:178, 205-222 | "Your UPI ID" is saved only via Share/Close; back or outside-tap loses it |
| D10 | Low | CONFIRMED | UpiUi.kt:176, QrImage.kt:11-18 | 720x720 QR bitmap generated on the main thread on every valid-ID keystroke |
| D11 | Low | CONFIRMED | UpiUi.kt:174, 180 | Ask dialog shows the amount in clear even with "hide balances" on |
| D12 | Low | CONFIRMED | UpiUi.kt:227-242 | `shareRequest` swallows all failures; no user feedback |
| D13 | Low | CONFIRMED | DebtsScreen.kt:625 | New debts default to "Create initial ledger transaction" ON against the first account |
| D14 | Low | SUSPECTED | LedgerDatabase.kt:1210, LedgerViewModel.kt:1634-1646 | `check(added)` inside `splitBillAtomic` would throw uncaught in `viewModelScope` |
| D15 | Low | CONFIRMED | DebtsScreen.kt:619-624, 871-875 | Account selection state keyed on `accounts` list; resets if an account changes while the sheet is open |
| D16 | Low | CONFIRMED | DebtsScreen.kt:343-494 | No overdue indication or sort-by-due on the Debts screen |
| D17 | Low | SUSPECTED | SplitAndUpi.kt:46,48 | `take(50)` / `take(80)` can cut a surrogate pair |
| D18 | Nit | CONFIRMED | DebtsScreen.kt:885-889 | Repayment sheet is not scrollable or ime-padded |
| D19 | Nit | CONFIRMED | LedgerViewModel.kt:1522-1556 vs SplitBillSheet.kt:108 | Person names are title-cased in split but not in Add Debt, so the same person can become two names |
| D20 | Nit | SUSPECTED | UpiUi.kt:159 | Link has no `mc`/`mode`/`tr`; some UPI apps restrict P2P intents (device test needed) |

### D1 — Repayment default posts money to an account that never funded the debt (Medium, CONFIRMED)
`DebtsScreen.kt:871-876`: `selectedAccountId = debt.accountId (if still present) ?: accounts.firstOrNull()?.id`, and `recordLedgerTx = (selectedAccountId != null)`.
Scenario: the user adds "Rohan owes me 500" with "None / Don't affect balance" (so no opening transaction, and the debt's `accountId = null`). Rohan repays 500 in cash. The user taps "Record Repayment", sees the first account preselected with the toggle ON, and taps Confirm. `recordDebtRepaymentAtomic` posts an INCOME of 500 on that account. The balance rises by 500 though the matching 500 was never deducted at lending time. The reverse (BORROWED) deducts money the account never received.
Fix: when `debt.accountId == null`, default to "None (Vault only)" and toggle OFF. Optionally mention it in the helper text.
Same idea for `PayWithUpiDialog` (UpiUi.kt:69-71) for debts without an account, but there the money really left some account, so recording is more defensible. Make the choice explicit.

### D2 — Over-repayment silently capped (Medium, CONFIRMED)
`DebtRepaymentBottomSheet` enables Confirm for any `parsedAmount > 0` (DebtsScreen.kt:996) and shows no error when it exceeds remaining, unlike `PayWithUpiDialog` which sets `isError` and disables the button (UpiUi.kt:129, 156). `recordDebtRepaymentAtomic` does `rawMag.coerceAtMost(remaining)` (LedgerDatabase.kt:1282).
Scenario: remaining is 3,000; the user types 5,000 (for example includes interest or a rounded-up payment). It records 3,000 and says "Repayment recorded" or "Debt settled", and the other 2,000 vanishes without a word.
Fix: mark the field as error and disable Confirm when `amount > remaining` (or ask whether to record the excess as ordinary income/expense).
Related: the UPI flow checks the cap only before launching; if remaining changed during the payment (sync from another phone), the actual money paid exceeds the recorded amount, again silently.

### D3 — Direction swap blocked after the sheet has already closed (Medium, CONFIRMED)
`DebtsScreen.kt:531-532` closes the editor right after calling `vm.updateDebt`. `updateDebtAtomic` returns `DIRECTION_LOCKED` before saving anything (LedgerDatabase.kt:317-319), so any other edits made in the same session (name, note, amount, due date) are lost. The user only sees a status message: "Part of this debt is repaid, so lent and borrowed cannot be swapped".
Fix: disable the "I Lent / I Borrowed" toggle in the editor when `remaining < total`, with an inline reason. Alternatively save everything except direction.

### D4 — "None / Don't affect balance" on an existing debt does nothing to the ledger (Medium, CONFIRMED)
In `updateDebtAtomic` the opening transaction is moved with `accountId = moveTo?.id ?: opening.accountId` (LedgerDatabase.kt:345). If the user edits a debt that has an opening transaction and picks "None / Don't affect balance" (DebtsScreen.kt:714-721), the debt's `accountId` becomes null but the opening transaction (and its balance effect) stays on the old account. The label promises something the code does not do. Also, the "Create initial ledger transaction" toggle is hidden in edit mode (DebtsScreen.kt:734), so a debt created without a transaction can never get one later.
Fix: in edit mode, hide or disable the "None" chip when an opening transaction exists (or offer "remove the ledger entry"), and offer adding the transaction if none exists.

### D5 — "No UPI app" path is unreachable and the confirmation dialog appears anyway (Medium, SUSPECTED)
`UpiUi.kt:160`: `launcher.launch(Intent.createChooser(...))`. `createChooser` never throws `ActivityNotFoundException` when no handler exists; the system chooser shows "No apps can perform this action" and returns `RESULT_CANCELED`. The launcher callback unconditionally sets `returned = true` (UpiUi.kt:76-78), so the user gets "Did the payment go through? ... Yes, record it" even though nothing happened. `onNoApp()` (the "No UPI app was found on this phone" message) is effectively dead code. The same dialog also shows when the user simply backs out of the chooser.
Safe, because nothing is recorded without "Yes", but misleading. Fix: check `packageManager.queryIntentActivities(pay, 0)` first (the manifest already declares `<queries>` for the `upi` scheme), call `onNoApp()` if empty; show the confirmation only when `resultCode != RESULT_CANCELED` or word it neutrally ("Back from your payment app. Did it go through?"). Needs a device to confirm chooser behaviour.

### D6 — Delete does not schedule a sync (Low, CONFIRMED)
`LedgerViewModel.kt:1665-1671` upserts `deletedAtEpochMs` with `pendingSync = true` but never calls `SyncWorker.enqueueWhenOnline(app)`; `addDebt`, `updateDebt`, `recordDebtRepayment`, `saveDebtUpiId` all do. The delete only syncs when something else triggers a sync, so another phone keeps showing the debt until then.

### D7 — No idempotency on rapid taps (Low, SUSPECTED)
"Confirm Repayment", "Yes, record it", "Save split" and "Save Debt" call the VM and close the sheet in the same click handler; Compose does not debounce. A fast double tap before recomposition would enqueue two coroutines. For repayments the second is capped to the remaining amount (usually a harmless no-op or a second partial). For Save split/Save Debt it creates duplicates (double lent, double expense). Fix: disable the button after the first click, or guard in the VM.

### D8 — Reducing total below the repaid amount silently settles (Low, CONFIRMED)
`updateDebtAtomic` accepts any total >0. `refreshLinkedRecords` then clamps remaining to 0 and sets CLOSED (LedgerDatabase.kt:244-245). Repayment transactions can then sum to more than the debt's total. There is no warning, and the status message is simply "Debt record updated". The reverse works as a re-open (raising the total reopens a closed debt), but there is no visible "reopen" action.

### D9 — Own UPI ID lost on dismiss (Low, CONFIRMED)
`AskToPayDialog` saves `myUpiId` only in the Share handler or the Close button (UpiUi.kt:208-209, 219-222). `onDismissRequest = onDismiss` (line 178) drops it when the user taps outside or presses back. They must retype each time.

### D10 — QR generated on the main thread per keystroke (Low, CONFIRMED)
`remember(link) { QrImage.draw(it) }` runs during composition. `QrImage.draw` encodes and fills 720x720 = 518k pixels with per-pixel `matrix.get`. While typing a UPI ID, every prefix that matches the regex yields a new link and a fresh bitmap. Probably 20-50 ms hitches, not freezes. Fix: draw at 400-512 px, or debounce, or use `produceState` on `Dispatchers.Default`.

### D11 — Hide-balances not honoured in UPI dialogs (Low, CONFIRMED)
The list masks amounts (`vault.hideBalances`), but `AskToPayDialog` shows the amount in the title and message, and the pay dialogs show the amount in clear. Probably acceptable (user is acting on it) but inconsistent with the privacy toggle.

### D12 — Share failures are silent (Low, CONFIRMED)
`shareRequest` wraps everything in `runCatching` and drops the exception (UpiUi.kt:228-241). If FileProvider or the chooser fails, the user sees nothing. Also, the QR PNG (it contains the user's UPI ID) stays in `cache/exports` for at least 10 minutes and until the next `purge`, which only runs on the next share.

### D13 — Initial-transaction toggle defaults ON (Low, CONFIRMED)
For a new debt the first account is preselected and the toggle is ON (DebtsScreen.kt:619-625). A user who just wants to track "Ravi owes me 500" will deduct 500 from their first account without having chosen it. Helper text is shown ("Deducts from selected account balance"), but the default is the risky one. Consider requiring a deliberate account pick.

### D14 — Uncaught exception path in split (Low, SUSPECTED)
`splitBillAtomic` uses `check(added)` inside `withTransaction` (LedgerDatabase.kt:1210), which throws `IllegalStateException` (rolling the transaction back, which is the intended all-or-nothing). `LedgerViewModel.splitBill` (lines 1634-1646) has no try/catch, so an exception would crash the app rather than show "The bill could not be split". `createDebtAtomic` only returns false for blank name or non-positive amount, which `BillSplit.problem` already screens, so it is practically unreachable today. Defence in depth: catch in the VM.

### D15 — Selection state keyed on `accounts` (Low, CONFIRMED)
`selectedAccountId by remember(existing, accounts)` (DebtsScreen.kt:619) and in the repayment sheet (871). If the accounts flow emits a changed list (a notification capture or sync updates a balance) while a sheet is open, the chosen account resets to the default. The UI state flow only emits when content differs, so it is rare.

### D16 — No overdue treatment (Low, CONFIRMED)
The due date appears only as grey "Due Mar 3, 2026" in the subtitle (DebtsScreen.kt:386). Past-due active debts are not highlighted and the list is ordered by `updatedAt`, not by due date. Reminders do exist via Dates/Nudges, but the screen where the user manages money owed gives no visual cue.

### D17/D18/D19/D20 (see table)
- D17: `payeeName.trim().take(50)` could split an emoji's surrogate pair, producing "?" in `pn`. Cosmetic.
- D18: `DebtRepaymentBottomSheet` has no `verticalScroll`/`imePadding`, so on a short phone with the keyboard open the buttons can be hidden. (The editor has `verticalScroll`.)
- D19: `SplitBillSheet` title-cases via `toTitleCaseName` but `addDebt`/`updateDebt` store the name as typed; "ravi" and "Ravi" would not match the "known friends" chips (case-sensitive `distinct()` at SplitBillSheet.kt:104).
- D20: Real-world acceptance of person-to-person `upi://pay` intents differs by app (some reject higher amounts or links lacking a merchant code). Needs device testing with GPay, PhonePe, Paytm, BHIM.

## Design/UX notes

- The "nothing recorded until confirmed" principle is well implemented for paying. The Ask-to-pay flow has no confirmation or follow-up, so a friend who pays via QR leaves the debt open until the user remembers to record it manually. A nudge after the due date already exists, but the dialog could suggest "Record repayment" afterwards.
- Split-a-bill only handles "I paid, others owe me". There is no "a friend paid, I owe them my share" (BORROWED) case. Copy states this ("For a bill you paid") so it is honest, but it is a likely user request.
- The editor's account chips mix three meanings (default repayment account, where the opening transaction goes, "don't affect balance"). The same chip row in edit mode behaves differently from create mode (D4). Clarify the labels.
- Closed tab: the cards open the edit sheet, but there is no "Reopen" and the empty state text "settled in full automatically move here" is accurate. Fine.
- Repayment sheet wording "Settlement Account / None (Vault only)" is jargon; "Don't change any account" is clearer.
- The repayment and editor sheets use amount text "Full Amount", "50%": good shortcuts. JPY handled as 0 decimals; other zero- or three-decimal currencies (e.g. KWD) are not supported by `MoneyFormatter.decimalPlaces` anywhere in the app, so not a debts-only issue.
- Accessibility: icon buttons have content descriptions; progress bars have none; the "Record Repayment" button is a 32dp-high chip but wrapped with `minimumInteractiveComponentSize`. OK. The small grey subtitle (11sp) carries Lent/Borrowed and the due date, so it is easy to miss.
- UPI is hard-wired to INR: the button is hidden for other currencies (DebtsScreen.kt:481), and pay-from accounts are filtered to INR (line 551). If the user has no INR account the "Record it from" row is empty and the repayment records vault-only without telling them.

## Test coverage gaps

Existing coverage is good for the DB layer: repayment ledger effects, auto-close, edit moving the opening record, direction lock, repayment edit/delete, random invariant test (`LedgerInvariantTest`), split math and all-or-nothing, UPI link build/injection refusal, QR round trip, `computeDebtSummary`.

Missing:
- UI-level logic in `SplitBillSheet` (uneven shares, `includeMe` false, spare-paise assignment, `mine` going negative) lives in the composable and is untested; extract to `BillSplit` for unit tests.
- No test that over-repayment is capped (and what the user is told), nor for `recordDebtRepaymentAtomic` on a deleted/closed debt.
- No test for `deleteDebt` (soft delete, linked transactions stay, sync flag) or for `updateDebtAtomic` with account `None` or total below paid (D4, D8).
- No test for `saveDebtUpiId`/`saveMyUpiId` validation, `UpiLink` with long or unicode names (D17), or for UPI IDs with unusual-but-valid forms (digits first in the domain is rejected by design).
- No multi-currency debt repayment test (debt in USD, account in INR) through the ViewModel path.
- No test of `MAX_FRIENDS` boundary in `splitBillAtomic` (the check lives only in `problem`, which `splitBillAtomic` does call).
- No Compose/instrumented tests for the Pay-with-UPI confirm flow (activity result -> dialog -> record) or the no-app case (D5).
- `DueDates` has no dedicated tests for debts (past-due, closed debt excluded).

## Cross-feature risks

- Analytics/budgets: debt-linked transactions are excluded by `CashFlow.counts` (linkType non-blank). Any new analytics code that sums transactions without that filter would count lending and repayments as spending. Verified OK today for Forecast (Forecast.kt:215, 253).
- Deleting a debt leaves linked transactions that are excluded from spending forever and look like ordinary rows; the delete confirmation says so.
- Clear-accounts-while-keeping-debts nulls `debt.accountId` (LedgerDatabase.kt:2219-2222), after which D1's default would pick the first account.
- Sync: `upiId` and `unlinkedPaidMinor` travel in `VaultDebtDto`; the repayment amount is rebuilt from linked transactions on every refresh, so a deletion from another phone self-corrects (tested). D6 delays propagation of debt deletes.
- Dates/Nudges: depend on `dueAtEpochMs` and remaining >0; edits via D8 can silently drop a debt's reminders by closing it.
- `refreshLinkedRecords()` rescans all linked transactions, debts and goals on every repayment/edit; fine for current sizes, would need an indexed query for very large histories.

## What is solid

- Money math for debts: remaining is derived from records, not mutated incrementally, with a `unlinkedPaid` base; repaying with and without a ledger record both keep `remaining` consistent; edits and deletions of repayments heal the debt (tests exist).
- All debt mutations run inside a single Room transaction; split bill is all-or-nothing and verified.
- Split math: `equalShares` preserves the total and distributes spare paise; `problem()` enforces sum == total, positive shares, unique names (case/space-insensitive), max 20 friends; domain refuses an unbalanced split again inside `splitBillAtomic`.
- Only the user's share counts as spending; friends' shares are lent, excluded from stats, and appear in Debts.
- UPI link: strict ID regex (no `&`, `=`, `?`, `%`, whitespace), amount built with `BigDecimal` (no float), name and note URL-encoded, INR only; `pa` is never user-encoded; invalid or zero amount returns null and disables the button; tests cover injection.
- "Nothing recorded until you confirm": the payment result is never trusted; recording happens only on the explicit "Yes, record it".
- No inbound `upi` intent filter; the app only queries and launches. Share uses `FileProvider` with a narrow `cache-path`, grants read URI permission via `ClipData`, and purges stale files.
- Due-date handling is timezone-safe (picker UTC-midnight conversion, local-day arithmetic for days left).
- QR is always black on white regardless of theme, and a test decodes it back to the exact link.
- Config changes (rotation) are handled by `configChanges`, so non-saveable `remember` state in the sheets survives rotation.
