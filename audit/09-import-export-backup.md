# 09 - Import / Export / Backup audit (LedgerFlow v2.2.0, branch develop)

Auditor slice: ImportParser, ImportDates, StatementParser, StatementImportPlan, StatementImportScreen, PdfText, CsvSafety, NameMatch, BackupScreen, backup/*, spreadsheet export, ExportCache, restore round-trip, delete flows in SettingsScreen. Read-only; nothing was built or run. Line numbers refer to the files as they are on disk now.

## Scope & files read

All under `android/app/src/main/java/com/ledgerflow/app/`:
- `domain/ImportParser.kt` (657), `ImportDates.kt` (107), `StatementParser.kt` (234), `StatementImportPlan.kt` (58), `CsvSafety.kt` (20), `NameMatch.kt` (28)
- `util/PdfText.kt` (57), `util/ExportCache.kt` (18)
- `backup/AutoBackup.kt`, `BackupCrypto.kt`, `BackupFolder.kt`, `BackupWorker.kt` (BackupRunner + worker)
- `ui/screens/BackupScreen.kt`, `StatementImportScreen.kt`, `SettingsScreen.kt` (Your data group, delete sheet, confirm dialogs)
- `ui/LedgerViewModel.kt` ~2060-2760 (backup folder, restore, statement, import, export, clear) and `MainActivity.kt` dialogs (restore prompt, folder choice, passphrase)
- `data/sync/LedgerSyncRepository.kt`: `importExternalDataOffline`, `restoreVaultBackupOffline`, `removeRowsMissingFrom`, `buildVaultBackup`, `exportLedgerCsv`, `saveDeviceBackup`, all `toDto/toEntity` mappers
- `data/local/LedgerDatabase.kt`: `recordTransactionAtomic`, `importStatementAtomic`, `ensureOpeningBalances`, `restoreMissingAccounts`, `hasUserData`, `clearSelectedDataAtomic`; `Entities.kt`; `security/VaultSecurity.kt` (state fields); `LedgerFlowApplication.kt`; `AndroidManifest.xml`, `res/xml/file_paths.xml`
- Tests skimmed: `BackupTest`, `StatementImportTest`, plus the import/export/clear cases in Audit/High/Medium/FollowUp/SyncFidelity/SyncRepositoryIntegration/LedgerInvariant regression tests.

## How it works (data flow)

**Import entry.** Settings and Accounts both call `vm.importCsvUri(uri)` (VM:2483). Bytes are read (40 MB cap) then routed: PDF -> `statementBytes` + `readStatement("")` (statement preview flow); `LFB1` magic -> `openBackup` -> `restorePlain`; everything else -> `repo.importExternalDataOffline` (repo:763).
- `importExternalDataOffline`: binary sniff -> decode (BOM/UTF-16) -> if the text looks like a LedgerFlow vault JSON ("transactions" and "accounts") it is a restore, else `ImportParser.parseTransactionsCsvOrJson` -> drafts -> per-draft dedupe, account/category resolution, `db.recordTransactionAtomic` (so balances move) inside one `withTransaction`.
- Restore: if the device has user data and `replaceExisting` is false, it only reports and the VM shows the "Replace your data?" dialog; on confirm it saves `before-restore-*.json` into `filesDir/backups` and calls `restoreVaultBackupOffline`, which soft-deletes everything missing from the backup, upserts every table, then `ensureOpeningBalances / restoreMissingAccounts / refreshLinkedRecords`.

**Statement PDF.** `PdfText.read` (pdfbox-android, mixed memory, scratch dir wiped in `finally`) -> `StatementParser.parse` (date-led lines, 2-decimal amounts, running balance used to prove sign) -> preview dialog (account choice, duplicate suggestion via `StatementDuplicates`, flip direction, balance mode KEEP/MATCH/APPLY) -> `importStatementAtomic`.

**Backup.** `BackupWorker.watch` observes 12 tables -> `requestSoon` (REPLACE, 45 s delay) + daily periodic -> `BackupRunner.run` (mutex) -> `repo.backupSnapshot()` (only if `hasUserData`) -> `AutoBackup.write` (previous <- latest, latest, week file once per ISO week, protect readable copies when a password exists, keep 4 weeks) through `TreeBackupFolder` (SAF). Crypto: `LFB1 | salt16 | iv12 | AES-256-GCM`, key = PBKDF2-HMAC-SHA256, 150k iterations, magic as AAD.

**Export.** "Export spreadsheet" -> `exportLedgerCsv` (13 columns, `CsvSafety.cell` on text); "Back up everything" -> `exportVaultJson` (plain JSON). Both written to `cacheDir/exports`, shared via FileProvider, purged (>10 min) on next app start or next export.

**Delete.** Settings sheet -> `clearSelectedData` -> `clearSelectedDataAtomic` (hard delete offline, tombstones when linked to a cloud account).

## Findings

| ID | Sev | Status | Where | Summary |
|---|---|---|---|---|
| IE-01 | High | CONFIRMED | `repo:828-923`, `VM:2483-2556`, `ImportParser:636` | Third-party CSV/JSON import has no preview, no undo, silently shifts account balances and silently picks an account/sign |
| IE-02 | Medium | CONFIRMED | `ImportParser:376-381, 166, 272` | A `$` in any amount cell forces currency USD, even for CAD/AUD/SGD users |
| IE-03 | Medium | CONFIRMED | `SettingsScreen:947`, `LedgerSyncRepository:386-395`, `VM:2603-2615` | "Delete Everything" does not remove the plaintext device backups; "Share last automatic backup" still works afterwards |
| IE-04 | Medium | CONFIRMED | `AutoBackup:62-68, 49-59`, `BackupCrypto:36` | A truncated newest `.lfb` passes `looksComplete`, `find()` returns it, restore reports "wrong password" and never falls back to the good previous copy |
| IE-05 | Medium | SUSPECTED | `BackupScreen:71-75, 77-81` | Chosen backup password lives in non-saveable `remember`; if the process dies while the folder chooser is open, backups start unencrypted without a word |
| IE-06 | Medium | SUSPECTED | `repo:1185-1241` | `buildVaultBackup` reads ~12 tables without one transaction; a concurrent edit gives an inconsistent snapshot (balance vs transactions) |
| IE-07 | Medium | CONFIRMED | `VM:2603-2654`, `SettingsScreen:947-ff, 1010-ff` | Destructive delete (including "Delete Everything") makes no safety copy and has a single confirmation; restore does make one |
| IE-08 | Medium | CONFIRMED | `AutoBackup:91-105`, `BackupScreen:181` | "Previous" copy is only one change old, so a mistaken delete followed by one more edit overwrites the only pre-delete copy (weeklies are first-of-week only) |
| IE-09 | Medium | CONFIRMED | `VM:2145-2156, 2121-2126`, `AutoBackup:91-105` | "Keep this phone's data and back it up here" promises the old backup "stays beside the new one"; after two changes it is gone |
| IE-10 | Medium | CONFIRMED | `repo:1083-1144`, `LedgerVaultBackup` defaults | Restoring an old/partial backup with replace soft-deletes every local debt, goal, list, reminder, item that the (older) format never carried |
| IE-11 | Medium | CONFIRMED | `SettingsScreen:430-434`, `VaultState`, `repo:953-1066` | "Back up everything" is not everything: theme, language, notification prefs, own UPI id, widget picks, app-lock are not in it; baseCurrency/userName only restored at first-run |
| IE-12 | Low | CONFIRMED | `ImportParser:427, 438` | `1.234` (one dot, three digits) is read as 1.234 -> 1.23 (INR/EUR) instead of 1,234 |
| IE-13 | Low | CONFIRMED | `ImportParser:181, 276`, `repo:950-951` | Rows with no date are dated `now - i s`, and the dedupe key includes time, so re-importing an undated file duplicates every row |
| IE-14 | Low | CONFIRMED | `ImportParser:583` | `findCol` partial match: header "Account Type" (values like "Credit Card") becomes the Type column and overrides the amount sign |
| IE-15 | Low | CONFIRMED | `ImportParser:562` | Amount partial match: "Value Date" can be picked as the amount column; a blank debit+credit row then imports the date digits as a huge amount |
| IE-16 | Low | CONFIRMED | `repo:909, 899-921` | Own-CSV round trip loses source (all rows become IMPORT), applied amounts (historic FX), category splits, debt/goal links |
| IE-17 | Low | CONFIRMED | `repo:1243-1272`, `VM:2573-2575` | CSV is written without a BOM, so Excel shows mojibake for non-ASCII merchants/names |
| IE-18 | Low | CONFIRMED | `VM:2568-2590` | "Back up everything" shares a plaintext JSON through any app; no option to protect it with the existing `BackupCrypto` |
| IE-19 | Low | CONFIRMED | `AutoBackup:49-59, 96-101` | After removing/changing the password, stale `PREVIOUS.lfb` / old-password copies remain; find() prefers `PREVIOUS.lfb` over a newer `PREVIOUS.json`; old password still opens old weeklies |
| IE-20 | Low | CONFIRMED | `SettingsScreen:766, 947` | Copy says "all 11 data sections"; `ClearDataSection` has 12 |
| IE-21 | Low | SUSPECTED | `StatementParser:53-56, 314` | `creditWords` contains `credit`/`deposit`: "CREDIT CARD BILL PAY" on a debit account guessed as money in (only when direction is unproven; flagged "check") |
| IE-22 | Low | SUSPECTED | `StatementParser:287-296` | When fewer than half the rows carry a balance, rows that do carry one use `moving.last()` = the balance as the amount |
| IE-23 | Low | CONFIRMED | `LedgerDatabase:2114-2117` | Clearing "Important Dates" also wipes `nudge_log`, so already-sent budget/bill/backup notifications can fire again |
| IE-24 | Low | SUSPECTED | `PdfText:520-546`, `VM:2290-2320` | Cancel/re-unlock does not stop the running PDFBox job; the old job's `finally` deletes scratch files the new one uses (second attempt can fail as "damaged"); no parse timeout |
| IE-25 | Low | SUSPECTED | `BackupWorker:35-60, VM:2183-2187` | Password change racing an in-flight backup can leave files under the old password while UI says "up to date" |
| IE-26 | Low | CONFIRMED | `BackupScreen:61, 249`, `BackupCrypto:19` | Min password 6 chars with 150k PBKDF2 iterations (below current guidance of ~600k for SHA-256) |
| IE-27 | Nit | CONFIRMED | `StatementParser:360-378` | `readDate` compiles three Regex objects per row |
| IE-28 | Nit | CONFIRMED | `StatementImportScreen:131-133` | Duplicate detection uses the unflipped sign; flipping direction does not refresh the duplicate hint |
| IE-29 | Nit | CONFIRMED | `AutoBackup:112` | Weekly file is the first backup of the week, not the last; "one for each of the last 4 weeks" can be 6 days stale |
| IE-30 | Nit | CONFIRMED | `CsvSafety:15-16` | A user text that really begins with `'` followed by `=`/`+`/`-`/`@` loses its apostrophe on re-import |

### Detail (the ones that need a scenario)

**IE-01 (High).** Scenario: user imports a Splitwise/bank CSV whose Amount column holds positive numbers for spending and has no Type/Dr-Cr column. `resolveCsvRowAmountAndType` (ImportParser:636) sets `INCOME` for every positive amount; JSON path does the same (ImportParser:258-260). Rows are then written through `recordTransactionAtomic` (repo:897), so the account balance rises by the whole spend. Target account for rows with no Account column is `accounts.value.firstOrNull()` (VM:2489), typically "Cash Wallet", and the result message never names it. There is no preview (only the PDF flow has one), no "undo this import", and the Records "Imported" filter is the only handle. The statement flow, by contrast, offers KEEP / MATCH / APPLY for the balance. Fix: a preview sheet for CSV/JSON (count of income vs expense, total in/out, target account picker, balance mode), warn when a file with no type column has no negative amounts, and an "Undo last import" using a batch id or `createdAt`.

**IE-02.** `parseAmountCell` checks symbols first and `$` maps to USD (ImportParser:53-59, 376-381); `currency = rowCurrency ?: amtCurrencyHint ?: cleanCur` (ImportParser:166). A CAD/AUD/SGD user (all offered in Settings currency list) with "$12.50" cells gets USD rows converted at today's USD rate into their account. Also `¥` is always JPY. Fix: treat `$`/`¥` as ambiguous and prefer the default currency when it also uses that symbol.

**IE-03.** `saveDeviceBackup` writes plaintext JSON to `filesDir/backups` before restores and account switches (repo:386-395, 792, 294). Nothing ever deletes that folder except the keep-5 trim; `resetAllDataFresh`, `turnOffBackup` and `resetSyncAndCloudState` do not touch it. After "Delete Everything" the user's full ledger is still on the phone and `shareSavedBackup` (VM:2700) will still share it. It is also not protected by the backup password. Fix: delete the folder on full reset, encrypt these copies when a password exists, say so in the delete dialog.

**IE-04.** `looksComplete` for an encrypted file only checks `size > 48` (AutoBackup:64). A write that died halfway leaves a long-enough prefix. `find()` returns it as the newest; `openBackup` cannot decrypt it with any known password and shows the password prompt ("That password does not open this file") and `PREVIOUS`/weekly are never tried. Fix: pass the passphrase into `find()` and require a successful `decrypt`, or add a length/hash trailer.

**IE-05.** `chosenPassword` is `remember` (BackupScreen:71), cleared in the launcher callback. `MainActivity` handles rotation via `configChanges`, but not process death, dark-mode/locale/density changes. The OS folder chooser is a separate task, so low-memory kill is plausible. Result: `vm.chooseBackupFolder(uri, "")` starts readable backups although the user chose a password; the UI then says "Password: Off" only if they look. Use `rememberSaveable` or keep the pending password in the ViewModel, and show a clear "protected / not protected" confirmation after setup.

**IE-06.** `buildVaultBackup` calls `getAllActive()` per table sequentially (repo:1189-1235) and also calls `ensureLinkedBases()` (a write) first. The worker runs in the background while the user edits. A transaction added between the transaction read and the account read yields an account balance that includes a transaction missing from the file; restore does not recompute balances. The next backup fixes the file, but the manual "Back up everything" export has no second chance. Fix: wrap the reads in `db.withTransaction`.

**IE-07/IE-08/IE-09 (backup safety net).** `AutoBackup.write` rotates `PREVIOUS` on every successful change-driven backup (AutoBackup:91-105). Sequence: user clears Transactions at 10:00 -> 10:01 backup (previous = good, latest = cleared) -> user edits anything -> 10:03 backup (previous = cleared, latest = cleared). Only a weekly copy taken earlier that week survives. The Backup screen text (BackupScreen:181) describes this as "the one before it" without saying it is only one change back. For IE-09, `keepPhoneData` (VM:2121) keeps an old foreign backup only until the second write. Fix: take a time-based previous (at most one rotation per hour/day), and take an automatic `before-clear` device backup before any partial/full delete.

**IE-10.** `removeRowsMissingFrom` is driven by the lists in the backup; sections introduced after the backup's version default to `emptyList()` (LedgerVaultBackup:189-195), so replacing from an older backup removes all current debts, goals, shopping lists/items and reminders. The confirmation dialog only mentions transactions and accounts. Fix: skip the removal for sections whose key is absent in the file (use nullable lists), or list what will be removed.

**IE-11.** Not carried: `themeMode, appLanguage, nudge* prefs, quiet hours, myUpiId, widgetListSelections, appLock/pin (by design), hideBalances, autoBackup config, cached FX, seenStories`. Only `restoreAtStart` applies `baseCurrency`/`userName` (VM:2402-2419); `restorePlain` (folder restore, picked file) restores neither, so a phone whose base currency differs keeps its own and the shopping prices are converted instead (repo:1000-1003). "Back up everything" (Settings) therefore over-promises. Rename ("Back up my data") or include non-secret preferences.

**IE-12.** `normalizeDecimalSeparators` treats a single dot as decimal always (ImportParser:427). `parseAmountCell("1.234")` -> 1.23. The existing test covers `1.234,56` only. Heuristic: one dot followed by exactly three digits and a currency with 2 decimals and no other separator is ambiguous; prefer thousands when the file elsewhere uses comma decimals or the cell has a `€` etc.

**IE-13.** Undated rows: `fallbackTime = nowMs - (i - headerRowIndex) * 1000` (181) / `nowMs - idx*1000` (276); `importKey` includes `atMs/1000` (repo:951). Import the same undated file twice -> 2x rows. The message does say "dated today", but not that it will duplicate.

**IE-14/15.** `findCol` falls back to `contains` for every alias. Header `Account Type` contains `type` -> `typeIdx`; a value like "Credit Card" -> `classifyTypeToken` returns INCOME (contains "credit") and `explicitType` wins over the sign (ImportParser:624-636). `Value Date` contains `value` -> `amountIdx` when no `Amount` header exists; if both debit and credit cells of a row are blank, the date cell is parsed as 28112026 -> an amount of ~28 million. Fix: only allow partial matches for a vetted alias list and never for `type`/`value`.

**IE-16.** Not a defect for a spreadsheet export, but the Settings subtitle is only "Your transactions as CSV" and the import message does not warn that a CSV round-trip cannot restore history exactly. Only the JSON path (`appliedMinor`, `linkType/linkId`, `categoryIdsCsv`, `sourceTag` are all in `toDto`) round-trips.

**IE-19.** `kept = old` keeps the old encrypted bytes under the old password (AutoBackup:96-100); `protectReadableCopies` handles only `.json`. After a password change the old password still opens previous and weekly copies; after removing the password, `PREVIOUS.lfb` stays and `find()` lists `PREVIOUS.lfb` before `PREVIOUS.json`.

**IE-21/22.** Parser heuristics, mitigated by the preview, the "check" flag and the mismatch counter; listed because they produce wrong signs/amounts in plausible layouts (statements printing balance only on the last row of a day).

## Design / UX notes

- CSV/JSON import is the only import path with no preview; the PDF path has an excellent one. Make them consistent.
- Import result messages are good (skipped counts, new accounts "start from zero, check balances") but never mention that existing account balances moved.
- Backup screen copy is honest about phone loss and passwords. Add: how far back the "previous" copy goes; whether the folder is protected after setup; what is not included.
- Password rules: 6 characters minimum is thin for an offline-attackable file; the dialog warns that a forgotten password cannot be recovered (good).
- "Back up everything" and "Share last automatic backup" are confusingly named (the latter is a pre-restore/pre-switch copy, not an automatic backup).
- Delete sheet: no "export first" nudge, no count of what is un-recoverable, "11 sections" wrong, cloud wording appears for local-only sections.
- Restore dialog: good (shows counts and date, red confirm, safety copy). It should also say that debts/goals/lists/reminders will be replaced.
- Statement preview: very good (balance check, duplicates unticked, tap to flip, three balance modes with the default KEEP).

## Test coverage gaps

Existing coverage is strong (parser dates/amounts/UTF-16, CSV round trip and dedupe, formula escaping, restore replace/confirm, backup rotation, password, failed write, statement parsing incl. real PDF and locked PDF, balance modes, clear sections). Missing:
- Truncated encrypted file / fallback to previous (IE-04); password change then restore from fallback (IE-19).
- Import of positive-only amounts without type; `Account Type`/`Value Date` headers; `$` with non-USD default; `1.234`; undated re-import (IE-01, 02, 12-15).
- Restore of an old-format backup over existing debts/reminders (IE-10); restore does not restore `baseCurrency` outside first-run.
- Snapshot consistency under concurrent writes (IE-06); `BackupRunner` + password-change race (IE-25).
- `TreeBackupFolder` (SAF) has no test at all (createDocument naming, "wt" truncate, null cursor).
- `BackupWorker` scheduling/observer and `tellUser` throttling; delete-everything leaving `filesDir/backups` (IE-03); `nudge_log` wipe (IE-23).
- Statement parser: balance-only-on-some-rows, card statement with running balance, `CREDIT CARD PAYMENT` narration.

## Cross-feature risks

- Import writes through `recordTransactionAtomic` and auto-category rules (`MagicRuleEngine`), so account balances, budgets, analytics and widgets move immediately; sync gets `pendingSync = true` rows (large imports create large pushes).
- Restore sets every row's `updatedAt = now` and `pendingSync = true` and tombstones missing rows, so with cloud sync on it overwrites the cloud (intended, but combined with IE-10 deletions of local-only sections it is only local).
- `buildVaultBackup` calls `ensureLinkedBases()` (writes debts/goals) and so triggers its own invalidation once; harmless but it is a write inside a read path (Debts/Goals slice).
- `clearSelectedDataAtomic` clears `nudge_log` with Reminders (Notifications slice, IE-23) and does not touch device backups or the backup folder (IE-03).
- FX: import skips currencies with no rate (`FxConverter.hasRate`); first launch before rates are cached may skip foreign rows.
- `exportLedgerCsv` includes PENDING_REVIEW rows with blank account; re-importing them keeps them unassigned (correct).

## What is solid

- Crypto: per-file random salt and IV, GCM with the magic as AAD, wrong password/damage returns null, PBKDF2 off the main thread; passphrase never logged.
- AutoBackup: read-back verification of every write, earlier copy secured before the latest is touched, "wt" truncate, empty phone never overwrites a backup, week pruning, readable copies converted before deletion when a password is added.
- BackupRunner serialises runs with a mutex and ignores results if the folder changed mid-run; worker failure notice throttled to once a day; backup auto-disabled by full reset.
- Restore: confirmation before replacing, safety copy, transactional, per-table soft deletes, `ensureOpeningBalances/restoreMissingAccounts/refreshLinkedRecords` after, old backups default sanely, transaction details/review status/applied amounts/links all round-trip through `toDto/toEntity`.
- Import: size cap, BOM/UTF-16 handling, binary sniffing with helpful messages, delimiter detection, quoted newlines, split debit/credit, record-id dedupe for own exports, identical-row dedupe that still lets in-file repeats through, account/transfer handling with a 25-account guard, `NameMatch` whole-word logic, per-currency decimal places, unreadable-date reporting, formula injection escape/unescape.
- Statement: running balance used to prove direction, mismatch counter, newest-first handling, locked/scanned/damaged PDFs explained, page cap, scratch cleanup, password never stored, duplicate suggestion, balance invariant kept in all three modes (`openingBalance` adjusted).
- ExportCache purge on start and before each export; FileProvider paths limited to exports/backups/updates; `allowBackup=false`.
