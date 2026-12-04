# 08 - Reminders, Dates, Forecast and Stories

Auditor slice: notify/, NudgePlanner, NudgeCopy, DueDates, Forecast, Stories, StoryImage, Notification settings, Dates screen.
Branch `develop`, app v2.2.0. Read-only audit. No code was run.

## Scope & files read
All under `android/app/src/main/java/com/ledgerflow/app/` unless noted.
- `notify/Notifier.kt`, `notify/NudgeWorker.kt` (also holds `NudgeData`), `notify/NudgeActionReceiver.kt`
- `domain/NudgePlanner.kt`, `domain/NudgeCopy.kt`, `domain/DueDates.kt`, `domain/Forecast.kt`, `domain/Stories.kt`
- `util/StoryImage.kt`, `util/ExportCache.kt`, `ui/components/StoriesUi.kt`
- `ui/screens/NotificationSettingsScreen.kt`, `ui/screens/DatesScreen.kt`, `ui/screens/HomeScreen.kt` (story hookup, about 160-200 and 500-520)
- Callers and plumbing:
  - `ui/LedgerViewModel.kt` (dueItems, forecast, reminder actions, nudge settings, confirmSuggested)
  - `LedgerFlowApplication.kt`, `backup/BackupWorker.kt` (tellUser)
  - `service/PayAndTrackCapture.kt` (announce), `service/PayAndTrackNotificationListenerService.kt` (own-package filter)
  - `data/local/LedgerDatabase.kt` (reminder atomics), `LedgerDaos.kt` (NudgeLogDao), `Entities.kt`
  - `domain/FinanceMath.kt` (advanceDueDate, computeBudgets), `domain/CashFlow.kt`
  - `i18n/I18n.kt`, `assets/i18n/hi.tsv`, `AndroidManifest.xml`, `res/xml/file_paths.xml`, `MainActivity.kt` (route handling)
- Tests read: `ForecastTest.kt` (names and structure), `NudgeAndSuggestionTest.kt`.

## How it works (data flow)
**Reminders and nudges**
- `LedgerFlowApplication.onCreate` calls `I18n.apply`, `Notifier.ensureChannels` and `NudgeWorker.schedule`. That enqueues unique periodic work "ledger_nudges" every 2 hours, `KEEP` policy, no constraints or flex.
- `NudgeWorker.doWork` reads the vault and returns early if nudges are off or `Notifier.canPost` is false.
- `NudgeData.input` loads accounts, categories, all active transactions, reminders, planned payments, debts and goals. It then builds:
  - `DueDates.collect` items;
  - budget states via `AnalyticsCalculator.computeBudgets`;
  - a 7-day and prior 7-day spending summary;
  - the pending-review count;
  - the last-entry time;
  - sent keys and `sentToday` from `nudge_log`.
- `NudgePlanner.plan` returns nothing during quiet hours or when nudges are disabled. Otherwise it builds candidates:
  - dues, with per-kind stage offsets;
  - budget 80% and over, once per month;
  - a pending pile every 3 days;
  - a weekly digest on Sunday from 18:00;
  - an idle nudge at 19-21h after 3 or more silent days.
- It drops candidates whose key is already logged, sorts by priority and keeps `3 - sentToday`.
- `NudgeWorker.run` calls `Notifier.post` for each. Only nudges where `post` returned true are written to `nudge_log` (`OnConflictStrategy.IGNORE`).
- `Notifier.post` renders `NudgeCopy` (5 voices). Amounts are formatted and masked when `hideBalances` is on. The notification has a private-visibility public version, an immutable content PendingIntent to `MainActivity` with a route extra, and channel-based importance.
- Detected payments go straight from `PayAndTrackCapture.announce` to `Notifier.captured`.
  - It bypasses the planner and the cap.
  - It goes silent during quiet hours.
  - It adds a "✓ category" action that targets the non-exported `NudgeActionReceiver`. That action requires authentication when app lock is on.
