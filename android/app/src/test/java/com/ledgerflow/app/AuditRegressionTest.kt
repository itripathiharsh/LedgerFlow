package com.ledgerflow.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.ClearDataSection
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.data.sync.SyncOutcome
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.AnalyticsRangePreset
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.NotificationParser
import com.ledgerflow.app.domain.PlannedSchedule
import com.ledgerflow.app.domain.SpokenAmountParser
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.security.Key
import java.security.Security
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

/** One test per issue of the 2.1.0 audit, so none of them can come back unnoticed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuditRegressionTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private lateinit var cloud: FakeCloud
    private val databases = mutableListOf<LedgerDatabase>()
    private val day = 86_400_000L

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
        private const val OLD = "aaaaaaaa-0000-4000-8000-00000000000b"
        private const val REC = "aaaaaaaa-0000-4000-8000-000000000001"
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
        FxConverter.resetToBaselineForTests()
        context = ApplicationProvider.getApplicationContext()
        vault = VaultStore(context)
        cloud = FakeCloud()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork?.let { net ->
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowOf(cm).setNetworkCapabilities(net, caps)
        }
    }

    @After
    fun tearDown() {
        cloud.server.stop()
        databases.forEach { it.close() }
        FxConverter.resetToBaselineForTests()
        VaultStore.clearCacheForTests()
    }

    private suspend fun database(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_700_000_000_000L)
        return db
    }

    private fun repo(db: LedgerDatabase) = LedgerSyncRepository(context, db, vault)

    private fun account(id: String, name: String, balance: Long, at: Long) = AccountEntity(
        id, name, accountType = "CHECKING", currency = "INR", balanceMinor = balance,
        createdAtEpochMs = at, updatedAtEpochMs = at,
    )

    private fun expense(id: String, account: String, amount: Long, at: Long, merchant: String = "m") = TransactionEntity(
        id = id, accountId = account, txType = "EXPENSE", amountMinor = -amount, currency = "INR",
        merchant = merchant, occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
    )

    private fun bill(id: String, account: String?, amount: Long, due: Long, title: String = "Rent", auto: Boolean = true) =
        PlannedPaymentEntity(
            id = id, accountId = account, title = title, amountMinor = amount, currency = "INR",
            nextDueAtEpochMs = due, autoPay = auto, createdAtEpochMs = due, updatedAtEpochMs = due,
        )

    @Test
    fun p01_backupKeepsARemovedAccountThatStillHasHistory() = runTest {
        val now = System.currentTimeMillis()
        val a = database()
        a.accountDao().upsert(account(OLD, "Old bank", 100_000L, now - 10 * day))
        a.recordTransactionAtomic(expense(REC, OLD, 5_000L, now - day))
        a.deleteAccountAtomic(OLD, null)
        val json = repo(a).exportVaultJson()
        val b = database()
        repo(b).importExternalDataOffline(json.toByteArray(), defaultCurrency = "INR")
        val restoredAccount = b.accountDao().getById(OLD)
        val editable = b.confirmOrUpdateTransactionAtomic(
            txId = REC, txType = "EXPENSE", magnitudeMinor = 5_000L, currency = "INR", accountId = OLD,
            transferAccountId = null, categoryId = SeedData.starterCategories(0L).first().id, categoryIdsCsv = "",
            spendingPurpose = "", merchant = "m", note = "edited", labelsCsv = "", markConfirmed = true,
            baseCurrency = "INR",
        )
        assertTrue(
            "restored: account row=${restoredAccount != null}, record can be edited=$editable",
            restoredAccount != null && editable,
        )
    }

    @Test
    fun p02_netWorthHistoryIgnoresRecordsOfRemovedAccounts() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 100_000L, now - 20 * day))
        db.accountDao().upsert(account(OLD, "Old bank", 80_000L, now - 20 * day))
        db.recordTransactionAtomic(expense(REC, OLD, 50_000L, now - 2 * day))
        db.deleteAccountAtomic(OLD, null)
        val accounts = db.accountDao().getAllIncludingDeleted()
        val report = AnalyticsEngine.computeFullAnalytics(
            accounts, emptyList(), db.transactionDao().getAllActive(), emptyList(), emptyList(), "INR",
            AnalyticsEngine.buildDateRange(AnalyticsRangePreset.WEEKS_4, now), now,
        )
        assertEquals(
            "history before the removed account's record should equal what is counted today",
            report.balanceTrend.endBalanceMinor, report.balanceTrend.startBalanceMinor,
        )
    }

    @Test
    fun p03_commaDecimalAmountIsNotMultipliedByHundred() {
        for (comma in listOf(false, true)) {
            assertEquals("12.50", MoneyFormatter.sanitizeDecimalInput("12,50", "EUR", decimalComma = comma))
            assertEquals("1234.56", MoneyFormatter.sanitizeDecimalInput("1.234,56", "EUR", decimalComma = comma))
            assertEquals("1234.56", MoneyFormatter.sanitizeDecimalInput("1,234.56", "EUR", decimalComma = comma))
            assertEquals(1_250L, MoneyFormatter.parseDecimalToMinor("12,50", "EUR", decimalComma = comma))
        }
        // Typed one key at a time, as a text field delivers it.
        fun typed(keys: String, comma: Boolean) =
            keys.fold("") { shown, key -> MoneyFormatter.sanitizeDecimalInput(shown + key, "EUR", decimalComma = comma) }
        assertEquals("12.5", typed("12,5", true))
        assertEquals("1000", typed("1,000", false))
        assertEquals("100000", typed("1,00,000", false))
        assertEquals("12.50", typed("12.50", false))
        assertEquals("12.50", typed("12.50", true))
        assertEquals(100_000L, MoneyFormatter.parseDecimalToMinor("1,000", "EUR", decimalComma = false))
        assertEquals(10_000_000L, MoneyFormatter.parseDecimalToMinor("1,00,000", "INR", decimalComma = false))
        assertEquals("1250", MoneyFormatter.sanitizeDecimalInput("1,250", "JPY", decimalComma = false))
    }

    @Test
    fun p04_premiumSubscriptionIsNotADebtBill() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 100_000L, now - 20 * day))
        val report = AnalyticsEngine.computeFullAnalytics(
            db.accountDao().getAllActive(), db.categoryDao().getAllActive(), emptyList(),
            listOf(bill("p1", BANK, 19_900L, now + day, title = "Spotify Premium")), emptyList(), "INR",
            AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, now), now,
        )
        assertEquals(
            "listed as debt: ${report.creditAndDebt.recurringDebtItems.map { it.title }}",
            0L, report.creditAndDebt.monthlyDebtServiceMinor,
        )
    }

    @Test
    fun p05_monthlySpendIsNotTakenFromTwoDaysOfTheMonth() = runTest {
        val cal = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 2, 20, 0, 0) }
        val now = cal.timeInMillis
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 3_000_000L, now - 200 * day))
        fun report(rows: List<TransactionEntity>) = AnalyticsEngine.computeFullAnalytics(
            listOf(account(BANK, "Bank", 3_000_000L, now - 200 * day)), emptyList(), rows, emptyList(), emptyList(),
            "INR", AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, now), now,
        )
        val twoDays = report(listOf(expense("t1", BANK, 100_000L, now - day), expense("t2", BANK, 100_000L, now - 3_600_000L)))
        assertTrue("two days are not a month", !twoDays.financialHealth.averagesAvailable)
        assertEquals(null, twoDays.financialHealth.emergencyRunwayMonths)
        val steady = report((0..119).map { expense("d$it", BANK, 100_000L, now - it * day - 3_600_000L) })
        val monthly = steady.financialHealth.avgMonthlySpendMinor
        assertTrue("1000 a day shown as ${monthly / 100} a month", monthly in 2_900_000L..3_200_000L)
        assertEquals(1.0, steady.financialHealth.emergencyRunwayMonths!!.toDouble(), 0.1)
    }

    @Test
    fun p06_turningOnAutoPayDoesNotPostMonthsOfPastBills() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 10_000_000L, now - 400 * day))
        db.plannedPaymentDao().upsert(bill("p1", BANK, 1_000_000L, now - 175 * day))
        assertEquals(0, db.processDueAutoPayPlannedPayments(now))
        assertEquals(10_000_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        assertEquals(6, PlannedSchedule.waiting(db.plannedPaymentDao().getById("p1")!!, now).size)
        // The user's own choice records them all, once.
        assertEquals(6, db.recordWaitingPlannedAtomic("p1", now))
        assertEquals(0, db.recordWaitingPlannedAtomic("p1", now))
        assertEquals(4_000_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        assertTrue(db.plannedPaymentDao().getById("p1")!!.nextDueAtEpochMs > now)
    }

    @Test
    fun p06b_skippingWaitingBillsMovesNoMoney() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 10_000_000L, now - 400 * day))
        db.plannedPaymentDao().upsert(bill("p1", BANK, 1_000_000L, now - 175 * day))
        assertTrue(db.skipWaitingPlannedAtomic("p1", now))
        assertEquals(0, db.processDueAutoPayPlannedPayments(now))
        assertEquals(10_000_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        assertTrue(db.plannedPaymentDao().getById("p1")!!.nextDueAtEpochMs > now)
    }

    @Test
    fun p06c_aShortGapStillPostsByItselfAndAStalePhoneCannotUndoADeletion() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 10_000_000L, now - 400 * day))
        val due = now - 2 * day
        db.plannedPaymentDao().upsert(bill("p1", BANK, 1_000_000L, due))
        assertEquals(1, db.processDueAutoPayPlannedPayments(now))
        // Automatic writes must look older than anything a person does afterwards on another phone.
        assertEquals(due, db.transactionDao().getAllActive().single().updatedAtEpochMs)
        assertEquals(due + 1, db.plannedPaymentDao().getById("p1")!!.updatedAtEpochMs)
    }

    @Test
    fun p07_clearingAccountsStopsTheirBillsFromChargingTheNewWallet() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 10_000_000L, now - 40 * day))
        db.plannedPaymentDao().upsert(bill("p1", BANK, 1_000_000L, now - day))
        db.clearSelectedDataAtomic(setOf(ClearDataSection.ACCOUNTS), defaultCurrency = "INR")
        val posted = db.processDueAutoPayPlannedPayments(now)
        val wallet = db.accountDao().getAllActive().single()
        assertEquals("auto-pay posted $posted to ${wallet.name}", 0L, wallet.balanceMinor)
    }

    @Test
    fun p08_correctingARepaymentRestoresTheDebt() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 10_000_000L, now - 40 * day))
        db.createDebtAtomic(
            DebtEntity("d1", "Ravi", "LENT", 10_000L, 10_000L, "INR", BANK, createdAtEpochMs = now, updatedAtEpochMs = now),
            createInitialTransaction = false,
        )
        db.recordDebtRepaymentAtomic("d1", 6_000L, BANK, true)
        val repayment = db.transactionDao().getAllActive().single()
        suspend fun edit(amount: Long) = db.confirmOrUpdateTransactionAtomic(
            txId = repayment.id, txType = "INCOME", magnitudeMinor = amount, currency = "INR", accountId = BANK,
            transferAccountId = null, categoryId = SeedData.starterCategories(0L).first { it.kind == "INCOME" }.id,
            categoryIdsCsv = "", spendingPurpose = "", merchant = "r", note = "", labelsCsv = "",
            markConfirmed = true, baseCurrency = "INR",
        )
        edit(15_000L) // typo
        edit(6_000L) // corrected
        assertEquals("remaining after fixing a typo", 4_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
    }

    @Test
    fun p09_deletingARepaymentOnAnotherPhoneUpdatesTheDebt() = runTest {
        val now = System.currentTimeMillis()
        val a = database()
        val b = database()
        val state = HashMap<LedgerDatabase, Triple<String?, String?, String?>>()
        suspend fun sync(db: LedgerDatabase) {
            val (user, mark, cursor) = state[db] ?: Triple(null, null, null)
            vault.update {
                it.copy(userId = "user-a", accessToken = "t", lastCloudUserId = user, lastSyncWatermarkIso = mark, lastServerCursorIso = cursor)
            }
            val client = SupabaseSyncClient("http://127.0.0.1:${cloud.server.port}", "k", "")
            val outcome = LedgerSyncRepository(context, db, vault, client).syncNow()
            assertTrue("sync failed: $outcome", outcome is SyncOutcome.Success)
            vault.read().let { state[db] = Triple(it.lastCloudUserId, it.lastSyncWatermarkIso, it.lastServerCursorIso) }
        }
        a.accountDao().upsert(account(BANK, "Bank", 100_000L, now - 600_000))
        a.createDebtAtomic(
            DebtEntity("d1", "Ravi", "LENT", 10_000L, 10_000L, "INR", BANK, createdAtEpochMs = now - 500_000, updatedAtEpochMs = now - 500_000),
            createInitialTransaction = false,
        )
        a.recordDebtRepaymentAtomic("d1", 6_000L, BANK, true, nowMs = now - 400_000)
        sync(a)
        sync(b)
        val onB = b.transactionDao().getAllActive().single()
        b.softDeleteTransactionAtomic(onB.id, nowMs = now - 100_000)
        sync(b)
        sync(a)
        assertEquals("repayment gone on A", 0, a.transactionDao().getAllActive().size)
        assertEquals("debt still counts the deleted repayment", 10_000L, a.debtDao().getById("d1")!!.remainingAmountMinor)
    }

    @Test
    fun p10_aPromoLineDoesNotHideARealPayment() {
        val result = NotificationParser.inspectNotification(
            "Payment successful",
            "You paid ₹250 to Swiggy. Get up to ₹50 cashback on your next order",
            "INR",
        )
        assertEquals(NotificationParser.NotificationParseKind.PAYMENT, result.kind)
    }

    @Test
    fun p11_csvFromThisAppDoesNotDumpOtherAccountsIntoTheFirstOne() = runTest {
        val now = System.currentTimeMillis()
        val a = database()
        a.accountDao().upsert(account(BANK, "Travel card", 100_000L, now - 10 * day))
        a.recordTransactionAtomic(expense(REC, BANK, 5_000L, now - day))
        val csv = repo(a).exportLedgerCsv()
        val b = database()
        val outcome = repo(b).importExternalDataOffline(csv.toByteArray(), defaultCurrency = "INR")
        val byName = b.accountDao().getAllActive().associate { it.name to it.balanceMinor }
        assertEquals(outcome.message, mapOf("Cash Wallet" to 0L, "Travel card" to -5_000L), byName)
        // A second import adds neither records nor accounts.
        assertEquals(0, repo(b).importExternalDataOffline(csv.toByteArray(), defaultCurrency = "INR").importedTransactions)
        assertEquals(2, b.accountDao().getAllActive().size)
    }

    @Test
    fun p12_anUnknownCurrencyIsNotTreatedAsDollars() = runTest {
        val db = database()
        val csv = "Date,Merchant,Amount,Currency\n2026-11-01,Kathmandu cafe,-1000,NPR\n2026-11-02,Tea,-20,INR\n"
        val outcome = repo(db).importExternalDataOffline(csv.toByteArray(), defaultCurrency = "INR")
        assertEquals(outcome.message, 1, outcome.importedTransactions)
        assertTrue(outcome.message, "NPR" in outcome.message)
        assertEquals(-2_000L, db.accountDao().getAllActive().single().balanceMinor)
    }

    @Test
    fun p13_homeAndAnalyticsAgreeOnNetWorth() = runTest {
        val now = System.currentTimeMillis()
        val db = database()
        db.accountDao().upsert(account(BANK, "Bank", 100_000L, now - 10 * day))
        val accounts = db.accountDao().getAllActive()
        val holding = HoldingEntity(
            "h1", "ABC", "ABC", "STOCKS", quantity = 10.0, avgCostMinor = 1_000L, currentPriceMinor = 5_000L,
            currency = "INR", createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val home = AnalyticsCalculator.computeDashboard(accounts, emptyList(), "INR", now - day).netWorthMinor
        val analytics = AnalyticsEngine.computeFullAnalytics(
            accounts, emptyList(), emptyList(), emptyList(), listOf(holding), "INR",
            AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, now), now,
        )
        val health = analytics.financialHealth
        assertEquals(home, health.netWorthMinor)
        assertEquals(home + 50_000L, health.netWorthWithInvestmentsMinor)
    }

    @Test
    fun p14_voiceEntryPicksTheMoneyNotTheQuantity() {
        assertEquals("300", SpokenAmountParser.parse("2 coffees 300").first)
    }

    @Test
    fun p15_cardRepaymentIsNotCountedOnTopOfCardSpending() = runTest {
        val now = System.currentTimeMillis()
        val accounts = listOf(
            account(BANK, "Bank", 100_000L, now - 10 * day),
            account(OLD, "Card", 0L, now - 10 * day).copy(accountType = "CREDIT_CARD"),
        )
        val rows = listOf(
            expense("t1", OLD, 10_000L, now - 2_000L),
            TransactionEntity(
                id = "t2", accountId = BANK, transferAccountId = OLD, txType = "TRANSFER", amountMinor = 10_000L,
                currency = "INR", merchant = "Repay", occurredAtEpochMs = now - 1_000L, createdAtEpochMs = now, updatedAtEpochMs = now,
            ),
        )
        val nature = AnalyticsEngine.computeFullAnalytics(
            accounts, emptyList(), rows, emptyList(), emptyList(), "INR",
            AnalyticsEngine.buildDateRange(AnalyticsRangePreset.WEEKS_4, now), now,
        ).spendingNature
        assertEquals("spent 100 once; breakdown total", 10_000L, nature.totalClassifiedMinor)
    }
}
