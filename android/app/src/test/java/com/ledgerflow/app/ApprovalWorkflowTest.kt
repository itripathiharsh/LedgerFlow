package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.TransactionEntry
import com.ledgerflow.app.data.local.recordEnteredTransaction
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.NetWorth
import com.ledgerflow.app.domain.StatsScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Universal approval: whatever the source (a typed entry, a detected alert, pasted text), money waits in
 * Pending Review and reaches the ledger only when the user approves it, exactly once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApprovalWorkflowTest {
    private lateinit var context: Context
    private lateinit var db: LedgerDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun seed(): Pair<AccountEntity, AccountEntity> {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val bank = AccountEntity("a_bank", "Bank", "HDFC", "SAVINGS", "INR", 1_000_000L, "", 0L, "MANUAL", "OK", null, 1L, 1L)
        val cash = AccountEntity("a_cash", "Wallet", "", "CASH", "INR", 20_000L, "", 0L, "MANUAL", "OK", null, 1L, 1L)
        db.accountDao().upsert(bank)
        db.accountDao().upsert(cash)
        return bank to cash
    }

    private suspend fun balance(id: String) = db.accountDao().getById(id)!!.balanceMinor

    private suspend fun enter(
        type: String = "EXPENSE",
        amount: String = "500",
        account: String = "a_bank",
        transfer: String? = null,
        merchant: String = "Cafe",
    ): TransactionEntity = db.recordEnteredTransaction(
        TransactionEntry(type, amount, "INR", account, transferAccountId = transfer, merchant = merchant, occurredAtEpochMs = 2_000_000L),
        baseCurrency = "INR",
    )!!

    private suspend fun approve(tx: TransactionEntity, magnitude: Long = kotlin.math.abs(tx.amountMinor), merchant: String = tx.merchant) =
        db.confirmOrUpdateTransactionAtomic(
            tx.id, tx.txType, magnitude, "INR", tx.accountId, tx.transferAccountId, tx.categoryId,
            tx.categoryIdsCsv, "", merchant, tx.note, tx.labelsCsv, true, "INR",
        )

    // ---- a typed entry is held ----

    @Test
    fun aTypedEntryWaitsInPendingReviewAndMovesNoBalance() = runTest {
        seed()
        val tx = enter()
        assertEquals(TransactionEntity.STATUS_PENDING_REVIEW, tx.reviewStatus)
        assertTrue(tx.isCapturedAwaitingReview())
        assertEquals(1_000_000L, balance("a_bank"))
        assertEquals(listOf(tx.id), db.transactionDao().observePendingReview().first().map { it.id })
    }

    @Test
    fun aHeldEntryIsInvisibleToNetWorthSpendingAndBudgets() = runTest {
        val (bank, _) = seed()
        val tx = enter(amount = "500")
        val accounts = db.accountDao().getAllActive()
        assertEquals(NetWorth.minor(listOf(bank, db.accountDao().getById("a_cash")!!), "INR"), NetWorth.minor(accounts, "INR"))
        val all = db.transactionDao().getAllActive()
        val dash = AnalyticsCalculator.computeDashboard(accounts, StatsScope.transactions(all, accounts), "INR", 0L)
        assertEquals(0L, dash.outflowMinor)
        assertEquals(0L, dash.inflowMinor)
        val budget = BudgetEntity(
            id = "b1", categoryId = tx.categoryId, name = "Food", limitMinor = 100_000L, currency = "INR",
            period = "MONTHLY", createdAtEpochMs = 1L, updatedAtEpochMs = 1L,
        )
        val progress = AnalyticsCalculator.computeBudgets(listOf(budget), all, "INR", 0L, 0.5f)
        assertEquals(0L, progress.single().spentMinor)
    }

    @Test
    fun approvingPostsExactlyOnceAndRepeatingChangesNothing() = runTest {
        seed()
        val tx = enter(amount = "500")
        assertTrue(approve(tx))
        assertEquals(950_000L, balance("a_bank"))
        approve(tx)
        approve(tx)
        assertEquals(950_000L, balance("a_bank"))
        assertEquals(1, db.transactionDao().getAllActive().size)
        assertTrue(db.transactionDao().observePendingReview().first().isEmpty())
        // Once approved it counts everywhere.
        val accounts = db.accountDao().getAllActive()
        val dash = AnalyticsCalculator.computeDashboard(accounts, StatsScope.transactions(db.transactionDao().getAllActive(), accounts), "INR", 0L)
        assertEquals(50_000L, dash.outflowMinor)
    }

    @Test
    fun editingBeforeApprovalPostsTheEditedAmountOnce() = runTest {
        seed()
        val tx = enter(amount = "500")
        approve(tx, magnitude = 30_000L, merchant = "Cafe Coffee Day")
        assertEquals(970_000L, balance("a_bank"))
        val row = db.transactionDao().getAllActive().single()
        assertEquals("Cafe Coffee Day", row.merchant)
        assertEquals(TransactionEntity.STATUS_CONFIRMED, row.reviewStatus)
    }

    @Test
    fun rejectingAHeldEntryChangesNoBalanceAndRemovesIt() = runTest {
        seed()
        val tx = enter(type = "INCOME", amount = "2000")
        db.softDeleteTransactionAtomic(tx.id)
        assertEquals(1_000_000L, balance("a_bank"))
        assertTrue(db.transactionDao().getAllActive().isEmpty())
        assertTrue(db.transactionDao().observePendingReview().first().isEmpty())
    }

    @Test
    fun incomeIsHeldTooAndAddsMoneyOnlyOnApproval() = runTest {
        seed()
        val tx = enter(type = "INCOME", amount = "2000")
        assertEquals(1_000_000L, balance("a_bank"))
        approve(tx)
        assertEquals(1_200_000L, balance("a_bank"))
    }

    @Test
    fun aHeldTransferMovesNeitherAccountUntilApproved() = runTest {
        seed()
        val tx = enter(type = "TRANSFER", amount = "1000", transfer = "a_cash")
        assertEquals(1_000_000L, balance("a_bank"))
        assertEquals(20_000L, balance("a_cash"))
        assertTrue(approve(tx))
        assertEquals(900_000L, balance("a_bank"))
        assertEquals(120_000L, balance("a_cash"))
        approve(tx)
        assertEquals(900_000L, balance("a_bank"))
        assertEquals(120_000L, balance("a_cash"))
    }

    @Test
    fun twoTypedEntriesAreTwoRecordsNotDuplicates() = runTest {
        seed()
        enter(amount = "100")
        enter(amount = "100")
        assertEquals(2, db.transactionDao().observePendingReview().first().size)
    }

    @Test
    fun aHeldEntryKeepsItsSourceForAudit() = runTest {
        seed()
        val typed = enter()
        assertEquals(TransactionEntity.ORIGIN_MANUAL, typed.pendingOrigin())
        assertTrue(typed.notificationFingerprint.startsWith(TransactionEntity.MANUAL_HOLD_PREFIX))
        assertEquals(typed.amountMinor, typed.originalParsedAmountMinor)
        val pasted = typed.copy(id = "p", notificationFingerprint = "abc", paymentAppName = "Smart Paste")
        val detected = typed.copy(id = "d", notificationFingerprint = "abc", paymentAppName = "Google Pay")
        assertEquals(TransactionEntity.ORIGIN_SMART_PASTE, pasted.pendingOrigin())
        assertEquals(TransactionEntity.ORIGIN_NOTIFICATION, detected.pendingOrigin())
        // After approval the original source and amount are still on the record.
        approve(typed)
        val approved = db.transactionDao().getAllActive().single()
        assertEquals(typed.notificationFingerprint, approved.notificationFingerprint)
        assertEquals(typed.amountMinor, approved.originalParsedAmountMinor)
    }

    @Test
    fun aHeldEntrySurvivesRestartAndStillMovesNothing() = runTest {
        val file = File(context.cacheDir, "approval-restart.db").also { it.delete() }
        var disk = Room.databaseBuilder(context, LedgerDatabase::class.java, file.absolutePath).allowMainThreadQueries().build()
        SeedData.ensureMinimalSetup(disk, defaultCurrency = "INR", nowMs = 1_000L)
        disk.accountDao().upsert(AccountEntity("a_bank", "Bank", "HDFC", "SAVINGS", "INR", 1_000_000L, "", 0L, "MANUAL", "OK", null, 1L, 1L))
        val tx = disk.recordEnteredTransaction(TransactionEntry("EXPENSE", "250", "INR", "a_bank", merchant = "Rent"), "INR")!!
        disk.close()
        disk = Room.databaseBuilder(context, LedgerDatabase::class.java, file.absolutePath).allowMainThreadQueries().build()
        val pending = disk.transactionDao().observePendingReview().first().single()
        assertEquals(tx.id, pending.id)
        assertEquals(1_000_000L, disk.accountDao().getById("a_bank")!!.balanceMinor)
        disk.close()
        file.delete()
    }

    @Test
    fun anExplicitImmediateEntryStillPostsRightAway() = runTest {
        seed()
        val tx = db.recordEnteredTransaction(
            TransactionEntry("EXPENSE", "100", "INR", "a_bank", merchant = "Direct", holdForApproval = false), "INR",
        )!!
        assertEquals(TransactionEntity.STATUS_CONFIRMED, tx.reviewStatus)
        assertEquals(990_000L, balance("a_bank"))
        assertNotNull(db.transactionDao().getAllActive().single())
    }
}