- The receiver runs `confirm()` via `confirmOrUpdateTransactionAtomic` and then shows a receipt.
- `BackupWorker.tellUser` also posts through `Notifier.post` and writes to `nudge_log`.

**Dates screen**
- `LedgerViewModel.dueItems` combines planned, reminders, debts, goals and accounts with a `clock` that advances on foreground.
- Reminders are edited in a bottom sheet.
- `saveReminderAtomic` recomputes `anchorDay`.
- `completeReminderAtomic` finishes a one-off or advances a repeat by one period.
- `afterReminderChange` kicks `NudgeWorker.runSoon` (unique work, REPLACE).

**Forecast and stories**
- `ForecastEngine.compute` runs on `Dispatchers.Default` whenever accounts, transactions, schedules, goals, budgets, categories or the base currency change.
- It builds:
  - a starting pool (spendable accounts plus negative card balances);
  - dated events from planned payments, reminders and debts;
  - detected monthly patterns;
  - an everyday daily rate (90-day lookback, outliers trimmed);
  - a 91-point expected line with an 80% band (1.28 sigma times sqrt of weeks);
  - budget crossing dates, goal ETAs and a pace comparison with last month.
- `Stories.build` turns the forecast into up to 7 cards in 5 voices. Trouble cards sort first.
- `StoriesUi` shows circles, a timed viewer and a chart. `StoryImage` draws a 1080x1920 PNG. Amounts and names are masked unless the user flips "Show amounts when sharing", which is itself disabled when `hideBalances` is on.

## Findings

Severity counts: Critical 0, High 0, Medium 7, Low 15, Nit 3.

| ID | Sev | Status | Where | Summary |
|---|---|---|---|---|
| R-01 | Medium | CONFIRMED | NotificationSettingsScreen.kt:84-91, 132-145 | Permanent permission denial is a dead end |
| R-02 | Medium | SUSPECTED | Notifier.kt:48-56, 111-119; NudgeWorker.kt:130-133 | Nudge to a muted channel counts as "sent" and is never retried |
| R-03 | Medium | CONFIRMED | NudgeActionReceiver.kt:26-37, 49 | Unhandled exception in the receiver coroutine crashes the process |
| R-04 | Medium | SUSPECTED | NudgePlanner.kt:125, 145; NudgeWorker.kt:140-146 | Weekly digest and idle nudge hinge on tiny windows with no catch-up |
| R-05 | Medium | CONFIRMED | Stories.kt:148-153 | "Nothing due" card turns red (BAD) when in-hand money is negative |
| R-06 | Medium | SUSPECTED | Forecast.kt:154-167, 186-197 | Every missed occurrence of a stale schedule is dumped on "today" |
| R-07 | Medium | SUSPECTED | Forecast.kt:252-256, 307-312 | Goal and debt-linked outflows and detected bills are missing from projections |
| R-08 | Low | CONFIRMED | NotificationSettingsScreen.kt:81-82, 138-143 | "Allow in Android settings" row stays visible after the user allows |
| R-09 | Low | CONFIRMED | NotificationSettingsScreen.kt:122; Notifier.kt:159-203; BackupWorker.kt:77-87 | "At most three a day" is not true |
| R-10 | Low | CONFIRMED | BackupWorker.kt:84-85; Notifier.kt:63 | Backup-failure alert posted on the "Payment dates" channel |
| R-11 | Low | CONFIRMED | NudgePlanner.kt:92; DueDates.kt:60-72 | Same bill entered twice gives two notifications and two Dates rows |
| R-12 | Low | CONFIRMED | LedgerViewModel.kt:366-369 | Completing or deleting a reminder leaves its delivered notification |
| R-13 | Low | SUSPECTED | NudgeWorker.kt:128-135, 150 | `runSoon` REPLACE can cancel between post and log, causing a re-alert |
| R-14 | Low | CONFIRMED | LedgerDatabase.kt:592-606 | Completing an overdue repeating reminder advances only one period |
| R-15 | Low | CONFIRMED | NudgePlanner.kt:104-111; Notifier.kt:125-129 | Budget exactly 100% used renders "{left}" as empty |
| R-16 | Low | SUSPECTED | Forecast.kt:178-191, 307-333 | Reminder events ignore account scope; detected bills missing from budget projection |
| R-17 | Low | CONFIRMED | NudgePlanner.kt:172 | An overdue auto-pay is silently never notified |
| R-18 | Low | CONFIRMED | NudgeActionReceiver.kt:35-38 | Failed one-tap confirm silently clears the notification |
| R-19 | Low | CONFIRMED | NudgeWorker.kt:85 | "Idle" ignores pending/auto-captured rows as non-entries |
| R-20 | Low | SUSPECTED | StoryImage.kt:40-68, 74-78 | Shared image can overlap the footer; render and compress on the UI thread |
| R-21 | Low | CONFIRMED | Stories.kt:102, 148, 215; StoriesUi.kt:253 | Copy that does not match the numbers |
| R-22 | Low | CONFIRMED | Several | Untranslated or hardcoded strings and plural nits |
| R-23 | Nit | CONFIRMED | NudgeWorker.kt:77-78, 87 | Fixed 24-hour day arithmetic (DST) |
| R-24 | Nit | CONFIRMED | DatesScreen.kt:301-305 | "Mark done" has no confirm or undo |
| R-25 | Nit | CONFIRMED | HomeScreen.kt:506-508 | Open viewer freezes the stories list but not the forecast |

