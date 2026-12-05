# Fix report 09 - import / export / backup (branch `fix/import`)

Covers `audit/09-import-export-backup.md` (IE-01..IE-30). Regression tests: `ImportExportFixTest` (new, 21 tests) and three added to `StatementImportTest`.
Built on `fix/data` (withSyncPaused, DL-17 nudge-log fix). No Room schema change, no migration, no new dependency.

## Notes for other fixers / owner

- New backup file format tag `LFB2` (600,000 PBKDF2 rounds). `LFB1` files from earlier versions still open. Minimum backup password is now 8 characters.
- `LedgerVaultBackup` gained an optional `settings` block (theme, language, notification toggles/hours/voice, own UPI id, hide-balances). Secrets, app lock/PIN, tokens, backup folder and password never travel. A restore now always applies the backup's base currency and user name.
- New ViewModel surface: `importPrompt` / `setImportFlipped` / `setImportAccount` / `confirmImportPrompt` / `cancelImportPrompt`, `lastImport` / `undoLastImport` (7 days, ids kept in SharedPreferences `import_undo`). New composable `ui/screens/ImportPreviewDialog.kt`, hooked in `MainActivity` next to the restore prompt. UI fixer: restyle freely, keep the calls.
- `AutoBackup.find(folder, passphrases)`, `preserve`, `rekey`; `BackupRunner.exclusive { }` (use for anything that changes the backup password or folder).
- Full "Delete Everything" deliberately keeps NO safety copy (erasure is the intent) and now purges `filesDir/backups` and the share cache. Partial deletes save a `before-clear` copy first (encrypted when a backup password is set). The files already in the user's chosen backup folder are not touched (the existing message says so); UI fixer may want to say it in the delete dialog.
- Supabase: nothing needed.

## Findings

