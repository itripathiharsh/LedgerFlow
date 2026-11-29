package com.ledgerflow.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.ClearDataSection
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.data.sync.SyncOutcome
import com.ledgerflow.app.domain.NotificationParser
import com.ledgerflow.app.domain.NotificationParser.NotificationParseKind
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.security.PinAttempt
import com.ledgerflow.app.security.PinPolicy
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CriticalRegressionTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private lateinit var cloud: FakeCloud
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
        private const val TX_A = "aaaaaaaa-0000-4000-8000-000000000001"
        private const val TX_B = "bbbbbbbb-0000-4000-8000-000000000001"
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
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

    /** One phone: its own database and its own sync history, all signed in to the same account. */
    private inner class Device(val db: LedgerDatabase) {
        private var lastUser: String? = null
        private var watermark: String? = null
        private var cursor: String? = null

        suspend fun sync() {
            vault.update {
                it.copy(
                    userId = "user-a", accessToken = "t", lastCloudUserId = lastUser,
                    lastSyncWatermarkIso = watermark, lastServerCursorIso = cursor,
                )
            }
            val client = SupabaseSyncClient("http://127.0.0.1:${cloud.server.port}", "k", "")
            val outcome = LedgerSyncRepository(context, db, vault, client).syncNow()
            assertTrue("sync failed: $outcome", outcome is SyncOutcome.Success)
            vault.read().let { lastUser = it.lastCloudUserId; watermark = it.lastSyncWatermarkIso; cursor = it.lastServerCursorIso }
        }

        suspend fun balance() = db.accountDao().getById(BANK)!!.balanceMinor
        suspend fun count() = db.transactionDao().getAllActive().size
    }

    private suspend fun database(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_700_000_000_000L)
        return db
    }

    private fun expense(id: String, amount: Long, at: Long) = TransactionEntity(
        id = id, accountId = BANK, txType = "EXPENSE", amountMinor = -amount, currency = "INR", merchant = "m",
        occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
    )

    private suspend fun twoDevices(): Pair<Device, Device> {
        val a = Device(database())
        val b = Device(database())
        val then = System.currentTimeMillis() - 600_000
        a.db.accountDao().upsert(
            AccountEntity(BANK, "Bank", accountType = "CHECKING", currency = "INR", balanceMinor = 100_000L, createdAtEpochMs = then, updatedAtEpochMs = then)
        )
        a.sync()
        b.sync()
        return a to b
    }

    private suspend fun offlineEntriesReachBothDevices() {
        val (a, b) = twoDevices()
        val now = System.currentTimeMillis()
        // A records something while offline; B records something later and syncs first.
        a.db.recordTransactionAtomic(expense(TX_A, 10_000L, now - 120_000))
        b.db.recordTransactionAtomic(expense(TX_B, 20_000L, now - 60_000))
        b.sync()
        a.sync()
        b.sync()
        a.sync()
        assertEquals(2, a.count())
        assertEquals(2, b.count())
        assertEquals(70_000L, a.balance())
        assertEquals(70_000L, b.balance())
        val cloudBank = cloud.rows("accounts").single { it["id"]!!.jsonPrimitive.content == BANK }
        assertEquals("70000", cloudBank["balance_minor"]!!.jsonPrimitive.content)
    }

    @Test
    fun offlineEntriesReachBothDevicesWithServerChangeStamps() = runTest { offlineEntriesReachBothDevices() }

    @Test
    fun offlineEntriesReachBothDevicesOnTheOriginalSchema() = runTest {
        cloud.useOriginalSchema()
        offlineEntriesReachBothDevices()
    }

    private suspend fun newerEditSurvivesAStaleDevice() {
        val (a, b) = twoDevices()
        val now = System.currentTimeMillis()
        a.db.recordTransactionAtomic(expense(TX_A, 100L, now - 500_000))
        a.sync()
        b.sync()
        // B edits first, A edits afterwards. A syncs, then the stale B does.
        b.db.transactionDao().upsert(b.db.transactionDao().getById(TX_A)!!.copy(merchant = "older", updatedAtEpochMs = now - 300_000, pendingSync = true))
        a.db.transactionDao().upsert(a.db.transactionDao().getById(TX_A)!!.copy(merchant = "newer", updatedAtEpochMs = now - 10_000, pendingSync = true))
        a.sync()
        b.sync()
        a.sync()
        assertEquals("newer", a.db.transactionDao().getById(TX_A)!!.merchant)
        assertEquals("newer", b.db.transactionDao().getById(TX_A)!!.merchant)
        assertEquals("newer", cloud.rows("transactions").single()["merchant"]!!.jsonPrimitive.content)
    }

    @Test
    fun newerEditSurvivesAStaleDeviceWithServerChangeStamps() = runTest { newerEditSurvivesAStaleDevice() }

    @Test
    fun newerEditSurvivesAStaleDeviceOnTheOriginalSchema() = runTest {
        cloud.useOriginalSchema()
        newerEditSurvivesAStaleDevice()
    }

    @Test
    fun clearedRowsAreDeletedFromTheCloudAndStayDeleted() = runTest {
        val (a, b) = twoDevices()
        a.db.recordTransactionAtomic(expense(TX_A, 10_000L, System.currentTimeMillis() - 60_000))
        a.sync()
        b.sync()
        a.db.clearSelectedDataAtomic(ClearDataSection.entries.toSet(), defaultCurrency = "INR", keepDeletionMarkers = true)
        assertEquals(0, a.count())
        a.sync()
        b.sync()
        assertEquals(0, b.count())
        assertTrue(cloud.rows("transactions").all { it["deleted_at"]!!.jsonPrimitive.content != "null" })
        // A reinstall signing in again gets nothing back.
        val fresh = Device(database())
        fresh.sync()
        assertEquals(0, fresh.count())
        assertEquals(0L, fresh.db.accountDao().getAllActive().single().balanceMinor)
    }

    @Test
    fun clearingAccountsAlsoClearsTheirTransactions() = runTest {
        val db = database()
        val wallet = db.accountDao().getAllActive().single().id
        db.recordTransactionAtomic(expense(TX_A, 100L, 1_700_000_100_000L).copy(accountId = wallet))
        val result = db.clearSelectedDataAtomic(setOf(ClearDataSection.ACCOUNTS), defaultCurrency = "INR")
        assertTrue(ClearDataSection.CONFIRMED_TRANSACTIONS in result.clearedSections)
        assertEquals(0, db.transactionDao().getAllActive().size)
    }

    @Test
    fun anotherAccountNeverWipesDataWithoutAgreement() = runTest {
        val a = Device(database())
        val now = System.currentTimeMillis()
        a.db.debtDao().upsert(DebtEntity("d", "Sam", "LENT", 400L, 400L, "INR", createdAtEpochMs = now, updatedAtEpochMs = now))
        a.sync()
        cloud.activeUser = "user-b"
        vault.update { it.copy(userId = "user-b", accessToken = "t") }
        val client = SupabaseSyncClient("http://127.0.0.1:${cloud.server.port}", "k", "")
        assertEquals(SyncOutcome.AccountSwitchRequired, LedgerSyncRepository(context, a.db, vault, client).syncNow())
        assertEquals(1, a.db.debtDao().getAllActive().size)
    }

    @Test
    fun statisticsChoiceAndCategoryPriorityReachOtherDevices() = runTest {
        val (a, b) = twoDevices()
        val later = System.currentTimeMillis() + 1_000L
        a.db.accountDao().upsert(a.db.accountDao().getById(BANK)!!.copy(excludeFromStats = true, updatedAtEpochMs = later, pendingSync = true))
        val category = a.db.categoryDao().getAllActive().first { it.kind == "EXPENSE" }
        a.db.categoryDao().upsert(category.copy(spendingPriority = "MUST", updatedAtEpochMs = later, pendingSync = true))
        a.sync()
        b.sync()
        assertTrue(b.db.accountDao().getById(BANK)!!.excludeFromStats)
        assertEquals("MUST", b.db.categoryDao().getById(category.id)!!.spendingPriority)
    }

    private fun parsed(text: String) = NotificationParser.inspectNotification("Alert", text, defaultCurrency = "INR")

    private fun assertPayment(text: String, type: String, minor: Long) {
        val result = parsed(text)
        assertEquals(text, NotificationParseKind.PAYMENT, result.kind)
        assertEquals(text, type, result.payment!!.txType)
        assertEquals(text, minor, kotlin.math.abs(result.payment!!.amountMinor))
    }

    @Test
    fun bankAlertsAreReadFromTheAccountHoldersSide() {
        assertPayment("ICICI Bank Acct XX123 debited for Rs 500.00 on 28-Nov-26; RAHUL KUMAR credited. UPI:633212345678. Call 18002662 for dispute.", "EXPENSE", 50_000)
        assertPayment("Rs.750.00 debited from A/c XX4821 to SWIGGY on 28-11-26. Never share your OTP. Do not share card details.", "EXPENSE", 75_000)
        assertPayment("Rs 1,200 spent on HDFC Bank Credit Card XX9012 at AMAZON. Available credit limit is Rs 48,800.", "EXPENSE", 120_000)
        assertPayment("INR 1,200.00 spent on ICICI Bank Card XX9012 on 28-Nov at AMAZON. Avl Lmt: INR 48,800.00", "EXPENSE", 120_000)
        assertPayment("Dear UPI user A/C X4821 debited by 500.0 on date 28Nov26 trf to RAHUL Refno 633212345678. If not u? call 1800111109. -SBI", "EXPENSE", 50_000)
        assertPayment("Sent Rs.500.00 From HDFC Bank A/C x4821 To RAHUL KUMAR On 28/11/26 Ref 633212345678 Not You? Call 18002586161", "EXPENSE", 50_000)
        assertPayment("Your payment of Rs 499 to Netflix was successful. Netflix received your payment.", "EXPENSE", 49_900)
        assertPayment("You paid Rs 500 to Cafe Mocha. Cashback received Rs 5.", "EXPENSE", 50_000)
        assertPayment("Rs 1,25,000.00 credited to A/c XX4821 by NEFT from ACME PVT LTD", "INCOME", 12_500_000)
        assertPayment("Rohan paid you ₹250", "INCOME", 25_000)
        assertPayment("Refund of Rs 300 for your purchase has been credited", "INCOME", 30_000)
        assertPayment("A/c XX4821 Avl Bal INR 15,000.00 after debit of INR 200.00 at Metro", "EXPENSE", 20_000)
        assertEquals("Netflix", parsed("Your payment of Rs 499 to Netflix was successful.").payment!!.merchant)
    }

    @Test
    fun advertisingAndRemindersRecordNothing() {
        listOf(
            "Get Rs 100 cashback credited on your next recharge! Offer valid today.",
            "Pay your electricity bill and get up to Rs 200 off. Offer on payment of Rs 999 or more.",
            "Your credit card payment of Rs 12,500 is due on 05-Dec. Pay now to avoid charges.",
            "Rs 999 will be debited from A/c XX4821 on 01-Dec for Netflix mandate.",
        ).forEach { assertEquals(it, NotificationParseKind.IGNORED, parsed(it).kind) }
        assertEquals(
            NotificationParseKind.FAILURE_OR_DECLINED,
            parsed("Your payment of Rs 500 to Rahul failed. Any amount debited will be refunded.").kind,
        )
    }

    @Test
    fun wrongPinsAreSlowedDown() {
        vault.setPin("4826")
        val start = 1_000_000L
        repeat(PinPolicy.FREE_ATTEMPTS - 1) { assertTrue(vault.attemptPin("0000", start, start) is PinAttempt.Wrong) }
        val locked = vault.attemptPin("0000", start, start) as PinAttempt.LockedOut
        assertEquals(start + 30_000L, locked.untilEpochMs)
        // Even the right PIN waits out the delay.
        assertTrue(vault.attemptPin("4826", start + 1_000L, start + 1_000L) is PinAttempt.LockedOut)
        // Moving the phone's clock forward does not shorten it.
        assertTrue(vault.attemptPin("4826", start + 86_400_000L, start + 2_000L) is PinAttempt.LockedOut)
        // After a restart the running clock begins again, and so does the wait.
        assertTrue(vault.attemptPin("4826", start + 86_400_000L, 5_000L) is PinAttempt.LockedOut)
        assertTrue(vault.attemptPin("4826", start + 86_400_000L, 20_000L) is PinAttempt.LockedOut)
        assertEquals(PinAttempt.Success, vault.attemptPin("4826", start, 36_000L))
        assertEquals(15 * 60_000L, PinPolicy.lockoutMs(40))
    }
}