### Details

**R-01 (Medium, CONFIRMED) - dead end after "Don't allow" twice.**
- On Android 13+ the switch calls `permission.launch(POST_NOTIFICATIONS)`. If the system no longer shows the dialog, the callback gets `granted=false`.
- It shows "Notifications stay off until you allow them" and leaves `nudgesEnabled=false`.
- The only route to Android settings is the `ActionRow` at line 132, gated by `vault.nudgesEnabled && !allowed`. That is false here, so the row never appears.
- Scenario: the user denies twice, then taps the switch again. They get the same toast every time and no way forward.
- Fix: when `shouldShowRequestPermissionRationale` is false after a denial, or `canPost` is false, show the settings row regardless of `nudgesEnabled`. Or open `ACTION_APP_NOTIFICATION_SETTINGS` directly.

**R-02 (Medium, SUSPECTED) - muted channel looks like success.**
- `canPost` checks the runtime permission and `areNotificationsEnabled()`. It does not check the channel (`getNotificationChannel(id).importance == IMPORTANCE_NONE`) or the per-app category block.
- A user who blocks "Payment dates" gets `notify()` swallowed but `show()` returns true. `NudgeWorker.run` then logs the key. The nudge counts toward the 3/day cap and is never retried even if the channel is later re-enabled.
- The settings "Send a test notification" posts via the DUES channel only, so it misreports health of the other channels.
- Fix: make `canPost` take a channel and verify importance, or detect via `NotificationManagerCompat.getNotificationChannel`. Do not log on false.

**R-03 (Medium, CONFIRMED) - process crash risk in the notification button.**
- `scope.launch { try { ... } finally { pending?.finish() } }` has no `catch` and the scope has no `CoroutineExceptionHandler`. A DB error from `confirm()` (locked DB, constraint failure in `confirmOrUpdateTransactionAtomic`) or from `VaultStore.read()` propagates as an uncaught exception on a `Dispatchers.IO` thread and kills the app process.
- Likelihood is low. The blast radius is a visible crash from a notification button, and the same process hosts sync and the listener service.
- Fix: catch `Throwable` (rethrow `CancellationException`), log, and cancel or leave the notification.

