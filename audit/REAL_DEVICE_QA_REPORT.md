# Real-device QA report (IN PROGRESS)

Status: partial. Only the cases marked PASS below were actually executed. Everything else is NOT TESTED or BLOCKED. Nothing was pushed, merged or deployed.

## Device and build
| Item | Value |
|---|---|
| Device | motorola edge 50 Pro (serial ending 8M), 1220x2712, density 382 |
| Android | 16 (SDK 36), wired USB, ADB authorized |
| Branch / commit | `fix/remaining` @ `5f2eb0a`, working tree clean |
| Automated checks on this commit | 497 tests, 0 failures; lint 0 errors / 120 warnings; unsigned release APK built |
| Installed build | `app-direct-debug.apk` (33,488,679 bytes), built 2026-12-05 21:31 |
| Package / version | `com.ledgerflow.app.dev`, 2.2.0-dev, versionCode 23 (debug variant, "LedgerFlow Dev") |
| Real app | `com.ledgerflow.app` 2.2.0 (code 23) is installed on the phone and was NOT touched |

## Installation
| Case | Result | Note |
|---|---|---|
| Fresh install of Dev app beside real app | PASS | `adb install -r` Success; both versions confirmed with dumpsys |
| Launch + onboarding screen | PASS | `01-first-launch.png`, `02-onboarding-filled.png` |
| Upgrade of the existing real app | BLOCKED | Needs the release signing key; keys are off limits. Not attempted. |

## Executed test cases
| # | Case | Result | Evidence / observed value |
|---|---|---|---|
| 1 | Onboarding: name + INR, no email (local only) | PASS | Reaches Home, net worth ₹0.00, default Cash Wallet. `03-home-empty.png` |
| 2 | Create Savings account with ₹10,000 | PASS | Net worth ₹10,000.00 = assets. `05-account-created.png` |
| 3 | Add expense ₹500 (Dining) on that account | PASS | Balance 10,000 -> 9,500; net worth 9,500 |
| 4 | Add income ₹1,000 | PASS | Balance 9,500 -> 10,500. `07-after-income.png` |
| 5 | Force-stop and relaunch | PASS | Net worth still ₹10,500.00 |
| 6 | Logcat scan (crash buffer, FATAL, ANR) | PASS | No crashes/ANRs. `logcat-session1.txt` |
| 7 | Memory | INFO | 233 MB PSS after the above |
| 8 | Search: normal term, no-match term, special characters | PASS | "Expense" shows only that record; "zzqq" shows "No matching records"; `%25` and quote characters match nothing, punctuation-only shows all (by design); no crash. `10-search-special.png` |
| 9 | Edit transaction (expense 500 -> 300) | PASS | Records: spending -₹300, net +₹700; Home net worth ₹10,700.00 |
| 10 | Pending payment does not move balance | PASS | see UPI section |
| 11 | Light mode and dark mode (Records screen) | PASS | Both render with readable text and no clipping; phone set back to dark afterwards. `14-light-mode.png`, `15-dark-mode.png` |
| 12 | Delete transaction, transfers, currencies, card repayment, analytics percentages, budgets, rotation, network loss, Android 12+ splash | NOT TESTED | still to do |

## Bugs / observations
| ID | Severity | Observation |
|---|---|---|
| QA-1 | Low | Name "QA Tester" shows as "Hi, Qa": capitals of the first name are lowercased (not yet fixed) |
| QA-2 | Info | Dev build shows a "Test Ad" banner; expected for the debug variant (sample ad unit) |

## Transaction Inbox work (2026-12-05, evidence is automated tests; not yet re-tested on the phone)
Design, policy research and gap list: `audit/TRANSACTION_INBOX_DESIGN.md`.
- Bug found by a new test and fixed in code: a rejected detected payment could come back as a new pending candidate when the same UPI reference arrived again through another notification or channel. Fix in `upsertDetectedPaymentAtomic` (+ read-only query `findRemovedDetectedByReferenceId`), no schema change. Regression test `aRejectedCandidateDoesNotComeBackWhenTheSameAlertIsSeenAgain`: failed before, passes after. Limit: needs a UPI reference in the alert.
- New `TransactionInboxGuaranteesTest` (16 tests, pass): detection moves no balance; approval applies once and a repeat approval changes nothing; edit-then-approve makes one record with the edited amount; reject changes no balance; incoming candidate adds money only after approval; unknown account and missing recipient are kept, not invented; same reference seen twice (SMS-style plus notification-style) is one candidate; same notification key posted twice is one; a pending candidate survives closing and reopening an on-disk database; HDFC/SBI/ICICI/Axis-style outgoing and incoming wordings parse with the right direction, amount and reference; OTP/PIN messages never become candidates; the manifest requests no SMS or call-log permission.
- Not done: dedicated Inbox screen, REJECTED/"later" states, payee list, manual-entry approval setting, SMS source (all need a decision, a migration or Play approval; see the design doc). Not re-tested on the phone after the fix: the installed Dev app is the earlier build.

