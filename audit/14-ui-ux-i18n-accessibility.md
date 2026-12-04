# 14 - UI/UX design, navigation, theme, i18n and accessibility

Auditor slice: MainActivity / nav graph (drawer), OnboardingScreen, HomeScreen, SettingsScreen, ui/theme, ui/components, i18n (I18n.kt + hi.tsv), a11y, formatting, state restoration.
Read-only audit. Branch `develop`, v2.2.0. Evidence labels: CONFIRMED = traced in code with a concrete scenario; SUSPECTED = plausible, needs a device or test.

## Scope & files read

All paths under `android/app/src/main/` unless noted.

- `java/com/ledgerflow/app/MainActivity.kt` (whole file), `AndroidManifest.xml`, `res/values*/themes.xml`
- `ui/screens/OnboardingScreen.kt`, `HomeScreen.kt`, `SettingsScreen.kt` (whole files)
- `ui/theme/Theme.kt` (whole file)
- `ui/components/Layout.kt`, `Components.kt` (first 140 lines), `FitText.kt`, `AppLock.kt`
- `i18n/I18n.kt`, `assets/i18n/hi.tsv` (1375 entries; analysed with a script), `domain/Plurals.kt`
- `domain/FinanceMath.kt` (MoneyFormatter / FxConverter part), `domain/AmountText.kt`
- Called into: `LedgerViewModel.kt` (setAppLanguage, setBaseCurrency, completeOnboarding, restoreAtStart, clearSelectedData, shareSavedBackup, signIn/Out, PIN functions, onAppForegrounded, addTransaction), `LedgerDatabase.kt:26-84` (ClearDataSection), `security/VaultSecurity.kt` (defaults)
- Sweeps (grep) over ui/, widget/, data/, domain/, update/, notify/ for un-wrapped user strings, contentDescription, imePadding, rememberSaveable usage.
- Tests read: `src/test/.../TranslationTest.kt`, MoneyFormatter asserts in `FinanceMathTest.kt`.

Not deeply read (other slices): AddTransactionSheet internals, the other screens' bodies, Charts, StoriesUi, widget layouts.

## How it works (data flow)

- **Theme**: `vault.themeMode` (SYSTEM / LIGHT / FLOW_DARK / PREMIUM_DARK) -> `resolveLedgerPalette` -> `LedgerFlowTheme` provides `LocalLedgerPalette` plus a Material3 scheme built from the palette. Screens read colours through the `@Composable` getters (`SlateInk`, `SurfaceCard`, ...). `MainActivity` calls `enableEdgeToEdge` again in a `SideEffect` to flip the system-bar icon style.
- **i18n**: `tr(english, args)` looks the English sentence up in a map loaded from `assets/i18n/hi.tsv` (English TAB Hindi) and falls back to English. `I18n.apply` runs in `LedgerFlowApplication`, `MainActivity.onCreate` and `setAppLanguage`. Language changes call `recreate()`. `tr()` is not reactive, so the recreate is what refreshes the UI. Numbers always format with `Locale.US`. Dates use `I18n.dateLocale()` (hi-IN or US).
- **Navigation**: one `MainActivity`, one `NavHost` with `home` as start destination. Ten main routes sit in a `ModalNavigationDrawer`. `settings`, `notifications` and `backup` are pushed on top without `popUpTo`. Add-transaction is not a route: it is a `rememberSaveable` boolean that replaces the whole shell. Widgets, notifications and the share intent reach screens through `EXTRA_WIDGET_ROUTE` or `ACTION_SEND`.
- **Lock**: `_isLocked` starts as `appLockEnabled`. `onStop` records the time, `onStart` -> `onAppForegrounded` re-locks if the time away is at least `autoLockSeconds` (default 10).
- **Money display**: `MoneyFormatter.formatMinor` with a symbol table, Western `#,##0.00` grouping, JPY as the only 0-decimal currency, "••••" when masked.

## Findings

Counts: Critical 0, High 0, Medium 7, Low 24, Nit 6. (I18N-09 is a Nit in practice; the Onboarding IME note below is a SUSPECTED Low.)

### Medium

