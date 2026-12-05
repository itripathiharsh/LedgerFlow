package com.ledgerflow.app

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.AnalyticsRangePreset
import com.ledgerflow.app.domain.HoldingMath
import com.ledgerflow.app.domain.NetWorth
import com.ledgerflow.app.domain.ReportExporter
import com.ledgerflow.app.domain.StatsScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** Regression tests for audit report 05 (analytics and investments) and finding F6 of report 01. */
class AnalyticsFixesTest {
    private val day = 86_400_000L

    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Long =
        Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, 0, 0) }.timeInMillis

    private val now = at(2026, 12, 5)

    private fun account(id: String, balance: Long, type: String = "CHECKING", excluded: Boolean = false, currency: String = "INR") =
        AccountEntity(
            id, id, accountType = type, currency = currency, balanceMinor = balance,
            createdAtEpochMs = at(2026, 1, 1), updatedAtEpochMs = at(2026, 1, 1), excludeFromStats = excluded,
        )

    private fun tx(
        id: String, account: String, type: String, amount: Long, whenMs: Long,
        link: String = "", to: String? = null, currency: String = "INR",
    ) = TransactionEntity(
        id = id, accountId = account, transferAccountId = to, txType = type,
        amountMinor = if (type == "EXPENSE") -amount else amount, currency = currency, merchant = id,
        occurredAtEpochMs = whenMs, createdAtEpochMs = whenMs, updatedAtEpochMs = whenMs, linkType = link,
    )

    private fun bundle(
        accounts: List<AccountEntity>,
        txs: List<TransactionEntity>,
        preset: AnalyticsRangePreset = AnalyticsRangePreset.MONTH_1,
        customStart: Long? = null,
        customEnd: Long? = null,
        planned: List<PlannedPaymentEntity> = emptyList(),
        nowMs: Long = now,
    ): AnalyticsBundle = AnalyticsEngine.computeFullAnalytics(
        accounts, emptyList(), txs, planned, emptyList(), "INR",
        AnalyticsEngine.buildDateRange(preset, nowMs, customStart, customEnd), nowMs,
    )

    // --- AN-1
    @Test
    fun thisMonthIsComparedWithTheSameDaysOfLastMonth() {
        val rows = listOf(
            tx("salaryNov", "A", "INCOME", 100_000L, at(2026, 11, 1)),
            tx("salaryDec", "A", "INCOME", 100_000L, at(2026, 12, 1)),
            tx("lateNov", "A", "EXPENSE", 5_000L, at(2026, 11, 28)),
        )
        val b = bundle(listOf(account("A", 0L)), rows)
        val c = b.periodComparison
        // Nov 1 to Nov 5, not the trailing Nov 26 to Nov 30.
        assertEquals(100_000L, c.previousInflowMinor)
        assertEquals(0L, c.previousOutflowMinor)
        assertEquals(0f, c.inflowDeltaPct ?: -1f, 0.001f)
        assertTrue(c.previousIsSameDays)
        assertEquals("Nov 1 - Nov 5", c.previousLabel)
    }

    @Test
    fun aFinishedMonthRangeIsComparedWithTheWholeMonthBefore() {
        val (start, end, sameDays) = AnalyticsEngine.previousWindow(
            AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, at(2026, 12, 31)), at(2026, 12, 31),
        )
        assertEquals(at(2026, 11, 1, 0), start)
        assertEquals(at(2026, 11, 30, 23) + 59 * 60_000L + 59_000L + 999L, end)
        assertFalse(sameDays)
    }

    // --- AN-4
    @Test
    fun aBackwardsCustomRangeKeepsBothBoundaryDays() {
        val r = AnalyticsEngine.buildDateRange(AnalyticsRangePreset.CUSTOM, now, at(2026, 12, 10), at(2026, 12, 5))
        assertEquals(at(2026, 12, 5, 0), r.startEpochMs)
        assertEquals(at(2026, 12, 10, 23) + 59 * 60_000L + 59_000L + 999L, r.endEpochMs)
    }

    @Test
    fun aFutureCustomEndDoesNotDiluteTheDailyAverage() {
        val rows = listOf(tx("e", "A", "EXPENSE", 5_000L, at(2026, 12, 2)))
        val b = bundle(listOf(account("A", 0L)), rows, AnalyticsRangePreset.CUSTOM, at(2026, 12, 1), at(2026, 12, 31))
        // Five days have happened (Dec 1 to 5): 5,000 / 5.
        assertEquals(1_000L, b.financialHealth.avgDailySpendMinor)
    }

    // --- AN-6
    @Test
    fun aLongRangeKeepsEveryMonthInTheCashFlowChart() {
        val rows = (0 until 40).map { tx("i$it", "A", "INCOME", 1_000L, at(2023, 1, 15) + it * 30L * day) }
        val b = bundle(listOf(account("A", 0L)), rows, AnalyticsRangePreset.CUSTOM, at(2023, 1, 1), at(2026, 12, 5))
        assertEquals(b.periodInflowMinor, b.cashFlowBuckets.sumOf { it.inflowMinor })
        assertEquals(b.periodOutflowMinor, b.cashFlowBuckets.sumOf { it.outflowMinor })
    }

    // --- AN-2 / AN-28
    @Test
    fun statementRowsAddUpToItsHeaderTotals() {
        val rows = listOf(
            tx("pay", "A", "INCOME", 50_000L, at(2026, 12, 2)),
            tx("food", "A", "EXPENSE", 3_000L, at(2026, 12, 3)),
            tx("lent", "A", "EXPENSE", 5_000L, at(2026, 12, 3), link = "DEBT_OPEN"),
            tx("ahead", "A", "EXPENSE", 7_000L, at(2026, 12, 20)),
            tx("move", "A", "TRANSFER", 9_000L, at(2026, 12, 4), to = "B"),
        )
        val accounts = listOf(account("A", 0L), account("B", 0L))
        val b = bundle(accounts, rows, AnalyticsRangePreset.CUSTOM, at(2026, 12, 1), at(2026, 12, 31))
        val csv = ReportExporter.buildIncomeExpenseReportCsv(b, rows, emptyList(), accounts, "INR", now)
        val lines = csv.lines()
        val header = lines.indexOfFirst { it.startsWith("Date,Type") }
        val body = lines.drop(header + 1).filter { it.isNotBlank() }
        assertEquals(2, body.size)
        val sum = body.sumOf { java.math.BigDecimal(it.split(",")[5]).movePointRight(2).toLong() }
        assertEquals(b.periodNetMinor, sum)
        assertTrue(csv.contains("Net Surplus,470.00"))
    }

    @Test
    fun csvStartsWithAByteOrderMarkWhenAsked() {
        assertEquals('\uFEFF', ReportExporter.withByteOrderMark("a,b").first())
        assertEquals("\uFEFFa", ReportExporter.withByteOrderMark(ReportExporter.withByteOrderMark("a")))
    }

    @Test
    fun assetsReportIsDatedAndLabelsWhatItCounts() {
        val b = bundle(listOf(account("A", 10_000L)), emptyList())
        val csv = ReportExporter.buildFinancialAssetsReportCsv(b, emptyList(), "INR", now)
        assertTrue(csv.contains("As of,2026-12-05"))
        assertTrue(csv.contains("Period,"))
        assertTrue(csv.contains("Net Worth (all accounts),100.00"))
    }

    // --- AN-5 / AN-10
    @Test
    fun aRecordDatedAheadDoesNotLowerThePastOfTheBalanceHistory() {
        val a = account("A", 95_000L) // already includes the bill dated next week
        val rows = listOf(tx("bill", "A", "EXPENSE", 5_000L, now + 7 * day))
        val b = bundle(listOf(a), rows)
        val points = b.balanceTrend.points
        assertEquals(100_000L, points.first().valueMinor)
        // Today's point is what Home shows.
        assertEquals(95_000L, points.last().valueMinor)
    }

    @Test
    fun historyUsesTheAmountsThatMovedTheBalanceNotTodaysRate() {
        val a = account("A", 0L)
        val t = tx("usd", "A", "EXPENSE", 1_000L, now, currency = "USD").copy(appliedMinor = -83_000L)
        assertEquals(-83_000L, AnalyticsEngine.deltaOnAccount(t, a))
        val pending = t.copy(appliedMinor = null, reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW, sourceTag = "GPAY_AUTO")
        // A captured payment still waiting for review has moved nothing.
        assertEquals(0L, if (pending.isCapturedAwaitingReview()) AnalyticsEngine.deltaOnAccount(pending, a) else 0L)
    }

    // --- AN-7 / AN-11
    @Test
    fun aCardBalanceIsNotShownAsAMonthlyPayment() {
        val card = account("C", -80_000L, type = "CREDIT_CARD")
        val b = bundle(listOf(card), emptyList())
        val row = b.creditAndDebt.recurringDebtItems.first { it.isAccountDebt }
        assertEquals(80_000L, row.balanceOrAmountMinor)
        assertEquals(0L, row.monthlyEquivalentMinor)
    }

    @Test
    fun everyCadenceHasAMonthlyEquivalentAndYearlyCount() {
        assertEquals(400L, AnalyticsEngine.monthlyEquivalent(1_200L, "QUARTERLY"))
        assertEquals(1_200L, AnalyticsEngine.monthlyEquivalent(1_200L, "MONTHLY"))
        assertEquals(100L, AnalyticsEngine.monthlyEquivalent(1_200L, "YEARLY"))
        assertEquals(30_417L, AnalyticsEngine.monthlyEquivalent(1_000L, "DAILY"))
        assertEquals(4L, AnalyticsEngine.timesPerYear("QUARTERLY"))
        assertEquals(365L, AnalyticsEngine.timesPerYear("daily"))
    }

    @Test
    fun aDailyBillFillsTheWholeHorizonAndIsNotCountedTwice() {
        val planned = PlannedPaymentEntity(
            id = "p", accountId = null, title = "Daily", amountMinor = 100L, currency = "INR",
            nextDueAtEpochMs = now - 40 * day, cadence = "DAILY", autoPay = false,
            createdAtEpochMs = now - 90 * day, updatedAtEpochMs = now - 90 * day,
        )
        val report = AnalyticsEngine.computeForecastAndTimeline(0L, listOf(planned), emptyList(), "INR", horizonDays = 120, nowMs = now)
        val upcoming = report.timeline.filterNot { it.isOverdue }
        assertTrue("daily bill stops early: ${upcoming.size}", upcoming.size >= 119)
        val todayStart = AnalyticsEngine.dayStart(now)
        assertTrue(upcoming.all { it.dueAtEpochMs >= todayStart })
    }

    // --- F6 / AN-8
    @Test
    fun oneNetWorthEverywhereEvenWithAnAccountLeftOutOfStatistics() {
        val bank = account("A", 7_000L)
        val savings = account("S", 90_000L, type = "SAVINGS", excluded = true)
        val all = listOf(bank, savings)
        val rows = listOf(
            tx("spend", "A", "EXPENSE", 500L, at(2026, 12, 3)),
            tx("savingsSpend", "S", "EXPENSE", 2_000L, at(2026, 12, 3)),
        )
        val allAccounts = all
        val scoped = StatsScope.transactions(rows, allAccounts)
        val bundle = AnalyticsEngine.computeFullAnalytics(
            StatsScope.accounts(all), emptyList(), scoped, emptyList(), emptyList(), "INR",
            AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, now), now,
            ledgerAccounts = all, ledgerTransactions = rows,
        )
        val expected = 97_000L
        val home = AnalyticsCalculator.computeDashboard(all, scoped, "INR", at(2026, 12, 1)).netWorthMinor
        val accountsScreen = AnalyticsCalculator.computeAccountSummary(all, "INR").netWorthMinor
        assertEquals(expected, home)
        assertEquals(expected, accountsScreen)
        assertEquals(expected, NetWorth.minor(all, "INR"))
        assertEquals(expected, bundle.financialHealth.netWorthMinor)
        assertEquals(expected, bundle.balanceTrend.endBalanceMinor)
        assertEquals(expected, bundle.balanceForecast.startingBalanceMinor)
        assertEquals(expected, bundle.accountBalances.sumOf { it.baseBalanceMinor })
        assertEquals(expected, bundle.financialHealth.netWorthWithInvestmentsMinor)
        // The excluded account's spending stays out of the period figures.
        assertEquals(500L, bundle.periodOutflowMinor)
        // And its past movement is still part of the history: before the 2,000 spend the total was higher.
        assertEquals(expected + 2_500L, bundle.balanceTrend.points.first().valueMinor)
    }

    // --- Holdings (AN-12, AN-14, AN-15, AN-13)
    @Test
    fun smallQuantitiesAreNeverShownAsZero() {
        assertEquals("0.0004", HoldingMath.formatQty(0.0004))
        assertEquals("12", HoldingMath.formatQty(12.0))
        assertEquals("1.5", HoldingMath.formatQty(1.5))
        assertEquals("0.00000012", HoldingMath.formatQty(0.00000012))
        assertEquals("1234567.891", HoldingMath.formatQty(1_234_567.891))
    }

    @Test
    fun staleDaysAndMergedCost() {
        assertEquals(0, HoldingMath.daysSince(now, now))
        assertEquals(9, HoldingMath.daysSince(now - 9 * day - 5L, now))
        assertEquals(0, HoldingMath.daysSince(now + day, now))
        assertTrue(HoldingMath.isStale(now - 7 * day, now))
        assertFalse(HoldingMath.isStale(now - 6 * day, now))
        // 10 at 100 plus 30 at 200 is 40 at 175.
        assertEquals(175L, HoldingMath.mergedAverageCost(10.0, 100L, 30.0, 200L))
    }

    @Test
    fun formExplainsWhyItCannotBeSaved() {
        assertEquals(HoldingMath.Issue.SYMBOL, HoldingMath.issue("", 1.0, "10", 1_000L))
        assertEquals(HoldingMath.Issue.QUANTITY, HoldingMath.issue("BTC", 0.0, "10", 1_000L))
        assertEquals(HoldingMath.Issue.PRICE_TOO_SMALL, HoldingMath.issue("SHIB", 1.0, "0.004", 0L))
        assertEquals(HoldingMath.Issue.PRICE, HoldingMath.issue("SHIB", 1.0, "", 0L))
        assertEquals(null, HoldingMath.issue("BTC", 0.0004, "50000", 5_000_000L))
        assertTrue(HoldingMath.isBelowMinorUnit(0.004, "USD"))
    }

    @Test
    fun portfolioUnknownClassStillCountsInTheTotal() {
        val h = HoldingEntity(
            "h", "X", "X", "BONDS", quantity = 2.0, avgCostMinor = 100L, currentPriceMinor = 150L,
            currency = "INR", createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val p = AnalyticsCalculator.computePortfolio(listOf(h), "INR")
        assertEquals(300L, p.totalValueMinor)
        // The screen shows the part no class claims as "Other".
        assertEquals(300L, p.totalValueMinor - p.stocksValueMinor - p.cryptoValueMinor - p.forexValueMinor)
    }
}
