package com.ledgerflow.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.ShoppingItemEntity
import com.ledgerflow.app.data.local.ShoppingListEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.data.sync.SyncOutcome
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.AnalyticsRangePreset
import com.ledgerflow.app.domain.CategoryHierarchy
import com.ledgerflow.app.domain.CategorySelection
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.NameMatch
import com.ledgerflow.app.domain.NotificationParser
import com.ledgerflow.app.domain.NotificationParser.NotificationParseKind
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
import java.util.concurrent.ConcurrentHashMap

/** Cases found while fixing the 2.1.0 audit: related faults, and repairs of data it had damaged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FollowUpRegressionTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private val databases = mutableListOf<LedgerDatabase>()
    private val day = 86_400_000L
    private val now = System.currentTimeMillis()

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
        private const val OTHER = "aaaaaaaa-0000-4000-8000-00000000000b"
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
        FxConverter.resetToBaselineForTests()
        context = ApplicationProvider.getApplicationContext()
        vault = VaultStore(context)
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

    private fun account(id: String, balance: Long, name: String = "Bank") = AccountEntity(
        id, name, accountType = "CHECKING", currency = "INR", balanceMinor = balance,
        createdAtEpochMs = now - 90 * day, updatedAtEpochMs = now - 90 * day,
    )

    private fun expense(id: String, account: String, amount: Long, pending: Boolean = false) = TransactionEntity(
        id = id, accountId = account, txType = "EXPENSE", amountMinor = -amount, currency = "INR", merchant = "m",
        occurredAtEpochMs = now - day, createdAtEpochMs = now - day, updatedAtEpochMs = now - day,
        reviewStatus = if (pending) TransactionEntity.STATUS_PENDING_REVIEW else TransactionEntity.STATUS_CONFIRMED,
    )

    private fun repayment(id: String, amount: Long) = TransactionEntity(
        id = id, accountId = BANK, txType = "INCOME", amountMinor = amount, currency = "INR", merchant = "r",
        occurredAtEpochMs = now, createdAtEpochMs = now, updatedAtEpochMs = now, appliedMinor = amount,
        linkType = TransactionEntity.LINK_DEBT_REPAYMENT, linkId = "d1",
    )

    private fun debt(total: Long, remaining: Long) = DebtEntity(
        "d1", "Ravi", "LENT", total, remaining, "INR", BANK, createdAtEpochMs = now, updatedAtEpochMs = now,
    )

    @Test
    fun aDebtLeftWrongByTheOldEditBugIsRepaired() = runTest {
        val db = database()
        db.accountDao().upsert(account(BANK, 100_000L))
        // What 2.1.0 could store: 6,000 repaid by a record, but 9,000 shown as still owed.
        db.transactionDao().upsert(repayment("r1", 6_000L))
        db.debtDao().upsert(debt(10_000L, 9_000L))
        db.refreshLinkedRecords()
        assertEquals(4_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
    }

    @Test
    fun repaymentsMadeWithoutARecordAreKept() = runTest {
        val db = database()
        db.accountDao().upsert(account(BANK, 100_000L))
        db.transactionDao().upsert(repayment("r1", 2_000L))
        db.debtDao().upsert(debt(10_000L, 5_000L)) // 3,000 more was repaid without a record
        db.refreshLinkedRecords()
        assertEquals(5_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
        db.softDeleteTransactionAtomic("r1")
        assertEquals(7_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
    }

    @Test
    fun editingADebtMovesItsOpeningRecordWithIt() = runTest {
        val db = database()
        db.accountDao().upsert(account(BANK, 100_000L))
        db.createDebtAtomic(debt(10_000L, 10_000L), createInitialTransaction = true)
        db.updateDebtAtomic("d1", "Ravi", "LENT", 1_000L, BANK, null, "")
        assertEquals(99_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        assertEquals("Lent to Ravi", db.transactionDao().getAllActive().single().merchant)
        // Swapping the direction before anything is repaid turns the money round.
        assertEquals(
            LedgerDatabase.DebtUpdateResult.SAVED,
            db.updateDebtAtomic("d1", "Ravi", "BORROWED", 1_000L, BANK, null, ""),
        )
        assertEquals(101_000L, db.accountDao().getById(BANK)!!.balanceMinor)
        db.recordDebtRepaymentAtomic("d1", 400L, BANK, true)
        assertEquals(
            LedgerDatabase.DebtUpdateResult.DIRECTION_LOCKED,
            db.updateDebtAtomic("d1", "Ravi", "LENT", 1_000L, BANK, null, ""),
        )
    }

    @Test
    fun aBackupWrittenWithoutItsRemovedAccountGetsItBack() = runTest {
        val a = database()
        a.accountDao().upsert(account(OTHER, 100_000L, "Old bank"))
        a.recordTransactionAtomic(expense("33333333-0000-4000-8000-000000000001", OTHER, 5_000L))
        a.deleteAccountAtomic(OTHER, null)
        val full = LedgerSyncRepository(context, a, vault).exportVaultJson()
        // Drop the account from the file, as earlier versions did.
        val start = full.indexOf("\"id\": \"$OTHER\"").let { full.lastIndexOf('{', it) }
        val end = full.indexOf('}', start) + 1
        val old = (full.substring(0, start) + full.substring(end)).replace(Regex(""",(\s*)]"""), "$1]")
            .replace(Regex("""\[(\s*),"""), "[$1").replace(Regex(""",(\s*),"""), ",$1")
        val b = database()
        LedgerSyncRepository(context, b, vault).importExternalDataOffline(old.toByteArray(), defaultCurrency = "INR")
        val restored = b.accountDao().getById(OTHER)
        assertTrue("account not recreated", restored != null && restored.deletedAtEpochMs != null)
        assertEquals(1, b.transactionDao().getAllActive().size)
    }

    @Test
    fun billsWithoutAnAccountNeverPayThemselves() = runTest {
        val db = database()
        db.plannedPaymentDao().upsert(
            PlannedPaymentEntity(
                id = "p1", accountId = null, title = "Rent", amountMinor = 1_000L, currency = "INR",
                nextDueAtEpochMs = now - day, autoPay = true, createdAtEpochMs = now - day, updatedAtEpochMs = now - day,
            )
        )
        assertEquals(0, db.processDueAutoPayPlannedPayments(now))
        assertEquals(false, db.plannedPaymentDao().getById("p1")!!.autoPay)
        assertEquals(0L, db.accountDao().getAllActive().single().balanceMinor)
    }

    @Test
    fun recordingABillByHandDoesNotDoubleWhatAnotherPhonePosted() = runTest {
        val db = database()
        db.accountDao().upsert(account(BANK, 100_000L))
        val bill = PlannedPaymentEntity(
            id = "p1", accountId = BANK, title = "Rent", amountMinor = 1_000L, currency = "INR",
            nextDueAtEpochMs = now - day, autoPay = true, createdAtEpochMs = now - day, updatedAtEpochMs = now - day,
        )
        db.plannedPaymentDao().upsert(bill)
        db.processDueAutoPayPlannedPayments(now)
        // The bill row from before the posting arrives again, as from a phone that had not seen it.
        db.plannedPaymentDao().upsert(bill)
        assertTrue(db.executePlannedPaymentAtomic("p1", null, now))
        assertEquals(1, db.transactionDao().getAllActive().size)
        assertEquals(99_000L, db.accountDao().getById(BANK)!!.balanceMinor)
    }

    @Test
    fun aSecondPhonesOpeningBalanceCannotCountUnreviewedPaymentsTwice() = runTest {
        val cloud = FakeCloud()
        try {
            val db = database()
            db.accountDao().upsert(account(BANK, 100_000L))
            db.recordTransactionAtomic(expense("33333333-0000-4000-8000-000000000002", BANK, 5_000L, pending = true))
            val client = SupabaseSyncClient("http://127.0.0.1:${cloud.server.port}", "k", "")
            val repo = LedgerSyncRepository(context, db, vault, client)
            vault.update { it.copy(userId = "user-a", accessToken = "t") }
            assertTrue(repo.syncNow() is SyncOutcome.Success)
            // Another phone derived its opening balance from a total that already held that payment,
            // and uploaded it later.
            val other = database()
            other.accountDao().upsert(
                account(BANK, 95_000L).copy(openingBalanceMinor = 95_000L, updatedAtEpochMs = now + 1_000L)
            )
            val otherRepo = LedgerSyncRepository(context, other, vault, client)
            vault.update { it.copy(lastCloudUserId = "user-a", lastServerCursorIso = null, lastSyncWatermarkIso = "x") }
            assertTrue(otherRepo.syncNow() is SyncOutcome.Success)
            vault.update { it.copy(lastServerCursorIso = null) }
            assertTrue(repo.syncNow() is SyncOutcome.Success)
            assertEquals(95_000L, db.accountDao().getById(BANK)!!.balanceMinor)
            assertEquals(100_000L, db.accountDao().getById(BANK)!!.openingBalanceMinor)
        } finally {
            cloud.server.stop()
        }
    }

    @Test
    fun changingTheBaseCurrencyConvertsShoppingPrices() = runTest {
        val db = database()
        db.shoppingListDao().upsert(ShoppingListEntity("l1", "List", createdAtEpochMs = now, updatedAtEpochMs = now))
        db.shoppingItemDao().upsert(
            ShoppingItemEntity("i1", "l1", "Milk", estimatedPriceMinor = 8_440L, createdAtEpochMs = now, updatedAtEpochMs = now)
        )
        db.convertShoppingPrices("INR", "USD")
        assertEquals(100L, db.shoppingItemDao().getById("i1")!!.estimatedPriceMinor)
    }

    @Test
    fun europeanAlertAmountsAreRead() {
        fun amount(text: String) = NotificationParser.inspectNotification("Alert", text, "EUR").payment?.amountMinor
        assertEquals(-1_250L, amount("You paid €12,50 to Lidl"))
        assertEquals(-123_456L, amount("You paid €1.234,56 to Lidl"))
        assertEquals(-10_000_000L, amount("You paid ₹1,00,000 to Dealer"))
        assertEquals(-123_456L, amount("You paid $1,234.56 to Shop"))
        assertEquals(-50_000L, amount("Rs.500 debited from a/c 1234. Avl bal Rs 1,200.00"))
    }

    @Test
    fun advertisingNeitherHidesNorInventsPayments() {
        fun inspect(text: String) = NotificationParser.inspectNotification("Alert", text, "INR")
        val paid = inspect("You paid ₹250 to Swiggy and get up to ₹50 cashback")
        assertEquals(-25_000L, paid.payment!!.amountMinor)
        assertEquals("Swiggy", paid.payment!!.merchant)
        assertEquals(NotificationParseKind.PAYMENT, inspect("You paid ₹90 to Metro. You won a scratch card!").kind)
        assertEquals(
            NotificationParseKind.PAYMENT,
            inspect("Rs 500 debited towards EMI due on 5 Dec").kind,
        )
        listOf(
            "Get 20% cashback up to Rs 100 when you pay your bill",
            "Your card bill of Rs 5,000 is due on 5 Dec. Pay now",
            "Rs 800 will be debited on 3 Dec for your subscription",
            "Reminder. Rs 2,000 EMI payment of your loan",
            "You are eligible for a pre-approved loan of Rs 5,00,000 credited in minutes",
        ).forEach { assertEquals(it, NotificationParseKind.IGNORED, inspect(it).kind) }
    }

    @Test
    fun spokenAmountsPreferTheMoney() {
        assertEquals("300" to "2 coffees", SpokenAmountParser.parse("2 coffees 300"))
        assertEquals("40", SpokenAmountParser.parse("40 rupees for 100 grams of mint").first)
        assertEquals("150000", SpokenAmountParser.parse("1.5 lakh car down payment").first)
        assertEquals("250", SpokenAmountParser.parse("250 Swiggy dinner").first)
    }

    @Test
    fun typedQuantitiesAcceptACommaDecimal() {
        assertEquals("1.5", MoneyFormatter.sanitizeDecimalInput("1,5", maxDecimalsOverride = 3, decimalComma = true))
        assertEquals("1.5", MoneyFormatter.sanitizeDecimalInput("1,5", maxDecimalsOverride = 3, decimalComma = false))
    }

    @Test
    fun wordsInsideOtherWordsDoNotClassifyAnything() {
        fun category(name: String) = mapOf(
            "c" to CategoryEntity("c", name, createdAtEpochMs = 1L, updatedAtEpochMs = 1L),
        )
        listOf("Business lunches", "Premium seats", "Parents", "Vegas trip", "Developer tools").forEach {
            assertEquals(it, false, CategoryHierarchy.isEssentialNeed("c", category(it)))
        }
        listOf("Groceries", "Rent", "Bus", "Home Loan", "School EMI", "Utilities").forEach {
            assertEquals(it, true, CategoryHierarchy.isEssentialNeed("c", category(it)))
        }
        assertEquals(null, NameMatch.find("Car", listOf("Career Development", "Personal Care")) { it })
        assertEquals("HDFC Salary", NameMatch.find("hdfc", listOf("HDFC Salary", "Cash Wallet")) { it })
        assertEquals(null, NameMatch.find("HDFC", listOf("HDFC Salary", "HDFC Card")) { it })
    }

    @Test
    fun insuranceAndSavingsBillsAreNotDebt() = runTest {
        val db = database()
        db.accountDao().upsert(account(BANK, 100_000L))
        fun bill(id: String, category: String) = PlannedPaymentEntity(
            id = id, accountId = BANK, categoryId = category, title = id, amountMinor = 1_000L, currency = "INR",
            nextDueAtEpochMs = now + day, createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        val report = AnalyticsEngine.computeFullAnalytics(
            db.accountDao().getAllActive(), db.categoryDao().getAllActive(), emptyList(),
            listOf(bill("policy", SeedData.SUB_INSURANCE), bill("sip", SeedData.SUB_SAVINGS_INVEST), bill("car", SeedData.CAT_EMI_DEBT)),
            emptyList(), "INR", AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, now), now,
        )
        assertEquals(listOf("car"), report.creditAndDebt.recurringDebtItems.map { it.title })
    }

    @Test
    fun editingARecordKeepsItsCategoryListUnlessTheMainOneChanges() {
        assertEquals("a,b", CategorySelection.listAfterEdit("a", "a,b", "a", sameType = true))
        assertEquals("c", CategorySelection.listAfterEdit("a", "a,b", "c", sameType = true))
        assertEquals("a", CategorySelection.listAfterEdit("a", "a,b", "a", sameType = false))
        assertEquals("", CategorySelection.listAfterEdit("a", "a,b", null, sameType = true))
        assertEquals(listOf("b"), CategorySelection.others("a,b", "a"))
    }
}