| ID | Sev | Status | Where | What / scenario | Suggested fix |
|---|---|---|---|---|---|
| UX-01 | Medium | CONFIRMED | `domain/FinanceMath.kt:59-61` (`formatMinor`) | INR is the first and default currency in onboarding, but amounts always use `#,##0.00` with `Locale.US` symbols. 12,34,567.89 is shown as `₹1,234,567.89`. Indian users expect lakh/crore grouping. The app even parses "2 lakh" by voice (`FollowUpRegressionTest.kt:293`), so the product knows its audience. The tests assert only western grouping (`FinanceMathTest.kt:52-55`). | Use an `en-IN` / `hi-IN` grouping pattern (`#,##,##0.00`) when the currency is INR. Add a test. |
| I18N-01 | Medium | CONFIRMED | `data/sync/LedgerSyncRepository.kt:775,787,804,823,943,1064`; `domain/ImportParser.kt:131,142,223,236`; `data/local/LedgerDatabase.kt:1507-1523`; `update/AppUpdateManager.kt:323-364`; `data/sync/LedgerSyncRepository.kt:319-343`; surfaced at `LedgerViewModel.kt:1174,2261,2264,2421,2463,2552,2670,2686,2883` | Messages built in the data/domain layers are plain English and shown as-is: import outcomes ("Imported N transactions..."), parser errors, sync errors ("Cloud push failed (HTTP 500)"), category errors, update failures. `TranslationTest` only sees literals inside `tr("...")`, so it passes. Hindi users get English in these snackbars and dialogs. | Return typed results (enum / code + args) and call `tr()` in the VM or UI, or wrap the literals in `tr()` in those layers. Extend the test to flag `message = "` literals. |
| I18N-02 | Medium | CONFIRMED | `widget/QuickTransactionOverlayActivity.kt:551,558,605,636,649,655,710,727`; `widget/VoiceShoppingOverlayActivity.kt:205,441,450,483,484,493,533,534,544,557,586,598,624,643,656`; `widget/WidgetListPickerActivity.kt:152,158,211,219`; `LedgerWidgetCoordinator.kt`; `res/values/strings.xml:5-11`; `update/UpdateInstallReceivers.kt:144-145` | The home-screen widget surfaces, the three overlay activities and the "updated" notification contain zero `tr()` calls. They are the fastest-to-reach screens (1-tap Expense, Voice, Smart paste). Content descriptions there are hard-coded English too ("Microphone", "Selected", "Close"). A Hindi user sees an English quick-add sheet. | Wrap every literal in `tr()`. Widget XML strings need `values-hi` or must be set from code. |
| UX-02 | Medium | CONFIRMED | `SettingsScreen.kt:766,947` vs `LedgerDatabase.kt:26-77` | Copy says "all 11 data sections". `ClearDataSection` has 12 entries (the REMINDERS entry, "Important Dates", was added later), and the same sheet shows an "x/12" counter. The hi.tsv translations also say 11. On the destructive screen the count shown to the user is wrong. | Build the text from `ClearDataSection.entries.size`, or drop the number. |
| UX-03 | Medium | CONFIRMED | `SettingsScreen.kt:910-912, 933-993, 974-983` | "Delete Everything" takes two taps (button, then dialog button). There is no typed confirmation, no countdown, and no offer to export or back up first, although a "Back up everything" row sits a few rows above. For linked accounts the cloud copy is deleted by default (`deleteFromCloud = true`). The partial path deletes from the cloud with no choice (`LedgerViewModel.kt:2616`: `reachCloud = linked && (deleteFromCloud || !everything)`). | For full reset, offer "Back up first" inside the dialog, or require typing a word. Show the cloud consequence in the partial case too. |
| NAV-01 | Medium | SUSPECTED | `MainActivity.kt:594-611` | When `showAddModal` is true the composable does an early `return`, so the `NavHost` (and the drawer, Scaffold and SnackbarHost) leave the composition. Every `remember` / lazy-list scroll position in the underlying screen is lost. After saving an expense from Records or Home the list jumps back to the top, and typed search text and expanded rows reset. Screens such as Budgets, Accounts, Categories and Records have almost no `rememberSaveable` (0 of 54 / 26 / 24 / 16 remembers). A snackbar queued during the modal appears only after it closes. | Overlay the Add screen (Box above the Scaffold, or a `NavHost` route with `popUpTo` + `saveState`) instead of returning early. |
| UX-04 | Medium | CONFIRMED | `LedgerViewModel.kt:2823-2833`, `MainActivity.kt:500-504`, default `VaultSecurity.kt:36` | The re-lock check fires on every `onStart` after an `onStop` and has no notion of "app-initiated" trips. With the default 10 s, a user who opens the system file picker (Import, Restore, Backup folder), the share chooser, notification-access settings or install-permission settings and takes more than 10 s is thrown to the lock screen on return. With "Immediately" (0 s) every one of those trips locks, and so does `recreate()`: changing the language in Settings drops the user onto the lock screen. | Suppress the lock for a short grace window after launching a known external activity, or skip it when the return carries an activity result. Do not lock on `recreate()`. |

