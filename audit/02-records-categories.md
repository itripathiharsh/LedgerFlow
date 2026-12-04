# Audit 02 - Records / Transactions & Categories

Slice: Records screen, add/edit/delete transaction, transfers, search, filters, auto-category rules, Categories screen/tree/pickers, category deletion safeguards, suggester, Must/Need/Want, AmountText.
Branch `develop`, v2.2.0. Read-only audit; nothing was built or run. Every line number was checked against the file on disk.

## Scope & files read
Android root: `android/app/src/main/java/com/ledgerflow/app/`
- `ui/screens/RecordsScreen.kt` (all), `ui/screens/CategoriesScreen.kt` (all), `ui/screens/AddTransactionSheet.kt` (all)
- `ui/components/PaymentCaptureUi.kt` (ReviewTransactionBottomSheet = the edit/confirm sheet), `ui/components/CategoryManagerDialog.kt` (editor, delete safeguard sheet, priority selector), `ui/components/CategorySelector.kt` (hierarchical picker/field), `ui/components/DateTimeField.kt` (partial)
- `ui/LedgerViewModel.kt`: `filteredTransactions` (259-301), `categorySuggester` (435-441), `addTransaction` (705-815), `deleteTransaction`, `confirmOrUpdateTransaction` (817-870), category add/update/delete (1138-1270), magic rules (1489-1520)
- `data/local/LedgerDatabase.kt`: `recordTransactionAtomic`, `softDeleteTransactionAtomic`, `withAppliedAmounts`, `applyBalance`, `confirmOrUpdateTransactionAtomic` (799-876), all category functions (1385-1705)
- `data/local/LedgerDaos.kt` (transaction/category/magic-rule DAOs), `Entities.kt` (Category/MagicRule), `SeedData.kt` (partial)
- `domain/`: `TextSearch`, `CategoryTree`, `CategorySelection`, `CategorySuggester`, `SpendingPriority`, `AmountText`, `CashFlow`, `NameMatch`, `MagicRuleEngine` + `CalculatorEngine` + `MoneyFormatter` (FinanceMath.kt), `CategoryHierarchy` (AnalyticsEngine.kt 219-300), `NudgeActionReceiver.confirm`
- Tests grepped/read: `MediumRegressionTest` (TextSearch), `FollowUpRegressionTest` (CategorySelection), `NudgeAndSuggestionTest`, `NewFeatureTest` (priority), `LedgerDatabaseRobolectricTest` (category tree/delete), `FinanceMathTest` (MagicRule/CategoryTree).

## How it works (data flow)
- **Records list**: `vm.filteredTransactions` = `combine(transactionDao.observeActive() [all live rows, occurredAt DESC], searchQuery, categoryDao.observeAllIncludingDeleted())` -> `TextSearch` over merchant/note/labels/purpose/referenceId/primary-category-name (on `Dispatchers.Default`), then a source filter (`ALL/PENDING_REVIEW/AUTO/MANUAL/PLANNED/IMPORT`). The screen groups by day label (`EEE, MMM d`), shows a KPI strip (`CashFlow.counts` + live FX) and one `LazyColumn` item per day.
- **Add**: `AddTransactionScreen` -> `vm.addTransaction(...)`. Category precedence (UI and VM agree): picked category > first of multi-pick > matching magic rule > suggester (history/known name) > "General"/first category. Then `db.recordTransactionAtomic` (writes the tx, adjusts account balances using stored `appliedMinor`/`appliedTransferMinor`), optional monthly `PlannedPayment`.
- **Edit/confirm**: Records row -> `ReviewTransactionBottomSheet` -> `vm.confirmOrUpdateTransaction` -> `confirmOrUpdateTransactionAtomic` (validates account/transfer/category present, recomputes sign, then `recordTransactionAtomic` reverses the old balance effect and applies the new one). Delete = `softDeleteTransactionAtomic` (tombstone + reverse balance), after a confirm dialog.
- **Categories**: tree built client-side (`CategoryTree.buildTree`), edited via `CategoryEditorBottomSheet` -> `upsertCategorySafeAtomic` (cycle check, duplicate-sibling check, kind follows parent). Delete = `inspectCategoryDeletionImpact` -> `CategoryDeleteSafeguardSheet` (move/delete children, reassign/preserve usages) -> `deleteCategoryWithSafeguardsAtomic`; batch delete = `deleteCategoriesAtomic`.
- **Rules**: `MagicRuleEntity(matchPattern, targetCategoryId, targetLabel)`; created from the Records toolbar dialog; consumed by `addTransaction`, statement import (`LedgerSyncRepository.kt:885`), `CategorySuggester`, and the Add screen preview.
- **Suggestions**: `CategorySuggester` (rebuilt on tx/category/rule change) is used by the Review sheet, Add screen, and notification nudges (`NudgeActionReceiver.confirm` re-checks category kind).
- **Priority**: `SpendingPriority.chosenFor` (nearest explicit ancestor) else `of` (guess: essential => NEED else WANT); consumed by the spending-nature analytics (`AnalyticsEngine.kt:~1063`).

