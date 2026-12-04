# Fix report 07 - Payment detection and Pending Review

Branch `fix/payments`. All regression tests are in `android/app/src/test/java/com/ledgerflow/app/PaymentDetectionRegressionTest.kt`
(prefix `pNN_` = finding id). Two existing tests encoded the old "pending rows move balances" behaviour and were updated
(`LedgerDatabaseRobolectricTest.pendingReviewLifecycle_...`, `LedgerWidgetRobolectricTest.smartPasteProcessor_...`).

## Design decisions (read these first)

**D1 - Pending captured payments move no balance (P-10).** A payment captured from an alert (pending, with a notification
fingerprint) is no longer applied to the account when captured; it is applied exactly once when the user confirms it
(`recordTransactionAtomic` / `withAppliedAmounts` skip such rows; `Entities.isCapturedAwaitingReview()`).
Reasons: sync never uploads pending rows, so the old behaviour left the cloud balance reflecting payments the cloud never saw;
a mis-matched account was debited before anyone looked. `CashFlow.counts` and the Forecast "past" walk-back skip these rows too, so
totals agree with balances. Rows the user typed in without a category (quick-add overlay) are also "pending" but carry no fingerprint and
keep moving money as before.
*Existing installs:* captured-pending rows applied by earlier versions keep the `appliedMinor` they carry, are counted in cash flow, and
are reversed normally on delete/edit/confirm, so no balance changes silently on upgrade; they just behave as before until reviewed.
Residual: a backup/sync restore of an old pending row that lost `appliedMinor` would be treated as unapplied (edge case, not reachable from normal use).

**D2 - Detection stays OFF until the privacy notice is accepted (P-09).** `capturePaymentDetailed` now requires
`payAndTrackEnabled && notificationDisclosureAccepted` for notification captures (paste / share / Smart Paste are user actions and unaffected).
Existing installs: `notificationDisclosureAccepted` was written to the vault whenever the user went through the in-app dialog, so users
who enabled access through the app keep working; users who granted Notification Access directly in Android settings (never saw the dialog)
are paused until they turn "Detect payments" on, which now shows the disclosure first. Settings/Accounts show "Paused"/"Detection Paused" in that state.

**D3 - Cross-source duplicates are flagged, not silently dropped (P-01, P-02).** The "same amount + merchant within 2 minutes" silent drop is gone
(it also matched confirmed/manual rows and blank merchants). Real redelivery is still deduplicated (same notification post time -> same fingerprint,
including after the user deleted the row; same reference id + direction + amount). Alerts that may describe one payment are kept and flagged:
`PossibleDuplicates.find` (same type/currency/amount, <=5 min, references not contradicting) drives a warning card in the review sheet, and such rows
are excluded from "Confirm all suggested", the per-row Confirm button on Home and the notification one-tap confirm.
This is safe because of D1 (an extra pending row costs nothing until confirmed).

## Findings

