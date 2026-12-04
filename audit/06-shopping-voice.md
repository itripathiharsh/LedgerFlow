# 06 - Shopping Lists & Voice (audit)

Auditor slice: ShoppingListsScreen, ShoppingUnits, VoiceShoppingParser, SpokenAmountParser, VoiceShoppingOverlayActivity,
Convert Basket to Expense, list totals, shopping widget interactions, microphone permission handling.
Read-only audit; nothing was built or run. "CONFIRMED" = traced in code with a concrete scenario (not executed).
"SUSPECTED" = plausible, needs a device or test.

## Scope & files read
All under `android/app/src/main/java/com/ledgerflow/app/` unless noted.
- `ui/screens/ShoppingListsScreen.kt` (all 1585 lines)
- `domain/ShoppingUnits.kt`, `domain/VoiceShoppingParser.kt`, `domain/SpokenAmountParser.kt`, `domain/Plurals.kt`, `domain/AmountText.kt`
- `domain/FinanceMath.kt` (`summarizeShoppingList` ~L1322, `parseDecimalToMinor`, `sanitizeDecimalInput`, `formatEditableDecimal`)
- `ui/LedgerViewModel.kt` (shopping block L1823-2024, `setBaseCurrency` L611, flows L312-316)
- `data/local/LedgerDatabase.kt` (shopping atomics L1724-2048, `recordTransactionAtomic` L137, `convertShoppingPrices` L2319, category delete L1630-1700, clear-data L2175)
- `data/local/Entities.kt` (Shopping*), `LedgerDaos.kt` (Shopping DAOs), `data/sync/LedgerSyncRepository.kt` (shopping DTOs and restore)
- `widget/VoiceShoppingOverlayActivity.kt`, `widget/WidgetShoppingActionReceiver.kt`, `widget/WidgetListPickerActivity.kt`,
  `widget/SpendShoppingWidgetProvider.kt`, `widget/LedgerWidgetCoordinator.kt` (snapshot + shopping RemoteViews), `widget/QuickTransactionOverlayActivity.kt` (only the SpokenAmountParser caller)
- `MainActivity.kt` (widget deep-link handling), `AndroidManifest.xml`, `security/VaultSecurity.kt` (`VaultStore`, `LockGate`)
- Tests: `FinanceMathTest` (parser/unit/summary), `LedgerDatabaseRobolectricTest` (convert + voice add), `LedgerWidgetRobolectricTest`,
  `MediumRegressionTest`, `FollowUpRegressionTest`, `AuditRegressionTest` (SpokenAmountParser).

## How it works (data flow)
- Tables `shopping_lists` (title, defaultCategoryId, lastConvertedTxId, lastConvertedSignature) and `shopping_items` (name, quantityValue/Unit/Label,
  estimatedPriceMinor, checked, soft-delete). Prices have no currency: they are read in the vault base currency and converted when the base currency
  changes (`convertShoppingPrices`). Lists are device-local (not cloud-synced; included in vault backup/restore), although the code still sets `pendingSync` and enqueues `SyncWorker`.
- UI: `ShoppingListsScreen` reads `vm.shoppingLists` / `vm.shoppingItems` (Room `observeActive`), computes totals via `AnalyticsCalculator.summarizeShoppingList`
  (sum of `abs(estimatedPriceMinor)`), edits through VM -> `*Atomic` DB helpers.
- Convert Basket to Expense: sheet prefilled with sum of estimates (user edits "Actual Paid Amount"), picks account + category ->
  `convertShoppingItemsToExpenseAtomic` (single `withTransaction`): validates account, builds a signature
  (list|amount|currency|category|id:name:qty:price per item), compares with `list.lastConvertedSignature` (one slot) and the existing tx, then
  `recordTransactionAtomic` (EXPENSE, `-amount`, FX applied by `withAppliedAmounts`, balance applied) and stores signature/txId on the list. Items are kept.