## Findings

| ID | Sev | Status | Where | Summary |
|---|---|---|---|---|
| R-01 | High | CONFIRMED | `RecordsScreen.kt:413` | Rules dialog lists only the first 5 rules |
| R-02 | High | CONFIRMED | `AddTransactionSheet.kt:133-147,580`; `LedgerViewModel.kt:744` | Income saved without choosing a category is filed under the EXPENSE category "General" |
| R-03 | Medium | CONFIRMED | `LedgerDatabase.kt:1639-1700`; `FinanceMath.kt:287-304`; `LedgerViewModel.kt:744` | "Preserve" delete leaves rules/budgets/planned/lists on a deleted category, and rules then keep filing new records under it |
| R-04 | Medium | CONFIRMED | `LedgerViewModel.kt:744`; `AddTransactionSheet.kt:154` | Rule category is never checked for kind or existence (only the suggester does) |
| R-05 | Medium | CONFIRMED | `FinanceMath.kt:287-304`; `LedgerViewModel.kt:1489-1495`; `RecordsScreen.kt:469` | Rule engine: raw substring match, no minimum length, first-match-wins even for label-only rules |
| R-06 | Medium | CONFIRMED | `PaymentCaptureUi.kt:196-203,230` | Editing a record whose category is deleted or of the other kind forces a new category before anything can be saved |
| R-07 | Medium | CONFIRMED | `CategoriesScreen.kt:675-684` | Batch delete's "move items to" picker has no kind filter, so income items can be moved under an expense category |
| R-08 | Medium | CONFIRMED | `SpendingPriority.kt:22-26`; `AnalyticsEngine.kt:222-230` | "Automatic" can never produce MUST; the hint text promises rent/loans/fees as Must |
| R-09 | Medium | CONFIRMED | `RecordsScreen.kt:254,299` | A transfer row shows only the source account; destination and received amount are never shown |
| R-10 | Medium | SUSPECTED | `LedgerViewModel.kt:259-301`; `RecordsScreen.kt:125,245-338` | No paging; every emission regroups all records, a day is one non-lazy item, search is not debounced |
| R-11 | Medium | SUSPECTED | `LedgerDatabase.kt:1569-1585` | Changing a category's kind (Expense<->Income) leaves its existing records, budgets and rules on it with no warning |
| R-12 | Low | CONFIRMED | `RecordsScreen.kt:123-127` | Day headers have no year; grouping key has no year |
| R-13 | Low | CONFIRMED | `LedgerViewModel.kt:744` | A transfer can get a category from a rule on add (edit later clears it) |
| R-14 | Low | CONFIRMED | `LedgerViewModel.kt:778`; `LedgerDatabase.kt:~849-866` | "Auto-Rule" pill can be wrong on add and is never cleared after a manual re-categorisation |
| R-15 | Low | CONFIRMED | `LedgerDatabase.kt:1421-1446`; `CategoryManagerDialog.kt:262-272` | Delete-impact counts cover the whole subtree even when only the one category is deleted |
| R-16 | Low | CONFIRMED | `LedgerViewModel.kt:268-274`; `TextSearch.kt:114-118` | Search gaps: secondary categories, amount, account not searched; a punctuation-only query returns nothing |
| R-17 | Low | SUSPECTED | `LedgerViewModel.kt:705-815`; `AddTransactionSheet.kt:572-590` | Save returns `true` before the DB write; a fast double tap can create two records; write failure is silent |
| R-18 | Low | SUSPECTED | `LedgerDaos.kt:280-284` vs `LedgerViewModel.kt:741` | Rule order differs between preview (ordered) and add (unordered query) |
| R-19 | Low | CONFIRMED | `CategoryManagerDialog.kt:431`; `CategoriesScreen.kt:341`; `AddTransactionSheet.kt:133,144` | "General" is protected and special-cased by name, at any level, and renaming it removes the protection |
| R-20 | Low | CONFIRMED | `LedgerViewModel.kt:730-735` | Blank merchant is stored as the English strings "Expense Entry"/"Income Entry"/"Account Transfer" |
| R-21 | Low | SUSPECTED | `AnalyticsEngine.kt:230-236` | Need-guessing regex is English-only and matches any word in any ancestor name ("Water Park" = need) |
| R-22 | Low | SUSPECTED | `AmountText.kt:27-36` | A comma typed on a non-decimal-comma locale is dropped, so "12,50" typed key by key becomes 1250 |
| R-23 | Low | SUSPECTED | `CategoryTree.kt:305-308,462-479` | A child whose parent is gone is shown as a root but the duplicate-sibling check ignores it |
| R-24 | Nit | CONFIRMED | `CategoriesScreen.kt:327,635`; `LedgerViewModel.kt:1232-1240`; `LedgerDatabase.kt:1503-1581` | Copy/i18n slips |
| R-25 | Nit | CONFIRMED | `PaymentCaptureUi.kt:227,433-447` | Dead code and thin controls in the edit sheet |
| R-26 | Nit | CONFIRMED | `LedgerDatabase.kt:1657` | Reassign writes a one-id `categoryIdsCsv` where the add path writes blank |

