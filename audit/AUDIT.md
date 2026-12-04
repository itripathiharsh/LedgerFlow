# LedgerFlow v2.2.0 — consolidated app audit

Date: 2026-12-05 · Branch audited: `develop` (= v2.2.0 + uncommitted dev-build changes)
Method: 14 read-only auditors, one per feature area. Each traced the real code, read the tests, and wrote a report in this folder.
Nothing was built, run on a device, or changed. The live Supabase project was not inspected.

## Headline

- **351 findings: 0 Critical, 10 High, 108 Medium, the rest Low/Nit.** No finding says the app loses money in everyday single-phone use.
- The money core is sound. All amounts are stored as whole minor units (`Long`), all 8 Room migrations match their schemas with no destructive fallback, split-bill/UPI/convert-basket logic checks out, and RLS is correct on every synced table. No secrets in the repo or git history.
- The risk sits at the edges: **multi-device sync**, **things that get deleted or imported with no safety net**, **half-failures that look like success**, and **UI copy that promises more than the code does**.
- Severity labels come from the auditors. I spot-checked four High findings in the source (S-01, SEC-1, W-01 and the R-02 code path) and they hold. The rest are not independently verified. Items marked SUSPECTED need a test or device to confirm.

| # | Area | Report | High | Med | Total |
|---|---|---|---|---|---|
| 1 | Accounts, balances, FX | [01](01-accounts-balances-currency.md) | 0 | 6 | 21 |
| 2 | Records & categories | [02](02-records-categories.md) | 2 | 9 | 26 |
| 3 | Budgets, bills, auto-pay, goals | [03](03-budgets-bills-goals.md) | 0 | 7 | 17 |
| 4 | Debts, split, UPI | [04](04-debts-split-upi.md) | 0 | 5 | 20 |
| 5 | Investments & analytics | [05](05-investments-analytics.md) | 1 | 14 | 30 |
| 6 | Shopping & voice | [06](06-shopping-voice.md) | 1 | 9 | 33 |
| 7 | Payment detection | [07](07-payment-detection.md) | 1 | 9 | 21 |
| 8 | Reminders, forecast, stories | [08](08-reminders-forecast-stories.md) | 0 | 7 | 25 |
| 9 | Import / export / backup | [09](09-import-export-backup.md) | 1 | 10 | 30 |
| 10 | Cloud sync, Supabase, backend | [10](10-sync-supabase-backend.md) | 2 | 9 | 23 |
| 11 | Updater, security, release | [11](11-updater-security-release.md) | 1 | 4 | 24 |
| 12 | Data layer & ViewModel | [12](12-data-layer-viewmodel.md) | 0 | 7 | 25 |
| 13 | Widgets | [13](13-widgets.md) | 1 | 5 | 19 |
| 14 | UI/UX, i18n, accessibility | [14](14-ui-ux-i18n-accessibility.md) | 0 | 7 | 37 |

## The 10 High findings

| ID | Area | What | Status |
|---|---|---|---|
| S-01 | Sync | A phone with a wrong/future clock wins every conflict. The 0011 trigger trusts `client_updated_at` unclamped and drops older edits with `RETURN NULL`; the sender still sees success, so the other phone's real edit is lost silently. | Code verified |
| S-02 | Sync | One rejected row blocks that whole table's upload forever (no row isolation, bare HTTP code shown). Realistic trigger: restoring a backup or importing the app's CSV made under another cloud account (RLS 403 on id collision). | Reported |
| SEC-1 | Security | `VaultStore.read()` returns a default state on any decrypt failure and the next `update()` writes it over the vault: PIN lock dropped (fail-open), currency reset, onboarding replayed, cloud session lost. A `.corrupt` copy is saved, so recovery is possible, but the app does not use it. How often a transient keystore error happens is unknown. | Code path verified |
| W-01 | Widgets | Quick-entry expense with no category is saved as PENDING_REVIEW; sync never uploads pending rows, so these entries stay on one phone. The app's own add flow does not do this. | Code verified |
| R-02 | Records | Income saved without a category is filed under "General", an expense category; it shows as General in income analytics and editing forces a re-pick. | Reported |
| R-01 | Records | The auto-category rules dialog lists only the first 5 rules; newer rules still apply but cannot be seen or deleted. | Reported |
| AN-1 | Analytics | Default "This month" compares a partial month with the same number of trailing days of the previous month (Dec 1–5 vs Nov 26–30), so arrows and "biggest changes" mislead early every month. | Reported |
| P-01 | Payments | The same payment seen through two apps (e.g. Google Pay + bank) is not de-duplicated, and the assigned row moves the balance immediately, so spending can be double counted. | SUSPECTED |
| IE-01 | Import | CSV/JSON import has no preview and no undo. Positive amounts with no Type column import as INCOME; rows with no Account column go to the first account, not named in the result. Balances move silently. | Reported |
| SV-01 | Voice | Manifest `<queries>` lacks the speech `RecognitionService` entry with targetSdk 36, so `isRecognitionAvailable` may return false and disable voice entirely. | SUSPECTED |

## Cross-cutting themes (where several reports meet)