| ID | Verdict | What changed | Regression test | Notes |
|----|---------|--------------|-----------------|-------|
| P-01 | FIXED | D3 + P-03: `PossibleDuplicates.kt`; `PaymentCaptureUi` warning; `HomeScreen`/`RecordsScreen` pass it; Home bulk/one-tap and `NudgeActionReceiver.confirm` skip flagged rows | `p01_paymentAppAndBankAlertsForOnePaymentAreFlaggedNotDropped` | Needs device confirmation of real alert formats, but the guard is format-independent |
| P-02 | FIXED | Removed `findRecentDuplicate` rule from `upsertDetectedPaymentAtomic` (+ DAO query); fingerprint now includes the exact post time for notifications (hour bucket for pasted text); (same-key reposts keep the existing repost-within-10-minutes rule)| `p02_twoSameShopPaymentsAMinuteApartAreBothKept`, `p02_aBlankMerchantAlert...`, `p02_captureTellsNotificationsApartByPostTime`, `p02_theSameNotificationDeliveredAgain...` | Deleted notification redelivered (listener rebind) is not resurrected (`findByFingerprintEvenIfDeleted`). Unchanged by design (existing tests): identical text reposted under the SAME notification key within 10 minutes is still treated as a repost |
| P-03 | FIXED | `referenceIdPattern` needs `\b`, understands `reference`/`number`; `extractReferenceId` scans all matches for one with a digit | `p03_referenceIdIsFoundAfterTheWordReference` | |
| P-04 | FIXED | Manual/Share/Smart Paste rows are `MANUAL` (cloud CHECK already allows it); `SupportedPaymentApps.isAutoDetected` used by the Records filter and Accounts counter; legacy `GPAY_AUTO`+"Smart Paste" rows count as manual | `p04_pastedAndSharedRowsAreNotTaggedAsAutoDetected` | No migration needed |
| P-05 | FIXED | `SmartPasteOutcome.NeedsConfirmation.rawNote` removed; trampoline passes an empty note and tag `MANUAL` (was `IMPORT`) | `p05_p17_smartPasteFallbackCarriesNoRawTextAndIgnoresPromos` | The overlay still uses what the user types as the merchant (existing quick-add behaviour) |
| P-06 | FIXED | Unreadable ISO code after a bare number -> IGNORED; supported code after a bare number is honoured; CAD/AUD/SGD recognised; `$` follows a dollar base currency | `p06_unreadableCurrencyIsIgnoredNotRecordedAsBase`, `p06_dollarSignFollowsADollarBaseCurrency` | |
| P-07 | FIXED | Listener: `onListenerDisconnected` -> `requestRebind`; captures run on a process-lifetime scope (no cancel on destroy) with one retry | `p07_aFailedCaptureIsTriedOnceMore` | Rebind / OEM behaviour needs device testing; no queue for notifications missed while access was off (Android does not replay them) |
| P-08 | FIXED | Reference-id duplicate only when same direction and same money (`findAllByReferenceId` + `sameDirectionAndMoney`) | `p08_aRefundQuotingTheOriginalReferenceIsANewIncomeRow` | |
| P-09 | FIXED | D2: gate in `PayAndTrackCapture`; Accounts/Settings switches show the disclosure first; status labels use the combined state | `p09_detectionReadsNothingUntilThePrivacyNoticeWasAccepted` | UI paths not covered by a Compose test |
| P-10 | FIXED | D1 + bank hint no longer taken from the merchant; generic hints (Savings, Credit Card...) must equal the whole account name | `p10_*` (6 tests) | Share preview copy now says nothing changes until confirmed |
| P-11 | FIXED (partly by design) | `MainActivity.sharedTextOf` reads a CharSequence | `p11_sharedTextIsReadEvenWhenTheSenderUsesASpannable` | Sharing a screenshot is not supported (would need OCR, a new feature) |
| P-12 | FIXED | `AlertDate.parse` dates a pasted alert by an unambiguous date it contains (<=60 days old, not future); identical paste within the hour is one payment | `p12_aPastedAlertIsDatedByWhatItSays`, `p12_alertDateParsingKeepsOnlyTrustworthyDates` | Ambiguous `03/04/2026` is ignored on purpose |
| P-13 | FIXED | `(?<![A-Za-z])` before currency tokens | `p13_currencyWordNeedsABoundary` | |
| P-14 | NOT-A-BUG | Corrected-amount repost without a reference stays a separate row | `p14_aCorrectedAmountOnAReusedKeyWithoutReferenceIsKeptAsASeparateRow` | Merging two different amounts on a reused key would lose a real payment; the code's stated policy is "when unsure, keep a spare row". With D1/D3 the spare row moves no money and is flagged when the amounts match. With a reference id the corrected-amount update already works (existing lifecycle test) |
| P-15 | FIXED | Failure wording is ignored only when it is in a general-remark sentence without an amount and another sentence reports a completed payment | `p15_failureWordInASideRemarkDoesNotDropACompletedPayment` | |
| P-16 | FIXED | New actions `IGNORED_NOT_A_PAYMENT` / `IGNORED_FAILED_PAYMENT`; `CANCELLED_BY_FAILURE` only when a row was removed; VM messages updated | `p16_*` | |
| P-17 | FIXED (dedupe part NOT-A-BUG) | Fallback prefill requires money-movement context and rejects promos/reminders (`NotificationParser.isPromotionOrReminder`) | `p05_p17_...` | The overlay save is an explicit user action, shows the amount/account, and is not silent, so no dedupe was added. Entry currency follows the chosen account by design |
| P-18 | FIXED | Trampoline waits 2.5 s for focus on Android 10+ (450 ms before); scope cancelled in `onDestroy` | `p18_clipboardFallbackWaitsLonger...` | Lock-on behaviour (confirm dialog after unlock) is by design and visible to the user |
| P-19 | FIXED | Accounts card, privacy dialog copy now say the one-tap Confirm buttons use the suggested category with no purpose (+ Hindi) | `TranslationTest` | |
| P-20 | FIXED | `isOsListenerEnabled` parses `ComponentName`s | `p20_listenerEnabledMatchesTheComponentNotASubstring` | |
| P-21 | NOT-A-BUG | none | - | `announce` only runs when nudges and captured-nudges are on (`PayAndTrackCapture.announce` guard), after the package allow-list, on an IO thread; no correctness or privacy impact. A cache would be new code for an unmeasured cost |

## Touched shared files (kept surgical)
`FinanceMath.kt` (NotificationParser/AccountMatcher only), `LedgerDatabase.kt` (`upsertDetectedPaymentAtomic`, `withAppliedAmounts`, one condition in `recordTransactionAtomic`, enum), `LedgerDaos.kt` (two DAO queries added, one removed), `Entities.kt` (one helper method, no schema change), `CashFlow.kt` / `Forecast.kt` (one condition each).
No Room schema change, no Supabase migration needed (`MANUAL` is already an allowed `source_tag`).

## Notes for the owner / other fixers
- Sync fixer: pending captured rows now have `appliedMinor = null`; `transactionTotalsByAccount`/`recomputeBalances` already skip null-applied rows, so balances and sync agree.
- Stats/budget fixer: pending captured rows with an account are now excluded from `CashFlow.counts` until confirmed (previously only unassigned ones were).