- Voice/Quick add: only reachable from the Shopping widget ("+ Add Item" -> `VoiceShoppingOverlayActivity`, opens in MANUAL mode; Voice List is a chip).
  `SpeechRecognizer` -> transcript -> `VoiceShoppingParser.parse` -> `addParsedShoppingItemsAtomic` (target list = passed id, else most recently updated list, else new "Shopping List" with Groceries default).
- Widget: `LedgerWidgetCoordinator.loadSnapshot` picks the list from `vault.widgetListSelections[widgetId]`, else the most recently updated list. Rows toggle via
  `WidgetShoppingActionReceiver` -> `toggleShoppingItemCheckedAtomic`. List switch via `WidgetListPickerActivity` (writes vault). `LedgerFlowApplication` invalidation tracker refreshes widgets on table changes.
- `SpokenAmountParser` is used only by the Quick Transaction overlay (not by shopping).

## Findings

Severity counts: Critical 0, High 1, Medium 9, Low 18, Nit 5.

| ID | Sev | Status | Where | Summary |
|---|---|---|---|---|
| SV-01 | High | SUSPECTED | `AndroidManifest.xml:18-23`, `VoiceShoppingOverlayActivity.kt:351` | No `<queries>` for `android.speech.RecognitionService`; `isRecognitionAvailable` can return false on API 30+ |
| SV-02 | Medium | CONFIRMED | `VoiceShoppingOverlayActivity.kt:324-331, 387-389, 572-578, 636-640` | Mic permission denial / unavailable engine gives no feedback; mic becomes a dead button |
| SV-03 | Medium | SUSPECTED | `ShoppingListsScreen.kt:157-164`, `LedgerViewModel.kt:312` | Widget "open list" deep link can be consumed before the lists flow has emitted |
| SV-04 | Medium | CONFIRMED | `ShoppingListsScreen.kt:564`, `LedgerViewModel.kt:1949-1957` | "Clear done" deletes all checked items with no confirm and no undo |
| SV-05 | Medium | CONFIRMED | `ShoppingListsScreen.kt:1366-1368`, `LedgerDatabase.kt:1641-1699` | Convert sheet can book the expense to a deleted category |
| SV-06 | Medium | CONFIRMED | `VoiceShoppingParser.kt:193-198` (used at `LedgerDatabase.kt:2008,2015`) | `normalizeKey` strips Devanagari vowel signs -> unrelated Hindi items collide and are silently dropped |
| SV-07 | Medium | CONFIRMED | `SpokenAmountParser.kt:19-24` | Without a currency word the largest number wins, so quantities beat prices ("500 grams paneer for 80" -> 500) |
| SV-08 | Medium | CONFIRMED | `LedgerWidgetCoordinator.kt:254-265`, `LedgerDatabase.kt:1960-1976` | Widget with no stored selection (and overlay with no list id) follows "most recently updated list", which every tick/add changes |
| SV-09 | Medium | CONFIRMED | `LedgerDatabase.kt:2013-2020` | Voice add drops a same-name unchecked item silently, even when the quantity differs |
| SV-10 | Low | CONFIRMED | `ShoppingUnits.kt:44,85-96` | "1 pieces", "3 jar", plural handling incomplete |
| SV-11 | Low | CONFIRMED | `VoiceShoppingOverlayActivity.kt:229-235` vs `LedgerDatabase.kt:1996` | Manual quick-add creates a list with no default category; voice path sets Groceries |
| SV-12 | Low | CONFIRMED | `VoiceShoppingOverlayActivity.kt:236-248` | Toast says "Added" even if `addShoppingItemAtomic` returned null |
| SV-13 | Low | SUSPECTED | `VoiceShoppingOverlayActivity.kt:135,144,192,223` | `MainScope()` without handler; `saveInFlight`/`saving` never reset on failure |
| SV-14 | Low | CONFIRMED | `LedgerViewModel.kt:1853-1866` | `deleteShoppingList` is two non-atomic writes |
| SV-15 | Low | CONFIRMED | `ShoppingListsScreen.kt:1443-1457` | Convert sheet shows prices/sum unmasked when "hide balances" is on |
| SV-16 | Low | CONFIRMED | `LedgerDatabase.kt:1920` | Converted expense is always dated "now"; no date field |
| SV-17 | Low | CONFIRMED | `ShoppingListsScreen.kt:1365` | Default pay-from account = oldest account; no empty-accounts hint |
| SV-18 | Low | CONFIRMED | `ShoppingListsScreen.kt:782-786` | Checked-only scope silently falls back to the whole list if nothing is checked any more |
| SV-19 | Low | CONFIRMED | `ShoppingListsScreen.kt:1359-1366` | Sheet state resets when `estimatedSum` / `accounts` change underneath it |
| SV-20 | Low | CONFIRMED | `LedgerDatabase.kt:1868-1895` | Duplicate guard has one slot and ignores time; false positive on a recurring weekly basket, false negative on A-B-A |
| SV-21 | Low | CONFIRMED | `ShoppingListsScreen.kt:278`, `LedgerDatabase.kt:2181` | "Logged" pill stays after the expense is deleted from Records |
| SV-22 | Low | CONFIRMED | `VoiceShoppingParser.kt` (multiple) | Number words stop at twelve; "an apple", "one apple", "a half kilo", "tomatoes one kg", "quarter kg" mis-parse |
| SV-23 | Low | CONFIRMED | `VoiceShoppingParser.kt:115,119,122` | Filler/delimiter gaps ("I need milk", "to my grocery list", decimal-comma locales) |
| SV-24 | Low | CONFIRMED | `VoiceShoppingOverlayActivity.kt` (whole), `WidgetListPickerActivity.kt` | Overlay and picker strings are hard-coded English, not `tr()` |
| SV-25 | Low | CONFIRMED | `VoiceShoppingOverlayActivity.kt:306-311` | Cloud speech by default (no `EXTRA_PREFER_OFFLINE`), recognizer locale = device locale but parser is English-only |
| SV-26 | Low | SUSPECTED | `LedgerWidgetCoordinator.kt:488,500,546,676` | PendingIntent request codes use `appWidgetId % 20/50`; ids 20/50 apart collide |
| SV-27 | Low | CONFIRMED | `WidgetShoppingActionReceiver.kt`, `LedgerWidgetCoordinator.kt:116-117, 313-336` | Widget item names are never masked, and checkbox taps bypass the app lock |
| SV-28 | Low | CONFIRMED | `LedgerViewModel.kt:1893,1925,1953,2000` | `SyncWorker.enqueueWhenOnline` for data that is not synced; inconsistent (create/delete/toggle don't call it) |
| SV-29 | Low | SUSPECTED | `AndroidManifest.xml:71-80` + permission flow | `noHistory` overlay + runtime permission dialog may kill the overlay on some devices |
| SV-30 | Low | CONFIRMED | `ShoppingListsScreen.kt:917-922` | New-list sheet re-seeds selected category whenever categories emit |
| SV-31 | Low | CONFIRMED | `SpokenAmountParser.kt:8` | "10k", "1.234", words ("two hundred"), years/dates can give a wrong amount |
| SV-32 | Low | SUSPECTED | `ShoppingListsScreen.kt:308-318, 881-902`, `VoiceShoppingOverlayActivity.kt:585-587` | Accessibility: ~30dp icon targets, mic description does not reflect state, double toggle semantics on rows |
| SV-33 | Low | CONFIRMED | `ShoppingListsScreen.kt:1357,1372`, `LedgerViewModel.kt:1982` | No ceiling on item price; sum of estimates can exceed `maxSafeMinor` but is not validated |
| SV-34 | Nit | CONFIRMED | `LedgerViewModel.kt:2020` | `setWidgetShoppingListSelection` is dead code; stale selections for deleted lists are never cleaned |
| SV-35 | Nit | CONFIRMED | `ShoppingUnits.kt:25-29,43-44` | `piece` and `pieces` are two different stored units; `normalizeUnit("pcs")` gives the plural form |
| SV-36 | Nit | CONFIRMED | `ShoppingUnits.kt:107-120` | Legacy-label parser mis-reads "1/2 kg", "1,000 g" |
| SV-37 | Nit | CONFIRMED | `LedgerDatabase.kt:2023-2035` | Every unitless voice item gets quantity "1" and a "1" pill |
| SV-38 | Nit | CONFIRMED | `ShoppingListDao.observeActive` ORDER BY updatedAt | Overview reorders on every tick/add; no length caps on names |

### Details

**SV-01 (High, SUSPECTED) - voice may be unavailable on Android 11+.** `targetSdk = 36`. The manifest `<queries>` block only declares the `upi` VIEW intent.
Android's package-visibility rules require `<queries><intent><action android:name="android.speech.RecognitionService"/></intent></queries>` for
`SpeechRecognizer.isRecognitionAvailable()` to see the recognizer service. Without it the call commonly returns false. Then `speechAvailable=false`,
no recognizer is created, mic taps do nothing (see SV-02), and there is no message. `context.md` says dictation was verified on an API 34 emulator; that may have been typed text or a device where visibility was lenient.
The same pattern is used in `QuickTransactionOverlayActivity.kt:329,381` (voice amount entry), so one fix covers both. Fix: add the `<queries>` entry; show an explicit "Speech recognition not available on this device" status when `speechAvailable` is false.

**SV-02 (Medium, CONFIRMED) - dead mic.** `permissionLauncher` callback (L324-331) only sets `hasAudioPermission`; on denial nothing is shown and `statusLabel` still reads "Tap Mic to speak items...".
After "Don't ask again" (or two denials) `launch(RECORD_AUDIO)` returns immediately with `granted=false`, so tapping the MicOff icon (L572-573) or the "Mic" button (L638) does nothing forever.
If `speechAvailable` is false the mic branch `else if (speechAvailable)` (L577, L639) is skipped silently. `onError` (L367-370) shows one generic string for every error code (no-match, network, busy, insufficient permissions).
Scenario: first launch from widget in default Voice mode, user denies -> sees an idle sheet with no explanation. Fix: set status text on denial, offer "Open app settings" when `shouldShowRequestPermissionRationale` is false, map `onError` codes, keep the typed field as the documented fallback.

**SV-03 (Medium, SUSPECTED) - deep link to a specific list lost on cold start.** `LaunchedEffect(initialListId, lists)` (L157-164) calls `onConsumeInitialList()` unconditionally, even when `lists.any { it.id == initialListId }` is false.
`vm.shoppingLists` is `stateIn(..., WhileSubscribed(5000), emptyList())` and nothing else on Home collects it (only Settings does), so the first composition of this screen sees an empty list.
Result: tapping the widget header/"+N more items" while the app is not running opens Shopping Lists overview, not that list, and the id is cleared so it never retries. Fix: only consume when the list was found, or when the flow has loaded (e.g. `lists.isNotEmpty()` or a loaded flag).

**SV-04 (Medium, CONFIRMED) - destructive tap without guard.** `TextButton(onClick = { vm.clearCompletedShoppingItems(activeList.id) })` soft-deletes every checked item immediately. Single delete and Clear All both confirm; this does not, and sits next to the "Hide" toggle.
Natural post-conversion step, easy mis-tap, no undo (only a status message). Fix: confirm dialog or snackbar Undo.

**SV-05 (Medium, CONFIRMED) - deleted category pre-selected.** Category deletion with `PRESERVE_HISTORICAL_REFERENCE` leaves `ShoppingListEntity.defaultCategoryId` untouched (lists are only re-pointed inside the `REASSIGN_TO_TARGET` branch, L1692-1698).
`ConvertShoppingExpenseBottomSheet` seeds `selectedCategoryId = list.defaultCategoryId ?: ...` (L1366-1368) without checking it is in `expenseCats` (active only), so the user can press "Save Expense" and the transaction is written with a soft-deleted `categoryId`.
Overview cards still show the deleted category's breadcrumb (they use `categoriesIncludingDeleted`). Fix: validate against `expenseCats`; clear the list default when its category is deleted in either strategy.

**SV-06 (Medium, CONFIRMED) - Hindi/Indic items collide.** `normalizeKey` does `replace(Regex("[^\\p{L}\\p{N}\\s]"), "")`. Devanagari vowel signs and virama are Mn/Mc, not `\p{L}`, so they are deleted.
"चीनी" (sugar) and "चना" (chana) both normalise to "चन"; "दाल"/"दूल" etc likewise. In `addParsedShoppingItemsAtomic` (L2013-2020) and `parse()` (L187) the second item is treated as a duplicate and dropped without notice.
The app is India-oriented (atta, paneer, lakh) and recognition uses the device locale. Fix: strip punctuation with `[\p{P}\p{S}]` instead, or use `[^\p{L}\p{M}\p{N}\s]`.

**SV-07 (Medium, CONFIRMED) - wrong amount from voice.** With no currency word/symbol the parser chooses `maxByOrNull { it.value }`. "bought 500 grams paneer for 80" yields amount 500, note "bought grams paneer for". "Uber 12 km 240" works, "paid 15 jan 500" works, but any quantity larger than the price (grams, ml, pages, km) wins.
Existing tests only cover "2 coffees 300" and "40 rupees for 100 grams". The amount is placed in the field for review, but a quick one-tap user will save the wrong figure. Fix: prefer a number following "for"/"of"/"rs" or the last number, and de-prioritise numbers directly followed by a unit word (g, kg, ml, km, minutes...).

**SV-08 (Medium, CONFIRMED) - which list does the widget show?** `selectedListId` comes from the vault only if the user used the switcher; otherwise `lists.firstOrNull()` ordered by `updatedAtEpochMs DESC`.
Every `toggleShoppingItemCheckedAtomic`, add, edit, clear or convert bumps the parent list's `updatedAtEpochMs` (e.g. L1972-1973). Scenario: widget shows "Weekly Groceries" (never switched); user ticks one item of "Hardware" in the app -> the widget re-renders as "Hardware".
Also, the list id baked into the "+ Add Item" PendingIntent is `snapshot.activeListId`, so items are added to whatever the widget currently shows. The overlay's own fallback (`getMostRecentActive`) has the same drift. Picker highlights `lists.first()` as selected in the same state (L170) which is consistent but equally unstable.
Fix: on first render persist the chosen list into `widgetListSelections` (or order by `createdAt`/an explicit pinned flag).

**SV-09 (Medium, CONFIRMED) - voice duplicates by name only.** Existing unchecked "Atta (2 kg)" and spoken "5 kg atta" -> key "atta" already present -> `skipped++`, quantity not updated or merged. The final toast only says "Added N items" (or "Items already exist" if nothing was added), so skipped items are not reported when others were added (L204-208). Within one utterance `parse()` also drops the second of "2 kg atta and 1 kg atta". Fix: report skipped names; consider merging/updating quantity or letting the user choose.

**SV-10 (Low).** `normalizeUnit("pcs") = "pieces"`; `pluralizeIfNeeded` returns the unit unchanged when value == 1.0, so a voice "one piece of cake" (`"1 pcs"` -> unit "pieces") renders "1 pieces". Reverse: "3 jar", "2 pack", "2 dozen"(ok), "5 bag" are not pluralised (the unit test passes only because it feeds "jars"). Store singular canonical forms and pluralise at display time.

**SV-11 (Low).** Manual path creates `ShoppingListEntity(... )` with `defaultCategoryId = null` (L229-235); voice path (`addParsedShoppingItemsAtomic`) sets Groceries. Convert sheet then defaults to the first expense category instead of Groceries.

**SV-12 (Low).** `launchSaveManual` ignores the `ShoppingItemEntity?` returned (null when the list was deleted between resolve and insert, or blank name) and always toasts `Added "$name" to $addedTitle`.

**SV-13 (Low, SUSPECTED).** `kotlinx.coroutines.MainScope().launch { withContext(IO){...} }` has no `CoroutineExceptionHandler`: a DB or widget-refresh exception would crash the process. `saveInFlight` (activity) and `saving` (UI) are never cleared on failure, so the sheet would be stuck. The scope is also unrelated to the activity lifecycle (intentional so the save survives `finish()`, but it needs a handler/`runCatching`).

**SV-14 (Low).** `deleteShoppingList` upserts the list as deleted, then separately upserts items as deleted. Process death between the two leaves orphan active items (invisible but included in backups and counts). Other shopping mutations use `withTransaction`; this one does not. `deleteShoppingItem` and `toggleShoppingItem` likewise skip the parent-list touch.

**SV-15 (Low).** List screen masks with "••••" when `vault.hideBalances`; the convert sheet's itemised review and "Estimated Sum" (L1443-1457) and the prefilled amount ignore it, as does the success snackbar `Logged ... expense from checklist`.

**SV-16 (Low).** `occurredAtEpochMs = nowMs`. Logging yesterday's trip files it under today (budget period, daily charts). Suggest a date chip defaulting to today.

**SV-17 (Low).** `selectedAccountId = accounts.firstOrNull()?.id` (oldest by `createdAtEpochMs`), including credit cards/loans. With zero accounts the Save button is just disabled with no hint.

**SV-18 (Low).** `currentListItems.filter { it.checked }.ifEmpty { currentListItems }` is re-evaluated on every recomposition while the sheet is open; if a widget tick unchecks the last item, the sheet silently switches to "convert everything" and the amount field is re-seeded.

**SV-19 (Low).** `totalText` is `remember(estimatedSum)` and `selectedAccountId` is `remember(accounts)`; an unrelated account balance update (any transaction, sync) re-emits `accounts` and resets the chosen account, a widget tick that changes the sum resets what the user typed.

**SV-20 (Low).** Duplicate guard (`LedgerDatabase.kt:1868-1895`): single slot (`lastConvertedSignature`). A -> B -> A converts A twice with no warning. A recurring weekly basket (same items, same amount) is flagged "already saved" even if the earlier expense was weeks ago (message gives no date); override exists ("Log Again Anyway"). Double-tapping "Save Expense" is safe (second run is blocked as duplicate) but double-tapping "Log Again Anyway" would create two expenses.

**SV-21 (Low).** "Logged" pill depends only on `lastConvertedTxId` being non-blank (L278). Deleting the expense in Records leaves the pill (the DB guard does treat a deleted tx as not-a-duplicate, so behaviour is right, label is stale).

**SV-22 (Low) - parser vocabulary.** Traced: `wordNumbers` stops at twelve ("twenty eggs" -> name "Twenty Eggs", qty 1); "an apple" -> "An Apple"; "one apple"/"half cabbage" keep the number word in the name (standalone regex excludes "one", and "half" needs a unit); "a half kilo of sugar" -> "A Half Kilo Of Sugar"; "tomatoes one kg" (trailing word number) -> not parsed; "quarter kg" -> "0.25 kg" while "half kg" -> "500 g".
Names containing "and"/"&" ("mac and cheese", "tea & coffee") are split.

**SV-23 (Low).** `leadingFillerRegex` only knows add/buy/get/need/pick up/remember to buy/put (not "I need", "we need", "can you please add"), and "to my grocery list" is not stripped (only "shopping"). In locales with decimal comma (`1,5 kg`) the comma is a delimiter -> items "1" and "5 kg".

**SV-24 (Low).** `VoiceShoppingOverlayActivity` ("Quick Checklist Entry", "Add to List", "Listening...", toasts) and `WidgetListPickerActivity` ("Switch Widget Checklist", "completed", "Est.") do not use `tr()`, while the app and `TranslationTest` assume translated UI. Widget strings in `LedgerWidgetCoordinator` ("+N more items", "is empty") are also hard-coded.

**SV-25 (Low, privacy/product).** `RecognizerIntent` has no `EXTRA_PREFER_OFFLINE`; on most devices audio goes to the vendor's cloud recogniser, in an app marketed as offline-first and locked behind PIN. `RECORD_AUDIO` is declared for the whole app. Nothing in the sheet says so. Locale is `Locale.getDefault()`; on a Hindi device the transcript is Devanagari which the English-only parser mostly treats as one plain item with qty 1 (see SV-06).

**SV-26 (Low, SUSPECTED).** Toggle PendingIntent request code = `200 + (widgetId % 20) * 10 + index`; intents differ only by extras, so with `FLAG_UPDATE_CURRENT` two shopping widgets whose ids differ by a multiple of 20 share a PendingIntent and the later render overwrites the item id for both. Same with `% 50` for open/add/switch. Ids are monotonically increasing integers so this appears after enough add/remove cycles.

**SV-27 (Low).** `shouldMaskBalances` only masks money. Item names/quantities always render on the widget, including on the lock screen when "show widgets on lock screen" is on, and `WidgetShoppingActionReceiver` toggles items without any lock check. Low sensitivity data, but `context.md` advertises "lock-screen privacy redaction".

**SV-28 (Low).** Shopping data is not cloud-synced (see `context.md` and the "not stored in the cloud" copy in `MainActivity`), yet create/update/clear/convert enqueue `SyncWorker` and everything sets `pendingSync = true`. `createShoppingList`, `deleteShoppingList`, `deleteShoppingItem`, `toggleShoppingItem` don't enqueue. Harmless but misleading and wasteful.

**SV-29 (Low, SUSPECTED).** Overlay is `noHistory` + `excludeFromRecents`. If a device's permission controller presents a full-screen UI, the stopped overlay is finished and the permission result is lost.

**SV-30 (Low).** `NewShoppingListBottomSheet`: `selectedCategoryId by remember(expenseCats)` resets the user's pick whenever the categories flow re-emits.

**SV-31 (Low).** `SpokenAmountParser`: "10k"/"5k" -> 10/5; "1.234" -> candidates 1.23 and 4 (picks 4); spelled numbers ("two hundred rupees") -> no amount; a year such as 2025 can beat the real amount.

**SV-32 (Low, SUSPECTED).** Icon buttons are `Modifier.minimumInteractiveComponentSize().size(30.dp)`, so the actual hit area is likely ~30dp rather than 48dp. Mic icon contentDescription is always "Microphone" (not "Stop"/"Start"/"Permission needed"). Each item card has `onClick=onToggle` and an inner Checkbox with its own toggle: TalkBack announces two toggles.

**SV-33 (Low).** Quantity is capped at 1,000,000 but price is only bounded by `parseDecimalToMinor`'s 1e14 minor units; `sumOf` of items is not checked, and the same sum is the default expense amount.

**Nits.** SV-34 dead VM method and stale vault selections (picker `selected` highlight then falls through to none). SV-35 two stored forms for "piece". SV-36 legacy "1/2 kg" parsed as value 1, unit "/2 kg". SV-37 voice items default to quantity "1" and show a "1" pill / chip "Milk - 1". SV-38 overview ordering by `updatedAt` jumps on each tick; no max length on list titles/item names/transcript.

## Design/UX notes
- Voice is only discoverable inside the widget overlay, behind a "Voice List" chip after the widget's "+ Add Item" opens Manual mode. The in-app Shopping screen has no mic/voice entry although the empty-state copy and feature docs present it as a headline capability.
- Convert flow is generally clear: itemised review, editable "Actual Paid Amount", duplicate banner with "Log Again Anyway", "Original checklist will stay saved". Gaps: no date, no hint when the basket has items with no price (estimated sum looks complete), default account/category not obviously chosen, success feedback is only a snackbar (no link to the created record).
- Quantity/Price copy is good ("Total price for the entered quantity (not multiplied automatically)").
- "Convert Entire List" vs checked-only: button label changes with state, which is sensible; the secondary link "Or convert entire list" is clear.
- Empty states for lists and items are present; there is no empty state for "no accounts" in the sheet.
- Delete/clear confirmations are inconsistent (see SV-04).
- Overlay shows the target list name ("List: X" / "Creates list: X"), which is good; but there is no way to change the list from the overlay.

## Test coverage gaps
Existing: parser happy paths (two tests), unit catalog basics, summary totals, convert + duplicate + balance (`LedgerDatabaseRobolectricTest` ~L557-600), `addParsedShoppingItemsAtomic` create/dedupe/toggle, widget rendering/intents, base-currency price conversion.
Missing:
- `convertShoppingItemsToExpenseAtomic`: allowDuplicate path, deleted account, foreign-currency account (FX applied amount), deleted-category default (SV-05), A-B-A, deleted tx then re-convert, `removeConvertedItems=true`, note truncation at 300 chars.
- `deleteShoppingList` orphan handling, `clearAllShoppingItemsAtomic` resetting the signature, category-delete interactions with lists (PRESERVE strategy).
- Parser: Hindi/Devanagari keys (SV-06), "an apple", number words > 12, "a half kilo", fillers ("I need ..."), decimal-comma locale, unit plural display, `normalizeKey` unit tests.
- `SpokenAmountParser`: quantity-larger-than-price cases (SV-07), "10k", dates/years.
- Overlay/permission logic (no test for denied/unavailable/error states; logic lives in a composable and is untestable as written), picker/selection fallback (SV-08), deep link with cold-start empty flow (SV-03).
- `WidgetShoppingActionReceiver` behaviour (only the intent factory is tested), PendingIntent request-code uniqueness.

## Cross-feature risks
- **Transactions/Accounts:** convert writes via `recordTransactionAtomic` so balances/FX stay consistent (verified), but the expense is dated now and can use a deleted category (SV-05, SV-16) which then shows up in Analytics/Budgets as an orphan category.
- **Categories:** deletion in PRESERVE mode does not touch lists (SV-05); category-impact counts include lists (`LedgerDatabase.kt:1434`).
- **Settings / base currency:** `setBaseCurrency` updates the vault first and converts prices afterwards on a coroutine (L611-620); list totals briefly show old minor units in the new currency, and round-trip A->B->A drifts by rounding. Backup restore converts from `backup.baseCurrency` (`LedgerSyncRepository.kt:1000`), which is correct.
- **Widgets/Vault:** widget selections live in the encrypted vault (`widgetListSelections`); stale after list deletion (SV-34). `VaultStore.update` is synchronized and cache-backed, so picker/VM writes do not lose each other (verified).
- **Quick Transaction overlay** shares the mic/queries issue (SV-01) and `SpokenAmountParser` bugs (SV-07, SV-31).
- **Sync/backup:** shopping lists are in vault backups with `lastConvertedTxId`/signature; restore keeps duplicate protection. Cloud sync is not used for these tables (SV-28).

## What is solid
- `convertShoppingItemsToExpenseAtomic` is one transaction: account validated, expense negated once (`-abs`), balance applied through the shared `recordTransactionAtomic`, signature stored; double-tap on "Save Expense" is safely blocked as duplicate.
- Quantity/price input sanitation (`sanitizeDecimalInput`, `validateQuantityInput`) rejects negative/zero/NaN/oversized quantity; decimal-comma handling keeps '.' internally.
- `summarizeShoppingList` uses `abs` and clamps remaining total >= 0; per-list filtering by listId and soft-delete is right; totals match the widget (`coerceAtLeast(0)`).
- Item edit uses `updateShoppingItemAtomic` which reads the row inside the transaction, so a concurrent widget tick is not overwritten; widget toggles are atomic, guarded against concurrent same-item taps, and the receiver is not exported.
- `addShoppingItemAtomic` refuses to add to a deleted list; list/item soft-deletes propagate; restore path re-parses legacy labels and converts prices to the local base currency.
- LockGate protects both overlays before any data load or mic start; list switcher persists per widget id and cleans up in `onDeleted`.
- Parser handles the documented cases well ("one and a half kilo", "half kg" -> 500 g, "two packets of biscuits", trailing "to my shopping list", dedupe within an utterance).
