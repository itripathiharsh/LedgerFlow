package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.adjustAccountBalanceAtomic
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.AnalyticsRangePreset
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.NetWorth
import com.ledgerflow.app.domain.StatsScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/**
 * Quality gate (audit themes 4 and 6): random sequences of everything that moves money must keep
 *  - every account balance == opening balance + what its live records applied, after every single step;
 *  - (one currency) the balance also equals the opening balance plus the raw signed record amounts, worked
 *    out here independently of the app;
 *  - a payment waiting for review moves no balance until it is confirmed;
 *  - net worth identical on Home, Accounts, Analytics and the shared [NetWorth] definition, even when some
 *    accounts are excluded from statistics.
 * Deterministic (fixed seeds) and small enough to run in seconds; LedgerInvariantTest is the long soak.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoneyInvariantPropertyTest {
    private lateinit var context: Context
    private val databases = mutableListOf<LedgerDatabase>()
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        FxConverter.resetToBaselineForTests()
    }

    @After
    fun tearDown() {
        databases.forEach { it.close() }
        FxConverter.resetToBaselineForTests()
    }

    private suspend fun database(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases += db
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = now - 400 * day)
        return db
    }

    private inner class Run(val db: LedgerDatabase, val random: Random, val currencies: List<String>) {
        var clock = now - 300 * day
        val opening = HashMap<String, Long>()
        val history = mutableListOf<String>()
        private var fingerprintSeq = 0

        fun tick() = ++clock
        fun uuid() = UUID(random.nextLong(), random.nextLong()).toString()
        fun amount() = random.nextLong(100, 400_000)
        suspend fun accounts() = db.accountDao().getAllActive()
        suspend fun live() = db.transactionDao().getAllActive()
        suspend fun account() = accounts().random(random)
        fun category(type: String) = SeedData.starterCategories(0L).first { it.kind == if (type == "INCOME") "INCOME" else "EXPENSE" }.id

        suspend fun addAccount() {
            val balance = random.nextLong(-50_000, 3_000_000)
            val at = tick()
            val id = uuid()
            db.accountDao().upsert(
                AccountEntity(
                    id, "Account ${id.take(4)}", accountType = "CHECKING", currency = currencies.random(random),
                    balanceMinor = balance, createdAtEpochMs = at, updatedAtEpochMs = at,
                    excludeFromStats = random.nextInt(4) == 0,
                ),
            )
            db.ensureOpeningBalances()
            opening[id] = balance
        }

        suspend fun record() {
            val from = account()
            val others = accounts().filter { it.id != from.id }
            val kind = listOf("EXPENSE", "EXPENSE", "INCOME", "TRANSFER").random(random)
            val transfer = kind == "TRANSFER" && others.isNotEmpty()
            val value = amount()
            val at = tick()
            db.recordTransactionAtomic(
                TransactionEntity(
                    id = uuid(), accountId = from.id, transferAccountId = if (transfer) others.random(random).id else null,
                    txType = if (transfer) "TRANSFER" else if (kind == "INCOME") "INCOME" else "EXPENSE",
                    amountMinor = if (kind == "INCOME" || transfer) value else -value, currency = from.currency,
                    merchant = "m", categoryId = category(kind), occurredAtEpochMs = at - random.nextLong(0, 20 * day),
                    createdAtEpochMs = at, updatedAtEpochMs = at,
                ),
            )
        }

        /** A payment seen in a notification: waiting for review, so it must not move the balance yet. */
        suspend fun capturePending() {
            val from = account()
            val at = tick()
            db.recordTransactionAtomic(
                TransactionEntity(
                    id = uuid(), accountId = from.id, txType = "EXPENSE", amountMinor = -amount(), currency = from.currency,
                    merchant = "Detected", occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
                    reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW, notificationFingerprint = "fp-${fingerprintSeq++}",
                ),
            )
        }

        suspend fun confirmPending() {
            val row = live().filter { it.isCapturedAwaitingReview() }.randomOrNull(random) ?: return
            db.confirmOrUpdateTransactionAtomic(
                txId = row.id, txType = "EXPENSE", magnitudeMinor = if (random.nextBoolean()) abs(row.amountMinor) else amount(),
                currency = row.currency, accountId = row.accountId, transferAccountId = null, categoryId = category("EXPENSE"),
                categoryIdsCsv = "", spendingPurpose = "", merchant = "ok", note = "", labelsCsv = "", markConfirmed = true,
                baseCurrency = "INR", nowMs = tick(),
            )
        }

        suspend fun edit() {
            val row = live().filter { !it.isCapturedAwaitingReview() }.randomOrNull(random) ?: return
            val target = if (random.nextBoolean()) account().id else row.accountId
            val type = if (random.nextInt(8) == 0 && row.txType != "TRANSFER") {
                if (row.txType == "INCOME") "EXPENSE" else "INCOME"
            } else row.txType
            db.confirmOrUpdateTransactionAtomic(
                txId = row.id, txType = type, magnitudeMinor = if (random.nextBoolean()) amount() else abs(row.amountMinor),
                currency = row.currency, accountId = target, transferAccountId = row.transferAccountId, categoryId = category(type),
                categoryIdsCsv = "", spendingPurpose = "", merchant = "edited", note = "", labelsCsv = "", markConfirmed = true,
                baseCurrency = "INR", nowMs = tick(),
            )
        }

        suspend fun delete() {
            val row = live().randomOrNull(random) ?: return
            db.softDeleteTransactionAtomic(row.id, nowMs = tick())
        }

        suspend fun adjust() {
            val acc = account()
            db.adjustAccountBalanceAtomic(acc.id, random.nextLong(-100_000, 2_000_000), nowMs = tick())
        }

        suspend fun addDebt() {
            val total = amount()
            val acc = account()
            val at = tick()
            db.createDebtAtomic(
                DebtEntity(uuid(), "P", if (random.nextBoolean()) "LENT" else "BORROWED", total, total, acc.currency, acc.id, createdAtEpochMs = at, updatedAtEpochMs = at),
                createInitialTransaction = random.nextBoolean(),
            )
        }

        suspend fun repay() {
            val debt = db.debtDao().getAllActive().randomOrNull(random) ?: return
            db.recordDebtRepaymentAtomic(debt.id, amount(), account().id, random.nextBoolean(), nowMs = tick())
        }

        suspend fun addGoal() {
            val at = tick()
            db.savingsGoalDao().upsert(
                SavingsGoalEntity(uuid(), "G", 1_000_000L, 0L, accounts().random(random).currency, createdAtEpochMs = at, updatedAtEpochMs = at),
            )
        }

        suspend fun contribute() {
            val goal = db.savingsGoalDao().getAllActive().randomOrNull(random) ?: return
            db.addGoalContributionAtomic(goal.id, amount(), account().id, random.nextBoolean(), nowMs = tick())
        }

        suspend fun bill() {
            val at = tick()
            val existing = db.plannedPaymentDao().getAllActive()
            if (existing.size < 3) {
                db.plannedPaymentDao().upsert(
                    PlannedPaymentEntity(
                        id = uuid(), accountId = account().id, title = "Bill", amountMinor = amount(), currency = "INR",
                        cadence = listOf("WEEKLY", "MONTHLY").random(random), nextDueAtEpochMs = at - random.nextLong(0, 60 * day),
                        autoPay = random.nextBoolean(), createdAtEpochMs = at, updatedAtEpochMs = at,
                    ),
                )
            } else {
                db.executePlannedPaymentAtomic(existing.random(random).id, null, at)
            }
        }

        suspend fun removeAccount() {
            val all = accounts()
            if (all.size < 3) return addAccount()
            val source = all.random(random)
            val target = if (random.nextBoolean()) all.filter { it.id != source.id }.random(random) else null
            val sourceOpening = opening[source.id] ?: 0L
            val done = db.deleteAccountAtomic(source.id, target?.id, nowMs = tick())
            if (done && target != null) {
                opening[target.id] = (opening[target.id] ?: 0L) + FxConverter.convertMinor(sourceOpening, source.currency, target.currency)
                opening[source.id] = 0L
            }
        }

        suspend fun step(index: Int) {
            val actions: List<Pair<String, suspend () -> Unit>> = listOf(
                "record" to ::record, "record" to ::record, "record" to ::record, "capturePending" to ::capturePending,
                "confirmPending" to ::confirmPending, "edit" to ::edit, "edit" to ::edit, "delete" to ::delete,
                "adjust" to ::adjust, "addDebt" to ::addDebt, "repay" to ::repay, "addGoal" to ::addGoal,
                "contribute" to ::contribute, "bill" to ::bill, "removeAccount" to ::removeAccount, "addAccount" to ::addAccount,
            )
            val (name, action) = actions.random(random)
            history += name
            action()
            check("step $index after ${history.takeLast(6)}", deep = index % 15 == 0)
        }

        suspend fun check(label: String, deep: Boolean) {
            val rows = live()
            val all = db.accountDao().getAllIncludingDeleted()
            val ids = all.mapTo(HashSet()) { it.id }
            assertTrue("$label: record without an account", rows.all { it.accountId in ids })

            // A payment waiting for review has applied nothing.
            rows.filter { it.isCapturedAwaitingReview() }.forEach { assertNull("$label: pending row applied money", it.appliedMinor) }

            // balance == opening + the amounts the live records applied.
            for (account in all) {
                val start = account.openingBalanceMinor ?: continue
                val moved = rows.sumOf { tx ->
                    (if (tx.accountId == account.id) tx.appliedMinor ?: 0L else 0L) +
                        (if (tx.transferAccountId == account.id) tx.appliedTransferMinor ?: 0L else 0L)
                }
                assertEquals("$label: balance of ${account.name}", start + moved, account.balanceMinor)
            }
            // One currency: the same figure from the raw signed amounts, independent of the app's bookkeeping.
            if (currencies.size == 1) {
                for (account in all.filter { it.id in opening }) {
                    val moved = rows.filter { !it.isCapturedAwaitingReview() }.sumOf { tx ->
                        var effect = 0L
                        if (tx.accountId == account.id) effect += if (tx.txType == "INCOME") abs(tx.amountMinor) else -abs(tx.amountMinor)
                        if (tx.txType == "TRANSFER" && tx.transferAccountId == account.id) effect += abs(tx.amountMinor)
                        effect
                    }
                    assertEquals("$label: independent balance of ${account.name}", opening.getValue(account.id) + moved, account.balanceMinor)
                }
            }
            if (deep) checkNetWorth(label, rows, all)
        }

        suspend fun checkNetWorth(label: String, rows: List<TransactionEntity>, all: List<AccountEntity>) {
            val active = all.filter { it.deletedAtEpochMs == null }
            val expected = active.sumOf { FxConverter.convertMinor(it.balanceMinor, it.currency, "INR") }
            val shared = NetWorth.minor(active, "INR")
            val accountsScreen = AnalyticsCalculator.computeAccountSummary(active, "INR").netWorthMinor
            val home = AnalyticsCalculator.computeDashboard(active, rows, "INR", now - 30 * day).netWorthMinor
            val analytics = AnalyticsEngine.computeFullAnalytics(
                accounts = StatsScope.accounts(active), categories = emptyList(),
                transactions = StatsScope.transactions(rows, all), planned = emptyList(), holdings = emptyList(),
                baseCurrency = "INR", range = AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, now),
                nowMs = now, ledgerAccounts = active, ledgerTransactions = rows,
            ).financialHealth.netWorthMinor
            assertEquals("$label: NetWorth vs the sum of balances", expected, shared)
            assertEquals("$label: Accounts screen net worth", expected, accountsScreen)
            assertEquals("$label: Home net worth", expected, home)
            assertEquals("$label: Analytics net worth (excluded accounts must still count)", expected, analytics)
        }
    }

    private suspend fun run(seed: Int, currencies: List<String>, steps: Int) {
        val run = Run(database(), Random(seed), currencies)
        run.db.accountDao().getAllActive().forEach { run.opening[it.id] = it.balanceMinor }
        run.db.ensureOpeningBalances()
        repeat(3) { run.addAccount() }
        run.db.accountDao().getAllActive().forEach { run.opening.putIfAbsent(it.id, it.balanceMinor) }
        repeat(steps) { run.step(it) }
        run.check("final", deep = true)
    }

    @Test
    fun oneCurrencyBooksStayBalancedThroughRandomUse() = runTest {
        for (seed in 11..14) run(seed, listOf("INR"), steps = 110)
    }

    @Test
    fun mixedCurrencyBooksStayBalancedThroughRandomUse() = runTest {
        for (seed in 21..22) run(seed, listOf("INR", "USD", "JPY"), steps = 90)
    }

    @Test
    fun excludedAccountsStillCountInEveryNetWorth() = runTest {
        val db = database()
        val at = now - day
        db.accountDao().upsert(AccountEntity("a1", "Counted", currency = "INR", balanceMinor = 500_000L, createdAtEpochMs = at, updatedAtEpochMs = at))
        db.accountDao().upsert(AccountEntity("a2", "Hidden", currency = "INR", balanceMinor = 250_000L, createdAtEpochMs = at, updatedAtEpochMs = at, excludeFromStats = true))
        db.ensureOpeningBalances()
        val run = Run(db, Random(1), listOf("INR"))
        val all = db.accountDao().getAllActive()
        run.checkNetWorth("fixed", emptyList(), all)
        assertEquals(750_000L + db.accountDao().getAllActive().filter { it.id !in setOf("a1", "a2") }.sumOf { it.balanceMinor }, NetWorth.minor(all, "INR"))
    }
}