**R-04 (Medium, SUSPECTED) - narrow, uncatchable windows.**
- Weekly digest requires `dayOfWeek == SUNDAY && hour >= 18` and not in quiet hours. With the default quiet window 22-8 that is 18:00-21:59, just two runs of a 2-hour periodic worker.
- Periodic work has no flex and no constraints, and Doze or OEM standby can defer it past the window. The key is per ISO week and the day check is Sunday-only, so a missed Sunday is never recovered on Monday.
- The idle nudge has the same shape (19-21h). If the user picks 21-9 quiet, the idle window is 19-20, and if quiet starts at or before 19 it can never fire.
- Fix: allow catch-up (Sunday 18:00 to Monday 12:00, keyed by week), widen the idle window to "first non-quiet run after 18:00", and consider `setInitialDelay`/flex.

**R-05 (Medium, CONFIRMED) - wrong tone and ordering.**
- `Stories.kt:152`: `tone = if (soonTotal > forecast.startMinor) BAD else if (soon.isEmpty()) GOOD else INFO`.
- If the user is overdrawn (`startMinor < 0`, which is possible with overdraft or a negative cash account) and nothing is due (`soonTotal == 0`), `0 > negative` is true. The card reads "7 quiet days. Enjoy" on a red background.
- Because BAD cards sort first (`Stories.kt:287`), it also jumps to the front. The same happens when only date-only reminders (amount 0) are due.
- Fix: require `soonTotal > 0 && soonTotal > startMinor`.

**R-06 (Medium, SUSPECTED) - runaway stale schedules distort the forecast.**
- For a planned expense whose `nextDueAtEpochMs` is in the past, the loop at Forecast.kt:156-167 emits a "today" event for every missed occurrence up to the 400-iteration guard. Reminders do the same up to 100 iterations (186-197). A budget projection has the same shape (Forecast.kt:318-325, take(62)).
- A forgotten daily or weekly bill that was never paid or deleted inflates "today" by dozens of payments and flips `runsOutOn` to today.
- Whether stale non-auto items normally exist depends on the planned-payments slice (does the app roll `nextDue` forward or keep it pending?). Auto-pay rows are normally advanced by the worker.
- Fix: count at most one overdue occurrence per schedule, or cap the catch-up (for example 1 to 3 periods), and surface "stale" items for the user to clear.

**R-07 (Medium, SUSPECTED) - "errs on the careful side" is not fully true.**
- The daily rate excludes every expense with a non-blank `linkType` (Forecast.kt:253). Those are goal contributions, debt repayments and debt openings (`TransactionEntity.LINK_*`).
- Only debts with a due date get one event for the full remaining balance, and goal contributions are never scheduled. A user who saves a fixed amount to a goal every month sees the forecast ignore those outflows entirely.
- Detected monthly patterns are removed from the rate (the `regular` set) and added as events, but only for payee-matched expense groups. Budget projections (Forecast.kt:309-312) exclude `regular` rows from the rate and then add only planned items, so detected bills vanish from budget projections (see R-16).
- Fix: either model goal and debt contributions as scheduled or detected events, or say so in the footer. The current disclaimer only mentions unscheduled income.

**R-08 (Low, CONFIRMED) - stale `allowed`.** `allowed = remember(checked, vault.nudgesEnabled) { Notifier.canPost(context) }`. `checked++` runs immediately after `startActivity` returns, before the user has done anything. There is no `ON_RESUME` hook. After granting in Android settings and returning, `allowed` stays false and the warning row remains until the screen is left or the switch toggled. Fix: key on a lifecycle-resume counter.

**R-09 (Low, CONFIRMED) - footnote overpromises.** The settings footnote says "At most three a day." `Notifier.captured` (detected payments) bypasses the planner cap and is unlimited. Backup-failure alerts also bypass quiet hours and the cap's check, yet they count toward `sentToday` (they write to `nudge_log`) and can use up one of the three slots. Fix: reword ("At most three reminders a day, not counting payments we detect") or count captured ones.