## Build and checks after the fix (current branch, uncommitted at the time of the run)
Full suite 516 tests, 0 failures, 0 skipped; lint 0 errors / 120 warnings / 4 hints (forced fresh run); unsigned release APK built 23:31.

## NOT TESTED yet
Edit/delete account and transaction, transfers, multiple currencies, card repayment and overpayment, account merge, categories/subcategories, duplicate prevention, analytics and percentages on device, budgets and alerts, search (incl. large data), dark/light, rotation, small screen, Android 12+ splash, network loss, background/foreground, reminders, large-dataset performance.

## BLOCKED by design
- Signup / login / sync / multi-device / conflicts: the Dev build has sync switched off (no `DEV_SUPABASE_*` keys) so test data never reaches the production project. Needs a separate test Supabase project and your approval.

## UPI test (Phase 3), run 2026-12-05 about 22:10
You enabled notification access and made the ₹2 payment yourself. I did not start any payment and never saw a PIN or OTP.

| Check | Result | Evidence |
|---|---|---|
| Notification access for Dev app | PASS | Settings shows "On"; `enabled_notification_listeners` lists the service; log: listener "already bound" (`08-payment-detection-settings.png`) |
| "Detect payments" switch | PASS | Switch on in Settings (same screenshot) |
| Payment detected, pending entry created | **FAIL (no entry)** | Records shows 2 records only (my test income and expense); Pending / Auto-Detected tabs empty; Home has no pending card (`09-records.png`) |
| Exactly one pending entry | FAIL | zero entries |
| Amount / direction / account / time / description | NOT TESTED | nothing was created to inspect |
| Balance unchanged before approval | PASS (trivially) | QA Savings still ₹10,500.00 |
| Confirmation flow | NOT TESTED | nothing to confirm; no confirmation action was taken |
| Sync to backend / other device | BLOCKED | sync off in Dev build |

### Update 22:15: a real pending entry did arrive, but not the ₹2
After the checks above, Records showed **Pending (1)**: payee "Mr KSHITIJ TRIPATHI", **+₹20.00 (money received)**, source Google Pay, "Pending Review", 10:15 PM, "Needs category", account "Unassigned Account". Home shows "1 payment to review" (`11-records-after-edit.png`, `12-home-with-pending.png`).
| Check on that entry | Result |
|---|---|
| Detected from a real Google Pay notification | PASS (the app captured it itself; I created nothing) |
| Exactly one pending entry | PASS (Pending (1)) |
| Balance unchanged before approval | PASS: net worth ₹10,700.00 = 10,000 - 300 + 1,000, the ₹20 is not included |
| Direction | Shown as income (+₹20.00); whether the real payment was a credit was not independently checked |
| Account | "Unassigned Account" by design until you choose one |
| Not confirmed | No confirmation action was taken; waiting for your approval |
It is not known whether this ₹20 is related to your ₹2 test. The outgoing ₹2 to your brother still has NO entry.

### Root-cause investigation: why the outgoing ₹2 was not detected
You confirmed: the ₹2 was an outgoing payment made by you; the ₹20 was an incoming payment, which LedgerFlow detected. The ₹20 entry is valid and is left pending.

| Stage | Finding | Evidence |
|---|---|---|
| Notification delivery | **Most likely cause.** Android's notification history shows Google Pay posted only "You earned a reward! / Tap to reveal" at 10:10 PM. No "paid" notification from Google Pay is listed. | Read on the phone (screenshot not kept: it also showed unrelated private notifications) |
| Listener / filtering | Not the cause. Listener bound, Detect payments on, Google Pay is on the supported list, and the incoming ₹20 from the same app and listener was captured. Capture code has no direction-specific filter (`PayAndTrackCapture.kt`). | log "already bound"; `Settings` screenshot; code read |
| Parsing / classification | Not the cause. New `PaymentDirectionTest` (3 tests, pass): incoming ("X paid you ₹20.00", "sent you", "received from") parse as income; outgoing ("You paid ₹2 to X", "₹2 paid to X", "Paid ₹2.00 to X", "You sent ₹2.00 to X", "Payment to X ₹2.00", "₹2 sent to X") parse as expense with the right amount; the reward text is ignored. Existing tests already cover "Paid ₹…" and "You paid ₹…". | `PaymentDirectionTest` |
| Reward notification | Correctly ignored (no amount, no payment wording) | test above |

Confidence and limits: the notification history lists only dismissed notifications, and it also does not list the ₹20 notification that WAS captured, so the absence of an outgoing notification there is strong but not conclusive evidence. The wording of a real outgoing notification could not be seen, because none was found. The test payloads are representative inputs I wrote, not captured text.