### Low

| ID | Status | Where | What / scenario | Fix |
|---|---|---|---|---|
| NAV-02 | CONFIRMED | `MainActivity.kt:442-447,574-581`; `AndroidManifest.xml:46` (`exported="true"`) | `EXTRA_WIDGET_ROUTE` is passed unchecked to `navController.navigate(target)`. Any app can start `MainActivity` with `extra_widget_route="bogus"`, and Navigation throws `IllegalArgumentException`, so the app crashes. No data exposure (the lock screen still gates the shell), but it is a remote-triggerable crash. | Allow-list against the route set before navigating. |
| UX-05 | CONFIRMED | `OnboardingScreen.kt:90-92,275-293` | Continue is disabled with no reason shown. Name + currency + an email but a 5-char password, or an invalid email, leaves a greyed button whose label still reads "Continue with INR". No `isError` / supporting text on the fields. Email validity is `contains("@") && contains(".")`. | Show inline errors. |
| UX-06 | CONFIRMED | `SettingsScreen.kt:279` -> `LedgerViewModel.kt:2773-2776` | Sign out is one tap with no confirmation. Data stays local, but sync stops silently and pending changes may be waiting. The confirmation text says "(local Room data preserved)", jargon shown to users (and in hi.tsv:425). | Confirm when `pending > 0`. Reword. |
| UX-07 | CONFIRMED | `SettingsScreen.kt:621-655` | The sign-in dialog closes immediately on submit (`showAuthDialog = false`). Validation or network errors arrive later in a snackbar and the typed email and password are lost. The fields lack `KeyboardType.Email` / `Password`. | Keep the dialog open until the VM reports. Set keyboard types. |
| I18N-03 | CONFIRMED | `SettingsScreen.kt:262` | `else "never"` is a bare literal inside `tr("Last synced %s", lastSync)`. Not in hi.tsv, so Hindi reads "... को अंतिम सिंक never". | `tr("never")`. |
| I18N-04 | CONFIRMED | `AppLock.kt:170,173`; `CategoriesScreen.kt:635`; `StatementImportScreen.kt:161,277`; `Charts.kt:306` | English plural bugs. `tr("Try again in %s seconds")` with `coerceAtLeast(1)` gives "1 seconds". "%s tries left" can reach "1 tries left". "Delete 1 categories?" (a one-item selection). "1 entries found". "Import 1 entries". "Last 1 weeks". Other call sites already special-case 1 ("1 day before"), so the pattern is known. | Use `countOf` or a singular key. |
| I18N-05 | CONFIRMED | `LedgerViewModel.kt:730-735` | Default merchant names "Income Entry" / "Account Transfer" / "Expense Entry" are stored in the DB in English, so they stay English in lists under Hindi (and in CSV exports). | Store blank and render via `tr()` at display time. |
| I18N-06 | CONFIRMED | `ui/components/DateTimeField.kt:72,108`; `AddTransactionSheet.kt:514` | Bare `Text("OK")` and `Text("optional")`. | Wrap in `tr()`. |
| I18N-07 | CONFIRMED | hi.tsv (Net worth, Debt, Debts) | Terminology: "Net worth" -> "कुल संपत्ति" (reads as "total assets", but the figure is assets minus debts). "Debt" -> "कर्ज़" on the Home card but "Debts" -> "उधार" in the drawer and screen title. "Delete", "Remove" and "Discard" all map to "हटाएँ", so "Discard this payment" and a destructive delete look alike. | Align on one word per concept. Use "निवल संपत्ति / शुद्ध मूल्य". |
| I18N-08 | SUSPECTED | `I18n.kt:63-72` | The fallback `String.format(Locale.US, english, *args)` is outside the try. An English key with a literal `%` plus args (for example `tr("50% off %s", x)`) throws on the first attempt and again in the fallback, so it crashes. Today no such key exists (script check: all `%` in keys with args are `%s`, `%d` or `%%`). Entries with `%%` but no args would print `%%`. | Wrap the fallback and return the raw pattern. |
| I18N-09 | CONFIRMED | `HomeScreen.kt:361-363` | The chart week labels "1-7", "8-14", ... use Latin digits and a hard-coded month-length. Nit-level for Hindi. The "22-31" bucket uses the actual month length but the earlier weeks' data buckets are not shown to be consistent. Verify in AnalyticsCalculator (other slice). | - |
| A11Y-01 | CONFIRMED (calculated) | `HomeScreen.kt:561-565,590` | Light-theme net-worth card: footnote text is white at alpha 0.78 over the gradient end `#047857`. Blended ratio is about 3.98:1 at the right end, below 4.5:1 for 12 sp text. The left end of the gradient is fine. | Use alpha 0.9 or a darker end stop. |
| A11Y-02 | CONFIRMED | `MainActivity.kt:1045` | Drawer item icon has `contentDescription = label` next to the same label text, so TalkBack reads each entry twice. | `null`. |
| A11Y-03 | CONFIRMED | `SettingsScreen.kt:726-772,785-847` | Each clear-data row is a clickable `Surface` containing a `Checkbox` with its own `onCheckedChange`: two focus stops per row, and the checkbox has no label. | Use `toggleable` on the row and `Checkbox(onCheckedChange = null)`, as `SwitchRow` / `CheckRow` already do. |
| A11Y-04 | CONFIRMED | e.g. `SettingsScreen.kt:889` (10 sp), many 11 sp texts | Body text at 10-11 sp (sp scales with font size, but the baseline is small). Fixed heights of 46 / 52 dp on buttons (`SettingsScreen.kt:905,913`; `OnboardingScreen.kt:284`) with `maxLines = 1` will clip at large font scale or in Hindi. `FitText` clips silently at 9 sp (`FitText.kt`). | Use `heightIn(min=)`; raise the minimum text size. |
| UX-08 | CONFIRMED | `SettingsScreen.kt:552`; `LedgerViewModel.kt:611-622` | Changing the base currency is a single chip tap with no explanation. Existing records, budgets and goals keep their own currencies, and only shopping prices and an empty starter wallet are converted. The dialog says "All screens, totals, budgets, and reports display in this currency." | Add a confirm or a one-line note. |
| UX-09 | CONFIRMED | `OnboardingScreen.kt:87` vs `SettingsScreen.kt:219` vs `FxConverter.supportedCurrencies()` (12 codes) | Three different currency lists. Onboarding and Settings share an identical 8-item hard-coded copy. A backup restored with base currency "AED" or "CHF" (`restoreAtStart`) leaves no chip selected in Settings. | One shared list. |
| UX-10 | CONFIRMED | `SettingsScreen.kt:407-410` vs `437-439` | Two different "automatic backup" concepts with overlapping names: "Automatic backup" (scheduled to a folder) and "Share last automatic backup" ("Saved before a restore or an account switch"). Also `context.startActivity(it)` at `:439` is unguarded, unlike the other rows that use `context.open { ... }`. Chooser intents rarely throw, so the unguarded call is a robustness nit. | Rename the second row "Share safety copy". |
| UX-11 | CONFIRMED | `SettingsScreen.kt:881-891` | The label "Reset kept account balances to zero" has a subtitle describing the unchecked state ("Unchecked reverses ..."). Confusing wording on a destructive option. | Describe both states. |
| STATE-01 | CONFIRMED | `AndroidManifest.xml:45` (no `uiMode`, `fontScale`, `locale`, `density` in `configChanges`) | The Activity is recreated on dark-mode switch, font-size change, language change and display-size change. Nearly all dialogs and sheets use `remember`, not `rememberSaveable` (Settings: 0 saveable of 29 remembers; Budgets 0/54; Accounts 0/26). Typed data in an open editor is lost on any of these events, or on process death. Add-Transaction is well saved (13 saveable). | Prefer `rememberSaveable` in editors, or add the config flags and recompute. |
| STATE-02 | CONFIRMED | `OnboardingScreen.kt:83` | The password is stored with `rememberSaveable`, so it is written into the saved-instance-state bundle (system_server). Minor exposure. | Keep it in plain `remember`. |
| THEME-01 | CONFIRMED | `res/values/themes.xml`, `values-night/themes.xml` | The window background and status-bar flag come from the phone's night mode, not the app's theme. Phone light + app on Premium Black gives a white flash on cold start, and the reverse gives a dark flash. `MainActivity.kt:162-171` also starts with the light bar style before the SideEffect flips it. | Use the SplashScreen API, or a neutral background. |
| NAV-03 | CONFIRMED | `MainActivity.kt:567-572` | The snackbar uses the default Short duration (about 4 s) and has no action, but carries long import and restore result texts. TalkBack users get little time. | Use `Long` / `Indefinite` for long messages. |

