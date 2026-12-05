package com.ledgerflow.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.NudgeLogEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.BudgetState
import com.ledgerflow.app.domain.DueDates
import com.ledgerflow.app.domain.DueItem
import com.ledgerflow.app.domain.DueKind
import com.ledgerflow.app.domain.DueSource
import com.ledgerflow.app.domain.ForecastEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.Moment
import com.ledgerflow.app.domain.NudgeChannel
import com.ledgerflow.app.domain.NudgeCopy
import com.ledgerflow.app.domain.NudgeInput
import com.ledgerflow.app.domain.NudgePlanner
import com.ledgerflow.app.domain.NudgePrefs
import com.ledgerflow.app.domain.NudgeVoice
import com.ledgerflow.app.domain.PlannedNudge
import com.ledgerflow.app.domain.Stories
import com.ledgerflow.app.domain.StoryKind
import com.ledgerflow.app.domain.StoryTone
import com.ledgerflow.app.domain.WeekSummary
import com.ledgerflow.app.notify.Notifier
import com.ledgerflow.app.notify.NudgeData
import com.ledgerflow.app.notify.NudgeWorker
import com.ledgerflow.app.security.VaultSessionState
import com.ledgerflow.app.util.StoryImage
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Regression tests for audit 08 (reminders, nudges, forecast, stories). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderForecastFixTest {
    private lateinit var context: Context
    private val databases = mutableListOf<LedgerDatabase>()
    private val day = 86_400_000L
    private val utc: ZoneId = ZoneOffset.UTC

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        FxConverter.resetToBaselineForTests()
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

    private fun at(month: Int, dayOfMonth: Int, hour: Int = 12): Long =
        LocalDateTime.of(2026, month, dayOfMonth, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun due(daysLeft: Int, now: Long, kind: DueKind = DueKind.BILL, source: DueSource = DueSource.PLANNED) = DueItem(
        source, "p1", kind, "Rent", now + daysLeft * day, 1_200_000L, "INR", daysLeft, 3,
    )

    private fun input(
        now: Long,
        due: List<DueItem> = emptyList(),
        budgets: List<BudgetState> = emptyList(),
        prefs: NudgePrefs = NudgePrefs(),
        lastEntry: Long? = now,
        week: WeekSummary = WeekSummary(0L, 0L, "", 0),
        muted: Set<NudgeChannel> = emptySet(),
    ) = NudgeInput(now, "INR", due, budgets, 0, null, week, lastEntry, emptySet(), 0, prefs, utc, muted)

    // ---- Planner: R-02, R-04, R-17 ----

    @Test
    fun r02_aMutedChannelNeverUsesUpADailySlot() {
        val now = at(6, 10)
        val many = (1..5).map { due(0, now).copy(sourceId = "p$it") }
        val budget = BudgetState("b", "Food", 90_000L, 100_000L, "INR")
        val plain = NudgePlanner.plan(input(now, due = many, budgets = listOf(budget)))
        assertEquals(NudgePlanner.DAILY_LIMIT, plain.size)
        assertTrue(plain.all { it.channel == NudgeChannel.DUES })
        // With "Payment dates" muted in Android, the budget alert still gets through.
        val muted = NudgePlanner.plan(input(now, due = many, budgets = listOf(budget), muted = setOf(NudgeChannel.DUES)))
        assertEquals(listOf(NudgeChannel.BUDGETS), muted.map { it.channel })
    }

    @Test
    fun r02_aChannelSwitchedOffInAndroidIsRecognised() {
        val manager = context.getSystemService(NotificationManager::class.java)
        assertFalse(Notifier.isChannelMuted(context, NudgeChannel.DUES))
        manager.createNotificationChannel(NotificationChannel("ledger_dues", "Payment dates", NotificationManager.IMPORTANCE_NONE))
        assertTrue(Notifier.isChannelMuted(context, NudgeChannel.DUES))
        assertEquals(setOf(NudgeChannel.DUES), Notifier.mutedChannels(context))
    }

    @Test
    fun r04_theWeeklySummaryCanCatchUpOnMondayMorningUnderTheSameWeekKey() {
        val week = WeekSummary(500_00L, 400_00L, "Food", 5)
        // 2026-06-07 is a Sunday.
        val sunday = NudgePlanner.plan(input(at(6, 7, hour = 18), week = week)).single { it.moment != Moment.IDLE }
        val mondayMorning = NudgePlanner.plan(input(at(6, 8, hour = 9), week = week)).single { it.channel == NudgeChannel.DIGEST }
        assertEquals(sunday.key, mondayMorning.key)
        // Not for the rest of Monday, nor on Sunday before the evening.
        assertTrue(NudgePlanner.plan(input(at(6, 8, hour = 13), week = week)).isEmpty())
        assertTrue(NudgePlanner.plan(input(at(6, 7, hour = 12), week = week)).isEmpty())
        // A Monday the following week is a different week.
        val nextWeek = NudgePlanner.plan(input(at(6, 15, hour = 9), week = week)).single()
        assertFalse(nextWeek.key == sunday.key)
    }

    @Test
    fun r04_theIdleNudgeGoesWithAnyRunFromTheEarlyEveningNotJustThreeHours() {
        val now = at(6, 10, hour = 17)
        val silent = now - 4 * day
        assertEquals(Moment.IDLE, NudgePlanner.plan(input(now, lastEntry = silent)).single().moment)
        // Someone who goes quiet at 21 used to get a two-hour window; now 17-20 all work.
        val sleeper = NudgePrefs(quietStartHour = 21, quietEndHour = 9)
        assertEquals(1, NudgePlanner.plan(input(at(6, 10, hour = 20), lastEntry = silent, prefs = sleeper)).size)
        assertTrue(NudgePlanner.plan(input(at(6, 10, hour = 11), lastEntry = silent)).isEmpty())
        // Quiet hours still win.
        assertTrue(NudgePlanner.plan(input(at(6, 10, hour = 22), lastEntry = silent)).isEmpty())
    }

    @Test
    fun r17_anAutoPayThatNeverRecordedIsReportedButMissedIncomeIsNot() {
        val now = at(6, 10)
        val auto = NudgePlanner.plan(input(now, due = listOf(due(-2, now, DueKind.AUTO_BILL)))).single()
        assertEquals(Moment.OVERDUE, auto.moment)
        assertTrue(NudgePlanner.plan(input(now, due = listOf(due(-2, now, DueKind.INCOME)))).isEmpty())
        // Still quiet on the day it is due: the auto-pay worker has not necessarily run yet.
        assertEquals(Moment.AUTO_BILL, NudgePlanner.plan(input(now, due = listOf(due(1, now, DueKind.AUTO_BILL)))).single().moment)
    }

    // ---- Dates: R-11, R-12 ----

    @Test
    fun r11_aBillEnteredAsBothAScheduleAndAReminderIsListedOnce() {
        val now = at(6, 10)
        val bill = PlannedPaymentEntity(
            id = "rent", title = "Rent", amountMinor = 1_000_00L, currency = "INR", nextDueAtEpochMs = now + 5 * day,
            createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        fun reminder(id: String, title: String, dueAt: Long) = ReminderEntity(
            id = id, title = title, dueAtEpochMs = dueAt, createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val items = DueDates.collect(
            now, listOf(bill),
            listOf(
                reminder("same", "rent ", now + 6 * day), // same bill, a day apart
                reminder("far", "Rent", now + 60 * day), // next quarter's: kept
                reminder("other", "Tax", now + 6 * day),
            ),
            emptyList(), emptyList(), emptyList(), utc,
        )
        assertEquals(listOf("rent", "other", "far"), items.map { it.sourceId })
    }

    @Test
    fun r12_everyKeyADueNudgeCanBeSentUnderIsKnownSoItsNotificationCanBeTakenDown() {
        val now = at(6, 10)
        val keys = mutableSetOf<String>()
        for (daysLeft in listOf(-10, -5, -4, -3, -2, -1, 0, 1, 2, 3)) {
            val item = due(daysLeft, now, source = DueSource.REMINDER)
            NudgePlanner.plan(input(now, due = listOf(item))).forEach { sent ->
                assertTrue(
                    "${sent.key} must be covered",
                    sent.key in NudgePlanner.dueKeysFor(item.key, item.dueAtEpochMs, utc),
                )
                keys += sent.key
            }
        }
        assertTrue(keys.size >= 4)
        // Another reminder's keys are not in the list.
        assertTrue(NudgePlanner.dueKeysFor("REMINDER:other", now, utc).none { it in keys })
    }

    // ---- Reminders in the database: R-14 ----

    @Test
    fun r14_markingAnOverdueRepeatingReminderDoneMovesItToTheNextDateStillAhead() = runTest {
        val db = database()
        val now = LocalDateTime.of(2026, 5, 20, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val lapsed = LocalDateTime.of(2026, 2, 15, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        db.saveReminderAtomic(
            ReminderEntity(
                id = "m", title = "Premium", kind = ReminderEntity.KIND_INSURANCE, dueAtEpochMs = lapsed,
                repeat = ReminderEntity.REPEAT_MONTHLY, createdAtEpochMs = now, updatedAtEpochMs = now,
            ),
            now,
        )
        assertTrue(db.completeReminderAtomic("m", now))
        val next = Instant.ofEpochMilli(db.reminderDao().getById("m")!!.dueAtEpochMs).atZone(ZoneId.systemDefault()).toLocalDate()
        assertEquals(LocalDate.of(2026, 6, 15), next)
        // A reminder that is on time still moves just one step.
        assertTrue(db.completeReminderAtomic("m", now))
        val after = Instant.ofEpochMilli(db.reminderDao().getById("m")!!.dueAtEpochMs).atZone(ZoneId.systemDefault()).toLocalDate()
        assertEquals(LocalDate.of(2026, 7, 15), after)
    }

    // ---- Worker: R-09, R-13, R-19, R-23 ----

    @Test
    fun r09_aBackupAlertSharesTheLogButNotTheThreeSlots() = runTest {
        val db = database()
        val now = at(6, 10)
        val vault = VaultSessionState(nudgesEnabled = true, baseCurrency = "INR")
        db.nudgeLogDao().add(NudgeLogEntity("${NudgeData.BACKUP_ALERT_KEY_PREFIX}1", now - 1000))
        db.nudgeLogDao().add(NudgeLogEntity("budget:b:2026-6:80", now - 1000))
        assertEquals(1, NudgeData.input(db, vault, now, utc).sentToday)
    }

    @Test
    fun r13_aNudgeIsClaimedBeforeItIsShownAndGivenBackWhenItCouldNotBe() = runTest {
        val db = database()
        val now = LocalDateTime.of(2026, 6, 10, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        db.saveReminderAtomic(
            ReminderEntity(id = "r", title = "Tax", kind = ReminderEntity.KIND_TAX, dueAtEpochMs = now, createdAtEpochMs = now, updatedAtEpochMs = now),
            now,
        )
        val vault = VaultSessionState(nudgesEnabled = true, baseCurrency = "INR", nudgeIdle = false)
        var key = ""
        assertEquals(1, NudgeWorker.run(db, vault, now) { key = it.key; true })
        // Another worker claimed the same nudge a moment earlier: this run must not show it again.
        db.nudgeLogDao().deleteAll()
        assertTrue(db.nudgeLogDao().add(NudgeLogEntity(key, now)) > 0L)
        assertEquals(-1L, db.nudgeLogDao().add(NudgeLogEntity(key, now)))
        var shownAgain = 0
        assertEquals(0, NudgeWorker.run(db, vault, now) { shownAgain++; true })
        assertEquals(0, shownAgain)
        // Not shown (muted, blocked): the key is given back to be tried again.
        db.nudgeLogDao().deleteAll()
        assertEquals(0, NudgeWorker.run(db, vault, now) { false })
        assertTrue(db.nudgeLogDao().allKeys().isEmpty())
    }

    @Test
    fun r19_aPaymentStillWaitingForReviewDoesNotCountAsTheUserKeepingTheirBooks() = runTest {
        val db = database()
        val now = at(6, 10)
        db.accountDao().upsert(
            AccountEntity("acc", "Bank", accountType = "CHECKING", currency = "INR", balanceMinor = 0L, createdAtEpochMs = now, updatedAtEpochMs = now)
        )
        val old = now - 10 * day
        fun tx(id: String, created: Long, status: String, fingerprint: String = "") = TransactionEntity(
            id = id, accountId = "acc", txType = "EXPENSE", amountMinor = -100L, currency = "INR", merchant = id,
            reviewStatus = status, notificationFingerprint = fingerprint, occurredAtEpochMs = created,
            createdAtEpochMs = created, updatedAtEpochMs = created,
        )
        db.transactionDao().upsert(tx("manual", old, TransactionEntity.STATUS_CONFIRMED))
        db.transactionDao().upsert(tx("detected", now - day, TransactionEntity.STATUS_PENDING_REVIEW, "fp"))
        val vault = VaultSessionState(nudgesEnabled = true, baseCurrency = "INR")
        assertEquals(old, NudgeData.input(db, vault, now, utc).lastEntryAtMs)
        // Once the user confirms it, it is their entry.
        db.transactionDao().upsert(tx("detected", now - day, TransactionEntity.STATUS_CONFIRMED, "fp"))
        assertEquals(now - day, NudgeData.input(db, vault, now, utc).lastEntryAtMs)
    }

    @Test
    fun r23_todayIsACalendarDayEvenWhenDaylightSavingMakesItTwentyThreeHours() = runTest {
        val db = database()
        val ny = ZoneId.of("America/New_York")
        // 2026-03-08: clocks go forward at 02:00, so the day is 23 hours long.
        val now = LocalDateTime.of(2026, 3, 8, 20, 0).atZone(ny).toInstant().toEpochMilli()
        val lateYesterday = LocalDateTime.of(2026, 3, 7, 23, 30).atZone(ny).toInstant().toEpochMilli()
        val earlyToday = LocalDateTime.of(2026, 3, 8, 0, 30).atZone(ny).toInstant().toEpochMilli()
        db.nudgeLogDao().add(NudgeLogEntity("a", lateYesterday))
        db.nudgeLogDao().add(NudgeLogEntity("b", earlyToday))
        val vault = VaultSessionState(nudgesEnabled = true, baseCurrency = "INR")
        assertEquals(1, NudgeData.input(db, vault, now, ny).sentToday)
    }

    // ---- Notifications: R-10, R-15, R-18, R-22 ----

    @Test
    fun r10_backupAlertsHaveTheirOwnChannel() {
        Notifier.ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        assertNotNull(manager.getNotificationChannel("ledger_system"))
        assertNotNull(manager.getNotificationChannel("ledger_dues"))
    }

    @Test
    fun r15_aBudgetExactlyUsedUpReadsZeroLeftNotAnEmptyGap() {
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val vault = VaultSessionState(nudgesEnabled = true, baseCurrency = "INR", nudgeVoice = NudgeVoice.ENGLISH.name)
        val nudge = PlannedNudge(
            "budget:b:2026-6:80", Moment.BUDGET_WARNING, NudgeChannel.BUDGETS, "budgets", 55,
            name = "Food", category = "Food", percent = 85, amountMinor = 100_000L, leftMinor = 0L, currency = "INR",
        )
        assertTrue(Notifier.post(context, nudge, vault))
        val manager = context.getSystemService(NotificationManager::class.java)
        val shown = shadowOf(manager).allNotifications.single()
        val text = "${shown.extras.getCharSequence("android.title")} ${shown.extras.getCharSequence("android.text")}"
        assertTrue(text, text.contains(com.ledgerflow.app.domain.MoneyFormatter.formatMinor(0L, "INR")))
        assertFalse(text, text.contains("  "))
        assertFalse(text, text.trim().startsWith("left"))
    }

    @Test
    fun r18_whenOneTapCannotFileAPaymentTheNotificationSaysSoInsteadOfVanishing() {
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Notifier.needsReview(context, 4242)
        val manager = context.getSystemService(NotificationManager::class.java)
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals("Open this record to review it", shown.extras.getCharSequence("android.text").toString())
    }

    @Test
    fun r22_oneDayLateIsNotPluralised() {
        val one = NudgeCopy.render(
            NudgeVoice.PLAIN, Moment.OVERDUE, 1, mapOf("name" to "Rent", "days" to "1", "amount" to "₹10"),
        )
        assertTrue(one.body, one.body.contains("1 day late"))
        val two = NudgeCopy.render(
            NudgeVoice.PLAIN, Moment.OVERDUE, 1, mapOf("name" to "Rent", "days" to "2", "amount" to "₹10"),
        )
        assertTrue(two.body, two.body.contains("2 days late"))
    }

    // ---- Forecast: R-06, R-07, R-16 ----

    private val today = LocalDate.of(2026, 6, 10)
    private fun ms(date: LocalDate) = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val fNow = ms(today)

    private fun account(id: String, type: String, balance: Long) = AccountEntity(
        id, id, accountType = type, currency = "INR", balanceMinor = balance, createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
    )

    private fun spend(id: String, date: LocalDate, amount: Long, merchant: String = "Shop $id", link: String = "", linkId: String = "") =
        TransactionEntity(
            id = id, accountId = "bank", txType = "EXPENSE", amountMinor = -amount, currency = "INR", merchant = merchant,
            linkType = link, linkId = linkId,
            occurredAtEpochMs = ms(date), createdAtEpochMs = ms(date), updatedAtEpochMs = ms(date),
        )

    private fun daily(days: Int) = (0 until days).map { spend("d$it", today.minusDays(it.toLong()), 100_00L) }

    private fun compute(
        transactions: List<TransactionEntity> = daily(30),
        planned: List<PlannedPaymentEntity> = emptyList(),
        reminders: List<ReminderEntity> = emptyList(),
        goals: List<SavingsGoalEntity> = emptyList(),
        budgets: List<BudgetEntity> = emptyList(),
        accounts: List<AccountEntity> = listOf(account("bank", "CHECKING", 100_000_00L)),
    ) = ForecastEngine.compute(
        accounts, transactions, planned, reminders, emptyList(), goals, budgets, emptyList(), "INR", fNow, ZoneOffset.UTC,
    )

    @Test
    fun r06_aStaleDailyBillIsOneBillToPayTodayNotOnePerMissedDay() {
        val stale = PlannedPaymentEntity(
            id = "gym", title = "Gym", amountMinor = 100_00L, currency = "INR", accountId = "bank", cadence = "DAILY",
            nextDueAtEpochMs = ms(today.minusDays(40)), createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
        )
        val result = compute(planned = listOf(stale))
        // One overdue payment plus today's own occurrence (it used to be 41).
        val onToday = result.events.filter { it.date == today && it.title == "Gym" }
        assertEquals(2, onToday.size)
        assertTrue(onToday.all { it.amountMinor == -100_00L })
    }

    @Test
    fun r06_aStaleRepeatingReminderIsListedOnceOnToday() {
        val stale = ReminderEntity(
            id = "p", title = "Premium", dueAtEpochMs = ms(today.minusMonths(10).minusDays(3)), repeat = ReminderEntity.REPEAT_MONTHLY,
            createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
        )
        val result = compute(reminders = listOf(stale))
        assertEquals(1, result.events.count { it.date == today && it.title == "Premium" })
    }

    @Test
    fun r16_aReminderPointingAtALoanAccountMovesNoPooledMoney() {
        val outside = ReminderEntity(
            id = "emi", title = "Loan EMI", dueAtEpochMs = ms(today.plusDays(3)), amountMinor = 5_000_00L, accountId = "loan",
            createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
        )
        val inPool = outside.copy(id = "emi2", title = "Rent", accountId = "bank")
        val result = compute(
            reminders = listOf(outside, inPool),
            accounts = listOf(account("bank", "CHECKING", 100_000_00L), account("loan", "LOAN", -50_000_00L)),
        )
        assertEquals(0L, result.events.single { it.title == "Loan EMI" }.amountMinor)
        assertEquals(-5_000_00L, result.events.single { it.title == "Rent" }.amountMinor)
    }

    @Test
    fun r07_moneyPutIntoAGoalEveryWeekCountsAsOngoingSpending() {
        val goal = SavingsGoalEntity(
            id = "g", name = "Trip", targetAmountMinor = 90_000_00L, savedAmountMinor = 0L, currency = "INR",
            createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
        )
        val saving = (0 until 8).map { i ->
            spend("s$i", today.minusDays(i * 7L + 1), 1_000_00L, merchant = "", link = TransactionEntity.LINK_GOAL, linkId = "g")
        }
        val without = compute(transactions = daily(30)).dailySpendMinor
        val withGoal = compute(transactions = daily(30) + saving, goals = listOf(goal)).dailySpendMinor
        assertTrue("$withGoal vs $without", withGoal > without)
        // A goal that no longer exists (or is paused) does not.
        val noGoal = compute(transactions = daily(30) + saving, goals = emptyList()).dailySpendMinor
        assertTrue("$noGoal vs $withGoal", noGoal < withGoal)
    }

    @Test
    fun r16_aDetectedMonthlyBillIsPartOfABudgetsProjection() {
        val netflix = listOf(LocalDate.of(2026, 3, 12), LocalDate.of(2026, 4, 12), LocalDate.of(2026, 5, 12))
            .mapIndexed { i, d -> spend("n$i", d, 500_00L, merchant = "Netflix") }
        val overall = BudgetEntity(
            id = "b", name = "Everything", limitMinor = 2_000_00L, currency = "INR", createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
        )
        val result = compute(transactions = netflix, budgets = listOf(overall))
        assertTrue(result.events.any { it.detected && it.title == "Netflix" })
        // Netflix is due on 12 June, still this month, so the projection holds it.
        assertEquals(500_00L, result.budgets.single().projectedMinor)
    }

    // ---- Stories: R-05, R-21 ----

    @Test
    fun r05_anOverdrawnStartWithNothingDueIsNotRedAndNotFirst() {
        val result = compute(
            transactions = daily(30),
            accounts = listOf(account("bank", "CHECKING", -500_00L)),
        )
        assertTrue(result.startMinor < 0)
        val story = Stories.build(result, NudgeVoice.PLAIN).first { it.kind == StoryKind.COMING_UP }
        assertEquals(StoryTone.GOOD, story.tone)
        // Real money due that is more than what is in hand is still trouble.
        val bill = PlannedPaymentEntity(
            id = "rent", title = "Rent", amountMinor = 900_00L, currency = "INR", accountId = "bank",
            nextDueAtEpochMs = ms(today.plusDays(2)), createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
        )
        val busy = compute(transactions = daily(30), planned = listOf(bill), accounts = listOf(account("bank", "CHECKING", 100_00L)))
        assertEquals(StoryTone.BAD, Stories.build(busy, NudgeVoice.PLAIN).first { it.kind == StoryKind.COMING_UP }.tone)
    }

    @Test
    fun r21_nextSevenDaysMeansSevenDaysAndTheLowestDayCopyIsHonest() {
        fun bill(id: String, offset: Long) = PlannedPaymentEntity(
            id = id, title = id, amountMinor = 10_00L, currency = "INR", accountId = "bank",
            nextDueAtEpochMs = ms(today.plusDays(offset)), createdAtEpochMs = fNow, updatedAtEpochMs = fNow,
        )
        val result = compute(planned = listOf(bill("day6", 6), bill("day7", 7)))
        val coming = Stories.build(result, NudgeVoice.PLAIN).first { it.kind == StoryKind.COMING_UP }
        assertEquals(listOf("day6"), coming.rows.map { it.label })
        // The plain copy for the lowest-balance card no longer claims "this month".
        val tight = Stories.build(
            compute(transactions = daily(30) + spend("big", today, 90_000_00L)), NudgeVoice.PLAIN,
        ).firstOrNull { it.kind == StoryKind.TIGHT_DAY }
        if (tight != null) assertFalse(tight.headline.contains("this month"))
    }

    // ---- Story picture: R-20 ----

    @Test
    fun r20_tallContentStartsHigherAndAlwaysClearsTheFooter() {
        assertEquals(420f, StoryImage.contentTop(300f), 0.01f)
        val tall = StoryImage.contentTop(1500f)
        assertTrue(tall < 420f)
        assertTrue(tall + 1500f <= 1920f - 250f)
        assertEquals(120f, StoryImage.contentTop(5000f), 0.01f)
    }

    @Test
    fun r20_aVeryLongHeadlineStillDrawsInsideTheBitmap() {
        val story = Stories.build(compute(), NudgeVoice.PLAIN).first().copy(
            headline = "A very long headline ".repeat(40), explanation = "Even longer explanation text ".repeat(40),
        )
        val bitmap = StoryImage.draw(story, "INR", showAmounts = false)
        assertEquals(1920, bitmap.height)
        bitmap.recycle()
    }
}
