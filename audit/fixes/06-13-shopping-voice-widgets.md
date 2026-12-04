# Fix report: 06 Shopping and voice, 13 Widgets

Branch `fix/shopwidgets`. Regression tests are in `android/app/src/test/java/com/ledgerflow/app/ShopWidgetFixesTest.kt` (class `ShopWidgetFixesTest`) unless another test is named. Where the cell says "no unit test", the code lives in a Compose screen or an Activity that cannot be exercised by the JVM test setup; the reason is given.

Shared write path (W-01, W-05): new `data/local/TransactionEntry.kt` holds `TransactionEntry` and `LedgerDatabase.recordEnteredTransaction(...)`. `LedgerViewModel.addTransaction` and the widget overlay now both call it (validation, magic rules, fallback category, calculator expression, sign, FX, balance). No logic was duplicated.

## 06 Shopping lists and voice

| ID | Verdict | What changed | Test | Notes |
|---|---|---|---|---|
| SV-01 | FIXED | `AndroidManifest.xml`: `<queries>` entry for `android.speech.RecognitionService` (also fixes the Quick Transaction overlay mic). | `manifestDeclaresSpeechRecognitionQuery` | Needs a device check on API 30+ to confirm recognisers are now found. |
| SV-02 | FIXED | `VoiceShoppingOverlayActivity.kt`: denial sets a visible status plus an "Open app settings" button; `speechErrorMessage(code)` maps every `onError` code; mic tap with no engine says so. | `everySpeechErrorHasAMessageThatSaysWhatToDo` | |
| SV-03 | FIXED | `ShoppingListsScreen.kt`: the deep-link id is only consumed once the list is found or the lists flow has loaded (non-empty), so a cold start retries. | none (Compose effect) | |
| SV-04 | FIXED | `ShoppingListsScreen.kt`: "Clear done" asks for confirmation first. | none (Compose dialog) | Chose confirm over undo, same as the other deletes. |
| SV-05 | FIXED | Convert sheet validates default/picked category against active expense categories; `convertShoppingItemsToExpenseAtomic` also drops a deleted `categoryId`. | `convert_ignoresACategoryThatWasDeleted` | Clearing `defaultCategoryId` on category delete belongs to the data fixer (`fix/data`); this is the defensive half. |
| SV-06 | FIXED | `VoiceShoppingParser.normalizeKey` keeps `\p{M}` marks. | `hindiItemsWithDifferentVowelSignsAreDifferentKeys` | |
| SV-07 | FIXED | `SpokenAmountParser`: numbers followed by a unit or next to a month are not the price; price = largest of the rest. | `spokenAmount_quantitiesDoNotBeatThePrice` | |
| SV-08 | FIXED | `LedgerWidgetCoordinator.loadShoppingSection` pins the list a widget first shows into `widgetListSelections` (and re-pins after its list is deleted). | `unpinnedShoppingWidgetPinsItsFirstListAndStopsHoppingAfterTicksElsewhere` | The "+ Add Item" target follows the pinned list. The overlay's own `getMostRecentActive` fallback only applies when no list id is passed. |
| SV-09 | FIXED | `AddVoiceShoppingOutcome.skippedNames`; toast names skipped items (`voiceSaveMessage`). | `voiceAdd_reportsSkippedNamesAndStoresNoQuantityForBareOne` | Same-name items are still not merged (quantity differs): reported instead of silently dropped. |
| SV-10 | FIXED | `ShoppingUnitCatalog`: units canonical singular, pluralised/singularised at display (both directions). | `unitsPluraliseAtDisplayTimeBothWays` | |
| SV-11 | FIXED | Manual quick-add creates the list with the Groceries default like the voice path. | none (private Activity helper) | |
| SV-12 | FIXED | Manual save errors (instead of toasting "Added") when the item was not stored. | none (Activity helper); failure path shares `launchGuardedSave` | |
| SV-13 | FIXED | `launchGuardedSave` / `CoroutineScopeSaveHelper`: try/catch, error toast, `saveInFlight` and the sheet's `saving` reset, widget refresh after finish in `runCatching`. | none (Activity scope) | |
| SV-14 | FIXED | `LedgerDatabase.deleteShoppingListAtomic` / `deleteShoppingItemAtomic` (single transaction, item delete touches parent list); VM uses them. | `deleteList_removesListAndItemsTogether_andItemDeleteTouchesTheList` | |
| SV-15 | FIXED | Convert sheet masks item prices and estimated sum, and does not pre-fill the amount, when "hide balances" is on; success message masked. | none (Compose) | |
| SV-16 | NOT-A-BUG | Expense is dated at conversion time by design (`LedgerDatabase.convertShoppingItemsToExpenseAtomic` `occurredAtEpochMs = nowMs`); the date can be edited in Records. A date chip would be a new feature. | n/a | |
| SV-17 | FIXED | Default pay-from account: first non-liability account in the checklist currency, else first; hint when there are no accounts. | none (Compose) | |
| SV-18 | FIXED | Convert scope (checked-only vs all) is decided once when the sheet opens. | none (Compose) | |
| SV-19 | FIXED | Sheet state keyed on list id only; account/category fall back instead of being reset by unrelated emissions. | none (Compose) | |
| SV-20 | FIXED | Duplicate guard only treats a twin created within 24 h as duplicate. | `convert_duplicateGuardOnlyCoversRecentTwins` | A-B-A (single slot) is a known limitation: a second conversion of A after B is allowed. |
| SV-21 | FIXED | "Logged" pill requires the linked expense to still exist. | none (Compose) | |
| SV-22 | FIXED | Parser: number words to fifty, "a/an/one/half <item>", "a half kilo", "quarter kg", trailing word quantity, protected phrases (mac and cheese etc.). | `parserHandlesCommonSpokenForms` | "tea & coffee" still splits (ambiguous). |
| SV-23 | FIXED | Fillers ("I need", "we want to buy", "could you please"), "to my grocery list", decimal-comma locale handled. | `parserHandlesCommonSpokenForms`, `decimalCommaLocaleReadsOnePointFiveKilo` | |
| SV-24 | FIXED | Overlay, picker, trampoline and widget runtime strings use `tr()`; Hindi appended to `hi.tsv`. | `TranslationTest` | |
| SV-25 | FIXED | `EXTRA_PREFER_OFFLINE` set (hint). | none | Locale still device locale; Devanagari transcripts now parse as plain items thanks to SV-06. Cloud recognition may still be used when no offline model is installed. |
| SV-26 | FIXED | Same fix as W-03. | `widgetIntentsAreAddressedPerWidgetSoTwentyApartIdsCannotShareOne` | |
| SV-27 | FIXED | Lock-masked snapshot hides list title/names/quantities (`namesMasked`); receiver ignores taps while locked unless "show on lock screen" is on. | `lockedPhoneHidesListTextOnTheWidgetUnlessAllowed` | Receiver lock check has no unit test (needs keyguard shadow). |
| SV-28 | FIXED | Removed `SyncWorker.enqueueWhenOnline` from shopping paths (not cloud-synced); kept for the convert (real transaction). | none (removal) | `pendingSync` flags left as is. |
| SV-29 | NEEDS-OWNER-ACTION | Not changed. Standard permission dialogs leave the activity paused, not stopped; verify on OEM devices that use a full-screen permission UI. | n/a | Dropping `noHistory` has task-reuse side effects (stale intent on re-launch). |
| SV-30 | FIXED | New-list sheet keeps the user's category pick across refreshes. | none (Compose) | |
| SV-31 | FIXED | "10k", "1.234", spelled-out amounts ("two hundred fifty"). | `spokenAmount_kSuffixThousandsDotsAndSpelledNumbers` | |
| SV-32 | FIXED | Item edit/delete and list delete buttons are 48 dp; mic content description reflects state; checkbox no longer a second toggle on the row. | none (Compose) | |
| SV-33 | FIXED | Convert refuses totals above 1e14 minor units. | `convert_refusesAnAbsurdTotal` | |
| SV-34 | FIXED | Dead `setWidgetShoppingListSelection` removed; stale selections removed when a list is deleted. | none | |
| SV-35 | FIXED | One stored form ("piece"); `pcs`/`pieces` normalise to it; legacy "pieces" rows display correctly. | `unitsPluraliseAtDisplayTimeBothWays` | |
| SV-36 | FIXED | `parseLegacyLabel` reads "1/2 kg" and "1,000 g". | `legacyLabelsWithFractionsAndThousandsSeparators` | |
| SV-37 | FIXED | Voice items with a bare "1" store no quantity (no "1" pill). | `voiceAdd_reportsSkippedNamesAndStoresNoQuantityForBareOne` | |
| SV-38 | FIXED | Name/title length cap (120). | `itemNamesAreCapped` | Overview ordering by `updatedAt` kept on purpose (most recent first). |