### Nit

| ID | Where | What |
|---|---|---|
| NIT-01 | `MainActivity.kt:185-204` | `enableEdgeToEdge` runs on every recomposition of the root, not only when `isDark` changes. |
| NIT-02 | `SettingsScreen.kt:137` | Auto-lock options stop at 1 minute (Immediately / 10 s / 1 min). Users often want 5 min. |
| NIT-03 | `VaultSecurity.kt:62` | Comment says `SYSTEM, LIGHT, DARK`; real values are FLOW_DARK / PREMIUM_DARK. |
| NIT-04 | `AndroidManifest.xml:33` | `supportsRtl="true"` with no RTL language shipped. A phone in Arabic or Urdu gets a mirrored layout with English LTR text and unisolated currency strings. |
| NIT-05 | `Theme.kt:75` | Light-theme `outflowBar` (`#CBD5E1`) on white is about 1.5:1 as a chart element. Mostly decorative. |
| NIT-06 | `OnboardingScreen.kt:64` | Duplicate `EmeraldDark` import (compiles, but sloppy). |

### Priorities not raised as findings (verified fine)

- No IME problem was proven for Onboarding: it has no `imePadding()` (`OnboardingScreen.kt:94-101`) while the Activity uses edge-to-edge (SUSPECTED, Low). With `enableEdgeToEdge`, `adjustResize` alone does not resize on API 30+. The email and password fields may sit under the keyboard until the user scrolls. The Add modal, the lock screen and several sheets do use `imePadding`.