**R-10 (Low, CONFIRMED).** `BackupWorker.tellUser` posts `NudgeChannel.DUES` with route "backup". Users who mute "Payment dates" lose backup warnings. Users who see it will think a bill is due. It also ignores quiet hours and `prefs.dues`. Fix: add a SYSTEM or ALERTS channel.

**R-11 (Low, CONFIRMED).** `Forecast` dedupes a reminder against a planned bill (same title within 20 days), but `DueDates.collect` and `NudgePlanner` do not. A user who has "Rent" as both a scheduled bill and a reminder (the Dates screen invites this) gets two Dates rows and two notifications for each stage. Fix: apply the same title and window dedupe in `DueDates`.

**R-12 (Low, CONFIRMED).** After "Mark done" or delete, `afterReminderChange()` only enqueues sync and `runSoon`. Nothing calls `Notifier.cancel` for the due notification, whose id is `key.hashCode()` of "due:REMINDER:id:date:stage". The delivered "AAJ HAI!" stays in the shade after the user paid.

**R-13 (Low, SUSPECTED).** `runSoon` uses `ExistingWorkPolicy.REPLACE` on "ledger_nudges_now". `afterReminderChange` fires on every save, complete or delete. If one run is cancelled after `Notifier.post` returned true but before `nudgeLogDao().add` executes (suspension point), the next run re-sends and re-alerts. Posting also races with the periodic worker, since the two unique names run concurrently and both read the same log before either writes. `notify()` with the same id replaces silently, but the re-alert can still sound. Fix: use `KEEP`/`APPEND`, or log before posting and roll back on failure.

**R-14 (Low, CONFIRMED).** `completeReminderAtomic` moves a repeating reminder one step from its existing due date, not from today. A monthly premium 3 months overdue stays overdue (and keeps nudging, 7-day window aside) after each "Mark done". The test `repeatingRemindersMoveOnAndOneOffsFinish` only covers the on-time case. Fix: advance until the due date is on or after today (or ask).

**R-15 (Low, CONFIRMED).** Spending exactly equal to the limit gives percent 100 and the warning branch (`spent > limit` is false). `leftMinor = 0`, `money()` returns "" for non-positive amounts, so English reads " left. Let the delivery app rest a little." after trim, "left. Let the delivery…". `copyReadsSensiblyWhenThereIsNoAmount` does not test `{left}`.

**R-16 (Low, SUSPECTED).** Reminders with an amount are subtracted regardless of which account they point at (a loan or investment account is not in the pool), unlike planned payments, which are filtered by `poolIds` (Forecast.kt:150 vs 178-191). Detected recurring bills are absent from `budgetForecasts`. Debt events are not deduped against reminders or planned EMIs for the same debt.

**R-17 (Low, CONFIRMED).** `NudgePlanner.kt:172` returns null for overdue INCOME, GOAL and AUTO_BILL. If an auto-pay failed to record (for example an account problem), the Dates screen shows it red in "Overdue" but no notification is ever sent.

**R-18 (Low, CONFIRMED).** When `confirm()` returns null (already handled, category deleted or deactivated, type mismatch), the receiver calls `Notifier.cancel`. The user tapped "✓ Food" and the notification vanishes with nothing saved and no explanation. Fix: show "Open this record to review it" or keep the notification.

**R-19 (Low, CONFIRMED).** `lastEntry` is the max `createdAt` of any non-PLANNED row, including auto-detected pending-review payments and sync-restored rows. A user whose payment-detection keeps catching UPI payments is never idled, and "entry" in the copy ("{days} days without an entry") suggests manual records.

**R-20 (Low, SUSPECTED).**
- `StoryImage.draw` starts at y=420 and writes the emoji (180f), headline (84f bold), figure (112f), name (56f) and explanation (46f), then jumps to `HEIGHT-250` for the footer without measuring. A 4-line Hinglish/Hindi headline plus a long explanation can reach about 1700px and collide with the footer text.
- `share()` draws a 1080x1920 bitmap and PNG-compresses it on the main thread from a click handler.
- `runCatching` also swallows `CancellationException`.
- The image file persists until the next app start purge (`LedgerFlowApplication.kt:61`); it contains amounts only when the user opted in.