| ID | Verdict | What changed (files) | Regression test | Notes |
|---|---|---|---|---|
| IE-01 | FIXED | `ImportParser` (flag `everyRowReadAsIncome`, `flipDirections`), `LedgerSyncRepository` (`previewExternalImport`, `undoImport`, `flipDirection`, ids/created accounts in outcome, balance sentence), `LedgerViewModel` (preview prompt, undo, persisted undo list), `ImportPreviewDialog`, `MainActivity`, `SettingsScreen` ("Undo last import" row) | `ie01_aFileOfPositiveNumbers...`, `ie01_previewNamesTheAccount...`, `ie01_aBackupOrABrokenFile...` | Preview shows counts and totals each way, the target account (picker), new accounts, warning when every row reads as income, flip checkbox. Undo removes records (balances follow) and accounts the import created. |
| IE-02 | FIXED | `ImportParser.symbolCurrency` (`$` follows CAD/AUD/SGD/NZD/HKD/MXN/TWD, `¥` follows CNY) | `ie02_aDollarSignMeansTheUsersOwnDollar` | |
| IE-03 | FIXED | `LedgerSyncRepository.deleteDeviceBackups`, `saveDeviceBackup` (encrypted with the backup password), VM full reset purges safety copies + `ExportCache.purgeAll` | `ie03_deletingEverything...` | "Share safety copy" then reports "No saved backup yet". |
| IE-04 | FIXED | `AutoBackup.find(folder, passphrases)` verifies a protected file by decrypting; falls back to earlier copies; VM passes the known password | `ie04_aTruncatedNewestFile...`, `ie04_aBackupWrittenBy...` | |
| IE-05 | FIXED | `BackupScreen`: `rememberSaveable` flag "a password was wanted"; if the password is gone after the chooser, nothing starts unprotected and the user is told. VM says whether backups are protected after each save | none (Compose launcher result; no UI test harness) | Password itself deliberately not saved in instance state. |
| IE-06 | FIXED | `buildVaultBackup` reads all tables inside one `db.withTransaction` | `ie06_theBackupReadsInOneTransaction...` (consistency smoke) | A deterministic race test is not possible in-memory; the transaction wrap is the fix. |
| IE-07 | FIXED | VM `clearSelectedData`: partial delete saves a `before-clear` safety copy first (aborts if it cannot) | covered by `ie03` (copy creation/encryption) | Full delete intentionally has no copy (see notes). Single-confirmation UX is the UI fixer's (UX-02). |
| IE-08 | FIXED | `AutoBackup.write`: earlier copy only replaced when >= 1 hour old (stamp file) | `ie08_oneMoreEditCannotReplace...` | Backup screen copy updated. Existing BackupTest still passes. |
| IE-09 | FIXED | `AutoBackup.preserve` (3 newest `LedgerFlow-kept-*`), used by `keepPhoneData`; `find` lists kept copies last | `ie09_aBackupFoundInANewFolder...` | |
| IE-10 | FIXED | `removeRowsMissingFrom` skips debts/goals/lists/items/reminders when the file has no such key | `ie10_restoringABackupWithoutAReminderSection...` | A section present but empty still replaces. |
| IE-11 | FIXED | `VaultSettingsBackup` in `LedgerVaultBackup`; `applyBackupSettings` (base currency, name, settings) on every restore path; VM refreshes vault state | `ie11_aRestoreBringsBackTheCurrencyAndSettings` | App lock/PIN stay out by design; copy says so. |
| IE-12 | FIXED | `normalizeDecimalSeparators`: one dot + exactly 3 digits (1-3 digit integer part, non-zero) is thousands | `ie12_oneDotAndThreeDigits...` | `0.123` and 2-digit decimals unchanged. |
| IE-13 | FIXED | `ImportedTxDraft.undated`; undated rows are de-duplicated without time against earlier IMPORT rows; message says re-import is skipped | `ie13_importingAnUndatedFileTwice...` | |
| IE-14 | FIXED | `findCol`: generic words (`type`, `kind`, ...) match exactly only; account column skips headers containing type/kind | `ie14_anAccountTypeColumn...` | |
| IE-15 | FIXED | Amount column never a date header; `value`/`total`/`sum`/`price`/`cost`/`amt` exact only; amount==date column guarded | `ie15_aValueDateIsNeverReadAsTheAmount` | |
| IE-16 | FIXED (copy) | Settings subtitle: spreadsheet is not a full backup; import message unchanged; JSON backup round-trips fully | n/a (copy) | |
| IE-17 | FIXED | VM writes the CSV with a UTF-8 BOM (import already strips it) | none (VM file write needs the Application graph) | |
| IE-18 | FIXED | "Back up everything" is written as `.lfb` protected by the backup password when one is set; subtitle says so | `ie26`/`ie03` cover the crypto path | No password set = readable file, as the copy states. |
| IE-19 | FIXED | `AutoBackup.rekey` (VM `setBackupPassphrase`): every latest/earlier/weekly copy is re-saved under the new password or none; other-kind earlier copy deleted on write | `ie19_changingThePasswordRetiresTheOldOne...` | Kept copies from another phone are left alone. |
| IE-20 | DEFERRED | none | n/a | "11 vs 12 sections" copy is UX-03 (UI fixer), `SettingsScreen.kt:806,1016`; suggest `ClearDataSection.entries.size`. |
| IE-21 | FIXED | `creditWords`: "credit card" no longer reads as money in | `ie21_aCreditCardBillPayment...` | |
| IE-22 | FIXED | A row ending in a balance is recognised even when most rows have none | `ie22_aRowThatEndsWithABalance...` | |
| IE-23 | FIXED | Already done by `fix/data` DL-17 (`deleteWithKeyPrefix`) | `DataLayerFixTest.dl17_...` | Verified in `clearSelectedDataAtomic`. |
| IE-24 | FIXED | `PdfText.read`: per-read scratch folder, page-by-page with `cancelled` poll and 90 s limit; VM passes `!isActive` | `ie24_aReadThatIsAbandoned...` | |
| IE-25 | FIXED | `BackupRunner.exclusive`; password change and folder start run inside it | none (needs a live race) | |
| IE-26 | FIXED | `LFB2` with 600k rounds, `LFB1` still readable; min password 8 | `ie26_newFilesUseMoreRounds...` | |
| IE-27 | FIXED | `readDate` regexes precompiled | `StatementImportTest` date cases | |
| IE-28 | FIXED | `StatementImportScreen`: duplicates computed on the flipped rows | none (Compose) | |
| IE-29 | FIXED (copy) | Backup screen says "the first copy made in each of the last 4 weeks" | n/a | Keeping first-of-week is intentional (a pre-damage copy). |
| IE-30 | FIXED | `CsvSafety` escapes `'` + formula char too | `ie30_aTextThatReallyStartsWithAnApostrophe...` | |