### R-01 (High, CONFIRMED) - rules dialog shows only 5 rules
`RecordsScreen.kt:413`: `magicRules.take(5).forEach`. Rules are ordered oldest first (`MagicRuleDao.observeActive`, `LedgerDaos.kt:280`), so the 6th and later rules (the newest) are applied silently but never listed, so they cannot be reviewed or deleted. There is no scroll, "show more", edit, or enable/disable (`enabled` exists on the entity but no UI toggles it). Scenario: a user adds 7 rules; rule 6 mis-files "Amazon" as Shopping; there is no way in the UI to see or remove it. Fix: render all rules in a scrollable list (the dialog column also has no `verticalScroll`), add edit/disable, show the match count.

### R-02 (High, CONFIRMED) - income defaults to an expense category
`AddTransactionSheet.kt:133-135`: `selectableCategories = categories.filter { it.kind == txType || it.name.equals("General", true) }`, and `:144-147` `defaultCategoryId = ...firstOrNull { name == "General" } ?: first`. `SeedData.kt:112` defines General as `EXPENSE`. For `INCOME` with no pick, no rule and no suggestion, the VM gets `fallbackCategoryId = defaultCategoryId` (`AddTransactionSheet.kt:580`) and `effectiveCategoryId` (`LedgerViewModel.kt:744`) becomes General. The selector even displays "General" as if it were a fine choice (`displaySelectedId`). Consequences: income-by-category analytics (`AnalyticsEngine.kt:650-665`) shows salary under "General"; opening that record in Records finds `kind != txType` so the category is reset to null (`PaymentCaptureUi.kt:198-200`) and the user is forced to re-pick (R-06); `CategorySuggester` ignores the record when learning (`fits()` fails). Fix: for INCOME/EXPENSE default only to a category of the matching kind (or require a pick / show "Uncategorised"), and drop the `|| name == "General"` escape hatch.

### R-03 (Medium, CONFIRMED) - "Preserve historical labels" leaves live references to a deleted category
`deleteCategoryWithSafeguardsAtomic` (`LedgerDatabase.kt:1639-1700`) only touches budgets, planned payments, rules and shopping lists in the REASSIGN branch. With PRESERVE (the option in the sheet, and "Keep their old labels" in the batch dialog) they keep pointing at the soft-deleted id. `MagicRuleEngine.apply` returns the rule's `targetCategoryId` without checking the category is active, and `addTransaction` uses it (`LedgerViewModel.kt:744`). Scenario: delete "Dining" with PRESERVE; the rule "swiggy -> Dining" survives; the next manual "Swiggy" entry is saved under a deleted category that no picker offers. Planned payments do the same when they post. The sheet copy ("Past records keep ...") only describes transactions, not that budgets/rules/planned items are left dangling. Fix: PRESERVE should still clear or disable rules, planned and shopping-list defaults (or the rule engine must skip inactive categories), and the copy should say what is kept.