**R-21 (Low, CONFIRMED) - copy vs numbers.**
- The plain voice labels the TIGHT_DAY card "Your lowest day this month" (Stories.kt:102) but the figure is the lowest of the next 31 points, as the explanation at line 215 says.
- "Next 7 days" uses `daysBetween in 0..7` (8 calendar days; Stories.kt:148 and DatesScreen.kt:170).
- The viewer says "Estimate from your last 90 days" for any history of 60 days or more (StoriesUi.kt:253).
- WEEK_SAME is used when last week was 0, so "Consistent, at least!" claims a comparison that does not exist (NudgeCopy.kt:208 and planner line 131-135).
- `lowMinor`/`highMinor` are labelled "If you spend more/less". That is a statistical 80% band, not a user scenario.

**R-22 (Low, CONFIRMED) - i18n and wording nits.** Every `tr(...)` literal in the audited files has a Hindi entry (checked against `hi.tsv`). These items are outside that table:
- `NudgeData` top category fallback `"Other"` (NudgeWorker.kt:80).
- The "Change"/"बदलें" action label is chosen by voice, not app language (Notifier.kt:200). A Simple-English voice in a Hindi app shows "Change".
- `hourLabel` hardcodes "AM/PM".
- The settings preview uses a hardcoded "₹12,000" for any currency (NotificationSettingsScreen.kt:161).
- NudgeCopy "{days} days late" gives "1 days late" (NudgeCopy.kt:55, 153, 262).
- Several jokes are cheeky about money stress ("Wallet therapy", "wallet taps out") despite the file's stated rule. Debt and overdue copy in funny voices deserves a tone review.

**R-23 (Nit).** `todayStart = todayEnd - DAY_MS` and the 7-day windows use fixed 24h arithmetic. On DST days `sentToday` and the weekly totals are off by an hour. India has no DST, so impact is limited to other locales. Fix with `LocalDate.minusDays(n).atStartOfDay(zone)`.

**R-24 (Nit).** "Mark done" on a reminder is one tap with no confirm or undo. For a one-off it permanently hides it from the Dates list (completed rows are filtered out and there is no UI to restore).

**R-25 (Nit).** `StoryViewer(stories = remember { stories }, forecast = shownForecast)`. The stories list is frozen at open, but the forecast used for `money()`, the chart and readiness is live. A transaction landing while the viewer is open can make the chart and the card's text disagree.

## Design/UX notes
- Nudges are off by default (`nudgesEnabled=false`). The Dates screen has a CTA card, which is good. The first-run permission prompt only happens when the user flips the switch, which is the right moment, but see R-01.
- Quiet hours offer only four presets (22-8, 23-7, 21-9, Off). Reasonable, but there is no custom range and the weekly/idle windows are not adjustable (R-04).
- The notification privacy model is good: private visibility with a generic public version, amounts masked when `hideBalances`. Note names (bill titles, debtor names) still show in the unlocked shade and to any app with notification-listener access, since only amounts are masked.
- Per-channel mute is not reflected in settings. A "manage channels" deep link would help.
- Story share defaults to amounts hidden, and the toggle is disabled when balances are hidden. Good default. Footer branding includes "What will your money do next?".
- A forecast and story computation per transaction change loads all active transactions; with large histories this can churn while Home is visible. It is only active while subscribed.

## Test coverage gaps
Existing: planner stage dedupe, quiet/cap/off, long-past dates, budget 80/over, copy completeness across 5 voices and 24 moments, no-amount copy, one-tap confirm rules, reminder repeat/complete/anchor-day, card-due amount, only-shown-are-logged. Forecast: card dues, bills, reminder dedupe, monthly pattern, stopped pattern, rare purchase, budget crossing, learning state, story ordering and voices, dateless reminders, empty records.