## Design/UX notes

- **First run** is short and clear: name, currency, optional cloud account, "Everything works offline". Good copy. Weak points: no inline validation (UX-05), the currency has no locale default (INR could be preselected from the phone's country), and the Lock icon beside "SELECT CURRENCY" suggests the choice is permanent while the text says it can be changed later. The Home empty state is coherent ("Nothing recorded yet. Tap + to add your first entry."), but the Accounts card for a user with no accounts shows only "Add account" with no explanation.
- **Home hierarchy** is good: net worth first, with an honest footnote ("Not in this total: owed to you ..."), then review items, dates, month, accounts, budgets, goals, recent. Pending-review and "waiting for your OK" cards use an amber border and a clear action. The one-tap "Confirm: <category>" and the "Confirm all suggested (n)" list dialog are well thought through. The Hide-amounts toggle is on the first screen.
- **Navigation model**: the drawer has 10 destinations plus "Smart paste" and "Settings". Notifications and Backup are reachable only through Settings or a Home card. The FAB's meaning changes per route (add debt / checklist / budget / date / transaction), with matching content descriptions. That is good, but the same "+" on Accounts adds a transaction, not an account.
- **Terminology**: "Records" (screen), "transactions" (internal, and in Delete data), "payments" (pending review), "entries" (import). "Debt" (net worth card, Hindi "कर्ज़") vs "Debts" (screen, Hindi "उधार", meaning lent and borrowed). "Automatic backup" has two meanings (UX-10). "Budgets & Goals" is the drawer entry, but Home has separate "Budgets" and "Savings goals" cards.
- **Destructive actions**: delete-all is under-protected (UX-03). The restore-from-backup and account-switch dialogs are well done (they state that a copy is saved first, with red buttons). The Forgot-PIN erase explains the loss clearly but is reachable by anyone holding the phone, which is acceptable.
- **Accessibility positives**: headings (`semantics { heading() }`) on screen titles, section cards and settings groups. `Role.Switch` / `Checkbox` / `RadioButton` rows with the whole row toggleable. `onClickLabel` on the net-worth card. A masked-balance mode. Contrast values in the palettes are mostly well chosen (muted `#526074` on `#F8FAFC` is about 7:1; emerald `#047857` on white is about 5.5:1).

## Test coverage gaps

- `TranslationTest` is good at what it covers: placeholder parity of hi.tsv vs English and "every `tr("...")` literal has a Hindi entry" (my script found 1229 distinct literals, 3 untranslated example names, all intentional). It cannot see: strings not wrapped in `tr` (I18N-01/02/03/05/06), dynamic `tr(variable)` calls (40 of them), or plural correctness.
- No test for `formatMinor` with INR grouping (UX-01), a large-number format, or masked output for negative values.
- No tests for navigation (route allow-list, widget route handling, back stack) or the lock timing logic in `onAppForegrounded`. `LedgerWidgetRobolectricTest` covers widgets only.
- No Compose UI tests at all: onboarding validation, settings dialogs, clear-data flow, a11y semantics (`androidx.compose.ui.test` / Accessibility Test Framework), font-scale or contrast checks.
- `resolveLedgerPalette` / `ThemeModes.normalize` have no direct tests (a legacy-value mapping exists in `normalize`).

## Cross-feature risks

- **Widgets / overlays / notifications** (slices owning them): untranslated, and their own palette handling is separate from `LedgerFlowTheme` (not audited here).
- **Sync / backup / import**: their English error messages flow straight into this slice's snackbars (I18N-01). `clearSelectedData` and `setBaseCurrency` change data the sync slice owns (cloud deletion markers, convert-prices).
- **Security slice**: re-lock behaviour (UX-04), PIN length of 4-6 digits, password in the saved state (STATE-02), and the exported `MainActivity` route handling (NAV-02).
- **Add Transaction slice**: the early-return shell (NAV-01) affects every flow that opens the Add modal, and validation messages raised by `vm.addTransaction` would not be visible while the modal is open, because the SnackbarHost is not composed. Currently masked by a disabled Save button when the amount is invalid, so only unexpected failures are affected.
- **Analytics / Budgets**: `countOf` and the "%d days" strings are shared; fixing plurals touches those screens.

## What is solid

- All `tr()` literals (1229) have Hindi entries. No duplicate keys, no malformed lines, and the 17 positional-placeholder entries (`%1$s`) are valid Java format strings. `tr()` falls back to English safely and `I18n.apply` runs in the Application, the Activity and on language change. Dates follow the app language.
- Three palettes are internally consistent, with `onEmerald` / `onRose` / `onAmber` tokens for text on accent fills and separate dark chart series. System-bar icon style tracks the chosen theme, and a legacy theme-mode value migrates in `ThemeModes.normalize`.
- Back-stack handling for main routes (`popUpTo("home") { saveState = true }`, `launchSingleTop`, `restoreState`) behaves correctly. Back from a main route goes to Home, then exits. The drawer closes on Back, and drawer gestures are disabled on pushed screens.
- Settings rows use proper semantics (`Role.Button`, `toggleable` `Role.Switch`, `selectable` `Role.RadioButton`), a minimum 64 dp row height and a 48 dp icon-button target.
- The Add-Transaction screen restores its inputs across process death. The lock screen swallows touches and hides the recents snapshot via `setRecentsScreenshotEnabled` (API 33+) or `FLAG_SECURE`. Dialogs and screens on the main shell are not composed while locked.
- Money formatting handles sign, JPY with no decimals, masked mode, and rounding by `HALF_UP` on parse. Typed amounts accept both decimal comma and dot. `FitText` avoids truncating headline figures at normal sizes.
- `ClearDataSection.withRequired` correctly forces transactions to be cleared with accounts, and the clear flow states the cloud consequence for the full-reset case.
