# Fix report 05 - Investments & Analytics (plus F6 of report 01)

Branch `fix/analytics`. Regression tests: `android/app/src/test/java/com/ledgerflow/app/AnalyticsFixesTest.kt` (18 tests).

## F6 decision: one net-worth definition
`domain/NetWorth.kt`: net worth = sum of ALL active accounts' balances in the base currency. Home (`computeDashboard`),
Accounts (`computeAccountSummary`), Analytics (headline, balance history, forecast start, Debt tab, Reports card and CSV) all use it.
"Exclude from statistics" now has one explicit meaning: the account's records leave income, spending, category, bill and card
figures (`StatsScope`); its balance still counts in net worth and budgets still include it. Editor copy corrected (+Hindi).
`computeFullAnalytics` gained `ledgerAccounts`/`ledgerTransactions` (defaults = old behaviour).

| ID | Verdict | Change (files) | Test | Notes |
|---|---|---|---|---|
| F6 | FIXED | NetWorth.kt, FinanceMath.kt, AnalyticsEngine.kt, AnalyticsScreen.kt, StatsScope.kt, AccountEditorSheet.kt, hi.tsv | oneNetWorthEverywhereEvenWithAnAccountLeftOutOfStatistics | Home, Accounts, Analytics, trend, forecast, assets all agree with an excluded account |
| AN-1 | FIXED | AnalyticsEngine.previousWindow; CashFlowSection caption | thisMonthIsComparedWithTheSameDaysOfLastMonth, aFinishedMonthRangeIsComparedWithTheWholeMonthBefore | Month presets compare same elapsed days of earlier months (Nov 1-5 vs Dec 1-5), labelled "same days of the earlier period" |
| AN-2 | FIXED | ReportExporter.statementRows | statementRowsAddUpToItsHeaderTotals | Rows = CashFlow.counts and income/expense only; record count uses the same filter |
| AN-3 | FIXED | AnalyticsScreen Reports card, CSV labels | assetsReportIsDatedAndLabelsWhatItCounts | Card shows Cash, Investments and insurance, Owed, Net worth with investments; CSV rows renamed |
| AN-4 | FIXED | buildDateRange, elapsedEnd | aBackwardsCustomRangeKeepsBothBoundaryDays, aFutureCustomEndDoesNotDiluteTheDailyAverage | swap before day bounds; averages/forecast/buckets use elapsed days |
| AN-5 | FIXED | computeBalanceTrend | aRecordDatedAheadDoesNotLowerThePastOfTheBalanceHistory | Future records removed from earlier points; "now" point equals Home |
| AN-6 | FIXED | computeCashFlowBuckets | aLongRangeKeepsEveryMonthInTheCashFlowChart | monthly, then quarterly, then yearly buckets; no cap/drop |
| AN-7 | FIXED | computeCreditAndDebt | aCardBalanceIsNotShownAsAMonthlyPayment | card monthly figure 0 (hidden) |
| AN-8 | FIXED | see F6 | same as F6 | comment/label now true |
| AN-9 | FIXED | AnalyticsScreen (produceState on Dispatchers.Default, CSV built on tap off main) | none (Compose/threading) | previous result stays shown while recomputing |
| AN-10 | FIXED | deltaOnAccount (uses appliedMinor/appliedTransferMinor), also account trend | historyUsesTheAmountsThatMovedTheBalanceNotTodaysRate | |
| AN-11 | FIXED | timesPerYear/monthlyEquivalent, step cap 4000 | everyCadenceHasAMonthlyEquivalentAndYearlyCount, aDailyBillFillsTheWholeHorizonAndIsNotCountedTwice | |
| AN-12 | FIXED | HoldingMath.formatQty | smallQuantitiesAreNeverShownAsZero | up to 8 decimals |
| AN-13 | FIXED | InvestScreen edit dialog, VM updateHolding, addHolding merges same symbol/class/currency (weighted avg cost) | staleDaysAndMergedCost (merge math) | name, class, exchange, quantity, cost, price editable; no separate sell flow (edit quantity) |
| AN-14 | FIXED (limited) | row shows "Price updated N days ago", red when >= 7 days; hero note "not live quotes" | staleDaysAndMergedCost | Uses updatedAtEpochMs, which any edit bumps; a dedicated price-date column would need a Room migration plus Supabase column (sync owner) |
| AN-15 | DEFERRED | explicit hint instead of silent disabled button (PRICE_TOO_SMALL) | formExplainsWhyItCannotBeSaved | Storing sub-cent prices needs a schema change (Room migration + Supabase column, owned by sync fixer). Left: higher-precision price storage |
| AN-16 | FIXED | currency chips in Add dialog (FxConverter currencies) | none (UI) | FX path reachable |
| AN-17 | FIXED | "Other" allocation slice | portfolioUnknownClassStillCountsInTheTotal | |
| AN-18 | FIXED | Avg Buy masked in edit dialog | none (UI) | |
| AN-19 | FIXED (copy) | PeriodMenu doc corrected | none | heatmap cards intentionally keep own month/12-week view |
| AN-20 | FIXED (partly) | breakdownWithin uses allocateAcrossIds | none (private composable helper) | Drill-down still resolves deleted categories (needed for ancestors); kept |
| AN-21 | FIXED | midnight dayTick in AnalyticsScreen | none (Compose) | |
| AN-22 | FIXED (documented) | caption under Must/Need/Want card | none | heuristic kept, now explained |
| AN-23 | FIXED | roundToInt | none | rounding can still total 99-101% |
| AN-24 | FIXED (label) | title "Forecast from scheduled bills" | none | two forecasts remain by design, now labelled |
| AN-25 | FIXED | assets CSV As of, Period, Price Updated | assetsReportIsDatedAndLabelsWhatItCounts | |
| AN-26 | NOT-A-BUG | AnalyticsEngine forecast overdue handling | n/a | one overdue amount then future cycles is intended and labelled overdue |
| AN-27 | FIXED | VM toast "Report saved" | none | |
| AN-28 | FIXED | fmtDecimal via MoneyFormatter.decimalPlaces + BigDecimal; BOM on saved/shared CSV | csvStartsWithAByteOrderMarkWhenAsked | exports stay unmasked (intended) |
| AN-29 | FIXED | translated class chips, IssueHint reasons | formExplainsWhyItCannotBeSaved | |
| AN-30 | FIXED | removed tr() around preformatted date labels | none | |

Hindi added at end of hi.tsv for all new strings.
