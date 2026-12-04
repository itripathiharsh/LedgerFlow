package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.BudgetState
import com.ledgerflow.app.domain.CategorySuggester
import com.ledgerflow.app.domain.DueDates
import com.ledgerflow.app.domain.DueItem
import com.ledgerflow.app.domain.DueKind
import com.ledgerflow.app.domain.DueSource
import com.ledgerflow.app.domain.Moment
import com.ledgerflow.app.domain.NudgeCopy
import com.ledgerflow.app.domain.NudgeInput
import com.ledgerflow.app.domain.NudgePlanner
import com.ledgerflow.app.domain.NudgePrefs
import com.ledgerflow.app.domain.NudgeVoice
import com.ledgerflow.app.domain.SuggestionSource
import com.ledgerflow.app.domain.WeekSummary
import com.ledgerflow.app.notify.NudgeActionReceiver
import com.ledgerflow.app.notify.NudgeWorker
import com.ledgerflow.app.security.VaultSessionState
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
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NudgeAndSuggestionTest {
    private lateinit var context: Context
    private val databases = mutableListOf<LedgerDatabase>()
    private val day = 86_400_000L
    private val utc: ZoneId = ZoneOffset.UTC

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        databases.forEach { it.close() }
    }

    private suspend fun database(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_700_000_000_000L)
        return db
    }

    /** A moment given as the wall clock reads it in the test's zone. */
    private fun at(month: Int, dayOfMonth: Int, hour: Int = 12): Long =
        LocalDateTime.of(2026, month, dayOfMonth, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun due(daysLeft: Int, now: Long, remind: Int = 3, kind: DueKind = DueKind.BILL) = DueItem(
        DueSource.PLANNED, "p1", kind, "Rent", now + daysLeft * day, 1_200_000L, "INR", daysLeft, remind,
    )

    private fun input(
        now: Long,
        due: List<DueItem> = emptyList(),
        budgets: List<BudgetState> = emptyList(),
        sent: Set<String> = emptySet(),
        sentToday: Int = 0,
        prefs: NudgePrefs = NudgePrefs(),
        pending: Int = 0,
        oldestPending: Long? = null,
        lastEntry: Long? = now,
        week: WeekSummary = WeekSummary(0L, 0L, "", 0),
    ) = NudgeInput(now, "INR", due, budgets, pending, oldestPending, week, lastEntry, sent, sentToday, prefs, utc)

    @Test
    fun aDateIsAnnouncedOncePerStage() {
        val now = at(6, 10)
        val first = NudgePlanner.plan(input(now, due = listOf(due(1, now)))).single()
        assertEquals(Moment.DUE_TOMORROW, first.moment)
        assertEquals("dates", first.route)
        assertTrue(NudgePlanner.plan(input(now, due = listOf(due(1, now)), sent = setOf(first.key))).isEmpty())
        // The day itself is a new stage.
        val next = NudgePlanner.plan(input(now + day, due = listOf(due(0, now + day).copy(dueAtEpochMs = now + day)), sent = setOf(first.key)))
        assertEquals(Moment.DUE_TODAY, next.single().moment)
    }

    @Test
    fun nothingGoesOutInQuietHoursBeyondTheDailyLimitOrWhenOff() {
        val night = at(6, 10, hour = 23)
        assertTrue(NudgePlanner.plan(input(night, due = listOf(due(0, night)))).isEmpty())
        val noon = at(6, 10)
        assertTrue(NudgePlanner.plan(input(noon, due = listOf(due(0, noon)), sentToday = NudgePlanner.DAILY_LIMIT)).isEmpty())
        assertTrue(NudgePlanner.plan(input(noon, due = listOf(due(0, noon)), prefs = NudgePrefs(enabled = false))).isEmpty())
        val many = (1..8).map { due(0, noon).copy(sourceId = "p$it") }
        assertEquals(NudgePlanner.DAILY_LIMIT - 1, NudgePlanner.plan(input(noon, due = many, sentToday = 1)).size)
    }

    @Test
    fun longPastDatesAreLeftAlone() {
        val now = at(6, 20)
        assertTrue(NudgePlanner.plan(input(now, due = listOf(due(-30, now)))).isEmpty())
        assertEquals(Moment.OVERDUE, NudgePlanner.plan(input(now, due = listOf(due(-2, now)))).single().moment)
    }

    @Test
    fun budgetsWarnAtEightyPercentAndWhenCrossedOnceAMonth() {
        val now = at(6, 15)
        fun budget(spent: Long) = BudgetState("b1", "Food", spent, 100_000L, "INR")
        assertTrue(NudgePlanner.plan(input(now, budgets = listOf(budget(79_000L)))).isEmpty())
        val warned = NudgePlanner.plan(input(now, budgets = listOf(budget(80_000L)))).single()
        assertEquals(Moment.BUDGET_WARNING, warned.moment)
        assertEquals(20_000L, warned.leftMinor)
        assertTrue(NudgePlanner.plan(input(now, budgets = listOf(budget(90_000L)), sent = setOf(warned.key))).isEmpty())
        val over = NudgePlanner.plan(input(now, budgets = listOf(budget(130_000L)), sent = setOf(warned.key))).single()
        assertEquals(Moment.BUDGET_OVER, over.moment)
        assertEquals(30_000L, over.amountMinor)
    }

    @Test
    fun everyVoiceHasCopyForEveryMomentWithNothingLeftUnfilled() {
        val values = mapOf(
            "name" to "Rent", "amount" to "₹12,000", "when" to "tomorrow", "days" to "2",
            "category" to "Food", "percent" to "85", "left" to "₹500", "count" to "4",
        )
        val placeholder = Regex("""\{[a-z]+}""")
        NudgeVoice.entries.forEach { voice ->
            Moment.entries.forEach { moment ->
                (0 until 12).forEach { seed ->
                    val text = NudgeCopy.render(voice, moment, seed, values)
                    assertTrue("$voice $moment has no title", text.title.isNotBlank())
                    assertTrue("$voice $moment has no body", text.body.isNotBlank())
                    assertFalse("$voice $moment: ${text.title} ${text.body}", placeholder.containsMatchIn(text.title + text.body))
                }
            }
        }
    }

    @Test
    fun copyReadsSensiblyWhenThereIsNoAmount() {
        val values = mapOf("name" to "Passport", "amount" to "", "when" to "tomorrow", "days" to "1")
        NudgeVoice.entries.forEach { voice ->
            listOf(Moment.DUE_TOMORROW, Moment.DUE_TODAY, Moment.OVERDUE, Moment.DUE_LATER).forEach { moment ->
                (0 until 6).forEach { seed ->
                    val text = NudgeCopy.render(voice, moment, seed, values)
                    val whole = "${text.title} ${text.body}"
                    assertFalse("$voice $moment: $whole", whole.contains("  ") || whole.contains("()") || whole.contains(" ."))
                }
            }
        }
    }

    private fun record(
        id: String, merchant: String, category: String?, at: Long, type: String = "EXPENSE",
        status: String = TransactionEntity.STATUS_CONFIRMED, account: String = "acc",
    ) = TransactionEntity(
        id = id, accountId = account, categoryId = category, txType = type,
        amountMinor = if (type == "INCOME") 10_000L else -10_000L, currency = "INR", merchant = merchant,
        reviewStatus = status, occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
    )

    @Test
    fun suggestionsFollowThePersonsOwnChoicesBeforeTheBuiltInList() {
        val now = System.currentTimeMillis()
        val categories = SeedData.starterCategories(now)
        val dining = categories.first { it.id == SeedData.CAT_DINING }.id
        val shopping = categories.first { it.id == SeedData.CAT_SHOPPING }.id
        val builtIn = CategorySuggester(emptyList(), categories, emptyList(), now).suggest("Swiggy", "EXPENSE")
        assertNotNull(builtIn)
        assertEquals(SuggestionSource.KNOWN_NAME, builtIn!!.source)
        assertFalse(builtIn.confident)

        val history = (1..3).map { record("t$it", "SWIGGY PVT LTD", shopping, now - it * day) }
        val learned = CategorySuggester(history, categories, emptyList(), now).suggest("Swiggy", "EXPENSE")!!
        assertEquals(shopping, learned.categoryId)
        assertEquals(SuggestionSource.HISTORY, learned.source)
        assertEquals(3, learned.timesUsed)
        assertTrue(learned.confident)

        val rule = MagicRuleEntity("r1", "swiggy", dining, "", createdAtEpochMs = now, updatedAtEpochMs = now)
        val ruled = CategorySuggester(history, categories, listOf(rule), now).suggest("Swiggy", "EXPENSE")!!
        assertEquals(dining, ruled.categoryId)
        assertEquals(SuggestionSource.RULE, ruled.source)
    }

    @Test
    fun suggestionsStaySilentWhenUnsure() {
        val now = System.currentTimeMillis()
        val categories = SeedData.starterCategories(now)
        val dining = SeedData.CAT_DINING
        val shopping = SeedData.CAT_SHOPPING
        val split = listOf(record("a", "Ravi Stores", dining, now - day), record("b", "Ravi Stores", shopping, now - day))
        assertNull(CategorySuggester(split, categories, emptyList(), now).suggest("Ravi Stores", "EXPENSE"))
        // Waiting payments are not choices the user made.
        val waiting = listOf(record("c", "Zed", dining, now, status = TransactionEntity.STATUS_PENDING_REVIEW))
        assertNull(CategorySuggester(waiting, categories, emptyList(), now).suggest("Zed", "EXPENSE"))
        // An expense category is never offered for money coming in.
        val spent = listOf(record("d", "Zed", dining, now))
        assertNull(CategorySuggester(spent, categories, emptyList(), now).suggest("Zed", "INCOME"))
        assertNull(CategorySuggester(spent, categories, emptyList(), now).suggest("Zed", "TRANSFER"))
    }

    @Test
    fun oneTapConfirmWorksOnceAndOnlyOnAWaitingPayment() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(
            AccountEntity("acc", "Bank", accountType = "CHECKING", currency = "INR", balanceMinor = 100_000L, createdAtEpochMs = now, updatedAtEpochMs = now)
        )
        db.recordTransactionAtomic(
            record("p", "Swiggy", null, now, status = TransactionEntity.STATUS_PENDING_REVIEW)
        )
        db.recordTransactionAtomic(
            record("u", "Swiggy", null, now - 3_600_000L, status = TransactionEntity.STATUS_PENDING_REVIEW, account = "")
        )
        val before = db.accountDao().getById("acc")!!.balanceMinor
        // An income category cannot be put on an expense.
        val income = db.categoryDao().getAllActive().first { it.kind == "INCOME" }.id
        assertNull(NudgeActionReceiver.confirm(db, "p", income, "INR"))
        assertNotNull(NudgeActionReceiver.confirm(db, "p", SeedData.CAT_DINING, "INR"))
        // The payment already counted while it waited, so confirming must not count it again.
        assertEquals(before, db.accountDao().getById("acc")!!.balanceMinor)
        val saved = db.transactionDao().getById("p")!!
        assertEquals(TransactionEntity.STATUS_CONFIRMED, saved.reviewStatus)
        assertEquals(SeedData.CAT_DINING, saved.categoryId)
        assertEquals(-10_000L, saved.amountMinor)
        // A second tap changes nothing.
        assertNull(NudgeActionReceiver.confirm(db, "p", SeedData.CAT_DINING, "INR"))
        assertEquals(before, db.accountDao().getById("acc")!!.balanceMinor)
        // Without an account the user has to open the record.
        assertNull(NudgeActionReceiver.confirm(db, "u", SeedData.CAT_DINING, "INR"))
    }

    @Test
    fun repeatingRemindersMoveOnAndOneOffsFinish() = runTest {
        val db = database()
        val now = at(1, 20)
        fun reminder(id: String, repeat: String, due: Long) = ReminderEntity(
            id = id, title = "Premium", kind = ReminderEntity.KIND_INSURANCE, dueAtEpochMs = due, repeat = repeat,
            createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        assertFalse(db.saveReminderAtomic(reminder("blank", ReminderEntity.REPEAT_NONE, now).copy(title = " "), now))
        val endOfMonth = LocalDateTime.of(2026, 1, 31, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertTrue(db.saveReminderAtomic(reminder("m", ReminderEntity.REPEAT_MONTHLY, endOfMonth), now))
        fun dayOf(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        assertTrue(db.completeReminderAtomic("m", now))
        assertEquals("2026-02-28", dayOf(db.reminderDao().getById("m")!!.dueAtEpochMs).toString())
        assertTrue(db.completeReminderAtomic("m", now))
        // The day of the month comes back after a short month.
        assertEquals("2026-03-31", dayOf(db.reminderDao().getById("m")!!.dueAtEpochMs).toString())

        db.saveReminderAtomic(reminder("once", ReminderEntity.REPEAT_NONE, now), now)
        assertTrue(db.completeReminderAtomic("once", now))
        val items = DueDates.collect(
            now, emptyList(), db.reminderDao().getAllActive(), emptyList(), emptyList(), emptyList(),
        )
        assertEquals(listOf("m"), items.map { it.sourceId })
    }

    @Test
    fun cardDueShowsWhatTheCardOwes() {
        val now = System.currentTimeMillis()
        val card = AccountEntity(
            "card", "Card", accountType = "CREDIT_CARD", currency = "INR", balanceMinor = -2_345_00L, createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val reminder = ReminderEntity(
            id = "c", title = "Card bill", kind = ReminderEntity.KIND_CARD_DUE, dueAtEpochMs = now + day,
            accountId = "card", createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val item = DueDates.collect(now, emptyList(), listOf(reminder), emptyList(), emptyList(), listOf(card)).single()
        assertEquals(2_345_00L, item.amountMinor)
    }

    @Test
    fun onlyNotificationsThatWereShownAreRemembered() = runTest {
        val db = database()
        val now = LocalDateTime.of(2026, 6, 10, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        db.saveReminderAtomic(
            ReminderEntity(
                id = "r", title = "Tax", kind = ReminderEntity.KIND_TAX, dueAtEpochMs = now,
                createdAtEpochMs = now, updatedAtEpochMs = now,
            ),
            now,
        )
        val settings = VaultSessionState(nudgesEnabled = true, baseCurrency = "INR", nudgeIdle = false)
        assertEquals(0, NudgeWorker.run(db, settings, now) { false })
        assertTrue(db.nudgeLogDao().allKeys().isEmpty())
        assertEquals(1, NudgeWorker.run(db, settings, now) { true })
        assertEquals(0, NudgeWorker.run(db, settings, now) { true })
    }
}
