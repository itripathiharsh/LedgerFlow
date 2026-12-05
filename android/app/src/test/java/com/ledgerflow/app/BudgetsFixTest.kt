package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.releaseContributionsOfDeletedGoals
import com.ledgerflow.app.data.local.softDeleteSavingsGoalAtomic
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.ForecastEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.PlannedSchedule
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Calendar

/** Regression tests for audit report 03 (budgets, planned bills, auto-pay, goals). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetsFixTest {
    private lateinit var db: LedgerDatabase
    private val day = 86_400_000L

    @Before
    fun setup() {
        FxConverter.resetToBaselineForTests()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LedgerDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun cal(year: Int, month: Int, dom: Int, hour: Int = 0, minute: Int = 0): Long =
        Calendar.getInstance().apply { clear(); set(year, month, dom, hour, minute, 0) }.timeInMillis

    private fun cat(id: String, parent: String? = null) = CategoryEntity(id, id, "EXPENSE", "category", "#000000", parent, 0L, 0L)

    private fun budget(id: String, category: String?, limit: Long) =
        BudgetEntity(id, category, id, limit, "INR", createdAtEpochMs = 0L, updatedAtEpochMs = 0L)

    private fun account(id: String, balance: Long = 1_000_000L, excluded: Boolean = false) = AccountEntity(
        id = id, name = id, currency = "INR", balanceMinor = balance, openingBalanceMinor = balance,
        createdAtEpochMs = 0L, updatedAtEpochMs = 0L, pendingSync = false, excludeFromStats = excluded,
    )

    private fun spend(id: String, cat: String?, magnitude: Long, at: Long, account: String = "bank") = TransactionEntity(
        id = id, accountId = account, categoryId = cat, categoryIdsCsv = cat.orEmpty(), txType = "EXPENSE",
        amountMinor = -magnitude, currency = "INR", merchant = id,
        occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
    )

    private fun bill(id: String, due: Long, cadence: String = "MONTHLY", account: String? = "bank", amount: Long = 10_000L) =
        PlannedPaymentEntity(
            id = id, accountId = account, title = id, amountMinor = amount, currency = "INR", cadence = cadence,
            nextDueAtEpochMs = due, createdAtEpochMs = 0L, updatedAtEpochMs = 0L,
        )

    // ---- B1 / B2 / B5 / B3 --------------------------------------------------------------------------------

    @Test
    fun b1_aBudgetNestedInsideAnotherBudgetIsNotAddedTwice() {
        val cats = listOf(cat("food"), cat("groceries", "food"), cat("fuel"))
        val limit = AnalyticsCalculator.computeTotalBudgetLimit(
            listOf(budget("a", "food", 10_000), budget("b", "groceries", 4_000), budget("c", "fuel", 3_000)),
            "INR", cats,
        )
        assertEquals(13_000L, limit)
    }

    @Test
    fun b2_anOverallBudgetIsTheCapEvenWhenCategoryBudgetsAddUpToMore() {
        val cats = listOf(cat("food"), cat("fuel"))
        val budgets = listOf(budget("all", null, 50_000), budget("a", "food", 40_000), budget("b", "fuel", 40_000))
        assertEquals(50_000L, AnalyticsCalculator.computeTotalBudgetLimit(budgets, "INR", cats))
        assertEquals(80_000L, AnalyticsCalculator.computeCategoryBudgetSum(budgets, "INR", cats))
    }

    @Test
    fun b5_twoBudgetsOnOneScopeCountOnce() {
        val limit = AnalyticsCalculator.computeTotalBudgetLimit(
            listOf(budget("a", "food", 10_000), budget("b", "food", 7_000), budget("o1", null, 0)), "INR", listOf(cat("food")),
        )
        assertEquals(10_000L, limit)
        assertEquals(
            30_000L,
            AnalyticsCalculator.computeTotalBudgetLimit(listOf(budget("o1", null, 30_000), budget("o2", null, 20_000)), "INR"),
        )
    }

    @Test
    fun b3_safeToSpendTakesUpcomingBillsOffAndSharesItOverTodayToo() {
        // 20,000 left, rent of 15,000 still to come, 5 days left counting today.
        val safe = AnalyticsCalculator.computeSafeToSpend(30_000, 10_000, 15_000, 5)
        assertEquals(20_000L, safe.netRemainingMinor)
        assertEquals(5_000L, safe.freeAfterBillsMinor)
        assertEquals(1_000L, safe.perDayMinor)
        // Bills larger than what is left never turn it negative.
        assertEquals(0L, AnalyticsCalculator.computeSafeToSpend(30_000, 25_000, 15_000, 3).perDayMinor)
    }

    // ---- B4 / U1 ------------------------------------------------------------------------------------------

    @Test
    fun b4_countsUntilAgreesWithCounts() {
        val now = System.currentTimeMillis()
        val end = CashFlow.endOfDay(now)
        val today = spend("t", null, 100, now)
        val tomorrow = spend("n", null, 100, end + 1)
        assertEquals(CashFlow.counts(today, now), CashFlow.countsUntil(today, end))
        assertEquals(CashFlow.counts(tomorrow, now), CashFlow.countsUntil(tomorrow, end))
        assertTrue(CashFlow.countsUntil(today, end))
        assertFalse(CashFlow.countsUntil(tomorrow, end))
    }

    @Test
    fun u1_oneBigPaymentDoesNotMakeABudgetAheadOfPace_manySmallOnesStillDo() {
        val now = System.currentTimeMillis()
        val monthStart = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val at = maxOf(monthStart, now - 1_000L)
        val rent = listOf(budget("rent", "rent", 100_000))
        val lumpy = AnalyticsCalculator.computeBudgets(rent, listOf(spend("r", "rent", 60_000, at)), "INR", monthStart, 0.03f, listOf(cat("rent")))
        assertTrue(lumpy.single().onTrack)
        val many = (1..6).map { spend("s$it", "rent", 10_000, at) }
        val spread = AnalyticsCalculator.computeBudgets(rent, many, "INR", monthStart, 0.03f, listOf(cat("rent")))
        assertFalse(spread.single().onTrack)
        // Over the limit is never on track, lumpy or not.
        val over = AnalyticsCalculator.computeBudgets(rent, listOf(spend("big", "rent", 150_000, at)), "INR", monthStart, 0.9f, listOf(cat("rent")))
        assertFalse(over.single().onTrack)
    }

    // ---- P5 -----------------------------------------------------------------------------------------------

    @Test
    fun p5_anOverdueWeeklyBillCountsOnceForTheBacklogAndAgainForEachDueDateThisMonth() {
        val monthStart = cal(2026, Calendar.JUNE, 1)
        val monthEnd = cal(2026, Calendar.JUNE, 30, 23, 59)
        // Overdue since 25 May: 25 May (backlog, once), then 1, 8, 15, 22, 29 June.
        val weekly = bill("w", cal(2026, Calendar.MAY, 25), cadence = "WEEKLY")
        assertEquals(6 * 10_000L, AnalyticsCalculator.computeMonthlyPlannedExpenseMinor(listOf(weekly), "INR", monthStart, monthEnd))
        // A monthly bill overdue from last month still counts once for the backlog plus once for this month.
        val monthly = bill("m", cal(2026, Calendar.MAY, 20))
        assertEquals(2 * 10_000L, AnalyticsCalculator.computeMonthlyPlannedExpenseMinor(listOf(monthly), "INR", monthStart, monthEnd))
    }

    // ---- P3 / P4 / P2 -------------------------------------------------------------------------------------

    @Test
    fun p3_aBillDueTodayPostsInTheMorningEvenIfItWasCreatedInTheAfternoon() = runTest {
        db.accountDao().upsert(account("bank"))
        val dueAfternoon = cal(2026, Calendar.JUNE, 1, 15, 47)
        val nineAm = cal(2026, Calendar.JUNE, 1, 9, 0)
        db.plannedPaymentDao().upsert(bill("rent", dueAfternoon).copy(autoPay = true))
        assertTrue(PlannedSchedule.isDue(dueAfternoon, nineAm))
        assertFalse(PlannedSchedule.isDue(dueAfternoon, cal(2026, Calendar.MAY, 31, 23, 59)))
        assertEquals(1, db.processDueAutoPayPlannedPayments(nineAm))
        assertEquals(cal(2026, Calendar.JULY, 1, 15, 47), db.plannedPaymentDao().getById("rent")!!.nextDueAtEpochMs)
        // And once more, still the same morning: nothing doubles.
        assertEquals(0, db.processDueAutoPayPlannedPayments(nineAm))
    }

    @Test
    fun p3_startOfDayDropsTheClockTime() {
        val start = PlannedSchedule.startOfDay(cal(2026, Calendar.JUNE, 1, 15, 47))
        assertEquals(cal(2026, Calendar.JUNE, 1), start)
    }

    @Test
    fun p4_autoPayThatHadToStopSaysWhichBill() = runTest {
        db.plannedPaymentDao().upsert(bill("orphan", cal(2026, Calendar.JUNE, 1), account = null).copy(autoPay = true))
        val run = db.runDueAutoPay(cal(2026, Calendar.JUNE, 2))
        assertEquals(0, run.posted)
        assertEquals(listOf("orphan"), run.switchedOffTitles)
        assertFalse(db.plannedPaymentDao().getById("orphan")!!.autoPay)
        // The next pass has nothing left to report.
        assertTrue(db.runDueAutoPay(cal(2026, Calendar.JUNE, 3)).switchedOffTitles.isEmpty())
    }

    // ---- G1 -----------------------------------------------------------------------------------------------

    private suspend fun goalWithContribution(): String {
        db.accountDao().upsert(account("bank"))
        db.savingsGoalDao().upsert(SavingsGoalEntity("g1", "Trip", 100_000, currency = "INR", createdAtEpochMs = 0L, updatedAtEpochMs = 0L))
        val now = System.currentTimeMillis()
        assertTrue(db.addGoalContributionAtomic("g1", 50_000, "bank", true, now))
        return "g1"
    }

    @Test
    fun g1_deletingAGoalReleasesItsContributionsAsOrdinaryExpenses() = runTest {
        val id = goalWithContribution()
        val before = db.transactionDao().getAllActive().single()
        assertEquals(TransactionEntity.LINK_GOAL, before.linkType)
        assertFalse(CashFlow.counts(before))

        assertEquals(1, db.softDeleteSavingsGoalAtomic(id))

        val after = db.transactionDao().getAllActive().single()
        assertEquals("", after.linkType)
        assertEquals("", after.linkId)
        assertTrue(after.pendingSync)
        assertTrue(CashFlow.counts(after))
        // The money in the account is untouched.
        assertEquals(950_000L, db.accountDao().getById("bank")!!.balanceMinor)
        // Deleting it again is a no-op.
        assertNull(db.softDeleteSavingsGoalAtomic(id))
    }

    @Test
    fun g1_contributionsOfGoalsDeletedBeforeTheFixAreRepaired_butAnotherPhonesGoalIsLeftAlone() = runTest {
        val id = goalWithContribution()
        // Legacy state: the goal is soft-deleted, the contribution is still linked.
        db.savingsGoalDao().upsert(db.savingsGoalDao().getById(id)!!.copy(deletedAtEpochMs = 5L))
        // A contribution whose goal does not exist on this phone (it lives on another phone).
        db.recordTransactionAtomic(
            spend("foreign", null, 700, System.currentTimeMillis()).copy(linkType = TransactionEntity.LINK_GOAL, linkId = "elsewhere")
        )

        assertEquals(1, db.releaseContributionsOfDeletedGoals())

        val rows = db.transactionDao().getAllActive().associateBy { it.id }
        assertEquals(1, rows.values.count { it.linkType.isBlank() })
        assertEquals(TransactionEntity.LINK_GOAL, rows.getValue("foreign").linkType)
        assertEquals(0, db.releaseContributionsOfDeletedGoals())
    }

    // ---- B6 -----------------------------------------------------------------------------------------------

    @Test
    fun b6_theForecastCountsSpendingOnAnExcludedAccountLikeTheBudgetsScreenDoes() {
        val today = LocalDate.of(2026, 6, 10)
        val nowMs = today.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val hidden = account("hidden", excluded = true).copy(accountType = "CHECKING")
        val bank = account("bank").copy(accountType = "CHECKING")
        val rowAt = today.minusDays(1).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val tx = spend("t1", null, 30_000, rowAt, account = "hidden")
        val budgets = listOf(budget("all", null, 100_000))

        val shownOnBudgets = AnalyticsCalculator.computeBudgets(budgets, listOf(tx), "INR", rowAt - day, 0.3f).single().spentMinor
        val forecast = ForecastEngine.compute(
            listOf(bank, hidden), listOf(tx), emptyList(), emptyList(), emptyList(), emptyList(), budgets, emptyList(),
            "INR", nowMs, ZoneOffset.UTC,
        )
        assertEquals(30_000L, shownOnBudgets)
        assertEquals(shownOnBudgets, forecast.budgets.single().spentMinor)
        assertNotNull(forecast)
    }
}
