# LedgerFlow

Offline-first personal finance, expense tracking, budgeting, multi-account ledger, and investment analytics Android app with optional Supabase cloud sync, a lightweight Node.js/TypeScript companion backend, and verified in-app APK self-updates.

---

## Download Android App (APK)

Install the latest signed release directly on Android (`minSdk 26` / Android 8.0+):

- **Direct APK Download (`v2.2.0`)**: [**Download `LedgerFlow-v2.2.0.apk`**](https://github.com/itripathiharsh/LedgerFlow/releases/download/v2.2.0/LedgerFlow-v2.2.0.apk)
- **All Releases**: [github.com/itripathiharsh/LedgerFlow/releases/latest](https://github.com/itripathiharsh/LedgerFlow/releases/latest)
- **Auto-Update Manifest**: [`update-manifest.json`](https://github.com/itripathiharsh/LedgerFlow/releases/latest/download/update-manifest.json)

| Artifact | Value |
| --- | --- |
| Application ID | `com.ledgerflow.app` |
| Version | `2.2.0` (`versionCode: 23`) |
| Distribution Flavor | `direct` (zero SMS/CallLog/Storage permissions; opt-in on-device Notification Access + Share-to-Track, Smart Paste & Voice Shopping List) |
| Min / Target SDK | `26` / `36` |
| APK File Size | `7,347,006` bytes (~`7.01 MiB`) |
| APK SHA-256 | `f474c6301e2f9451162802f1140ef8b08254061891e34b68a40d3640eaf13d76` |
| Signing Cert SHA-256 (`v2` + `v3` RSA-2048) | `40413065bb787030d0bdc97f3afda5c9e3017b2adb5ec07fc502e376defb02a0` |

### Verifying & Installing the APK
1. Download [`LedgerFlow-v2.2.0.apk`](https://github.com/itripathiharsh/LedgerFlow/releases/download/v2.2.0/LedgerFlow-v2.2.0.apk) on your Android device (future updates are delivered and installed automatically in-app).
2. When prompted, allow installing unknown apps for your browser or file manager.
3. Optional checksum check before install:
   ```bash
   sha256sum LedgerFlow-v2.2.0.apk
   # Expected: f474c6301e2f9451162802f1140ef8b08254061891e34b68a40d3640eaf13d76
   ```

---

## Key Architecture & Features

- **Offline-First Core (`android/`)**: Local-first Room SQLite ledger (`v10`) with search across any part of a word, WorkManager background sync & update checks, and Material 3 Compose UI starting cleanly at zero balance.
- **Accounts**: cash, debit card, credit card, loan, checking, savings, overdraft, investment and insurance. Each can use its own currency, and any account can be left out of statistics and analytics with one tick.
- **Spending priority**: each expense category can be marked **Must**, **Need** or **Want** (subcategories follow their parent); Analytics shows the mix.
- **Structured Shopping Lists & Expense Conversion**: Supports structured items (`Item Name`, numeric `Quantity` + grouped `Unit` selector across Weight/Volume/Count/Packaging/Length/Other + custom units, and standalone `Estimated Price`), live completion totals, full CRUD, and list-preserving duplicate-safe **Convert Basket to Expense**.
- **Hierarchical Multi-Level Categories**: Unlimited-depth recursive Expense & Income trees, clean `New Category` / `Edit Category` forms with cycle & sibling-duplicate validation, deletion safeguard sheets (move children or delete subtree while reassigning or preserving historical references), and a unified `HierarchicalCategoryPickerSheet` integrated across transactions, budgets, auto-rules, shopping conversions, analytics drill-down, and widget quick-entry overlays.
- **4 Native Android Home Screen Widgets (`4×2`, `4×3`, `2×2`, `4×1`)**: Finance (`4×2`), Interactive Shopping List (`4×3` with per-widget list switcher, progress bar, and direct item checkboxes), Compact Balance Tile (`2×2`), and Quick Expense Capsule (`4×1`), synced live with Room, Flow Dark / Premium Black / Light themes, and lock-screen privacy redaction.
- **Privacy-First Payment Detection & Pending Review**: Opt-in local `NotificationListenerService` for supported apps (Google Pay India, PhonePe, Paytm, BHIM, Google Wallet, major banks) plus **Share-to-Track** (`ACTION_SEND`) and **Smart Paste** fallbacks. Detected payments save strictly as `PENDING_REVIEW`; a category may be suggested from past choices but nothing is filed until the user confirms, handle duplicate/updated/failed notifications and `Unassigned Account` states atomically, and keep raw notification metadata strictly on-device.
- **Reminders and notifications** (off until the user turns them on): an **Important dates** screen for card dues, EMIs, premiums, tax and renewal dates alongside scheduled bills, debts and goals; budget alerts at 80% and over; weekly summary; five voices (Hinglish, English and Hindi with humour, or plain), at most three a day, with quiet hours.
- **Category suggestions**: learned on the phone from the user's own confirmed records (`CategorySuggester`), with one-tap confirm from the notification or Home.
- **Forecast stories**: `ForecastEngine` projects cash after card dues for 90 days from schedules, monthly patterns and everyday spending; shown as stories on Home, shareable with amounts hidden.
- **Split a bill and UPI**: own share recorded as spending, friends' shares as money lent; pay or request through any UPI app, with a QR code. Nothing is recorded as paid until the user says it went through.
- **Bank statement PDF import**: read on the phone (`pdfbox-android`), password-protected files supported, checked against the running balance, duplicates unticked.
- **Automatic backup**: optional copy in a folder the user picks, updated after changes, with an earlier copy, four weekly copies and an optional password (PBKDF2 + AES-256-GCM).
- **Hindi**: English text is looked up in `assets/i18n/hi.tsv`; a unit test fails when new screen text has no Hindi.
- **Security & Encrypted Storage**: AES-256-GCM `VaultStore` (`VaultSecurity.kt`), live ECB FX caching (`api.frankfurter.dev`), strict release AdMob gating (`OnlineAdBanner.kt`), and zero embedded backend service-role secrets.
- **Cloud Sync & Database (`supabase/`)**: Optional two-way Supabase sync of the core ledger tables (pull before push, newest edit wins, balances derived from transactions). Debts, savings goals, shopping lists and important dates stay on the device; the money movements they create (a repayment, a goal contribution) are ordinary records that do sync, so a second phone shows them as plain income or expenses with no debt or goal behind them. Row-Level Security policies are included.
- **Verified In-App Auto-Updater**: Checks on launch, and refreshes its saved copy of the manifest every 12h in the background via WorkManager (`UpdateCheckWorker.kt`; the prompt itself appears when the app is opened, and only in the direct build), modal dialog (**Update Now** / **Later** in `UpdateDialog.kt`), SHA-256 + signing certificate pinning verification (`AppUpdateManager.kt`, `AppUpdatePolicy.kt`), and `PackageInstaller` session restart flow (`UpdateInstallReceivers.kt`).
- **Companion Backend (`backend/`, `render.yaml`)**: Optional Node.js + TypeScript Express API (`/health`, `/v1/fx/rates`, `/v1/enrich`, `/v1/import/csv`, and env-configured `/v1/app/update`).

---

## Repository Structure

```text
LedgerFlow/
├── android/                  # Kotlin + Jetpack Compose Android client (Room, WorkManager, Supabase sync, Auto-Updater)
├── backend/                  # Express + TypeScript companion API for Render free tier
├── docs/                     # Landing page (static, no build step); see docs/README.md
├── supabase/
│   └── migrations/           # PostgreSQL schema & RLS policy migrations
├── render.yaml               # Render blueprint configuration for backend deployment
├── context.md                # Technical architecture, audit log, and release notes
└── buisness.md               # Product and monetization decisions
```

---

## Local Development Setup

### 1. Android App (`android/`)
Configure optional overrides in `android/local.properties` (ignored by Git) or via environment variables:

```properties
SUPABASE_URL=https://rzlenoldloktswymuooz.supabase.co
SUPABASE_PUBLISHABLE_KEY=<your-publishable-key>
UPDATE_MANIFEST_URL=https://github.com/itripathiharsh/LedgerFlow/releases/latest/download/update-manifest.json
EXPECTED_SIGNING_CERT_SHA256=40413065bb787030d0bdc97f3afda5c9e3017b2adb5ec07fc502e376defb02a0
ADMOB_APP_ID=<your-admob-app-id>
ADMOB_BANNER_UNIT_ID=<your-admob-banner-unit-id>
```

Run tests and builds from `android/`:

```bash
./gradlew testDirectDebugUnitTest lintDirectDebug compilePlayStoreDebugKotlin
./gradlew assembleDirectDebug
./gradlew assembleDirectRelease
```

### 2. Backend Service (`backend/`)
Copy [`backend/.env.example`](backend/.env.example) to `backend/.env` and customize values:

```bash
cd backend
npm install
npm run build
npm test
npm start
```

### 3. Supabase Schema (`supabase/`)
Apply the files in [`supabase/migrations/`](supabase/migrations/) to your Supabase project in numeric order before enabling cloud sync. `0001` and `0002` are the minimum. Apply `0010_sync_detail_columns.sql` and then `0011_sync_versioning.sql` for reliable multi-device sync: `0010` carries credit limits, exact account types, the category tree and spending purpose; `0011` adds the server change cursor, rejects older edits, and carries balances' derivation data, the statistics exclusion and spending priority. Debts, savings goals and shopping lists are not synced yet; if you create their tables (`0005`), keep the Row-Level Security it and `0009` enable.
