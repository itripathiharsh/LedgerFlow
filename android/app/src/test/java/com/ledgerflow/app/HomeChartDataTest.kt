package com.ledgerflow.app

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.HomeChartData
import com.ledgerflow.app.ui.components.donutSliceAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class HomeChartDataTest {
    private val now = Calendar.getInstance().apply { set(2026, Calendar.JUNE, 20, 15, 0, 0) }.timeInMillis
    private fun daysAgo(d: Int) = now - d * 86_400_000L

    private fun tx(
        id: String, type: String, minor: Long, merchant: String, at: Long, category: String? = null,
        status: String = TransactionEntity.STATUS_CONFIRMED, link: String = "",
    ) = TransactionEntity(
        id = id, accountId = "a", categoryId = category, txType = type, amountMinor = if (type == "EXPENSE") -minor else minor,
        currency = "INR", merchant = merchant, occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
        reviewStatus = status, linkType = link,
    )

    private val rows = listOf(
        tx("1", "EXPENSE", 50_000, "Swiggy", daysAgo(1), "c1"),
        tx("2", "EXPENSE", 30_000, "swiggy ", daysAgo(2), "c1"),
        tx("3", "EXPENSE", 90_000, "Amazon", daysAgo(3), "c2"),
        tx("4", "INCOME", 500_000, "Salary", daysAgo(5)),
        tx("5", "EXPENSE", 1_000_000, "Held", daysAgo(1), "c1", status = TransactionEntity.STATUS_PENDING_REVIEW).copy(notificationFingerprint = "fp"),
        tx("6", "EXPENSE", 7_000, "Future", now + 3 * 86_400_000L, "c1"),
        tx("7", "EXPENSE", 4_000, "GoalMove", daysAgo(1), "c1", link = TransactionEntity.LINK_GOAL),
    )

    @Test
    fun pendingFutureAndLinkedRecordsNeverCount() {
        val top = HomeChartData.topMerchants(rows, "INR", now, daysAgo(40))
        assertEquals(listOf("Amazon", "Swiggy"), top.map { it.first })
        // The same shop typed two ways is one place.
        assertEquals(80_000L, top.first { it.first == "Swiggy" }.second)
        assertTrue(top.none { it.first in setOf("Held", "Future", "GoalMove") })
    }

    @Test
    fun monthlyTotalsSplitIncomeFromSpendingAndEndOnThisMonth() {
        val months = HomeChartData.monthly(rows, "INR", now)
        assertEquals(6, months.size)
        val last = months.last()
        assertEquals(500_000L, last.inflowMinor)
        assertEquals(170_000L, last.outflowMinor)
        assertEquals(330_000L, last.netMinor)
    }

    @Test
    fun dailySpendHasOnePointPerDayWithZerosBetween() {
        val points = HomeChartData.dailySpend(rows, "INR", now, days = 30)
        assertEquals(30, points.size)
        assertEquals(170_000L, points.sumOf { it.valueMinor })
        assertTrue(points.count { it.valueMinor == 0L } >= 20)
    }

    @Test
    fun weekdayTotalsCoverSevenDaysAndAddUp() {
        val week = HomeChartData.weekday(rows, "INR", now)
        assertEquals(7, week.size)
        assertEquals(Calendar.MONDAY, week.first().first)
        assertEquals(170_000L, week.sumOf { it.second })
    }

    @Test
    fun categoriesFoldIntoTheirParentAndSortBiggestFirst() {
        val cats = listOf(
            CategoryEntity("p", "Food", createdAtEpochMs = 1L, updatedAtEpochMs = 1L),
            CategoryEntity("c1", "Coffee", parentCategoryId = "p", createdAtEpochMs = 1L, updatedAtEpochMs = 1L),
            CategoryEntity("c2", "Shopping", createdAtEpochMs = 1L, updatedAtEpochMs = 1L),
        )
        val spent = HomeChartData.spendByCategory(rows, cats, "INR", now, daysAgo(40))
        assertEquals(listOf("c2" to 90_000L, "p" to 80_000L), spent)
    }

    @Test
    fun accountSplitSkipsDebtAndEmptyAccounts() {
        fun acc(id: String, bal: Long) = AccountEntity(id, id, "", "SAVINGS", "INR", bal, "", 0L, "MANUAL", "OK", null, 1L, 1L)
        val split = HomeChartData.accountSplit(listOf(acc("a", 100), acc("b", -50), acc("c", 0), acc("d", 300)), "INR")
        assertEquals(listOf("d", "a"), split.map { it.first.id })
    }

    // ---- touching a ring chart ----

    @Test
    fun touchingASliceOfTheRingFindsIt() {
        val ratios = listOf(0.5f, 0.25f, 0.25f)
        // 200x200 canvas, ring 26 wide: the ring's middle is 87 from the centre.
        fun hit(x: Float, y: Float) = donutSliceAt(x, y, 200f, 200f, ratios, 26f)
        assertEquals(0, hit(187f, 100f)) // right of centre: first half runs clockwise from the top to the bottom
        assertEquals(1, hit(100f, 187f)) // the bottom starts the second slice
        assertEquals(2, hit(13f, 100f)) // left of centre is the last quarter
        assertEquals(-1, hit(100f, 100f)) // the hole
        assertEquals(-1, hit(0f, 0f)) // outside the ring
    }
}
