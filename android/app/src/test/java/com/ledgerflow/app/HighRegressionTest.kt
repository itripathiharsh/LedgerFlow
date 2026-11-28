package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.domain.CsvSafety
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.PickerDates
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.Key
import java.security.Security
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HighRegressionTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private val databases = mutableListOf<LedgerDatabase>()

    companion object {
        private val keys = ConcurrentHashMap<String, Key>()

        @JvmStatic @BeforeClass
        fun installKeyStore() {
            if (Security.getProvider("AndroidKeyStore") == null) {
                Security.insertProviderAt(RobolectricAndroidKeyStoreProvider(keys), 1)
            }
        }

        @JvmStatic @AfterClass
        fun removeKeyStore() = Security.removeProvider("AndroidKeyStore")

        private const val BANK = "aaaaaaaa-0000-4000-8000-00000000000a"
        private const val CASH = "aaaaaaaa-0000-4000-8000-00000000000b"
        private const val T0 = 1_700_000_000_000L
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
        FxConverter.resetToBaselineForTests()
        context = ApplicationProvider.getApplicationContext()
        vault = VaultStore(context)
    }

    @After
    fun tearDown() {
        databases.forEach { it.close() }
        VaultStore.clearCacheForTests()
    }

    private fun account(id: String, name: String, balance: Long, currency: String = "INR") =
        AccountEntity(id, name, accountType = "CHECKING", currency = currency, balanceMinor = balance, createdAtEpochMs = T0, updatedAtEpochMs = T0)

    private fun tx(id: String, type: String, amount: Long, from: String = BANK, to: String? = null) = TransactionEntity(
        id = id, accountId = from, transferAccountId = to, txType = type,
        amountMinor = if (type == "EXPENSE") -amount else amount, currency = "INR", merchant = "m-$id",
        occurredAtEpochMs = T0 + 1_000L, createdAtEpochMs = T0, updatedAtEpochMs = T0,
    )

    private suspend fun database(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = T0)
        db.accountDao().upsertAll(listOf(account(BANK, "Bank", 100_000L), account(CASH, "Pocket", 5_000L)))
        return db
    }

    private suspend fun LedgerDatabase.balance(id: String) = accountDao().getById(id)!!.balanceMinor

    @Test
    fun movingARemovedAccountKeepsTheMoneyAndRecords() = runTest {
        val db = database()
        db.recordTransactionAtomic(tx("11111111-0000-4000-8000-000000000001", "EXPENSE", 10_000L))
        db.recordTransactionAtomic(tx("11111111-0000-4000-8000-000000000002", "TRANSFER", 3_000L, BANK, CASH))
        db.plannedPaymentDao().upsert(
            PlannedPaymentEntity("p", BANK, null, "Rent", 500L, "INR", "EXPENSE", "MONTHLY", T0, true, createdAtEpochMs = T0, updatedAtEpochMs = T0)
        )
        val impact = db.inspectAccountDeletionImpact(BANK)!!
        assertEquals(2, impact.transactionCount)
        assertEquals(1, impact.plannedCount)

        assertTrue(db.deleteAccountAtomic(BANK, CASH, T0 + 5_000L))

        assertEquals(87_000L + 8_000L, db.balance(CASH))
        assertEquals(listOf(CASH), db.transactionDao().getAllActive().map { it.accountId })
        assertEquals(CASH, db.plannedPaymentDao().getById("p")!!.accountId)
        db.recomputeBalances()
        assertEquals(95_000L, db.balance(CASH))
    }

    @Test
    fun keepingHistoryPausesBillsAndLeavesRecordsEditable() = runTest {
        val db = database()
        val id = "11111111-0000-4000-8000-000000000001"
        db.recordTransactionAtomic(tx(id, "EXPENSE", 10_000L))
        db.plannedPaymentDao().upsert(
            PlannedPaymentEntity("p", BANK, null, "Rent", 500L, "INR", "EXPENSE", "MONTHLY", T0, true, createdAtEpochMs = T0, updatedAtEpochMs = T0)
        )
        assertTrue(db.deleteAccountAtomic(BANK, null, T0 + 5_000L))
        assertFalse(db.plannedPaymentDao().getById("p")!!.autoPay)
        assertTrue(
            db.confirmOrUpdateTransactionAtomic(
                txId = id, txType = "EXPENSE", magnitudeMinor = 12_000L, currency = "INR", accountId = BANK,
                transferAccountId = null, categoryId = SeedData.CAT_DINING, categoryIdsCsv = "", spendingPurpose = "",
                merchant = "m", note = "", labelsCsv = "", markConfirmed = true, baseCurrency = "INR",
                occurredAtEpochMs = T0 - 86_400_000L,
            )
        )
        assertEquals(T0 - 86_400_000L, db.transactionDao().getById(id)!!.occurredAtEpochMs)
        assertEquals(88_000L, db.balance(BANK))
        assertEquals(5_000L, db.balance(CASH))
    }

    @Test
    fun csvRoundTripKeepsTransfersStatusAndAddsNothingTwice() = runTest {
        val db = database()
        db.recordTransactionAtomic(tx("11111111-0000-4000-8000-000000000001", "TRANSFER", 3_000L, BANK, CASH))
        db.recordTransactionAtomic(
            tx("11111111-0000-4000-8000-000000000002", "EXPENSE", 700L).copy(
                merchant = "=HYPERLINK(\"x\")", reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW,
            )
        )
        val repo = LedgerSyncRepository(context, db, vault)
        val csv = repo.exportLedgerCsv()
        assertTrue(csv.contains("\"'=HYPERLINK"))
        assertEquals("=HYPERLINK(\"x\")", db.transactionDao().getById("11111111-0000-4000-8000-000000000002")!!.merchant)

        // Over the same data nothing changes.
        assertEquals(0, repo.importExternalDataOffline(csv.toByteArray()).importedTransactions)
        assertEquals(97_000L - 700L, db.balance(BANK))
        assertEquals(8_000L, db.balance(CASH))

        // After deleting both, the file brings them back as they were.
        db.softDeleteTransactionAtomic("11111111-0000-4000-8000-000000000001")
        db.softDeleteTransactionAtomic("11111111-0000-4000-8000-000000000002")
        assertEquals(2, repo.importExternalDataOffline(csv.toByteArray()).importedTransactions)
        assertEquals(97_000L - 700L, db.balance(BANK))
        assertEquals(8_000L, db.balance(CASH))
        val restored = db.transactionDao().getAllActive().associateBy { it.txType }
        assertEquals(CASH, restored.getValue("TRANSFER").transferAccountId)
        assertEquals(TransactionEntity.STATUS_PENDING_REVIEW, restored.getValue("EXPENSE").reviewStatus)
        assertEquals("=HYPERLINK(\"x\")", restored.getValue("EXPENSE").merchant)
    }

    @Test
    fun aFileWithoutIdsIsNotImportedTwice() = runTest {
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        val csv = "Date,Merchant,Amount\n2026-11-20,Tea,-20\n2026-11-20,Tea,-20".toByteArray()
        assertEquals(2, repo.importExternalDataOffline(csv, BANK, "INR").importedTransactions)
        assertEquals(0, repo.importExternalDataOffline(csv, BANK, "INR").importedTransactions)
        assertEquals(96_000L, db.balance(BANK))
    }

    @Test
    fun restoringABackupReplacesDataOnlyAfterAgreement() = runTest {
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        db.recordTransactionAtomic(tx("11111111-0000-4000-8000-000000000001", "EXPENSE", 10_000L))
        val backup = repo.exportVaultJson().toByteArray()
        db.recordTransactionAtomic(tx("11111111-0000-4000-8000-000000000002", "EXPENSE", 4_000L))

        val asked = repo.importExternalDataOffline(backup)
        assertTrue(asked.needsReplaceConfirmation)
        assertEquals(86_000L, db.balance(BANK))

        repo.importExternalDataOffline(backup, replaceExisting = true)
        assertEquals(1, db.transactionDao().getAllActive().size)
        assertEquals(90_000L, db.balance(BANK))
        db.recomputeBalances()
        assertEquals(90_000L, db.balance(BANK))
        assertTrue(repo.latestDeviceBackup()!!.readText().contains("11111111-0000-4000-8000-000000000002"))
    }

    @Test
    fun editingARepaymentMovesTheDebtWithIt() = runTest {
        val db = database()
        db.createDebtAtomic(
            com.ledgerflow.app.data.local.DebtEntity("d", "Sam", "LENT", 1_000L, 1_000L, "INR", BANK, createdAtEpochMs = T0, updatedAtEpochMs = T0),
            createInitialTransaction = false,
        )
        db.recordDebtRepaymentAtomic("d", 1_000L, BANK, recordTransaction = true, nowMs = T0 + 10L)
        val repayment = db.transactionDao().getAllActive().single()
        assertTrue(
            db.confirmOrUpdateTransactionAtomic(
                txId = repayment.id, txType = "INCOME", magnitudeMinor = 400L, currency = "INR", accountId = BANK,
                transferAccountId = null, categoryId = SeedData.CAT_DINING, categoryIdsCsv = "", spendingPurpose = "",
                merchant = repayment.merchant, note = "", labelsCsv = "", markConfirmed = true, baseCurrency = "INR",
            )
        )
        val debt = db.debtDao().getById("d")!!
        assertEquals(600L, debt.remainingAmountMinor)
        assertEquals("ACTIVE", debt.status)
        assertEquals(100_400L, db.balance(BANK))
    }

    @Test
    fun pickedDatesKeepTheLocalDayAndTime() {
        val zone = TimeZone.getTimeZone("Asia/Kolkata")
        val original = Calendar.getInstance(zone).apply { clear(); set(2026, Calendar.NOVEMBER, 28, 0, 30) }.timeInMillis
        val picker = PickerDates.toPickerMillis(original, zone)
        assertEquals(original, PickerDates.applyDate(original, picker, zone))
        val earlier = PickerDates.applyDate(original, picker - 27L * 86_400_000L, zone)
        val check = Calendar.getInstance(zone).apply { timeInMillis = earlier }
        assertEquals(1, check.get(Calendar.DAY_OF_MONTH))
        assertEquals(30, check.get(Calendar.MINUTE))
    }

    @Test
    fun formulaEscapingIsReversible() {
        listOf("=1+1", "+91 999", "-5 refund", "@cmd", "plain", "'quoted", "").forEach {
            assertEquals(it, CsvSafety.unescape(CsvSafety.escape(it)))
        }
    }
}
