# Remaining audit items: what was done, what needs a decision

Branch `fix/remaining` (from `develop`). Nothing here touches Supabase, migrations, signing or release config.

## Fixed in code this round
| Item | Change | Test |
|---|---|---|
| AN-23 (percent rounding totals 99-101%) | `domain/Percentages.kt` (largest-remainder); the Must/Need/Want/Savings legend in `SpendingSection.kt` uses it | `RemainingAuditFixesTest.an23_*` |
| S-09 (debounce untested) | Test only: five rapid edits leave exactly one pending sync, earlier ones cancelled, delay is 3 s | `RemainingAuditFixesTest.s09_*` |

## Checked, no code change (needs your decision or is already as intended)
- **AN-20 (drill-down and deleted categories):** `breakdownWithin` must resolve deleted categories to find ancestors. A deleted child's spending is shown under "(not in a subcategory)". Hiding it instead is a product choice.
- **AN-24 (two forecasts):** the Analytics forecast is titled "Forecast from scheduled bills". The Home forecast stories were not re-checked for a matching label; the two use different engines by design.

## Needs a decision or access (not done, on purpose)
- **S-06 field-level sync:** needs a per-field timestamp column in Room and Supabase plus a sync protocol bump, and a rule for "undo delete after sync". Schema change: needs your approval.
- **S-16 purging tombstones:** needs a retention period. Too short and a phone offline longer than it brings deleted rows back.
- **AN-15 sub-cent prices and price-date field:** both need a Room migration and a Supabase column (schema change, approval needed).
- **P-11 image sharing and OCR:** a new feature and, for on-phone text recognition, a new dependency.
- **R-16 date/account/category filters:** new feature, not a bug fix; design choice needed.
- **R-10 search memory:** all rows are loaded in memory. Paging changes how the records screen works; needs a 10k-row phone test first.
- **THEME-01 Android 12+ splash:** the system splash follows the phone's night mode through resource qualifiers; the app's own theme can't change it at runtime.

## Manual phone checklist
1. UPI pay/request from the Split screen on GPay, PhonePe, Paytm and BHIM (links without `mc`/`tr`).
2. Notification detection: turn on access, receive a bank/UPI notification, confirm the pending entry appears and no balance moves until confirmed.
3. Records search with a few thousand records: typing stays smooth.
4. Android 12+: set the app theme opposite to the phone's; note the first splash colour.
5. Edit five records quickly while online; confirm one sync runs shortly after the last edit.
6. Analytics > spending nature: percentages total 100.
