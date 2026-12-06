package com.ledgerflow.app

import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.CapState
import com.ledgerflow.app.domain.RepeatCadence
import com.ledgerflow.app.domain.RepeatingCharges
import com.ledgerflow.app.domain.SpendingChallenges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Calendar

class RepeatingAndChallengesTest {
    private val zone = ZoneId.systemDefault()
    private fun at(y: Int, m: Int, d: Int): Long =
        Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0, 0) }.timeInMillis

    private fun spend(id: String, payee: String, minor: Long, whenMs: Long) = TransactionEntity(
        id = id, accountId = "A", txType = "EXPENSE", amountMinor = -minor, currency = "INR", merchant = payee,
        occurredAtEpochMs = whenMs, createdAtEpochMs = whenMs, updatedAtEpochMs = whenMs,
    )

    private val now = at(2026, 12, 20)

    @Test
    fun aMonthlyChargeIsFound() {
        val rows = listOf(
            spend("1", "Netflix", 64_900, at(2026, 10, 5)),
            spend("2", "Netflix", 64_900, at(2026, 11, 4)),
            spend("3", "Netflix", 64_900, at(2026, 12, 5)),
        )
        val found = RepeatingCharges.find(rows, emptyList(), now, zone)
        assertEquals(1, found.size)
        assertEquals(RepeatCadence.MONTHLY, found[0].cadence)
        assertEquals(64_900L, found[0].amountMinor)
        assertEquals(false, found[0].scheduled)
    }

    @Test
    fun twoPaymentsAreNotEnough() {
        val rows = listOf(spend("1", "Netflix", 64_900, at(2026, 11, 4)), spend("2", "Netflix", 64_900, at(2026, 12, 5)))
        assertTrue(RepeatingCharges.find(rows, emptyList(), now, zone).isEmpty())
    }

    @Test
    fun wildlyDifferentAmountsAreNotASubscription() {
        val rows = listOf(
            spend("1", "Cafe", 10_000, at(2026, 10, 5)),
            spend("2", "Cafe", 90_000, at(2026, 11, 4)),
            spend("3", "Cafe", 25_000, at(2026, 12, 5)),
        )
        assertTrue(RepeatingCharges.find(rows, emptyList(), now, zone).isEmpty())
    }

    @Test
    fun aChargeThatStoppedIsLeftOut() {
        val rows = listOf(
            spend("1", "Gym", 100_000, at(2026, 4, 5)),
            spend("2", "Gym", 100_000, at(2026, 5, 5)),
            spend("3", "Gym", 100_000, at(2026, 6, 4)),
        )
        assertTrue(RepeatingCharges.find(rows, emptyList(), now, zone).isEmpty())
    }

    @Test
    fun aMatchingReminderMarksItScheduled() {
        val rows = listOf(
            spend("1", "Netflix", 64_900, at(2026, 10, 5)),
            spend("2", "Netflix", 64_900, at(2026, 11, 4)),
            spend("3", "Netflix", 64_900, at(2026, 12, 5)),
        )
        val reminder = PlannedPaymentEntity(
            id = "p", title = "Netflix plan", amountMinor = 64_900, nextDueAtEpochMs = at(2027, 1, 5),
            createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        assertEquals(true, RepeatingCharges.find(rows, listOf(reminder), now, zone).single().scheduled)
    }

    @Test
    fun theStreakStopsAtTheLastSpendingDay() {
        val rows = listOf(spend("1", "Shop", 100, at(2026, 12, 10)), spend("2", "Shop", 100, at(2026, 12, 15)))
        // 16, 17, 18, 19 and 20 December are clear.
        assertEquals(5, SpendingChallenges.noSpendStreak(rows, now, zone))
        assertEquals(0, SpendingChallenges.noSpendStreak(rows + spend("3", "Shop", 100, at(2026, 12, 20)), now, zone))
    }

    @Test
    fun daysBeforeTheFirstRecordDoNotCount() {
        val rows = listOf(spend("1", "Shop", 100, at(2026, 12, 18)))
        assertEquals(2, SpendingChallenges.noSpendDays(rows, now, 7, zone))
    }

    @Test
    fun theWeeklyCapTracksThisWeekOnly() {
        // 20 December 2026 is a Sunday, so the week began on Monday the 14th.
        val rows = listOf(
            spend("old", "Shop", 50_000, at(2026, 12, 13)),
            spend("a", "Shop", 30_000, at(2026, 12, 15)),
            spend("b", "Shop", 50_000, at(2026, 12, 19)),
        )
        val week = SpendingChallenges.weekCap(rows, 100_000, "INR", now, zone)
        assertNotNull(week)
        assertEquals(80_000L, week!!.spentMinor)
        assertEquals(CapState.NEAR, week.state)
        assertEquals(0, week.daysLeft)
        assertEquals(CapState.OVER, SpendingChallenges.weekCap(rows, 60_000, "INR", now, zone)!!.state)
        assertNull(SpendingChallenges.weekCap(rows, 0, "INR", now, zone))
    }
}