## 13 Widgets

| ID | Verdict | What changed | Test | Notes |
|---|---|---|---|---|
| W-01 | FIXED | Overlay saves through `recordEnteredTransaction`: no category falls back to General/first category, status CONFIRMED (syncs). Category chip copy/labels updated. | `enteredTransaction_noCategoryFallsBackAndIsConfirmedNotPending` | |
| W-02 | FIXED | `onScreenOff` treats the phone as locked when a screen lock exists (covers lock-after-N-seconds), `onUserPresent` clears it. | none (needs keyguard/broadcast shadows) | Widgets are still `home_screen` category only; process-death case stays masked (safe side) until the next update. Product decision on the setting copy left to the owner. |
| W-03 | FIXED | Per-widget data URI on open/add/switch/toggle intents, request codes no longer wrapped by modulo. | `widgetIntentsAreAddressedPerWidgetSoTwentyApartIdsCannotShareOne` | |
| W-04 | FIXED | Guarded save helper (see SV-13), refresh after `finish()`. | none (Activity scope) | |
| W-05 | FIXED | Same shared path as W-01: MagicRuleEngine, calculator expressions (field accepts `+ - * / × ÷`), fallback category. | `enteredTransaction_runsMagicRulesAndCalculatorExpressions`, `enteredTransaction_rejectsBadAmountAndWritesNothing`, `enteredTransaction_foreignAccountGetsConvertedAmountAgainstVaultBase` | |
| W-06 | FIXED | `Application.onConfigurationChanged` refresh; once-a-day inexact alarm (`WidgetDayChangeReceiver`, non-exported). | `nextMidnightIsTheNextLocalDayStartEvenAcrossDst` | |
| W-07 | FIXED | Shopping widgets reuse the base snapshot and only load their own list (`shoppingSnapshotFor`). | covered by the widget robolectric tests | |
| W-08 | FIXED | Runtime widget text, overlay and picker use `tr()`; Hindi added. | `TranslationTest` | Static XML placeholders (initial layout only) stay English; replaced on first update. |
| W-09 | FIXED | Quick-expense widget shows "<amount> today"; only the brand label hides at narrow widths. | `quickExpenseWidgetKeepsTodayWordingAndTheAmountAtNarrowWidths` | |
| W-10 | OWNED-BY-OTHER | (exported `WidgetBootReceiver`, security fixer). Not touched. | n/a | |
| W-11 | FIXED | Liquid balance no longer clamps overdrawn accounts and skips accounts excluded from stats (`StatsScope.accounts`). | `liquidBalanceShowsOverdrawnAccountsAndSkipsOnesExcludedFromStats` | |
| W-12 | FIXED | Same pinning as SV-08; picker highlights the fallback only when the stored list is gone. | `unpinnedShoppingWidgetPins...` | |
| W-13 | NOT-A-BUG | In `QuickTransactionOverlayActivity` the card's `baseCurrency` parameter is `vault.baseCurrency` (call site passes `vault.baseCurrency`); `ensureMinimalSetup` receives the vault base, not the entry currency. The outer local variable was confusingly named; renamed `entryCurrency`. | n/a | |
| W-14 | OWNED-BY-OTHER | (`VaultStore.read()` fallback state is in `security/VaultSecurity.kt`). Suggested fix: on decrypt failure return a state with `hideBalances = true`. | n/a | |
| W-15 | FIXED | Tap carries the state the row was drawn in; DB sets instead of flips. | `staleWidgetTapSetsTheItemInsteadOfFlippingIt` | Whole-row tap target and in-flight guard kept by design. |
| W-16 | FIXED | Initial layouts no longer show fake amounts/prices; duplicate content descriptions on child icons hidden; 8-9sp text raised to 10sp; `targetCellWidth/Height` added. | none (resources) | No `previewLayout`/`previewImage` added (needs designed artwork). |
| W-17 | FIXED | Fallback waits 1.5 s and, without window focus, says the clipboard could not be read instead of "empty"; scope cancelled in `onDestroy`. | none (Activity focus behaviour) | |
| W-18 | NEEDS-OWNER-ACTION | Same as SV-29; not changed. | n/a | |
| W-19 | FIXED | Removed `uncheckedRows`, `refreshProviderIds`, the unreachable "All items bought" string; `REQ_VOICE_LIST` renamed `REQ_ADD_SHOPPING_ITEM`. | n/a | `cancelPendingRefreshes` kept: `LedgerWidgetRobolectricTest.tearDown` uses it. Four near-identical providers left as they are. |
