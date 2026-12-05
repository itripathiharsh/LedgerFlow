package com.ledgerflow.app

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.LedgerDatabase.DebtUpdateResult
import com.ledgerflow.app.domain.DebtListRules
import com.ledgerflow.app.domain.UpiLink
import com.ledgerflow.app.domain.takeWhole
import com.ledgerflow.app.util.UpiIntents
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId

/** Regression tests for audit report 04 (debts, split a bill, UPI). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DebtsFixTest {
    private lateinit var context: Context
    private lateinit var db: LedgerDatabase
    private val t0 = 1_700_000_000_000L
    private val day = 86_400_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun account(id: String) = AccountEntity(
        id = id, name = id, currency = "INR", balanceMinor = 100_000L, openingBalanceMinor = 100_000L,
        createdAtEpochMs = t0, updatedAtEpochMs = t0, pendingSync = false,
    )

    private suspend fun lend(withOpening: Boolean, account: String = "bank"): DebtEntity {
        val debt = DebtEntity(
            id = "d1", personName = "Ravi", direction = "LENT", totalAmountMinor = 10_000L, remainingAmountMinor = 10_000L,
            currency = "INR", accountId = account, createdAtEpochMs = t0, updatedAtEpochMs = t0,
        )
        assertTrue(db.createDebtAtomic(debt, createInitialTransaction = withOpening))
        return debt
    }

    private suspend fun balance(id: String) = db.accountDao().getById(id)!!.balanceMinor

    private suspend fun edit(account: String?, total: Long = 10_000L, direction: String = "LENT", createOpening: Boolean = false) =
        db.updateDebtAtomic("d1", "Ravi", direction, total, account, null, "", t0 + 5, createOpening)

    // D4 ---------------------------------------------------------------------------------------------------

    @Test
    fun d4_choosingNoneRemovesTheOpeningEntryAndRestoresTheBalance() = runTest {
        db.accountDao().upsert(account("bank"))
        lend(withOpening = true)
        assertEquals(90_000L, balance("bank"))

        assertEquals(DebtUpdateResult.SAVED, edit(account = null))

        assertEquals(100_000L, balance("bank"))
        assertNull(db.debtDao().getById("d1")!!.accountId)
        assertTrue(db.transactionDao().getLinked().none { it.linkId == "d1" })
    }

    @Test
    fun d4_noneKeepsPartRepaymentsAndTheDebtRemaining() = runTest {
        db.accountDao().upsert(account("bank"))
        lend(withOpening = true)
        assertTrue(db.recordDebtRepaymentAtomic("d1", 4_000L, "bank", true, t0 + 1))
        assertEquals(94_000L, balance("bank"))

        assertEquals(DebtUpdateResult.SAVED, edit(account = null))

        // Only the opening entry went; the repayment is real money that came in.
        assertEquals(104_000L, balance("bank"))
        assertEquals(6_000L, db.debtDao().getById("d1")!!.remainingAmountMinor)
    }

    @Test
    fun d4_aDebtWithoutAnOpeningEntryCanGetOneLater() = runTest {
        db.accountDao().upsert(account("bank"))
        lend(withOpening = false)
        assertEquals(100_000L, balance("bank"))

        assertEquals(DebtUpdateResult.SAVED, edit(account = "bank", createOpening = true))
        assertEquals(90_000L, balance("bank"))
        // Saving again does not post a second one.
        assertEquals(DebtUpdateResult.SAVED, edit(account = "bank", createOpening = true))
        assertEquals(90_000L, balance("bank"))
        assertEquals(1, db.transactionDao().getLinked().count { it.linkId == "d1" })
    }

    @Test
    fun d4_changingTheAccountStillMovesTheOpeningEntry() = runTest {
        db.accountDao().upsert(account("bank"))
        db.accountDao().upsert(account("cash"))
        lend(withOpening = true)
        assertEquals(DebtUpdateResult.SAVED, edit(account = "cash"))
        assertEquals(100_000L, balance("bank"))
        assertEquals(90_000L, balance("cash"))
    }

    // D3 / D8 ----------------------------------------------------------------------------------------------

    @Test
    fun d3_aDirectionSwapOnAPartRepaidDebtIsRefusedAndChangesNothing() = runTest {
        db.accountDao().upsert(account("bank"))
        lend(withOpening = true)
        db.recordDebtRepaymentAtomic("d1", 1_000L, "bank", true, t0 + 1)
        assertEquals(DebtUpdateResult.DIRECTION_LOCKED, edit("bank", total = 20_000L, direction = "BORROWED"))
        assertEquals(10_000L, db.debtDao().getById("d1")!!.totalAmountMinor)
    }

    @Test
    fun d8_aTotalBelowWhatIsRepaidIsRefusedInsteadOfSilentlySettling() = runTest {
        db.accountDao().upsert(account("bank"))
        lend(withOpening = true)
        db.recordDebtRepaymentAtomic("d1", 6_000L, "bank", true, t0 + 1)
        assertEquals(DebtUpdateResult.TOTAL_BELOW_REPAID, edit("bank", total = 5_000L))
        val debt = db.debtDao().getById("d1")!!
        assertEquals(10_000L, debt.totalAmountMinor)
        assertEquals("ACTIVE", debt.status)
        // Exactly what was repaid is allowed and settles the debt on purpose.
        assertEquals(DebtUpdateResult.SAVED, edit("bank", total = 6_000L))
        assertEquals("CLOSED", db.debtDao().getById("d1")!!.status)
    }

    // D5 ---------------------------------------------------------------------------------------------------

    @Test
    fun d5_noPaymentAppMeansNoHandler_andAnInstalledOneIsFound() {
        val link = UpiLink.build("ravi@upi", "Ravi", 5_000L, "x")!!
        val pay = UpiIntents.payIntent(link)
        assertEquals("upi", pay.data!!.scheme)
        assertFalse(UpiIntents.hasHandler(context.packageManager, pay))

        val info = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = "com.fake.pay"; name = "com.fake.pay.Pay" }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(Intent(Intent.ACTION_VIEW, pay.data), info)
        assertTrue(UpiIntents.hasHandler(context.packageManager, pay))
    }

    @Test
    fun d5_theManifestDeclaresTheUpiQuery() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("<queries>") && manifest.contains("android:scheme=\"upi\""))
    }

    // D16 --------------------------------------------------------------------------------------------------

    @Test
    fun d16_overdueIsFlaggedAndDueDebtsComeFirst() {
        val zone = ZoneId.of("UTC")
        fun d(id: String, due: Long?, remaining: Long = 100L, updated: Long = 0L) = DebtEntity(
            id = id, personName = id, direction = "LENT", totalAmountMinor = 100L, remainingAmountMinor = remaining,
            currency = "INR", dueAtEpochMs = due, createdAtEpochMs = 0L, updatedAtEpochMs = updated,
            status = if (remaining <= 0L) "CLOSED" else "ACTIVE",
        )
        val now = t0
        assertTrue(DebtListRules.isOverdue(d("late", now - 2 * day), now, zone))
        assertFalse(DebtListRules.isOverdue(d("today", now), now, zone))
        assertFalse(DebtListRules.isOverdue(d("later", now + 2 * day), now, zone))
        assertFalse(DebtListRules.isOverdue(d("settled", now - 2 * day, remaining = 0L), now, zone))
        assertFalse(DebtListRules.isOverdue(d("none", null), now, zone))

        val order = DebtListRules.ordered(
            listOf(d("none-old", null, updated = 1), d("later", now + 5 * day), d("none-new", null, updated = 9), d("late", now - day))
        ).map { it.id }
        assertEquals(listOf("late", "later", "none-new", "none-old"), order)
    }

    // D17 --------------------------------------------------------------------------------------------------

    @Test
    fun d17_aLongNameNeverCutsAnEmojiInHalf() {
        val name = "a".repeat(49) + "\uD83D\uDE00" + "tail"
        assertEquals("a".repeat(49), takeWhole(name, 50))
        assertEquals("short", takeWhole("short", 50))
        val link = UpiLink.build("ravi@upi", name, 100L, "ok")!!
        assertFalse(link.contains("%EF%BF%BD") || link.contains("%3F"))
        assertNotNull(link)
    }
}
