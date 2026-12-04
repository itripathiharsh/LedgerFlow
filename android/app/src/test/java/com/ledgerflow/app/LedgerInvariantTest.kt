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
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.data.sync.SyncOutcome
import com.ledgerflow.app.domain.FxConverter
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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes

/**
 * Runs long random sequences of everything that moves money and checks, after every single step, that
 * the books still add up. The expected figures are worked out here, independently of the app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerInvariantTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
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

    private fun uuid(random: Random) = UUID(random.nextLong(), random.nextLong()).toString()

    /** The books of one phone, kept by the test alongside the database. */
    private inner class Books(val db: LedgerDatabase, val random: Random, val currencies: List<String>) {
        var clock = System.currentTimeMillis() - 200_000L
        val opening = HashMap<String, Long>()
        val debtTotal = HashMap<String, Long>()
        val debtPaidOutside = HashMap<String, Long>()
        val goalOutside = HashMap<String, Long>()
        val history = mutableListOf<String>()

        fun tick() = ++clock

        suspend fun accounts() = db.accountDao().getAllActive()
        suspend fun live() = db.transactionDao().getAllActive()
        private suspend fun account() = accounts().random(random)
        private fun amount() = random.nextLong(100, 500_000)
        private fun category(type: String) =
            SeedData.starterCategories(0L).first { it.kind == if (type == "INCOME") "INCOME" else "EXPENSE" }.id

        suspend fun addAccount(id: String = uuid(random)) {
            val balance = random.nextLong(-100_000, 5_000_000)
            val at = tick()
            db.accountDao().upsert(
                AccountEntity(
                    id, "Account ${id.take(4)}", accountType = "CHECKING", currency = currencies.random(random),
                    balanceMinor = balance, createdAtEpochMs = at, updatedAtEpochMs = at,
                )
            )
            db.ensureOpeningBalances()
            opening[id] = balance
        }

        suspend fun record() {
            val from = account()
            val others = accounts().filter { it.id != from.id }
            val type = listOf("EXPENSE", "EXPENSE", "INCOME", "TRANSFER").random(random)
            val transfer = type == "TRANSFER" && others.isNotEmpty()
            val value = amount()
            val at = tick()
            db.recordTransactionAtomic(
                TransactionEntity(
                    id = uuid(random), accountId = from.id,
                    transferAccountId = if (transfer) others.random(random).id else null,
                    txType = if (transfer) "TRANSFER" else if (type == "INCOME") "INCOME" else "EXPENSE",
                    amountMinor = if (type == "INCOME" || transfer) value else -value, currency = from.currency,
                    merchant = "m", occurredAtEpochMs = at - random.nextLong(0, 20 * day), createdAtEpochMs = at,
                    updatedAtEpochMs = at,
                )
            )
        }

        suspend fun edit() {
            val row = live().randomOrNull(random) ?: return
            val target = if (random.nextBoolean()) account().id else row.accountId
            val type = if (random.nextInt(8) == 0 && row.txType != "TRANSFER") {
                if (row.txType == "INCOME") "EXPENSE" else "INCOME"
            } else {
                row.txType
            }
            val value = if (random.nextBoolean()) amount() else abs(row.amountMinor)
            val destination = row.transferAccountId
            val ok = db.confirmOrUpdateTransactionAtomic(
                txId = row.id, txType = type, magnitudeMinor = value, currency = row.currency, accountId = target,
                transferAccountId = destination, categoryId = category(type), categoryIdsCsv = "",
                spendingPurpose = "", merchant = "edited", note = "", labelsCsv = "", markConfirmed = true,
                baseCurrency = "INR", nowMs = tick(),
            )
            if (ok && row.linkType == TransactionEntity.LINK_DEBT_OPEN && type == row.txType && row.linkId in debtTotal) {
                if (value != abs(row.amountMinor)) debtTotal[row.linkId] = inDebtCurrency(row.linkId, value, row.currency)
            }
        }

        suspend fun delete() {
            val row = live().randomOrNull(random) ?: return
            db.softDeleteTransactionAtomic(row.id, nowMs = tick())
        }

        private suspend fun inDebtCurrency(debtId: String, value: Long, currency: String) =
            FxConverter.convertMinor(value, currency, db.debtDao().getById(debtId)!!.currency)

        suspend fun addDebt() {
            val id = uuid(random)
            val total = amount()
            val acc = account()
            val at = tick()
            db.createDebtAtomic(
                DebtEntity(
                    id, "P", if (random.nextBoolean()) "LENT" else "BORROWED", total, total, acc.currency, acc.id,
                    createdAtEpochMs = at, updatedAtEpochMs = at,
                ),
                createInitialTransaction = random.nextBoolean(),
            )
            debtTotal[id] = total
            debtPaidOutside[id] = 0L
        }

        suspend fun repay() {
            val debt = db.debtDao().getAllActive().randomOrNull(random) ?: return
            val value = amount()
            val withRecord = random.nextBoolean()
            val acc = account()
            val applied = minOf(value, debt.remainingAmountMinor)
            val done = db.recordDebtRepaymentAtomic(debt.id, value, acc.id, withRecord, nowMs = tick())
            if (done && !withRecord) debtPaidOutside[debt.id] = debtPaidOutside.getValue(debt.id) + applied
        }

        suspend fun editDebt() {
            val debt = db.debtDao().getAllActive().randomOrNull(random) ?: return
            val total = if (random.nextBoolean()) amount() else debt.totalAmountMinor
            val direction = if (random.nextInt(4) == 0) "BORROWED" else debt.direction
            val result = db.updateDebtAtomic(
                debt.id, "Q", direction, total, if (random.nextBoolean()) account().id else debt.accountId, null, "",
                nowMs = tick(),
            )
            if (result == LedgerDatabase.DebtUpdateResult.SAVED) debtTotal[debt.id] = total
        }

        suspend fun addGoal() {
            val id = uuid(random)
            val saved = amount()
            val at = tick()
            db.savingsGoalDao().upsert(
                SavingsGoalEntity(
                    id, "G", 1_000_000L, saved, accounts().random(random).currency, createdAtEpochMs = at,
                    updatedAtEpochMs = at, unlinkedSavedMinor = saved,
                )
            )
            goalOutside[id] = saved
        }

        suspend fun contribute() {
            val goal = db.savingsGoalDao().getAllActive().randomOrNull(random) ?: return
            val value = amount()
            val deduct = random.nextBoolean()
            val done = db.addGoalContributionAtomic(goal.id, value, account().id, deduct, nowMs = tick())
            if (done && !deduct) goalOutside[goal.id] = goalOutside.getValue(goal.id) + value
        }

        suspend fun editGoal() {
            val goal = db.savingsGoalDao().getAllActive().randomOrNull(random) ?: return
            val saved = amount()
            db.updateSavingsGoalAtomic(goal.copy(savedAmountMinor = saved, updatedAtEpochMs = tick()))
            val linked = live().filter { it.linkType == TransactionEntity.LINK_GOAL && it.linkId == goal.id }
                .sumOf { FxConverter.convertMinor(abs(it.amountMinor), it.currency, goal.currency) }
            goalOutside[goal.id] = saved - linked
        }

        suspend fun bill() {
            val at = tick()
            val existing = db.plannedPaymentDao().getAllActive()
            if (existing.size < 3) {
                db.plannedPaymentDao().upsert(
                    PlannedPaymentEntity(
                        id = uuid(random), accountId = account().id, title = "Bill", amountMinor = amount(),
                        currency = "INR", cadence = listOf("WEEKLY", "MONTHLY").random(random),
                        nextDueAtEpochMs = at - random.nextLong(0, 60 * day), autoPay = random.nextBoolean(),
                        createdAtEpochMs = at, updatedAtEpochMs = at,
                    )
                )
            } else {
                val item = existing.random(random)
                when (random.nextInt(4)) {
                    0 -> db.processDueAutoPayPlannedPayments(at)
                    1 -> db.recordWaitingPlannedAtomic(item.id, at)
                    2 -> db.skipWaitingPlannedAtomic(item.id, at)
                    else -> db.executePlannedPaymentAtomic(item.id, null, at)
                }
            }
        }

        suspend fun removeAccount() {
            val all = accounts()
            if (all.size < 3) return addAccount()
            val source = all.random(random)
            val target = if (random.nextBoolean()) all.filter { it.id != source.id }.random(random) else null
            // Accounts that arrived from the other phone have no entry; only single-phone runs use these.
            val sourceOpening = opening[source.id] ?: 0L
            val done = db.deleteAccountAtomic(source.id, target?.id, nowMs = tick())
            if (done && target != null) {
                opening[target.id] = (opening[target.id] ?: 0L) +
                    FxConverter.convertMinor(sourceOpening, source.currency, target.currency)
                opening[source.id] = 0L
            }
        }

        suspend fun clearHistory() {
            // What the cleared records had paid or saved stays with the debt or goal.
            live().filter { it.linkType == TransactionEntity.LINK_DEBT_REPAYMENT && it.linkId in debtPaidOutside }
                .forEach {
                    debtPaidOutside[it.linkId] = debtPaidOutside.getValue(it.linkId) +
                        inDebtCurrency(it.linkId, abs(it.amountMinor), it.currency)
                }
            live().filter { it.linkType == TransactionEntity.LINK_GOAL && it.linkId in goalOutside }.forEach {
                val goal = db.savingsGoalDao().getById(it.linkId)!!
                goalOutside[it.linkId] = goalOutside.getValue(it.linkId) +
                    FxConverter.convertMinor(abs(it.amountMinor), it.currency, goal.currency)
            }
            db.clearSelectedDataAtomic(
                setOf(ClearDataSection.CONFIRMED_TRANSACTIONS), defaultCurrency = "INR", nowMs = tick(),
            )
        }

        /** Every figure the app shows, recomputed from first principles. */
        suspend fun check(label: String) {
            val rows = live()
            val allAccounts = db.accountDao().getAllIncludingDeleted()
            val ids = allAccounts.mapTo(HashSet()) { it.id }
            assertTrue("$label: record without an account", rows.all { it.accountId in ids })
            if (currencies.size == 1) {
                for (account in allAccounts.filter { it.id in opening }) {
                    val moved = rows.sumOf { tx ->
                        var effect = 0L
                        if (tx.accountId == account.id) {
                            effect += if (tx.txType == "INCOME") abs(tx.amountMinor) else -abs(tx.amountMinor)
                        }
                        if (tx.txType == "TRANSFER" && tx.transferAccountId == account.id) effect += abs(tx.amountMinor)
                        effect
                    }
                    assertEquals("$label: balance of ${account.name}", opening.getValue(account.id) + moved, account.balanceMinor)
                }
            }
            for (account in allAccounts) {
                val start = account.openingBalanceMinor ?: continue
                val moved = rows.sumOf { tx ->
                    (if (tx.accountId == account.id) tx.appliedMinor ?: 0L else 0L) +
                        (if (tx.transferAccountId == account.id) tx.appliedTransferMinor ?: 0L else 0L)
                }
                assertEquals("$label: derived balance of ${account.name}", start + moved, account.balanceMinor)
            }
            for (debt in db.debtDao().getAllActive()) {
                val repaid = rows.filter { it.linkType == TransactionEntity.LINK_DEBT_REPAYMENT && it.linkId == debt.id }
                    .sumOf { FxConverter.convertMinor(abs(it.amountMinor), it.currency, debt.currency) }
                val total = debtTotal.getValue(debt.id)
                val remaining = (total - debtPaidOutside.getValue(debt.id) - repaid).coerceIn(0L, total)
                assertEquals("$label: debt total", total, debt.totalAmountMinor)
                assertEquals("$label: debt remaining", remaining, debt.remainingAmountMinor)
                assertEquals("$label: debt status", if (remaining == 0L) "CLOSED" else "ACTIVE", debt.status)
            }
            for (goal in db.savingsGoalDao().getAllActive()) {
                val linked = rows.filter { it.linkType == TransactionEntity.LINK_GOAL && it.linkId == goal.id }
                    .sumOf { FxConverter.convertMinor(abs(it.amountMinor), it.currency, goal.currency) }
                assertEquals("$label: goal saved", maxOf(0L, goalOutside.getValue(goal.id) + linked), goal.savedAmountMinor)
            }
        }

        /** What must hold on any phone, whatever arrived from the other one. */
        suspend fun checkConsistency(label: String) {
            val rows = live()
            val allAccounts = db.accountDao().getAllIncludingDeleted()
            val ids = allAccounts.mapTo(HashSet()) { it.id }
            assertTrue("$label: record without an account", rows.all { it.accountId in ids })
            for (account in allAccounts) {
                val start = account.openingBalanceMinor ?: continue
                val moved = rows.sumOf { tx ->
                    (if (tx.accountId == account.id) tx.appliedMinor ?: 0L else 0L) +
                        (if (tx.transferAccountId == account.id) tx.appliedTransferMinor ?: 0L else 0L)
                }
                assertEquals("$label: balance of ${account.name}", start + moved, account.balanceMinor)
            }
            for (debt in db.debtDao().getAllActive()) {
                val repaid = rows.filter { it.linkType == TransactionEntity.LINK_DEBT_REPAYMENT && it.linkId == debt.id }
                    .sumOf { FxConverter.convertMinor(abs(it.amountMinor), it.currency, debt.currency) }
                val remaining = (debt.totalAmountMinor - (debt.unlinkedPaidMinor ?: 0L) - repaid)
                    .coerceIn(0L, debt.totalAmountMinor)
                assertEquals("$label: debt remaining", remaining, debt.remainingAmountMinor)
            }
        }

        suspend fun step(index: Int) {
            val actions: List<Pair<String, suspend () -> Unit>> = listOf(
                "record" to ::record, "record" to ::record, "record" to ::record, "edit" to ::edit, "edit" to ::edit,
                "delete" to ::delete, "addDebt" to ::addDebt, "repay" to ::repay, "repay" to ::repay,
                "editDebt" to ::editDebt, "addGoal" to ::addGoal, "contribute" to ::contribute,
                "editGoal" to ::editGoal, "bill" to ::bill, "bill" to ::bill, "removeAccount" to ::removeAccount,
            )
            val (name, action) = if (random.nextInt(60) == 0) {
                "clearHistory" to suspend { clearHistory() }
            } else {
                actions.random(random)
            }
            history += name
            action()
            check("step $index after ${history.takeLast(6)}")
        }
    }

    private suspend fun backupRoundTrip(books: Books) {
        val source = books.db
        val json = LedgerSyncRepository(context, source, vault).exportVaultJson()
        val copy = database()
        LedgerSyncRepository(context, copy, vault)
            .importExternalDataOffline(json.toByteArray(), defaultCurrency = "INR", replaceExisting = true)
        val restored = copy.transactionDao().getAllActive().associateBy { it.id }
        for (row in source.transactionDao().getAllActive()) {
            val other = restored[row.id]
            assertEquals("backup lost or changed a record", row.amountMinor to row.accountId, other?.amountMinor to other?.accountId)
            assertTrue("backup lost the account of a record", copy.accountDao().getById(row.accountId) != null)
        }
        assertEquals(source.transactionDao().getAllActive().size, restored.size)
        assertEquals(
            source.accountDao().getAllActive().associate { it.id to it.balanceMinor },
            copy.accountDao().getAllActive().associate { it.id to it.balanceMinor }.filterKeys { id ->
                source.accountDao().getById(id) != null
            },
        )
        assertEquals(
            source.debtDao().getAllActive().associate { it.id to (it.totalAmountMinor to it.remainingAmountMinor) },
            copy.debtDao().getAllActive().associate { it.id to (it.totalAmountMinor to it.remainingAmountMinor) },
        )
        assertEquals(
            source.savingsGoalDao().getAllActive().associate { it.id to it.savedAmountMinor },
            copy.savingsGoalDao().getAllActive().associate { it.id to it.savedAmountMinor },
        )
    }

    private suspend fun randomRun(seed: Int, currencies: List<String>) {
        val books = Books(database(), Random(seed), currencies)
        books.db.accountDao().getAllActive().forEach { books.opening[it.id] = it.balanceMinor }
        if (currencies.size > 1) books.opening.clear()
        books.db.ensureOpeningBalances()
        repeat(3) { books.addAccount() }
        if (currencies.size > 1) books.opening[SeedData.starterCategories(0L).first().id] = 0L
        books.db.accountDao().getAllActive().forEach { books.opening.putIfAbsent(it.id, it.balanceMinor) }
        repeat(250) { books.step(it) }
        backupRoundTrip(books)
    }

    @Test
    fun booksBalanceThroughRandomUseInOneCurrency() = runTest {
        for (seed in 1..6) randomRun(seed, listOf("INR"))
    }

    @Test
    fun booksBalanceThroughRandomUseAcrossCurrencies() = runTest {
        for (seed in 101..104) randomRun(seed, listOf("INR", "USD", "JPY"))
    }

    @Test
    fun twoPhonesAlwaysEndUpWithTheSameBooks() = runTest(timeout = 20.minutes) {
        for (seed in 1..6) {
            val cloud = FakeCloud().apply { activeUser = "user-$seed" }
            try {
                val random = Random(seed)
                val phones = listOf(Books(database(), random, listOf("INR")), Books(database(), random, listOf("INR")))
                val state = HashMap<LedgerDatabase, Triple<String?, String?, String?>>()
                suspend fun sync(books: Books) {
                    val (user, mark, cursor) = state[books.db] ?: Triple(null, null, null)
                    vault.update {
                        it.copy(
                            userId = "user-$seed", accessToken = "t", lastCloudUserId = user,
                            lastSyncWatermarkIso = mark, lastServerCursorIso = cursor,
                        )
                    }
                    // No public-rates source: a test of two phones must not wait on the real internet for every sync.
                    val client = SupabaseSyncClient("http://127.0.0.1:${cloud.server.port}", "k", "", frankfurterUrl = "")
                    val outcome = LedgerSyncRepository(context, books.db, vault, client).syncNow()
                    assertTrue("sync failed: $outcome", outcome is SyncOutcome.Success)
                    vault.read().let {
                        state[books.db] = Triple(it.lastCloudUserId, it.lastSyncWatermarkIso, it.lastServerCursorIso)
                    }
                }
                repeat(3) { phones[0].addAccount() }
                phones.forEach { sync(it) }
                repeat(24) { round ->
                    for (phone in phones) {
                        // Later edits carry later times on whichever phone makes them.
                        phone.clock = maxOf(phones[0].clock, phones[1].clock) + 10
                        repeat(random.nextInt(1, 7)) {
                            when (random.nextInt(14)) {
                                0, 1, 2 -> phone.record()
                                3, 4 -> phone.edit()
                                5 -> phone.delete()
                                6, 7 -> phone.bill()
                                8 -> phone.addDebt()
                                9 -> phone.repay()
                                10 -> phone.editDebt()
                                11 -> if (random.nextInt(3) == 0) phone.removeAccount() else phone.record()
                                12 -> phone.addAccount()
                                else -> phone.record()
                            }
                            phone.checkConsistency("seed $seed round $round after an action")
                        }
                        if (random.nextBoolean()) {
                            sync(phone)
                            phone.checkConsistency("seed $seed round $round after a sync")
                        }
                    }
                    if (round % 4 == 3) {
                        repeat(3) { phones.forEach { sync(it) } }
                        phones.forEach { it.checkConsistency("seed $seed round $round settled") }
                        val bills = phones.map { phone ->
                            phone.db.plannedPaymentDao().getAllActive()
                                .map { listOf(it.id, it.accountId, it.nextDueAtEpochMs, it.autoPay, it.amountMinor) }
                                .sortedBy { it.first().toString() }
                        }
                        assertEquals("seed $seed round $round: bills differ", bills[0], bills[1])
                        val (a, b) = phones.map { phone ->
                            val rows = phone.db.transactionDao().getAllActive()
                                .map { listOf(it.id, it.accountId, it.transferAccountId, it.txType, it.amountMinor) }
                                .sortedBy { it.first().toString() }
                            val balances = phone.db.accountDao().getAllActive().associate { it.id to it.balanceMinor }
                            rows to balances
                        }
                        assertTrue("seed $seed round $round: nothing to compare", a.first.isNotEmpty())
                        assertEquals("seed $seed round $round: records differ", a.first, b.first)
                        assertEquals("seed $seed round $round: balances differ", a.second, b.second)
                    }
                }
            } finally {
                cloud.server.stop()
            }
        }
    }
}
