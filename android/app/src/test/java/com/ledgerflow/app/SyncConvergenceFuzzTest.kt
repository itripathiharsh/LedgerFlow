package com.ledgerflow.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.data.sync.SyncOutcome
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.contentOrNull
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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes

/**
 * Quality gate (audit theme 1, sync integrity): two phones on one cloud account, each with its own wrong
 * clock (days behind, hours ahead, a month in the future), editing the same rows at interleaved times,
 * going offline mid-sync and having one row rejected by the server. Whatever happens in between, once
 * the failures stop and both phones sync, they must hold the same books, the cloud must hold every row
 * that was ever created, and no phone may ever break "balance == opening + applied records".
 *
 * Builds on [FakeCloud] (the in-memory Supabase with migration 0011/0012 rules). Fixed seeds, so a failure
 * names the seed and round that reproduces it. LedgerInvariantTest.twoPhonesAlwaysEndUpWithTheSameBooks is
 * the long soak; this one is sized to finish in well under a minute.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncConvergenceFuzzTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private val databases = mutableListOf<LedgerDatabase>()

    companion object {
        private val keys = ConcurrentHashMap<String, Key>()
        private const val T0 = 1_700_000_000_000L
        private const val DAY = 86_400_000L

        @JvmStatic @BeforeClass
        fun installKeyStore() {
            if (Security.getProvider("AndroidKeyStore") == null) {
                Security.insertProviderAt(RobolectricAndroidKeyStoreProvider(keys), 1)
            }
        }

        @JvmStatic @AfterClass
        fun removeKeyStore() {
            Security.removeProvider("AndroidKeyStore")
        }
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
        databases += db
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = T0)
        return db
    }

    /** One phone: its database, its (wrong) clock, and the sync state it keeps in the vault between syncs. */
    private inner class Phone(val name: String, val db: LedgerDatabase, val skewMs: Long, val random: Random) {
        var tickMs = 0L
        var syncState = Triple<String?, String?, String?>(null, null, null)

        /** The time this phone believes it is. Strictly increasing, so its own edits keep their order. */
        fun now(): Long = System.currentTimeMillis() + skewMs + (++tickMs)

        suspend fun addBudget(created: MutableList<String>) {
            val id = UUID(random.nextLong(), random.nextLong()).toString()
            val at = now()
            db.budgetDao().upsert(BudgetEntity(id, null, "B-$name-${id.take(4)}", random.nextLong(1_000, 90_000), "INR", createdAtEpochMs = at, updatedAtEpochMs = at))
            created += id
        }

        suspend fun editBudget(ids: List<String>) {
            val row = db.budgetDao().getByIds(ids).filter { it.deletedAtEpochMs == null }.randomOrNull(random) ?: return
            val at = now()
            db.budgetDao().upsert(row.copy(name = "E-$name-${at % 1000}", limitMinor = random.nextLong(1_000, 90_000), updatedAtEpochMs = at, pendingSync = true))
        }

        suspend fun deleteBudget(ids: List<String>) {
            val row = db.budgetDao().getByIds(ids).filter { it.deletedAtEpochMs == null }.randomOrNull(random) ?: return
            val at = now()
            db.budgetDao().upsert(row.copy(deletedAtEpochMs = at, updatedAtEpochMs = at, pendingSync = true))
        }

        suspend fun renameAccount() {
            val acc = db.accountDao().getAllActive().randomOrNull(random) ?: return
            val at = now()
            db.accountDao().upsert(acc.copy(name = "Acc-$name-${at % 1000}", updatedAtEpochMs = at, pendingSync = true))
        }

        suspend fun record() {
            val acc = db.accountDao().getAllActive().randomOrNull(random) ?: return
            val at = now()
            val income = random.nextInt(3) == 0
            val value = random.nextLong(100, 50_000)
            db.recordTransactionAtomic(
                TransactionEntity(
                    id = UUID(random.nextLong(), random.nextLong()).toString(), accountId = acc.id,
                    categoryId = SeedData.CAT_GENERAL, txType = if (income) "INCOME" else "EXPENSE",
                    amountMinor = if (income) value else -value, currency = acc.currency, merchant = "m-$name",
                    occurredAtEpochMs = T0 + random.nextLong(0, 30 * DAY), createdAtEpochMs = at, updatedAtEpochMs = at,
                ),
            )
        }

        suspend fun editRecord() {
            val row = db.transactionDao().getAllActive().filter { !it.isCapturedAwaitingReview() }.randomOrNull(random) ?: return
            val at = now()
            val income = row.txType == "INCOME"
            val value = random.nextLong(100, 50_000)
            db.recordTransactionAtomic(row.copy(amountMinor = if (income) value else -value, merchant = "edit-$name", updatedAtEpochMs = at, pendingSync = true))
        }

        suspend fun deleteRecord() {
            val row = db.transactionDao().getAllActive().randomOrNull(random) ?: return
            db.softDeleteTransactionAtomic(row.id, nowMs = now())
        }

        /** What must hold on any phone at any moment, whatever the other phone or the cloud did. */
        suspend fun checkLocalBooks(label: String) {
            val rows = db.transactionDao().getAllActive()
            for (account in db.accountDao().getAllIncludingDeleted()) {
                val start = account.openingBalanceMinor ?: continue
                val moved = rows.sumOf { tx ->
                    (if (tx.accountId == account.id) tx.appliedMinor ?: 0L else 0L) +
                        (if (tx.transferAccountId == account.id) tx.appliedTransferMinor ?: 0L else 0L)
                }
                assertEquals("$label: $name balance of ${account.name}", start + moved, account.balanceMinor)
            }
        }

        suspend fun fingerprint(budgetIds: List<String>) = Triple(
            db.budgetDao().getByIds(budgetIds).associate { it.id to listOf(it.name, it.limitMinor, it.deletedAtEpochMs != null) },
            db.accountDao().getAllIncludingDeleted().associate { it.id to listOf(it.name, it.balanceMinor, it.deletedAtEpochMs != null) },
            db.transactionDao().getAllIncludingDeleted().associate { it.id to listOf(it.accountId, it.amountMinor, it.merchant, it.deletedAtEpochMs != null) },
        )
    }

    private suspend fun sync(cloud: FakeCloud, user: String, phone: Phone, offline: Boolean = false): SyncOutcome {
        val (cloudUser, mark, cursor) = phone.syncState
        vault.update {
            it.copy(userId = user, accessToken = "t", lastCloudUserId = cloudUser, lastSyncWatermarkIso = mark, lastServerCursorIso = cursor)
        }
        // Port 1 is never listening: this is a phone with no connection.
        val url = if (offline) "http://127.0.0.1:1" else "http://127.0.0.1:${cloud.server.port}"
        val outcome = LedgerSyncRepository(context, phone.db, vault, SupabaseSyncClient(url, "k", "", frankfurterUrl = "")).syncNow()
        vault.read().let { phone.syncState = Triple(it.lastCloudUserId, it.lastSyncWatermarkIso, it.lastServerCursorIso) }
        return outcome
    }

    private suspend fun fuzz(seed: Int, rounds: Int) {
        val cloud = FakeCloud().apply { activeUser = "user-$seed" }
        val user = "user-$seed"
        try {
            val random = Random(seed)
            // Wrong clocks: far behind, slightly ahead, and a month into the future.
            val skews = listOf(listOf(0L, -3 * DAY), listOf(2 * 3_600_000L, 40 * DAY), listOf(-300_000L, 3 * 3_600_000L))[seed % 3]
            val phones = skews.mapIndexed { i, skew -> Phone("P$i", database(), skew, Random(seed * 31 + i)) }
            val budgetIds = mutableListOf<String>()
            val accountsAtStart = phones[0].db.accountDao().getAllActive().map { it.id }
            repeat(2) { phones[0].addBudget(budgetIds) }
            phones.forEach { assertTrue(sync(cloud, user, it) is SyncOutcome.Success) }

            for (round in 1..rounds) {
                for (phone in phones) {
                    repeat(random.nextInt(1, 4)) {
                        when (random.nextInt(9)) {
                            0 -> phone.addBudget(budgetIds)
                            1, 2 -> phone.editBudget(budgetIds)
                            3 -> phone.deleteBudget(budgetIds)
                            4 -> phone.renameAccount()
                            5, 6 -> phone.record()
                            7 -> phone.editRecord()
                            else -> phone.deleteRecord()
                        }
                    }
                    phone.checkLocalBooks("seed $seed round $round after edits")
                    // Failures: one rejected row on the server, or no connection at all.
                    val pending = phone.db.budgetDao().getDirty()
                    val poisoned = if (pending.isNotEmpty() && random.nextInt(4) == 0) pending.random(random).id else null
                    poisoned?.let { cloud.poisonIds += it }
                    when (random.nextInt(4)) {
                        0 -> Unit // no sync this time
                        1 -> sync(cloud, user, phone, offline = true)
                        else -> sync(cloud, user, phone)
                    }
                    cloud.poisonIds.clear() // a rejected row is a transient problem here; it must not stick afterwards
                    phone.checkLocalBooks("seed $seed round $round after a sync attempt")
                }
                if (round % 4 == 0 || round == rounds) settleAndCompare(cloud, user, phones, budgetIds, "seed $seed round $round")
            }
            assertTrue("seed $seed: nothing was created", budgetIds.isNotEmpty() && accountsAtStart.isNotEmpty())
        } finally {
            cloud.server.stop()
        }
    }

    private suspend fun settleAndCompare(cloud: FakeCloud, user: String, phones: List<Phone>, budgetIds: List<String>, label: String) {
        repeat(3) {
            phones.forEach { phone ->
                val outcome = sync(cloud, user, phone)
                assertTrue("$label: sync after the failures stopped must succeed, got $outcome", outcome is SyncOutcome.Success)
            }
        }
        val (a, b) = phones.map { it.fingerprint(budgetIds) }
        assertEquals("$label: budgets differ between the phones", a.first, b.first)
        assertEquals("$label: accounts differ between the phones", a.second, b.second)
        assertEquals("$label: records differ between the phones", a.third, b.third)
        phones.forEach { it.checkLocalBooks("$label settled") }
        // Nothing was lost on the way: the cloud knows every budget that was ever created.
        val inCloud = cloud.rows("budgets", user).mapNotNull { it["id"]?.jsonPrimitive?.contentOrNull }.toSet()
        assertTrue("$label: budgets missing from the cloud: ${budgetIds.filter { it !in inCloud }}", inCloud.containsAll(budgetIds))
        // And no phone ended up with a record pointing at an account nobody has.
        phones.forEach { phone ->
            val accountIds = phone.db.accountDao().getAllIncludingDeleted().mapTo(HashSet()) { it.id }
            assertTrue("$label: ${phone.name} has a record without an account", phone.db.transactionDao().getAllActive().all { it.accountId in accountIds })
        }
    }

    @Test
    fun twoPhonesWithWrongClocksConvergeAfterFailures() = runTest(timeout = 10.minutes) {
        for (seed in 1..3) fuzz(seed, rounds = 8)
    }

    /**
     * S-01 as a property, with the server's own clamp switched off so the phone alone must hold the line: an edit
     * made on a phone whose clock is a month ahead must not beat a real edit made on another phone afterwards.
     */
    @Test
    fun aMonthAheadClockNeverBeatsALaterRealEdit() = runTest {
        val cloud = FakeCloud().apply { activeUser = "user-s01"; clampsClientTime = false }
        try {
            val user = "user-s01"
            val real = Phone("real", database(), 0L, Random(1))
            val ahead = Phone("ahead", database(), 40 * DAY, Random(2))
            val ids = mutableListOf<String>()
            real.addBudget(ids)
            listOf(real, ahead).forEach { assertTrue(sync(cloud, user, it) is SyncOutcome.Success) }
            val id = ids.single()

            val future = ahead.db.budgetDao().getByIds(ids).single()
            val aheadAt = ahead.now()
            ahead.db.budgetDao().upsert(future.copy(name = "edited on the fast clock", updatedAtEpochMs = aheadAt, pendingSync = true))
            assertTrue(sync(cloud, user, ahead) is SyncOutcome.Success)
            Thread.sleep(25) // the real edit happens strictly later in real time
            val row = real.db.budgetDao().getByIds(ids).single()
            real.db.budgetDao().upsert(row.copy(name = "edited later on the right clock", updatedAtEpochMs = real.now(), pendingSync = true))
            repeat(3) { listOf(real, ahead).forEach { assertTrue(sync(cloud, user, it) is SyncOutcome.Success) } }

            for (phone in listOf(real, ahead)) {
                assertEquals("${phone.name} lost the later real edit", "edited later on the right clock", phone.db.budgetDao().getByIds(ids).single().name)
            }
            assertEquals(id, ids.single())
        } finally {
            cloud.server.stop()
        }
    }
}