No code defect was found in detection, so there is no code fix. Options that need your decision: (a) use Smart Paste / Share-to-Track for outgoing payments, (b) add your bank's UPI app (`com.infrasofttech.centralbankupi`, Central Bank UPI) to the supported list, but only if that app actually posts payment notifications, which is unknown, (c) leave outgoing Google Pay payments as a documented limitation.

Earlier notes on the cause (superseded by the table above):
- Google Pay (`com.google.android.apps.nbu.paisa.user`) is on the app's supported list and was the app that ran at payment time. Central Bank UPI (`com.infrasofttech.centralbankupi`) is also installed and is NOT on the supported list; it is unknown which app made the payment.
- Google Pay's only active notifications are an "offers_rewards" one and its group summary. No payment-success notification is visible. Android hides the contents (private lock-screen setting), so the text could not be read.
- The log buffer had already rolled over, so the moment of the payment was not captured. The app does not log what it receives.
- The app reads notifications only; it has no SMS access by design, so a bank SMS cannot trigger detection.
- Conclusion: detection did not create an entry for this payment. Whether the cause is "Google Pay posted no success notification", "a different, unsupported app was used" or a bug in the parser is NOT yet determined. Needs the app name and the notification wording (see questions in chat). The payment must not be repeated.


## Universal approval and dashboard redesign (2026-12-06, Dev build on the phone, not pushed)
Build: 530 tests, 0 failures; lint 0 errors / 120 warnings; unsigned release APK built 01:03. Installed Dev build: debug APK built after the last code change. Real app untouched.

| # | Case | Result | Evidence |
|---|---|---|---|
| 1 | New dashboard: account carousel first, compact Net worth second, Pending card third, rest of Home kept | PASS | 17-dashboard-fixed.png, 20-dashboard-pending-1.png |
| 2 | Swipe between accounts (2 accounts), dots and "2 of 2" | PASS | 18-carousel-second-account.png |
| 3 | Typed expense is held: balance and net worth unchanged, spending unchanged, Pending card shows 1 | PASS | 19, 20 (net worth stayed 10,720.00) |
| 4 | Pending screen shows amount, type, account, payee, category, date/time, source (Manual) and the four actions | PASS | 21-pending-screen.png |
| 5 | Approve posts once; Home updates | PASS | 10,720 -> 10,620; spent +100; pending empty (22) |
| 6 | Pending survives force-stop and restart; balance unmoved | PASS | 23 (10,620 unchanged, 1 payment to review) |
| 7 | Reject: no balance change, entry removed | PASS | 24; balance stayed 10,620 |
| 8 | Edit amount before approving | PASS after fix | First attempt FAILED: the Edit sheet forced re-picking a category the entry already had. Fixed (typed entries keep their category); retest 25 -> 40 gave 10,620 -> 10,580 once |
| 9 | Tap a card opens account details | PASS | 28 |
| 10 | Light and dark mode | PASS | 27-dashboard-light.png (dark is the other screenshots) |
| 11 | Credit card / loan card styling, other currencies on a card, 30 accounts, one account only | NOT TESTED ON DEVICE | Logic covered by unit tests (isDebtAccount, dot window); the phone has only Cash and Savings in INR |
| 12 | Review later | NOT TESTED ON DEVICE | Session-only reordering; no data change |

Observations:
- The earlier test payment of +20 (Mr KSHITIJ TRIPATHI) is no longer pending: it is confirmed under Freelance & Business on QA Savings. I did not confirm it; it happened between sessions on the phone, presumably by you.
- The Reject confirmation button is labelled "Delete" (shared dialog). Cosmetic, not changed.
- Real notification path was not re-triggered in this round (no payment made).

## Release readiness
Not assessed yet; testing is incomplete.

## Customizable Home, 3-per-view carousel, language-matched stories (Dev build, Motorola Edge 50 Pro)

| Check | Result |
|---|---|
| Account cards show three tiles per view (2 accounts + Add tile) | Pass |
| Customize Home opens from the header slider icon | Pass |
| Net worth switched off, block disappears from Home | Pass |
| Chart set to Category pie; total (₹440) matches Spent | Pass |
| Account order: moving QA Savings up puts it first on Home | Pass |
| Story circle label: English "Learning", Hinglish "Seekh rahe", Hindi "सीख रहे" | Pass |
| New screen strings translate in Hindi | Pass |
| Reminders in the Dev app | Off by default; come-back nudge verified by unit tests only, not by waiting on a real notification |
| Ads | Release build compiles in no ad unit; Dev build shows test banner only (guard test) |

Not verified on device: a 4+ account carousel (only 2 accounts in the test data), the come-back notification arriving on the phone.
