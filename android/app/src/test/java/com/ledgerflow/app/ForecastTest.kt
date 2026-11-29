package com.ledgerflow.app

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.Forecast
import com.ledgerflow.app.domain.ForecastEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.NudgeVoice
import com.ledgerflow.app.domain.Readiness
import com.ledgerflow.app.domain.Stories
import com.ledgerflow.app.domain.StoryKind
import com.ledgerflow.app.domain.StoryTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ForecastTest {
    private val today = LocalDate.of(2026, 6, 10)
    private fun ms(date: LocalDate) = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = ms(today)

    @Before
    fun rates() {
        FxConverter.resetToBaselineForTests()
    }

    private fun account(id: String, type: String, balance: Long, excluded: Boolean = false) = AccountEntity(
        id, id, accountType = type, currency = "INR", balanceMinor = balance, createdAtEpochMs = now,
        updatedAtEpochMs = now, excludeFromStats = excluded,
    )

    private fun spend(
        id: String, date: LocalDate, amount: Long, merchant: String = "Shop $id", account: String = "bank",
    ) = TransactionEntity(
        id = id, accountId = account, txType = "EXPENSE", amountMinor = -amount, currency = "INR",
        merchant = merchant, occurredAtEpochMs = ms(date), createdAtEpochMs = ms(date), updatedAtEpochMs = ms(date),
    )

    /** One ₹100 expense on each of the last [days] days. */
    private fun daily(days: Int) = (0 until days).map { spend("d$it", today.minusDays(it.toLong()), 100_00L) }

    private fun bill(title: String, amount: Long, due: LocalDate, account: String? = "bank") = PlannedPaymentEntity(
        id = title, accountId = account, title = title, amountMinor = amount, currency = "INR",
        nextDueAtEpochMs = ms(due), createdAtEpochMs = now, updatedAtEpochMs = now,
    )

    private fun forecast(
        accounts: List<AccountEntity> = listOf(account("bank", "CHECKING", 10_000_00L)),
        transactions: List<TransactionEntity> = daily(30),
        planned: List<PlannedPaymentEntity> = emptyList(),
        reminders: List<ReminderEntity> = emptyList(),
        budgets: List<BudgetEntity> = emptyList(),
    ): Forecast = ForecastEngine.compute(
        accounts, transactions, planned, reminders, emptyList(), emptyList(), budgets, emptyList(), "INR", now,
        ZoneOffset.UTC,
    )

    @Test
    fun cardDuesAreTakenOffAndLongTermMoneyIsLeftOut() {
        val result = forecast(
            accounts = listOf(
                account("bank", "CHECKING", 10_000_00L),
                account("cash", "CASH", 500_00L),
                account("card", "CREDIT_CARD", -2_000_00L),
                account("fund", "INVESTMENT", 90_000_00L),
                account("hidden", "SAVINGS", 7_000_00L, excluded = true),
                account("loan", "LOAN", -50_000_00L),
            ),
        )
        assertEquals(8_500_00L, result.startMinor)
        // The card bill reminder must not take the same money again.
        val reminder = ReminderEntity(
            id = "c", title = "Card bill", kind = ReminderEntity.KIND_CARD_DUE, dueAtEpochMs = ms(today.plusDays(5)),
            amountMinor = 2_000_00L, accountId = "card", createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        // It is still listed as a date, without an amount.
        assertEquals(listOf(0L), forecast(reminders = listOf(reminder)).events.map { it.amountMinor })
    }

    @Test
    fun everydaySpendingAndScheduledBillsShapeTheLine() {
        val result = forecast(planned = listOf(bill("Rent", 5_000_00L, today.plusDays(3))))
        assertEquals(100_00L, result.dailySpendMinor)
        assertEquals(10_000_00L - 300_00L - 5_000_00L, result.points[3].expectedMinor)
        assertEquals(10_000_00L - 200_00L, result.points[2].expectedMinor)
        // Three monthly rents fall inside 90 days.
        assertEquals(3, result.events.count { it.title == "Rent" })
        assertEquals(LocalDate.of(2026, 6, 30), result.monthEnd.date)
        assertTrue(result.monthEnd.lowMinor <= result.monthEnd.expectedMinor)
        assertNotNull(result.runsOutOn)
    }

    @Test
    fun aReminderThatRepeatsABillIsCountedOnce() {
        val reminder = ReminderEntity(
            id = "r", title = "Rent", kind = ReminderEntity.KIND_BILL, dueAtEpochMs = ms(today.plusDays(3)),
            repeat = ReminderEntity.REPEAT_MONTHLY, amountMinor = 5_000_00L, createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val result = forecast(planned = listOf(bill("Rent", 5_000_00L, today.plusDays(3))), reminders = listOf(reminder))
        assertEquals(3, result.events.size)
    }

    @Test
    fun aMonthlyPatternIsNoticedAndNotAlsoSpreadOverDays() {
        val rent = (1..4).map { spend("rent$it", today.minusMonths(it.toLong()).plusDays(5), 3_000_00L, "Landlord") }
        val result = forecast(transactions = daily(30) + rent)
        val detected = result.events.filter { it.detected }
        assertTrue(detected.isNotEmpty())
        assertEquals(today.plusDays(5), detected.first().date)
        assertEquals(-3_000_00L, detected.first().amountMinor)
        assertTrue("daily rate ${result.dailySpendMinor}", result.dailySpendMinor <= 100_00L)
    }

    @Test
    fun aStoppedPatternIsNotPredicted() {
        val old = (4..7).map { spend("gym$it", today.minusMonths(it.toLong()), 900_00L, "Gym") }
        assertTrue(forecast(transactions = daily(30) + old).events.none { it.detected })
    }

    @Test
    fun aRareLargePurchaseDoesNotBecomeAHabit() {
        val result = forecast(transactions = daily(30) + spend("tv", today.minusDays(4), 60_000_00L))
        assertEquals(100_00L, result.dailySpendMinor)
    }

    @Test
    fun budgetCrossingGetsADate() {
        val budget = BudgetEntity(
            id = "b", name = "All spending", categoryId = null, limitMinor = 2_000_00L, currency = "INR",
            createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val result = forecast(budgets = listOf(budget)).budgets.single()
        assertEquals(1_000_00L, result.spentMinor)
        assertEquals(3_000_00L, result.projectedMinor)
        assertEquals(today.plusDays(10), result.crossesOn)
    }

    @Test
    fun withLittleHistoryItSaysItIsStillLearning() {
        val result = forecast(transactions = daily(3))
        assertEquals(Readiness.LEARNING, result.readiness)
        assertNull(result.spentSameDaysLastMonthMinor)
        val stories = Stories.build(result, NudgeVoice.HINGLISH)
        assertEquals(listOf(StoryKind.LEARNING), stories.map { it.kind })
    }

    @Test
    fun troubleComesFirstAndEveryVoiceHasWords() {
        val result = forecast(planned = listOf(bill("Fees", 20_000_00L, today.plusDays(2))))
        NudgeVoice.entries.forEach { voice ->
            val stories = Stories.build(result, voice)
            assertTrue(stories.isNotEmpty())
            assertEquals(StoryTone.BAD, stories.first().tone)
            assertTrue(stories.all { it.headline.isNotBlank() && it.explanation.isNotBlank() })
            assertEquals(stories.size, stories.map { it.id }.toSet().size)
        }
    }

    @Test
    fun aDateWithoutAnAmountStillMakesTheWeekBusy() {
        val reminder = ReminderEntity(
            id = "r", title = "Insurance", dueAtEpochMs = ms(today.plusDays(7)), createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val coming = Stories.build(forecast(reminders = listOf(reminder)), NudgeVoice.PLAIN)
            .single { it.kind == StoryKind.COMING_UP }
        assertNull(coming.figureMinor)
        assertEquals(listOf("Insurance"), coming.rows.map { it.label })
        assertNull(coming.rows.single().amountMinor)
    }

    @Test
    fun noRecordsAtAllIsStillSafe() {
        val result = forecast(transactions = emptyList())
        assertEquals(0L, result.dailySpendMinor)
        assertEquals(91, result.points.size)
        assertNull(result.runsOutOn)
        assertTrue(Stories.build(result, NudgeVoice.PLAIN).isNotEmpty())
    }
}
