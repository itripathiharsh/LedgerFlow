# Transaction Inbox and approval: architecture, policy feasibility, gaps

Branch `fix/remaining`. Nothing is pushed. No production Supabase change, migration, signing change or SMS permission was made.

## 1. What already exists (verified in code and by tests)
| Requirement | Today | Where |
|---|---|---|
| Detection never posts a transaction | A detected payment is stored as a `transactions` row with `reviewStatus = PENDING_REVIEW` and a notification fingerprint (`isCapturedAwaitingReview`). | `Entities.kt`, `PayAndTrackCapture.kt` |
| Detection never moves balances | Such rows are excluded from balances, cash flow, forecast and sync upload. | `CashFlow.kt`, `Forecast.kt`, `LedgerSyncRepository.kt` |
| Approval creates one movement, atomically | `confirmOrUpdateTransactionAtomic` flips PENDING to CONFIRMED and applies the amount in one DB transaction. Repeating it with the same values does not move money again (test). | `LedgerDatabase.kt` |
| Edit before approval | The Review sheet edits amount, account, payee, type, category, date and time, notes, then Confirm. Editing does not create a second row. | UI + `confirmOrUpdate...` |
| Reject | "Delete" soft-deletes the candidate; no balance change (test). | `softDeleteTransactionAtomic` |
| De-duplication | By UPI reference id, notification key, then a fingerprint; same reference from a second channel is one candidate (test). | `upsertDetectedPaymentAtomic` |
| Survives restart | Candidates are Room rows (test reopens an on-disk DB). | Room |
| Privacy | OTP/PIN/code messages are never candidates (tests). Raw notification text is not stored. | `NotificationParser` |
| No SMS access | The manifest requests no SMS or call-log permission (guard test added). | `AndroidManifest.xml` |
| Separate controls | Notification access is its own Android setting plus the "Detect payments" switch and disclosure in the app. | Settings |

Evidence: `TransactionInboxGuaranteesTest` (16 tests) and `PaymentDirectionTest` (3) on top of the earlier `PaymentDetectionRegressionTest`.

### Bug found and fixed while writing these tests
A payment the user rejected (soft-deleted) came back as a NEW pending candidate when the same payment, with the same UPI reference, arrived again through a different notification key or channel (for example a bank alert after the Google Pay alert). Cause: the reference look-up in `upsertDetectedPaymentAtomic` ignored deleted rows, and the fingerprint rule only matched the identical alert. Fix: new read-only query `findRemovedDetectedByReferenceId` and a check in step 2 of `upsertDetectedPaymentAtomic` that treats a removed detected row with the same reference, direction and amount as a duplicate. A refund quoting the same reference (opposite direction) is still captured. No schema change. Test: `aRejectedCandidateDoesNotComeBackWhenTheSameAlertIsSeenAgain` (failed before, passes after). Limit: it only works when the alert carries a UPI reference; alerts without one still rely on the notification key and fingerprint.

## 2. Gaps against the requested Transaction Inbox
| Gap | Needs | Decision / risk |
|---|---|---|
| A dedicated Inbox screen | Today candidates appear under the Records "Pending" tab and a Home "payments to review" card. A named Inbox with a count badge is UI work. | No data change; safe to build next. |
| Distinct states: Approve / Edit / Reject / Review later | Reject is a soft delete; "Review later" is just leaving it pending. A real REJECTED state (so a rejected alert is remembered and never re-offered) and an audit trail need a new column or a new table. | **Room migration** (additive). Needs approval. |
| Source type (SMS vs notification) and parsing confidence | New fields. | Room migration. |
| Payee / contacts list with "add unknown person" | New table. | Room migration, product design. |
| Manual entries "require approval or save directly" setting | Manual pending rows today move money (by design); a setting that holds them back needs separate semantics from captured candidates. | Product decision, then a flag. |
| Sync of candidates | Candidates are local-only by design (never uploaded). Keeping that is the privacy-safe default. | Decision if you want cross-device inbox. |
| SMS as a source | See section 3. | Blocked on Play approval. |
| Transfer as a detected direction | Parser yields Income or Expense only. | Parser work plus tests. |

## 3. SMS and Google Play feasibility (researched 2026-12-05)
Sources: Google Play Help, "Use of SMS or Call Log permission groups" (https://support.google.com/googleplay/android-developer/answer/9047303), the Permissions Declaration Form pages, and Android Developers Blog "Reminder: SMS/Call Log policy changes" (https://android-developers.googleblog.com/2019/01/reminder-smscall-log-policy-changes.html).
- SMS permissions (READ_SMS, RECEIVE_SMS, RECEIVE_MMS, RECEIVE_WAP_PUSH) are restricted. The normal route is to be the default SMS, Phone or Assistant app. LedgerFlow is not and should not become one.
- Google lists limited exceptions reviewed case by case through the Permissions Declaration Form in Play Console. Search results show SMS-based transactions (such as UPI) and SMS-based budgeting / money management among them, and mention a July 2026 policy update that names SMS-based money management. I could not confirm the exact current wording on the live page; the owner must read it in Play Console before declaring.
- Requirements if pursued: a declaration form with a core-functionality justification and a demo video; review can take weeks; no alternative methods to derive SMS data; do not store or share more SMS data than needed; may only read messages the feature needs.
- Conclusion: SMS is feasible only after Play approves a declaration. Until then LedgerFlow must not declare the permissions in the manifest (a unit test now enforces this). Distribution outside Play (the `direct` flavor, GitHub APK) is not bound by Play policy but still needs the in-app opt-in and disclosure described below.
- If approved, design rules: a separate opt-in screen for SMS (distinct from notification access) explaining exactly what is read; read only senders that look like banks/UPI and only messages that parse as payments; discard everything else immediately; never store message bodies (keep amount, direction, payee, reference, date); never process OTP/PIN/password messages (the parser already rejects them); candidates from SMS go to the same Inbox.
- Not done: no SMS permission, receiver or code was added.

## 4. Real-device finding that shapes the design
On the test phone Google Pay delivered a notification for an incoming ₹20 (captured as a pending candidate) but none for an outgoing ₹2 (only a reward notification). Outgoing payments therefore need another source. SMS would cover this, which is the main product reason to pursue the Play declaration; until then, Smart Paste / Share-to-Track and manual entry remain the way.

## 5. Proposed phases
1. (no schema change) Inbox screen over the existing pending candidates; Approve / Edit / Reject / Later actions wired to the current atomic functions.
2. (needs approval) Additive Room migration: candidate state (PENDING / REJECTED), source type, confidence, payee table; remember rejections so they are never re-offered; migration test.
3. (needs Play approval) SMS source behind its own opt-in.
4. (product decision) Manual-entry approval setting; cross-device candidates.
