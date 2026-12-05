package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.dev.DemoData
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.HomeChartData
import com.ledgerflow.app.domain.NetWorth
import com.ledgerflow.app.domain.StatsScope
import com.ledgerflow.app.security.VaultSessionState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Dev build's fake data must be internally consistent, or it would hide real bugs instead of finding them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoDataTest {
    private lateinit var db: LedgerDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun loadsEveryKindOfRecordAndHoldsTheRightOnesForApproval() = runTest {
        val count = DemoData.load(db)
        assertTrue(count > 100)
        assertEquals(8, db.accountDao().getAllActive().count { it.id.startsWith(DemoData.PREFIX) })
        val pending = db.transactionDao().observePendingReview().first()
        assertEquals(7, pending.size)
        assertTrue(pending.any { it.accountId.isBlank() })
        assertTrue(pending.any { it.pendingOrigin() == TransactionEntity.ORIGIN_SMART_PASTE })
        assertTrue(pending.any { it.pendingOrigin() == TransactionEntity.ORIGIN_MANUAL })
        assertTrue(pending.any { it.isRefundOrReversal })
        assertTrue(db.budgetDao().getAllActive().size >= 5)
        assertTrue(db.plannedPaymentDao().getAllActive().size >= 5)
        assertTrue(db.holdingDao().getAllActive().size >= 5)
        assertTrue(db.debtDao().getAllActive().size >= 4)
        assertTrue(db.savingsGoalDao().getAllActive().size >= 4)
        assertTrue(db.shoppingListDao().getAllActive().size >= 3)
        assertTrue(db.reminderDao().getAllActive().size >= 8)
    }

    @Test
    fun balancesAddUpAndHeldRecordsMoveNothing() = runTest {
        DemoData.load(db)
        val accounts = db.accountDao().getAllActive().filter { it.id.startsWith(DemoData.PREFIX) }
        val all = db.transactionDao().getAllActive()
        accounts.forEach { account ->
            val own = all.filter { it.accountId == account.id || it.transferAccountId == account.id }
            val moved = own.filter { !it.isCapturedAwaitingReview() }.sumOf { tx ->
                when {
                    tx.accountId == account.id && tx.txType != "TRANSFER" -> tx.appliedMinor ?: 0L
                    tx.accountId == account.id -> -(tx.appliedMinor?.let { kotlin.math.abs(it) } ?: 0L)
                    else -> tx.appliedTransferMinor ?: 0L
                }
            }
            assertEquals(account.name, (account.openingBalanceMinor ?: 0L) + moved, account.balanceMinor)
        }
    }

    @Test
    fun statisticsAndChartsWorkOnTheFakeData() = runTest {
        DemoData.load(db)
        val accounts = db.accountDao().getAllActive()
        val all = db.transactionDao().getAllActive()
        val scoped = StatsScope.transactions(all, accounts)
        val now = System.currentTimeMillis()
        // The "left out of stats" account never reaches spending figures; the future record never counts.
        assertTrue(scoped.none { it.accountId == DemoData.PREFIX + "old" })
        assertTrue(HomeChartData.monthly(scoped, "INR", now).any { it.outflowMinor > 0L && it.inflowMinor > 0L })
        assertTrue(HomeChartData.topMerchants(scoped, "INR", now, now - 90 * 86_400_000L).isNotEmpty())
        assertTrue(HomeChartData.topMerchants(scoped, "INR", now, now - 90 * 86_400_000L).none { it.first.contains("future", true) })
        assertTrue(NetWorth.minor(accounts, "INR") != 0L)
        val dash = AnalyticsCalculator.computeDashboard(accounts, scoped, "INR", now - 30 * 86_400_000L)
        assertTrue(dash.outflowMinor > 0L)
    }

    @Test
    fun aGoalContributionIsCountedInItsGoal() = runTest {
        DemoData.load(db)
        val goal = db.savingsGoalDao().getById(DemoData.PREFIX + "goal_goa")!!
        // 18,000 saved by hand plus the 2,000 contribution recorded against the goal.
        assertEquals(2_000_000L, goal.savedAmountMinor)
    }

    @Test
    fun loadingTwiceDoesNotDoubleAndRemovingLeavesTheTestersOwnDataAlone() = runTest {
        com.ledgerflow.app.data.local.SeedData.ensureMinimalSetup(db, "INR")
        val mine = db.accountDao().getAllActive().filter { !it.id.startsWith(DemoData.PREFIX) }
        DemoData.load(db)
        val first = db.transactionDao().getAllActive().size
        DemoData.load(db)
        assertEquals(first, db.transactionDao().getAllActive().size)
        DemoData.remove(db)
        assertTrue(db.accountDao().getAllActive().none { it.id.startsWith(DemoData.PREFIX) })
        assertTrue(db.transactionDao().getAllActive().isEmpty())
        assertEquals(mine.map { it.id }, db.accountDao().getAllActive().map { it.id })
    }

    @Test
    fun fingerprintUnlockIsOnByDefaultAndOldSavedStateStillReads() {
        assertTrue(VaultSessionState().biometricUnlock)
        val old = Json { ignoreUnknownKeys = true }.decodeFromString(VaultSessionState.serializer(), """{"appLockEnabled":true}""")
        assertTrue(old.biometricUnlock)
        assertTrue(old.appLockEnabled)
    }
}