Not covered:
- Notifier (channels, canPost, PendingIntent flags, masking, auth-required action), NudgeActionReceiver `onReceive`, `NudgeWorker.schedule`/`runSoon`.
- Weekly digest, idle and pending-pile planner branches; quiet-hour wrap and boundary hours (start == hour, end == hour); DST or non-UTC zones (all tests use UTC).
- Budget exactly at limit; `{left}` blank copy.
- Forecast: overdue schedules, multi-currency, debts (borrowed and lent), goals (ETA and needed per month), horizon edges, negative start, daily/weekly cadences, month-end clamping, planned income, account-scope filters, reminder and debt double counting.
- `Stories`: negative-start tone (R-05), pace card, goal card tone, budget card.
- `StoryImage.draw` and share (masking of names and amounts, overflow).
- BackupWorker nudge sharing the log and cap.

## Cross-feature risks
- **Backup:** `BackupWorker.tellUser` reuses `Notifier.post`, `nudge_log` and the DUES channel (R-09, R-10).
- **Payment detection:** `Notifier.captured` and `NudgeActionReceiver.confirm` write to transactions and balances through `confirmOrUpdateTransactionAtomic`. A change to that function's signature or semantics breaks the one-tap flow. The receiver and `LedgerViewModel.confirmSuggested` share `confirm()`.
- **Reminders and planned payments:** `DueDates`, `Forecast` and the planner each re-implement the "same bill" idea differently (R-11, R-16). Fixing one without the others changes the results people see.
- **Budgets:** `NudgeData` and the Forecast budget projection call separate budget math, one via `computeBudgets` and one via an in-file `share()`. Both are monthly-only and ignore `BudgetEntity.period`.
- **MainActivity route extra:** notification taps use `EXTRA_WIDGET_ROUTE` on an exported activity. External apps can send the same extra and navigate to any registered route. Low impact, but belongs to the app-shell audit.
- **Settings and i18n:** `NudgeVoice.resolve` uses the stored `nudgeVoice`, else the app language or INR. Changing language does not change a stored voice, which is expected but not signposted.
- **Sync:** reminder fields (`anchorDay`, kind strings) pass through sync. `DueKind.entries.firstOrNull` silently maps unknown kinds to OTHER.

## What is solid
- Receiver is `exported=false`. The PendingIntents are `FLAG_IMMUTABLE` and explicit. Extras are validated and the action re-checks the transaction state (pending review, not deleted, account present, category kind matches type). The test covers once-only and no double-count.
- On Android 12+ with app lock on, the action sets `setAuthenticationRequired`. Below that it is omitted.
- The own-package filter in the notification listener prevents LedgerFlow's own "Payment of ₹x" nudges from being re-captured as payments.
- Quiet-hours logic handles wraparound and equal hours. Stage selection uses the closest applicable notice so a missed run is not double-sent. Per-stage keys include the due date, so a repeating reminder gets fresh keys.
- Log-only-if-shown plus `IGNORE` insert makes retries safe. Log pruning at 500 days is present.
- Copy rendering is literal (no re-expansion of placeholders inside user-entered names). Missing amounts degrade to "payment"/"भुगतान". Voice selection is seed-stable per event.
- All `tr(...)` strings in the audited UI have Hindi entries.
- `daysBetween` uses `LocalDate` in the supplied zone, so DST does not skew day counts. The date picker handoff is timezone-safe (`PickerDates`).
- Forecast: card limits are not counted as cash, pool-internal transfers net to zero, outlier purchases are trimmed, income is only counted when scheduled or detected, and the band widens with sqrt(time). The monthly-pattern detection requires consistent gaps (25-35 days) and amounts (within 20% of the median) and stops if a pattern lapses more than a week.
- Story sharing: amounts and the budget or goal name are hidden unless explicitly opted in, and the toggle is forced off when balances are hidden.
