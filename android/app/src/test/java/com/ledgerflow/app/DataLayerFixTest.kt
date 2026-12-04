package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.ClearDataSection
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.NudgeLogEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.ShoppingItemEntity
import com.ledgerflow.app.data.local.ShoppingListEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.deleteShoppingListAtomic
import com.ledgerflow.app.data.local.isOnlyActiveAccount
import com.ledgerflow.app.data.local.recordTransactionWithBillAtomic
import com.ledgerflow.app.data.local.softDeleteDebtAtomic
import com.ledgerflow.app.data.local.updateAccountAtomic
import com.ledgerflow.app.data.local.updatePlannedPaymentAtomic
import com.ledgerflow.app.data.local.updateSavingsGoalFieldsAtomic
import com.ledgerflow.app.domain.CalculatorEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MagicRuleEngine
import com.ledgerflow.app.ui.ActionGuard
import com.ledgerflow.app.ui.withUiErrorHandler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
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
import java.util.concurrent.atomic.AtomicInteger

/** Regression tests for audit report 12 (data layer and ViewModel plumbing) and the bill double-tap (03 P1). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataLayerFixTest {
    private lateinit var context: Context
    private lateinit var db: LedgerDatabase
    private val t0 = 1_700_000_000_000L
    private val day = 86_400_000L

    private companion object {
        const val BANK = "bank"
        const val CASH = "cash"
        const val DINING = "cat-dining"
        const val SALARY = "cat-salary"
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun account(id: String, balance: Long = 100_000L, currency: String = "INR") = AccountEntity(
        id = id, name = id, currency = currency, balanceMinor = balance, openingBalanceMinor = balance,
        createdAtEpochMs = t0, updatedAtEpochMs = t0, pendingSync = false,
    )

    private fun category(id: String, kind: String = "EXPENSE") =
        CategoryEntity(id, id, kind, "category", "#000000", null, t0, t0)

    private fun expense(id: String, account: String, magnitude: Long, at: Long = t0) = TransactionEntity(
        id = id, accountId = account, txType = "EXPENSE", amountMinor = -magnitude, currency = "INR",
        merchant = id, occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
    )

    private fun bill(id: String, due: Long, account: String? = BANK, amount: Long = 1_000L) = PlannedPaymentEntity(
        id = id, accountId = account, title = "Rent", amountMinor = amount, currency = "INR", cadence = "MONTHLY",
        nextDueAtEpochMs = due, createdAtEpochMs = t0, updatedAtEpochMs = t0,
    )

    // ---- DL-01 / R-03 / R-04 ------------------------------------------------------------------------------

    @Test
    fun dl01_preserveDeleteDetachesEverythingThatActsInTheFuture() = runTest {
        db.accountDao().upsert(account(BANK))
        db.categoryDao().upsertAll(listOf(category(DINING), category("other")))
        db.recordTransactionAtomic(expense("t1", BANK, 500).copy(categoryId = DINING, categoryIdsCsv = DINING))
        db.budgetDao().upsert(BudgetEntity("b1", DINING, "Dining", 5_000, "INR", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        db.budgetDao().upsert(BudgetEntity("b2", "other", "Other", 5_000, "INR", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        db.plannedPaymentDao().upsert(bill("p1", t0 + day).copy(categoryId = DINING))
        db.magicRuleDao().upsert(MagicRuleEntity("r-label", "swiggy", DINING, "food", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        db.magicRuleDao().upsert(MagicRuleEntity("r-bare", "zomato", DINING, "", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        db.shoppingListDao().upsert(ShoppingListEntity("l1", "Weekly", DINING, t0, t0))

        db.deleteCategoryWithSafeguardsAtomic(
            DINING, usageStrategy = LedgerDatabase.UsageDeleteStrategy.PRESERVE_HISTORICAL_REFERENCE, nowMs = t0 + 1,
        )

        // History keeps its old label...
        assertEquals(DINING, db.transactionDao().getById("t1")!!.categoryId)
        // ...but nothing that acts later still points at the dead category.
        assertNull(db.budgetDao().getAllActive().firstOrNull { it.id == "b1" })
        assertNotNull(db.budgetDao().getAllActive().firstOrNull { it.id == "b2" })
        assertNull(db.plannedPaymentDao().getById("p1")!!.categoryId)
        assertEquals(null, db.magicRuleDao().getAllActive().first { it.id == "r-label" }.targetCategoryId)
        assertEquals("food", db.magicRuleDao().getAllActive().first { it.id == "r-label" }.targetLabel)
        assertNull(db.magicRuleDao().getAllActive().firstOrNull { it.id == "r-bare" })
        assertNull(db.shoppingListDao().getById("l1")!!.defaultCategoryId)
    }

    @Test
    fun dl01_batchDeleteWithoutATargetDoesTheSame() = runTest {
        db.categoryDao().upsertAll(listOf(category(DINING)))
        db.magicRuleDao().upsert(MagicRuleEntity("r1", "swiggy", DINING, "", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        db.deleteCategoriesAtomic(setOf(DINING), reassignCategoryId = null, nowMs = t0 + 1)
        assertTrue(db.magicRuleDao().getAllActive().isEmpty())
    }

    @Test
    fun dl01_ruleEngineNeverFilesUnderAGoneOrWrongKindCategory() {
        val rules = listOf(MagicRuleEntity("r", "swiggy", DINING, "food", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        val live = listOf(category(DINING), category(SALARY, "INCOME"))
        assertEquals(DINING, MagicRuleEngine.apply("Swiggy", "", rules, live, "EXPENSE").categoryId)
        // Deleted since (or arriving from another phone already deleted).
        assertNull(MagicRuleEngine.apply("Swiggy", "", rules, live.drop(1), "EXPENSE").categoryId)
        assertNull(MagicRuleEngine.apply("Swiggy", "", rules, listOf(category(DINING).copy(deletedAtEpochMs = 1L)), "EXPENSE").categoryId)
        // R-04: an expense category for an income entry (and the other way round).
        assertNull(MagicRuleEngine.apply("Swiggy", "", rules, live, "INCOME").categoryId)
        // The label still applies, and the unchecked overload is unchanged.
        val match = MagicRuleEngine.apply("Swiggy", "", rules, live.drop(1), "EXPENSE")
        assertTrue(match.matched)
        assertEquals("food", match.label)
        assertEquals(DINING, MagicRuleEngine.apply("Swiggy", "", rules).categoryId)
    }

    // ---- DL-02 ----------------------------------------------------------------------------------------------

    @Test
    fun dl02_accountEditsNeverWriteBackAStaleBalance() = runTest {
        db.accountDao().upsert(account(BANK, 100_000L))
        val stale = db.accountDao().getById(BANK)!!
        // Auto-pay / a captured payment commits between the screen's read and its write.
        db.recordTransactionAtomic(expense("t1", BANK, 30_000L))
        val saved = db.updateAccountAtomic(BANK, nowMs = t0 + 5) { stale.copy(name = "Renamed", creditLimitMinor = 9_000L) }!!
        assertEquals("Renamed", saved.name)
        assertEquals(70_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        assertEquals(70_000L, saved.balanceMinor)
        assertTrue(db.accountDao().getById(BANK)!!.pendingSync)
        // A removed account is left alone.
        db.accountDao().upsert(account("gone").copy(deletedAtEpochMs = 1L))
        assertNull(db.updateAccountAtomic("gone") { it.copy(name = "x") })
    }

    @Test
    fun dl02_goalAndBillEditsKeepWhatOtherWritersJustDerived() = runTest {
        db.accountDao().upsert(account(BANK))
        db.savingsGoalDao().upsert(
            SavingsGoalEntity("g1", "Trip", 100_000L, 0L, "INR", createdAtEpochMs = t0, updatedAtEpochMs = t0, unlinkedSavedMinor = 0L)
        )
        val stale = db.savingsGoalDao().getById("g1")!!
        assertEquals(LedgerDatabase.GoalContributionStatus.ADDED, db.contributeToGoalAtomic("g1", 25_000L, BANK, true, t0 + 1))
        val paused = db.updateSavingsGoalFieldsAtomic("g1", t0 + 2) { stale.copy(status = "PAUSED") }!!
        assertEquals("PAUSED", paused.status)
        assertEquals(25_000L, db.savingsGoalDao().getById("g1")!!.savedAmountMinor)

        db.plannedPaymentDao().upsert(bill("p1", t0 + day))
        val before = db.plannedPaymentDao().getById("p1")!!
        db.skipPlannedPaymentAtomic("p1", t0 + 1)
        db.updatePlannedPaymentAtomic("p1", t0 + 2) { it.copy(autoPay = true) }
        val now = db.plannedPaymentDao().getById("p1")!!
        assertTrue(now.autoPay)
        assertTrue(now.nextDueAtEpochMs > before.nextDueAtEpochMs)
    }

    // ---- DL-04 / DL-21 --------------------------------------------------------------------------------------

    private suspend fun debtOf(remaining: Long) {
        db.debtDao().upsert(
            DebtEntity(
                id = "d1", personName = "Ravi", direction = "LENT", totalAmountMinor = 10_000L, remainingAmountMinor = remaining,
                currency = "INR", accountId = BANK, createdAtEpochMs = t0, updatedAtEpochMs = t0, unlinkedPaidMinor = 10_000L - remaining,
            )
        )
    }

    @Test
    fun dl04_repaymentToARemovedAccountRefusesAndChangesNothing() = runTest {
        db.accountDao().upsert(account(BANK).copy(deletedAtEpochMs = 1L))
        debtOf(10_000L)
        val outcome = db.repayDebtAtomic("d1", 4_000L, null, recordTransaction = true, nowMs = t0 + 1)
        assertEquals(LedgerDatabase.RepaymentStatus.NO_ACTIVE_ACCOUNT, outcome.status)
        assertFalse(db.recordDebtRepaymentAtomic("d1", 4_000L, "missing", true, t0 + 2))
        assertEquals(10_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
        assertTrue(db.transactionDao().getAllActive().isEmpty())
        // A repayment that was never meant to touch an account still works.
        assertTrue(db.recordDebtRepaymentAtomic("d1", 4_000L, null, recordTransaction = false, nowMs = t0 + 3))
        assertEquals(6_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
    }

    @Test
    fun dl04_goalContributionFromARemovedAccountRefusesAndChangesNothing() = runTest {
        db.accountDao().upsert(account(BANK).copy(deletedAtEpochMs = 1L))
        db.savingsGoalDao().upsert(
            SavingsGoalEntity("g1", "Trip", 100_000L, 0L, "INR", linkedAccountId = BANK, createdAtEpochMs = t0, updatedAtEpochMs = t0, unlinkedSavedMinor = 0L)
        )
        assertEquals(LedgerDatabase.GoalContributionStatus.NO_ACTIVE_ACCOUNT, db.contributeToGoalAtomic("g1", 5_000L, null, true, t0 + 1))
        assertFalse(db.addGoalContributionAtomic("g1", 5_000L, null, true, t0 + 2))
        assertEquals(0L, db.savingsGoalDao().getById("g1")!!.savedAmountMinor)
        assertTrue(db.transactionDao().getAllActive().isEmpty())
        assertEquals(LedgerDatabase.GoalContributionStatus.ADDED, db.contributeToGoalAtomic("g1", 5_000L, null, false, t0 + 3))
        assertEquals(5_000L, db.savingsGoalDao().getById("g1")!!.savedAmountMinor)
    }

    @Test
    fun dl21_aRepaymentLargerThanWhatIsOwedSaysSo() = runTest {
        db.accountDao().upsert(account(BANK))
        debtOf(3_000L)
        val outcome = db.repayDebtAtomic("d1", 5_000L, BANK, true, t0 + 1)
        assertEquals(LedgerDatabase.RepaymentStatus.RECORDED, outcome.status)
        assertEquals(3_000L, outcome.appliedMinor)
        assertEquals(5_000L, outcome.requestedMinor)
        assertTrue(outcome.cappedToRemaining)
        assertEquals(103_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        assertFalse(db.repayDebtAtomic("d1", 100L, BANK, true, t0 + 2).cappedToRemaining)
    }

    // ---- DL-05 / DL-14 --------------------------------------------------------------------------------------

    @Test
    fun dl05_linkedRecordsWithoutTheirDebtOrGoalAreJustOrdinaryMoney() = runTest {
        // What a second phone holds: the synced movements, but not the (device-only) debt or goal.
        db.accountDao().upsert(account(BANK))
        db.recordTransactionAtomic(
            expense("t-lent", BANK, 4_000L).copy(linkType = TransactionEntity.LINK_DEBT_OPEN, linkId = "debt-on-phone-a")
        )
        db.recordTransactionAtomic(
            expense("t-goal", BANK, 1_000L).copy(linkType = TransactionEntity.LINK_GOAL, linkId = "goal-on-phone-a")
        )
        db.refreshLinkedRecords()
        db.softDeleteTransactionAtomic("t-lent", t0 + 1)
        assertEquals(99_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        assertTrue(db.debtDao().getAllActive().isEmpty())
        assertTrue(db.savingsGoalDao().getAllActive().isEmpty())
    }

    @Test
    fun dl14_changingTheCurrencyOfARepaymentDoesNotLetTheDebtDriftWithRates() = runTest {
        db.accountDao().upsert(account(BANK))
        debtOf(10_000L)
        db.repayDebtAtomic("d1", 4_000L, BANK, true, t0 + 1)
        val repayment = db.transactionDao().getAllActive().single { it.linkType == TransactionEntity.LINK_DEBT_REPAYMENT }
        assertEquals(6_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)

        // The user re-labels the record as USD (same number): the debt must not suddenly owe less or more.
        assertTrue(
            db.confirmOrUpdateTransactionAtomic(
                txId = repayment.id, txType = repayment.txType, magnitudeMinor = 4_000L, currency = "USD", accountId = BANK,
                transferAccountId = null, categoryId = null, categoryIdsCsv = "", spendingPurpose = "",
                merchant = repayment.merchant, note = repayment.note, labelsCsv = "", markConfirmed = false,
                baseCurrency = "INR", nowMs = t0 + 2,
            )
        )
        val before = db.debtDao().getById("d1")!!.remainingAmountMinor
        assertEquals(6_000L, before)
        FxConverter.updateRatesFromUsdBase(mapOf("INR" to 120.0), "test")
        try {
            db.refreshLinkedRecords()
            assertEquals(6_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
        } finally {
            FxConverter.resetToBaselineForTests()
        }
    }

    // ---- DL-06 / DL-20 --------------------------------------------------------------------------------------

    @Test
    fun dl06_aCurrencyWithoutARateIsNeverMadeUpAsOneUsd() {
        assertEquals(12_345L, FxConverter.convertMinor(12_345L, "ZZZ", "INR"))
        assertEquals(12_345L, FxConverter.convertMinor(12_345L, "INR", "ZZZ"))
        assertEquals(12_345L, FxConverter.convertMinor(12_345L, "ZZZ", "ZZZ"))
        assertTrue(FxConverter.convertMinor(100L, "USD", "INR") > 100L)
    }

    @Test
    fun dl20_threeDecimalInputAndExpressionsRoundHalfUpInDecimal() {
        assertEquals(833L, CalculatorEngine.evaluateToMinor("8.325", "USD"))
        assertEquals(30L, CalculatorEngine.evaluateToMinor("0.1+0.2", "USD"))
        assertEquals(1_005L, CalculatorEngine.evaluateToMinor("10.05", "USD"))
        assertEquals(1_250L, CalculatorEngine.evaluateToMinor("12.5", "USD"))
        assertEquals(1_250L, CalculatorEngine.evaluateToMinor("1250", "JPY"))
        assertEquals(1_251L, CalculatorEngine.evaluateToMinor("1250.5", "JPY"))
        assertNull(CalculatorEngine.evaluateToMinor("", "USD"))
    }

    // ---- DL-09 ----------------------------------------------------------------------------------------------

    @Test
    fun dl09_pendingUploadCountIncludesDeletedRowsAndOtherTables() = runTest {
        db.accountDao().upsert(account(BANK))
        db.recordTransactionAtomic(expense("t1", BANK, 100))
        db.recordTransactionAtomic(expense("t2", BANK, 100))
        db.transactionDao().markSynced(listOf("t1", "t2"))
        db.accountDao().markSynced(listOf(BANK))
        assertEquals(0, db.syncStatusDao().pendingUploadCount())

        // Delete both offline: the tombstones still have to reach the cloud.
        db.softDeleteTransactionAtomic("t1", t0 + 1)
        db.softDeleteTransactionAtomic("t2", t0 + 1)
        db.categoryDao().upsert(category(DINING))
        db.magicRuleDao().upsert(MagicRuleEntity("r", "x", null, "y", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        // The balance moved too (accounts are marked dirty by applyBalance).
        assertEquals(2 + 1 + 1 + 1, db.syncStatusDao().pendingUploadCount())
        // Waiting payments never upload, so they are not "pending sync".
        db.recordTransactionAtomic(expense("t3", BANK, 5).copy(reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW))
        assertEquals(5, db.syncStatusDao().pendingUploadCount())
    }

    // ---- DL-10 / DL-17 --------------------------------------------------------------------------------------

    private fun reminder(id: String, account: String?) = ReminderEntity(
        id = id, title = id, dueAtEpochMs = t0 + day, accountId = account, createdAtEpochMs = t0, updatedAtEpochMs = t0,
    )

    @Test
    fun dl10_reminderFollowsAMergedAccountAndLosesAClearedOne() = runTest {
        db.accountDao().upsert(account(BANK))
        db.accountDao().upsert(account(CASH))
        db.reminderDao().upsert(reminder("r1", BANK))
        assertTrue(db.deleteAccountAtomic(BANK, CASH, t0 + 1))
        assertEquals(CASH, db.reminderDao().getById("r1")!!.accountId)

        db.clearSelectedDataAtomic(setOf(ClearDataSection.ACCOUNTS), nowMs = t0 + 2, keepDeletionMarkers = true)
        assertNull(db.reminderDao().getById("r1")!!.accountId)
        assertEquals("r1", db.reminderDao().getAllActive().single().title)
    }

    @Test
    fun dl17_clearingReminderDatesLeavesOtherNudgesAlone() = runTest {
        db.reminderDao().upsert(reminder("r1", null))
        db.nudgeLogDao().add(NudgeLogEntity("due:REMINDER:r1:2026-01-01:DUE_TODAY", t0))
        db.nudgeLogDao().add(NudgeLogEntity("backup_failed:20000", t0))
        db.nudgeLogDao().add(NudgeLogEntity("due:PLANNED:p1:2026-01-01:DUE_TODAY", t0))
        db.clearSelectedDataAtomic(setOf(ClearDataSection.REMINDERS), nowMs = t0 + 1)
        assertTrue(db.reminderDao().getAllActive().isEmpty())
        assertEquals(setOf("backup_failed:20000", "due:PLANNED:p1:2026-01-01:DUE_TODAY"), db.nudgeLogDao().allKeys().toSet())
    }

    // ---- DL-12 / DL-13 / P1 ---------------------------------------------------------------------------------

    @Test
    fun dl12_payNowIsDatedLikeAnAutoPaidOccurrenceAndTellsWhenItWasAlreadyThere() = runTest {
        db.accountDao().upsert(account(BANK))
        val due = t0 - 3 * day
        db.plannedPaymentDao().upsert(bill("p1", due))
        assertEquals(LedgerDatabase.PlannedPayResult.RECORDED, db.payPlannedAtomic("p1", null, nowMs = t0))
        assertEquals(due, db.transactionDao().getAllActive().single().occurredAtEpochMs)

        // Paid early: dated now, never in the future.
        db.plannedPaymentDao().upsert(bill("p2", t0 + 10 * day, amount = 2_000L))
        db.payPlannedAtomic("p2", null, nowMs = t0)
        assertEquals(t0, db.transactionDao().getAllActive().first { it.amountMinor == -2_000L }.occurredAtEpochMs)

        // Another phone posted this very occurrence already.
        db.plannedPaymentDao().upsert(bill("p3", due, amount = 3_000L).copy(autoPay = true))
        db.processDueAutoPayPlannedPayments(t0)
        val moved = db.plannedPaymentDao().getById("p3")!!
        db.plannedPaymentDao().upsert(moved.copy(nextDueAtEpochMs = due))
        assertEquals(LedgerDatabase.PlannedPayResult.ALREADY_RECORDED, db.payPlannedAtomic("p3", null, nowMs = t0 + 1))
        assertEquals(1, db.transactionDao().getAllActive().count { it.amountMinor == -3_000L })
    }

    @Test
    fun p1_aSecondTapOnRecordOrSkipDoesNotActOnTheFollowingMonth() = runTest {
        db.accountDao().upsert(account(BANK))
        val due = t0 - day
        db.plannedPaymentDao().upsert(bill("p1", due))

        assertEquals(LedgerDatabase.PlannedPayResult.RECORDED, db.payPlannedAtomic("p1", null, expectedDueAtEpochMs = due, nowMs = t0))
        val movedOn = db.plannedPaymentDao().getById("p1")!!.nextDueAtEpochMs
        // The second tap still carries the due date the first one was shown.
        assertEquals(LedgerDatabase.PlannedPayResult.STALE, db.payPlannedAtomic("p1", null, expectedDueAtEpochMs = due, nowMs = t0 + 1))
        assertEquals(1, db.transactionDao().getAllActive().size)
        assertEquals(99_000L, db.accountDao().getById(BANK)!!.balanceMinor)

        assertTrue(db.skipPlannedPaymentAtomic("p1", t0 + 2, expectedDueAtEpochMs = movedOn))
        val skippedTo = db.plannedPaymentDao().getById("p1")!!.nextDueAtEpochMs
        assertFalse(db.skipPlannedPaymentAtomic("p1", t0 + 3, expectedDueAtEpochMs = movedOn))
        assertEquals(skippedTo, db.plannedPaymentDao().getById("p1")!!.nextDueAtEpochMs)
    }

    @Test
    fun dl13_aBillAdvancedInAnotherTimeZoneIsNotPostedTwice() = runTest {
        db.accountDao().upsert(account(BANK))
        val due = t0 - day
        db.plannedPaymentDao().upsert(bill("p1", due).copy(autoPay = true))
        // The other phone (a different zone) posted "this" occurrence under an id built from its own due instant.
        db.recordTransactionAtomic(
            TransactionEntity(
                id = "other-phones-occurrence", accountId = BANK, txType = "EXPENSE", amountMinor = -1_000L, currency = "INR",
                merchant = "Rent", sourceTag = "PLANNED", occurredAtEpochMs = due + 5 * 3_600_000L,
                createdAtEpochMs = t0, updatedAtEpochMs = t0,
            )
        )
        assertEquals(0, db.processDueAutoPayPlannedPayments(t0))
        assertEquals(1, db.transactionDao().getAllActive().size)
    }

    @Test
    fun p1_actionGuardDropsASecondCallWhileTheFirstRunsAndDuringCooldown() = runTest {
        var clock = 0L
        val guard = ActionGuard { clock }
        val gate = CompletableDeferred<Unit>()
        val runs = AtomicInteger()
        val first = async(Dispatchers.Unconfined) { guard.runOnce("k") { runs.incrementAndGet(); gate.await() } }
        // Second tap while the first is still running.
        assertNull(guard.runOnce("k") { runs.incrementAndGet() })
        gate.complete(Unit)
        first.await()
        assertEquals(1, runs.get())
        // Independent keys do not block each other.
        assertNotNull(guard.runOnce("other") { 1 })

        // A guard with a cooldown also drops a tap that lands just after a fast action finished.
        assertNotNull(guard.runOnce("bill", cooldownMs = 800L) { runs.incrementAndGet() })
        clock = 300L
        assertNull(guard.runOnce("bill", cooldownMs = 800L) { runs.incrementAndGet() })
        clock = 900L
        assertNotNull(guard.runOnce("bill", cooldownMs = 800L) { runs.incrementAndGet() })
        assertEquals(3, runs.get())
    }

    // ---- DL-03 ----------------------------------------------------------------------------------------------

    @Test
    fun dl03_aFailingWriteIsReportedInsteadOfCrashingTheScope() = runTest {
        val reported = CompletableDeferred<Throwable>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).withUiErrorHandler { reported.complete(it) }
        scope.launch { throw IllegalStateException("disk full") }
        assertEquals("disk full", reported.await().message)
        // The scope is still alive for the next action.
        val ran = CompletableDeferred<Boolean>()
        scope.launch { ran.complete(true) }
        assertTrue(ran.await())
        // Cancellation is how coroutines end normally and is never an "error".
        val cancelled = AtomicInteger()
        val job: Job = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).withUiErrorHandler { cancelled.incrementAndGet() }
            .launch { kotlinx.coroutines.awaitCancellation() }
        job.cancel()
        assertEquals(0, cancelled.get())
    }

    // ---- DL-15 / DL-11 / DL-18 ------------------------------------------------------------------------------

    @Test
    fun dl15_entryAndRecurringBillAreSavedTogether_checklistDeleteTakesItsItems() = runTest {
        db.accountDao().upsert(account(BANK))
        db.recordTransactionWithBillAtomic(expense("t1", BANK, 1_000L), bill("p1", t0 + 30 * day))
        assertEquals(1, db.transactionDao().getAllActive().size)
        assertNotNull(db.plannedPaymentDao().getById("p1"))
        db.recordTransactionWithBillAtomic(expense("t2", BANK, 1_000L), null)
        assertEquals(2, db.transactionDao().getAllActive().size)

        db.shoppingListDao().upsert(ShoppingListEntity("l1", "Weekly", null, t0, t0))
        db.shoppingItemDao().upsertAll(listOf("i1", "i2").map { ShoppingItemEntity(it, "l1", it, createdAtEpochMs = t0, updatedAtEpochMs = t0) })
        assertTrue(db.deleteShoppingListAtomic("l1", t0 + 1))
        assertTrue(db.shoppingItemDao().getAllActive().isEmpty())
        assertTrue(db.shoppingListDao().getAllActive().isEmpty())
        assertFalse(db.deleteShoppingListAtomic("missing", t0 + 1))
    }

    @Test
    fun dl11_deletingADebtKeepsItsMoneyMovementsAsRecords() = runTest {
        db.accountDao().upsert(account(BANK))
        debtOf(10_000L)
        db.repayDebtAtomic("d1", 4_000L, BANK, true, t0 + 1)
        assertTrue(db.softDeleteDebtAtomic("d1", t0 + 2))
        assertFalse(db.softDeleteDebtAtomic("d1", t0 + 3))
        assertEquals(1, db.transactionDao().getAllActive().size)
        assertEquals(104_000L, db.accountDao().getById(BANK)!!.balanceMinor)
    }

    @Test
    fun dl18_theLastAccountIsRecognisedSoItCanBeProtected() = runTest {
        db.accountDao().upsert(account(BANK))
        assertTrue(db.isOnlyActiveAccount(BANK))
        db.accountDao().upsert(account(CASH))
        assertFalse(db.isOnlyActiveAccount(BANK))
        db.accountDao().upsert(account(CASH).copy(deletedAtEpochMs = 1L))
        assertTrue(db.isOnlyActiveAccount(BANK))
    }
}