### R-04 (Medium, CONFIRMED) - rule category not validated against kind
The rules dialog's category picker uses `kindFilter = null` (`RecordsScreen.kt:482-490`). `addTransaction` (`LedgerViewModel.kt:744`) and import (`LedgerSyncRepository.kt:~890`) take the rule category as is. The suggester (`CategorySuggester.kt:62-65`) and the nudge confirm (`NudgeActionReceiver.kt:71`) do check kind, so the layers disagree. Scenario: rule "salary -> Groceries" (or an income word mapped to an expense category) and an INCOME entry containing it is saved under Groceries; the Add UI preview shows a blank/placeholder selector because the id is not in `selectableCategories` while the VM still saves it. Fix: check kind (and active) in one shared place; limit the picker to a kind, or store a kind on the rule.

### R-05 (Medium, CONFIRMED) - rule matching is crude
`FinanceMath.kt:287-304`: `haystack.contains(pattern)` on `"$merchant $note"`. (a) substring, not word: "ola" hits "Coca Cola", "car" hits "Carrefour", while the suggester's known names use whole-word `NameMatch.containsWords`. (b) No minimum length or "match everything" guard: `addMagicRule` only requires `pattern.isNotBlank()` (`LedgerViewModel.kt:1490`; `RecordsScreen.kt:469`), so "e" or "a" re-files every manual entry; a pattern of just "|" is accepted and never matches. (c) Returns on the first matching rule even if that rule has no category (label-only is allowed, `RecordsScreen.kt:469`), so a later rule with a category for the same word is never reached. (d) Not accent-insensitive although search is; matching also runs against the English placeholder merchants (R-20). (e) The field says "pipe-separated" but commas also split (`split("|", ",")`). Fix: whole-word matching (or an explicit "contains" option), a min length, evaluate all rules and take the first one that yields a category, de-duplicate rules.

### R-06 (Medium, CONFIRMED) - cannot edit a record whose category is gone
`PaymentCaptureUi.kt:196-203` resets `selectedCategoryId` to null when the record's category is not among active categories of the same kind; `canConfirm` (`:230-234`) then requires a category for non-transfers; `confirmOrUpdateTransactionAtomic` also refuses (`LedgerDatabase.kt:840`). Scenario: after R-03/PRESERVE, a user opens an old record only to fix its note or date; Save is disabled until they invent a new category, which silently changes history. Same for R-02 income records. Fix: allow saving with the unchanged historical category (show it read-only/"deleted"), only require a category when the user is actually confirming a pending review.

### R-07 (Medium, CONFIRMED) - batch delete reassign target can be the wrong kind
`CategoriesScreen.kt:675-684` passes `kindFilter = null` and `replacements` = every category outside the deleted set (`:624-626`). `deleteCategoriesAtomic` (`LedgerDatabase.kt:1466`) forwards the target without a kind check. The single-category sheet restricts to the same kind (`CategoryManagerDialog.kt:507,517`). Scenario: select 3 income categories, "Move them to" Groceries; salary records are now filed under an expense category (see R-02 consequences). Fix: filter by the kind of the selected categories and validate in the DB function.

### R-08 (Medium, CONFIRMED) - "Must" can never be inferred
`SpendingPriority.of` returns only NEED or WANT (`SpendingPriority.kt:22-26`). `isEssentialNeed` flags rent/loans/EMI/education as NEED, but the MUST hint reads "Unavoidable: rent, loan payments, school fees" (`SpendingPriority.kt:7`). Users who leave the selector on "Automatic" (the default) therefore see a Must bucket of 0 in the spending-nature report, while the hint implies those items land there. Fix: either infer MUST for the loan/EMI/rent/education set or reword the hint and the "Automatic" helper text ("Essential categories count as needs").

### R-09 (Medium, CONFIRMED) - transfers hide where the money went
`RecordsScreen.kt:254,299`: the subtitle is `"$catLabel • $accLabel"` with only `tx.accountId`. A transfer shows "Transfer • Wallet" in neutral colour, with the title "Account Transfer"; the destination (`transferAccountId`) and, for cross-currency transfers, the received amount (`appliedTransferMinor`) never appear. Scenario: Bank -> Wallet and Wallet -> Bank look identical. Fix: render "Wallet -> Bank" and the received amount when currencies differ.