1. **Sync integrity (reports 10, 12, 13, 4, 7, 1).** Wrong-clock wins (S-01); one bad row blocks a table (S-02); timeouts counted as success so never retried (S-03); `markSynced` without an `updatedAt` guard loses edits made mid-upload (S-04); account-switch guard bypassed if first sync never finished (S-07). Also: debts, goals, shopping and reminders do not sync but the transactions they create do, so a second phone sees orphan transactions (DL-05); pending rows are not uploaded but the balance they changed is (P-series); `deleteDebt` never enqueues a sync; widget pending entries never upload (W-01). *This is the single biggest weakness.*
2. **Dangling references after category delete (12, 2, 6).** "Preserve history" leaves auto-rules, budgets, planned bills and shopping defaults pointing at a deleted category; rules keep filing new expenses under it (DL-01, R-03/04, SV-05).
3. **Fake or stale FX shown as live (1, 10).** When the live source fails, the backend's hard-coded baseline rates come back, are labelled "Live ECB" and overwrite good cached rates; the source is never shown to the user (F1, F2, `fx.ts`).
4. **Lost updates and silent half-failures (12, 1, 4, 8, 13).** Account edits read-then-replace the whole row outside a transaction (DL-02/F7). Repayment/contribution to a removed account skips the ledger entry yet the UI says "recorded" (DL-04). No exception handling around ViewModel DB writes, the nudge action receiver, or the widget save, so a DB error crashes the app (DL-03, R-03, W-04).
5. **Duplicate actions.** No double-tap guard on bill Record/Skip (a monthly rent can post twice), debt save/confirm, and widget save (P1, D-series, W-04).
6. **Numbers that disagree across screens (1, 5).** Net worth includes excluded accounts on Home/Accounts but not in Analytics; the Reports card "Investments and insurance" includes holdings but "Net worth" does not; CSV rows don't add up to their header totals; total-budget math double-counts parent and child budgets (F6, AN-2, AN-3, B1/B2).
7. **Copy that promises more than the code does (3, 4, 8, 14, 2).** "Posts automatically when due date arrives" (auto-pay only runs when the app starts/resumes); "At most three a day" (payment alerts bypass it); "None / Don't affect balance" (leaves the opening entry on the old account, and repayment defaults it back on); "all 11 data sections" (there are 12); Automatic Must/Need/Want "infers rent as Must" (it can never infer Must); Safe-to-Spend ignores upcoming bills.
8. **Destructive actions with a thin safety net (9, 14, 6).** "Delete Everything" is two taps with no typed confirm or back-up-first, and leaves plaintext auto-backup copies that can still be shared (IE-03); delete flows make no safety copy; "Clear done" deletes with no confirm or undo; restoring an older backup soft-deletes all current debts/goals/lists/reminders (IE-10); a truncated newest backup file passes the completeness check and restore never falls back (IE-04).
9. **Hindi/Indian-user fit (14).** Messages built in data/domain layers, all three widget overlays, and the "updated" notification are English-only (I18N-01/02). INR amounts are grouped western-style (₹1,234,567.89) not lakh/crore (UX-01). Hindi terms are inconsistent ("Debt" vs "Debts", "Net worth").
10. **Security and hardening (11, 14, 13).** Vault fail-open (SEC-1); app lock can be disabled or the PIN replaced with no re-authentication (SEC-2); exported `MainActivity` crashes on an unchecked `extra_widget_route` extra (NAV-02, any app can trigger it, no data exposure); exported `WidgetBootReceiver`; lock fires after any external trip over 10 s such as the file picker, and on language change (UX-04); `rememberSaveable` password written to the saved-state bundle (STATE-02).
11. **Release engineering (11).** CI never builds the release variant, so R8 rules go untested; the signing key is a single copy with no verified backup; the updater fallback URL lives on `main`; the signing script rewrites tracked files on the locked branch; the new `.dev` strings file is untracked.

## Recommended fix order

**Wave 1 — protect data and money (do first):** S-01 (clamp client timestamps server-side), S-02/S-03/S-04/S-07 (sync robustness), SEC-1 (never overwrite on decrypt failure; restore from `.corrupt`), W-01 and the paste/fallback merchant leak (P-05), DL-01 (category delete clean-up), double-tap guards, IE-01 (import preview + undo), FX fallback labelling (F1/F2).
**Wave 2 — wrong results users will see:** R-01, R-02, AN-1 and the report/total mismatches, P-01/P-02/P-03/P-08 payment dedupe, D1–D5 debt fixes, budget math B1–B3, goal-delete leftovers (G1), reminders permission dead-end (R-01 in report 8), update/relock behaviour (UX-04, NAV-01).
**Wave 3 — honesty and polish:** correct the copy listed in theme 7, i18n + INR grouping, accessibility items, confirmations for sign-out/base-currency/delete-all, error handling around ViewModel writes.
**Release engineering in parallel:** make CI build `release`, fix or quarantine `LedgerInvariantTest` (it times out even on v2.2.0 and now also runs on `develop`/`release` because of my CI trigger change — see REL-1), back up the signing key.

Each wave should land as small reviewed commits on `develop` with a regression test per fix, then be tested on the Dev app before anything goes to `release`.

## Limits of this audit

Static reading only: no device, no emulator, no live Supabase inspection, no UPI app or notification-listener testing. SUSPECTED items are unproven. Counts and severities are the auditors' own and some Medium/Low items overlap between reports (same root cause found from two sides, e.g. DL-01/R-03, F1/fx.ts). `LedgerInvariantTest` has been failing since before this work.

## Housekeeping found while auditing

`WORKFLOW.md` previously said `main` would be retired; that was wrong (the installed app fetches its update manifest from `main`). Fixed.