### R-10 (Medium, SUSPECTED) - performance at scale
`observeActive()` re-emits the whole table on any write; `filteredTransactions` re-normalises (NFD + regex) every field of every row on every keystroke (`LedgerViewModel.kt:259-301`, no debounce); the screen regroups everything (`RecordsScreen.kt:125`) and renders each day as one `item` with a plain `forEachIndexed` (`:245-338`), so a day with many rows (statement import) composes all rows eagerly, and the `remember` inside the loop per row adds allocation. Needs a device test with 10k+ rows. Fix: debounce the query, page or limit the list, one `item` per row with day sticky headers, push search into SQL/FTS (`searchFts` + `sanitizeFtsQuery` exist but are unused).

### R-11 (Medium, SUSPECTED) - category kind change does not migrate usage
`upsertCategorySafeAtomic` updates `kind` for the category and its descendants only (`LedgerDatabase.kt:1569-1585`). Records, budgets, rules, planned items on it keep their type. The editor lets a top-level category flip Expense<->Income with no warning (`CategoryManagerDialog.kt:~255-275`). Result: expense records filed under an INCOME-kind category (mirror of R-02/R-07). Fix: block the change when the category is in use, or warn and offer to reassign.

### R-12 (Low, CONFIRMED) - day headers lack a year
`dayFormat = "EEE, MMM d"` (`RecordsScreen.kt:123`) is both the label and the grouping key (`:125-127`). Multi-year history shows "Sat, Dec 5" with no year, and two dates 11 years apart (same weekday) would merge into one group. Fix: include the year when it differs from today and group by the date, not the label.

### R-13 (Low, CONFIRMED) - rules touch transfers
`effectiveCategoryId = manual ?: primaryFromList ?: ruleMatch.categoryId ?: fallback` (`LedgerViewModel.kt:744`) runs for TRANSFER too, and `autoRuleApplied` is set. A transfer note matching a rule gets a category (the edit path nulls it, `LedgerDatabase.kt:~851`), so behaviour differs by path. Fix: skip rules/labels for transfers.

### R-14 (Low, CONFIRMED) - "Auto-Rule" pill is unreliable
`autoRuleApplied = manualCategoryId == null && primaryFromList == null && ruleMatch.matched` (`LedgerViewModel.kt:778`) is true when a label-only rule matched while the category actually came from the fallback/General. `confirmOrUpdateTransactionAtomic` builds `existing.copy(...)` without resetting it, so after the user re-categorises by hand, Records still shows "Auto-Rule" (`RecordsScreen.kt:289`).

### R-15 (Low, CONFIRMED) - impact counts overstated
`inspectCategoryDeletionImpact` counts usages across the whole subtree (`LedgerDatabase.kt:1421-1446`) but with the default MOVE strategy only the one category is deleted and reassignment only covers `deletedIds`. The sheet says "Impacts N transactions" and offers reassignment for items that are not affected.

### R-16 (Low, CONFIRMED) - search gaps
Search covers merchant, note, labels, purpose, referenceId and the *primary* category name only (`LedgerViewModel.kt:268-274`): not secondary categories (multi-category records), amount, account or date. A query made only of punctuation (e.g. "#", "@", "₹") trims to zero terms (`TextSearch.kt:114-118`), `matches` returns false for empty terms, and the list goes empty rather than ignoring the query. `CategoryTree.filterTree` uses plain `contains` (`CategoryTree.kt:350`), inconsistent with the accent-insensitive record search. There is no filter for date, account, category or type, only source chips (a "MULTIFX" branch exists in the VM with no chip).

### R-17 (Low, SUSPECTED) - save is fire-and-forget
`addTransaction` validates, then launches the write and returns `true` (`LedgerViewModel.kt:705-815`); the Add screen closes immediately (`AddTransactionSheet.kt:572-590`). A DB error is not reported (no try/catch), and two quick taps before the screen leaves can run the handler twice with a new UUID each (no idempotency token).

### R-18 (Low, SUSPECTED) - rule order is unspecified on add
Preview uses `observeActive()` (ORDER BY createdAt, `LedgerDaos.kt:280`), `addTransaction` uses `getAllActive()` with no ORDER BY (`:283`, `LedgerViewModel.kt:741`). With overlapping rules the preview can differ from what is saved.

### R-19 (Low, CONFIRMED) - "General" is protected by name
Delete is hidden for any category named "General" at any level (`CategoryManagerDialog.kt:431`), while batch select protects only the top-level one (`CategoriesScreen.kt:341`); renaming General lifts the protection; the Add screen treats every category named General as the fallback (`AddTransactionSheet.kt:133,144`). Protected rows in select mode do nothing when tapped, with no explanation.

### R-20 (Low, CONFIRMED) - placeholder merchants are English data
`LedgerViewModel.kt:730-735` stores "Expense Entry" etc. They show in the list, the delete dialog title (`RecordsScreen.kt:382`), the search index, rule matching, and the suggester treats "expense entry" as a payee. They are not translated and cannot be told apart from a real merchant.

### R-21 (Low, SUSPECTED) - need heuristic
`needWords` (`AnalyticsEngine.kt:230-236`) matches whole words in the joined ancestor names: "Water Park", "Gas Station Snacks", "Bus Tours" would be NEED. English only, so localised or custom-language categories fall to WANT.

### R-22 (Low, SUSPECTED) - typed comma on a dot locale
`AmountText.normalizeTyped` is applied to the whole field on each keystroke (`FinanceMath.kt:105`). With `decimalComma = false`, "12," (no digits after) falls to the last branch and the comma is removed, so typing 12,50 key by key gives 1250. Paste works. Only matters when keyboard language and device region differ. No unit tests exist for `AmountText.normalizeTyped`.

### R-23 (Low, SUSPECTED) - orphan children
`buildTree` places a child whose parent is not active at the root (`CategoryTree.kt:305-308`), but `hasDuplicateSibling` compares the raw `parentCategoryId` (`:476`). After a sync where another device deleted the parent, a user can create a second root with the same name as the adopted orphan.

### R-24 (Nit, CONFIRMED) - copy/i18n
`tr("No %s categories", kindFilter)` prints the raw enum "No EXPENSE categories" (`CategoriesScreen.kt:327`); "Delete 1 categories?" (`:635`); "Tap + New" refers to an icon-only button (`:329`); status text appends untranslated " entries" (`LedgerViewModel.kt:1235`); category errors ("Category name is required", "already exists ...") are hard-coded English in the DB layer (`LedgerDatabase.kt:1503-1581`); `placeholder = "optional"` unlocalised (`AddTransactionSheet.kt` label field); delete dialog for a record with an empty merchant would read `Delete ""?`.

### R-25 (Nit, CONFIRMED) - edit sheet leftovers
`childCategories` and `activeParentId` are computed but never rendered (`PaymentCaptureUi.kt:227`); labels cannot be edited in the sheet although search placeholder advertises labels and Records shows `#label`; the quick parent chips are `parentCategories.take(6)` of an alphabetically ordered list, i.e. an arbitrary six.

### R-26 (Nit, CONFIRMED) - CSV convention
Reassignment writes a one-element `categoryIdsCsv` (`LedgerDatabase.kt:1657`), while `addTransaction` writes blank unless 2+ (`LedgerViewModel.kt:~761`). Harmless today (`allAssignedCategoryIds` de-duplicates) but inconsistent for anything comparing CSVs, e.g. sync diffing.

## Design/UX notes
- Filters are only source-based. No date range, account, category, type or amount filter and no sort; KPIs reflect the filtered list but are labelled generically.
- Rules: no edit, no disable, no test/preview, no "apply to existing records". Keyword field naming ("pipe-separated") is developer wording.
- Category deletion UX is otherwise good: impact summary, reassign default to same-kind "General/Miscellaneous", cancel always available. The batch dialog is weaker (R-07), and the word "Archives" in the single sheet is inaccurate for what is a soft delete that still shows historical names.
- Delete record has a confirm dialog but no undo; the message promises the "account balance is adjusted", which is true (`softDeleteTransactionAtomic`).
- "Category (Required)" shows for every non-transfer edit, even for historical records (see R-06).
- Future-dated records move balances immediately but are excluded from Income/Spending KPIs (`CashFlow.counts`); users may not understand why Net differs from balance change.
- Accessibility: expense/income are distinguishable by sign and colour; rows are `clickable` without role/description, category toggle icons have descriptions; amounts are not announced with direction for transfers.
- Known-payee list in the suggester is India-centric (Swiggy, BESCOM, IRCTC...), harmless elsewhere but no help.

## Test coverage gaps
Existing coverage is decent for tree depth/cycles/duplicate siblings and one delete-with-reassign case (`LedgerDatabaseRobolectricTest` ~1040-1066), TextSearch scripts (`MediumRegressionTest:69`), CategorySelection, CategorySuggester basics and edit atomicity (`HighRegressionTest`, `AuditRegressionTest`, `LedgerInvariantTest`). Missing:
- `deleteCategoriesAtomic` (no test at all), PRESERVE strategy side effects (rules/budgets/planned), kind-mismatched reassignment, reassign when the tx has a multi-category CSV.
- `MagicRuleEngine`: substring false positives, label-only shadowing, kind/inactive category, rule on TRANSFER/INCOME.
- `addTransaction` default-category behaviour (R-02), multi-category split, `autoRuleApplied`, recurring toggle date maths.
- `AmountText.normalizeTyped` (no direct tests: dotted grouping, lone comma, per-keystroke behaviour).
- `SpendingPriority.of` inheritance/guess (needWords false positives, MUST never inferred).
- Editing a record with a deleted/mismatched category (R-06); category kind change with usages (R-11).
- Records grouping across years/timezones; search with only punctuation.

## Cross-feature risks
- **Analytics / budgets / forecast**: records filed under General (R-02), a wrong-kind category (R-04, R-07, R-11) or a deleted category (R-03) change category breakdowns, budget spend (`FinanceMath.kt:~812-866`) and Must/Need/Want totals.
- **Sync**: `deleteCategoriesAtomic`/reassign mark touched rows `pendingSync = true` including pending-review records that the sync filters out elsewhere (`LedgerViewModel.kt` `pendingSyncCount` filters them); confirm that sync never uploads PENDING_REVIEW rows touched by a reassign (not verified).
- **Notifications/nudges**: the nudge path validates kind, add/import do not (R-04); keep them on one validator.
- **Statement import** applies rules the same way (`LedgerSyncRepository.kt:885-890`), so R-03/R-04/R-05 also mis-file imported rows in bulk.
- **Planned payments / shopping lists** keep `categoryId`/`defaultCategoryId`; R-03 leaves them dangling.
- **Balances**: edits and deletes correctly reverse and re-apply stored `appliedMinor`; FX rate changes do not rewrite history (good), but the live-rate KPI in Records can disagree with stored `convertedMinor`.

## What is solid
- Money path: `recordTransactionAtomic`/`softDeleteTransactionAtomic`/`confirmOrUpdateTransactionAtomic` run in one Room transaction, reverse the old balance effect using stored applied amounts, and keep applied amounts when an edit moves no money (`LedgerDatabase.kt:137-170`); sign handling for EXPENSE/INCOME/TRANSFER is consistent; transfers apply `appliedTransferMinor` to the destination; transfer to self and to a deleted account are rejected on edit and add.
- Calculator/amount parsing: division by zero returns null, trailing operators trimmed, overflow bounded, HALF_UP rounding via BigDecimal; JPY (0 decimals) handled consistently across format/parse/convert; `AmountText` grouping cases (1.234,56 / 1,00,000) are correct.
- Category tree: cycle prevention (`wouldCreateCycle`, picker excludes own subtree), ancestor walks guard against loops, duplicate-sibling check case-insensitive per kind and parent, kind follows parent and propagates to descendants, deleted-parent orphans are recovered rather than dropped, batch delete handles overlapping selections and a replacement inside the deleted set.
- Delete safeguards: impact computed in the DB layer and re-evaluated atomically at delete time; replacement cannot be inside the deleted subtree; single-delete sheet restricts replacement to the same kind.
- Suggester: only suggests, never files; kind-aware; recency-weighted votes with majority thresholds; ignores pending, linked and deleted records; deleted categories are not suggested.
- `CategorySelection.listAfterEdit` keeps additional categories only when main category and type are unchanged, and the UI tells the user when they are replaced.
- Multi-category splits (`allocateAcrossIds`) preserve totals for positive magnitudes; analytics callers pass absolute amounts.
- Search: accent-insensitive for Latin, keeps Devanagari/CJK intact (tested), multi-term AND, runs off the main thread.
