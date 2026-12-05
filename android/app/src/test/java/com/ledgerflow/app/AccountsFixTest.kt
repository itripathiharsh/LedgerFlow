package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CurrencyChangeResult
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.adjustAccountBalanceAtomic
import com.ledgerflow.app.data.local.changeAccountCurrencyAtomic
import com.ledgerflow.app.domain.AccountRules
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.FxNotice
import com.ledgerflow.app.domain.FxNoticeKind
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
import org.robolectric.annotation.Config

/** Regression tests for audit report 01 (accounts, balances and currency). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountsFixTest {
    private lateinit var db: LedgerDatabase
    private val t0 = 1_700_000_000_000L

    @Before
    fun setup() {
        FxConverter.resetToBaselineForTests()
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
        FxConverter.resetToBaselineForTests()
    }

    private fun account(id: String, balance: Long, currency: String = "INR", type: String = "CHECKING") = AccountEntity(
        id = id, name = id, accountType = type, currency = currency, balanceMinor = balance, openingBalanceMinor = balance,
        createdAtEpochMs = t0, updatedAtEpochMs = t0, pendingSync = false,
    )

    private fun transfer(id: String, from: String, to: String, magnitude: Long, currency: String) = TransactionEntity(
        id = id, accountId = from, transferAccountId = to, txType = "TRANSFER", amountMinor = magnitude,
        currency = currency, merchant = id, occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
    )

    private fun expense(id: String, account: String, magnitude: Long) = TransactionEntity(
        id = id, accountId = account, txType = "EXPENSE", amountMinor = -magnitude, currency = "INR",
        merchant = id, occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
    )

    // ---- F3: what a cross-currency transfer actually delivered --------------------------------------------

    @Test
    fun acc03_transferCanRecordTheAmountActuallyReceived() = runTest {
        db.accountDao().upsert(account("inr", 1_000_000L))
        db.accountDao().upsert(account("usd", 0L, "USD"))
        // INR 8,440.00 would be about USD 100.00 at the app rate; the bank delivered USD 98.40 after its spread.
        db.recordTransactionAtomic(transfer("t1", "inr", "usd", 844_000L, "INR"), receivedMinor = 9_840L)
        assertEquals(156_000L, db.accountDao().getById("inr")!!.balanceMinor)
        assertEquals(9_840L, db.accountDao().getById("usd")!!.balanceMinor)
        assertEquals(9_840L, db.transactionDao().getById("t1")!!.appliedTransferMinor)
        // The stored figure survives a full re-derivation of every balance.
        db.recomputeBalances()
        assertEquals(9_840L, db.accountDao().getById("usd")!!.balanceMinor)
    }

    @Test
    fun acc03_withoutAReceivedAmountTheAppRateStillApplies_andOtherEntriesIgnoreIt() = runTest {
        db.accountDao().upsert(account("inr", 1_000_000L))
        db.accountDao().upsert(account("usd", 0L, "USD"))
        db.recordTransactionAtomic(transfer("t1", "inr", "usd", 844_000L, "INR"))
        assertEquals(FxConverter.convertMinor(844_000L, "INR", "USD"), db.accountDao().getById("usd")!!.balanceMinor)
        // An expense never takes a "received" amount.
        db.recordTransactionAtomic(expense("e1", "inr", 100L), receivedMinor = 5L)
        assertNull(db.transactionDao().getById("e1")!!.appliedTransferMinor)
    }

    @Test
    fun acc03_editingATransferWithoutChangingTheMoneyKeepsTheReceivedAmount() = runTest {
        db.accountDao().upsert(account("inr", 1_000_000L))
        db.accountDao().upsert(account("usd", 0L, "USD"))
        db.recordTransactionAtomic(transfer("t1", "inr", "usd", 844_000L, "INR"), receivedMinor = 9_840L)
        db.recordTransactionAtomic(db.transactionDao().getById("t1")!!.copy(note = "rent top-up"))
        assertEquals(9_840L, db.accountDao().getById("usd")!!.balanceMinor)
    }

    // ---- F4: a full cross-currency repayment settles to exactly zero --------------------------------------

    @Test
    fun acc04_payingTheWholeCardFromAnotherCurrencyLeavesNothingBehind() = runTest {
        db.accountDao().upsert(account("card", -100_000L, "INR", "CREDIT_CARD"))
        db.accountDao().upsert(account("usd", 50_000L, "USD", "SAVINGS"))
        // The dialog preloads the owed amount converted into USD: 1000.00 INR -> 11.85 USD, which converts back to 1000.14.
        val paid = FxConverter.convertMinor(100_000L, "INR", "USD")
        assertTrue(FxConverter.convertMinor(paid, "USD", "INR") != 100_000L)
        val credit = AccountRules.repaymentCreditMinor(paid, "USD", "INR", owedMinor = 100_000L)
        assertEquals(100_000L, credit)
        db.recordTransactionAtomic(transfer("rep", "usd", "card", paid, "USD"), receivedMinor = credit)
        assertEquals(0L, db.accountDao().getById("card")!!.balanceMinor)
    }

    @Test
    fun acc04_aPartialRepaymentIsNotSnappedToTheFullAmount() {
        // 5.00 USD is roughly INR 422, nowhere near the INR 1,000 owed.
        val credit = AccountRules.repaymentCreditMinor(500L, "USD", "INR", owedMinor = 100_000L)
        assertEquals(FxConverter.convertMinor(500L, "USD", "INR"), credit)
        // Same currency is never touched.
        assertEquals(40_000L, AccountRules.repaymentCreditMinor(40_000L, "INR", "INR", owedMinor = 40_001L))
    }

    // ---- F5: correcting an account leaves a visible entry, never rewrites history -------------------------

    @Test
    fun acc05_adjustBalancePostsAVisibleEntryAndKeepsHistory() = runTest {
        db.accountDao().upsert(account("bank", 100_000L))
        db.recordTransactionAtomic(expense("e1", "bank", 30_000L))
        val before = db.transactionDao().getById("e1")!!

        // The bank says 750.00, the books say 700.00.
        val delta = db.adjustAccountBalanceAtomic("bank", targetBalanceMinor = 75_000L, nowMs = t0 + 5)
        assertEquals(5_000L, delta)
        assertEquals(75_000L, db.accountDao().getById("bank")!!.balanceMinor)

        val adjustment = db.transactionDao().getAllActive().single { it.linkType == TransactionEntity.LINK_ADJUSTMENT }
        assertEquals("INCOME", adjustment.txType)
        assertEquals(5_000L, adjustment.amountMinor)
        assertEquals("Balance adjustment", adjustment.merchant)
        assertTrue(adjustment.pendingSync)
        // It is not income or spending, and the earlier record is untouched.
        assertFalse(CashFlow.counts(adjustment, nowMs = t0 + 10))
        assertEquals(before, db.transactionDao().getById("e1"))
        // Balances stay consistent when re-derived from the ledger.
        db.recomputeBalances()
        assertEquals(75_000L, db.accountDao().getById("bank")!!.balanceMinor)
    }

    @Test
    fun acc05_adjustingDownwardAndForADebtWorks_andNoChangeIsNoOp() = runTest {
        db.accountDao().upsert(account("card", -20_000L, "INR", "CREDIT_CARD"))
        // The user types the amount owed (150.00); a card stores it negative.
        val target = AccountTypeCatalog.targetBalanceMinor("CREDIT_CARD", 15_000L)
        assertEquals(-15_000L, target)
        assertEquals(5_000L, db.adjustAccountBalanceAtomic("card", target))
        assertEquals(-15_000L, db.accountDao().getById("card")!!.balanceMinor)
        assertEquals(0L, db.adjustAccountBalanceAtomic("card", target))
        assertEquals(1, db.transactionDao().getAllActive().size)

        db.accountDao().upsert(account("bank", 10_000L))
        assertEquals(-4_000L, db.adjustAccountBalanceAtomic("bank", 6_000L))
        assertEquals("EXPENSE", db.transactionDao().getAllActive().first { it.accountId == "bank" }.txType)
        assertNull(db.adjustAccountBalanceAtomic("missing", 1L))
    }

    @Test
    fun acc05_deletingTheAdjustmentRestoresTheOldBalance() = runTest {
        db.accountDao().upsert(account("bank", 100_000L))
        db.adjustAccountBalanceAtomic("bank", 90_000L)
        val id = db.transactionDao().getAllActive().single().id
        db.softDeleteTransactionAtomic(id)
        assertEquals(100_000L, db.accountDao().getById("bank")!!.balanceMinor)
    }

    @Test
    fun acc05_currencyCanOnlyBeFixedBeforeThereIsHistory() = runTest {
        db.accountDao().upsert(account("fresh", 5_000L, "INR"))
        assertEquals(CurrencyChangeResult.UNSUPPORTED, db.changeAccountCurrencyAtomic("fresh", "XYZ"))
        assertEquals(CurrencyChangeResult.UNCHANGED, db.changeAccountCurrencyAtomic("fresh", "inr"))
        assertEquals(CurrencyChangeResult.CHANGED, db.changeAccountCurrencyAtomic("fresh", "usd"))
        val changed = db.accountDao().getById("fresh")!!
        assertEquals("USD", changed.currency)
        assertEquals(5_000L, changed.balanceMinor)
        assertTrue(changed.pendingSync)

        db.accountDao().upsert(account("used", 5_000L, "INR"))
        db.recordTransactionAtomic(expense("e1", "used", 100L))
        assertEquals(CurrencyChangeResult.HAS_HISTORY, db.changeAccountCurrencyAtomic("used", "USD"))
        assertEquals("INR", db.accountDao().getById("used")!!.currency)

        db.accountDao().upsert(account("billed", 5_000L, "INR"))
        db.plannedPaymentDao().upsert(
            PlannedPaymentEntity(
                id = "p", accountId = "billed", title = "Rent", amountMinor = 1_000L, currency = "INR", cadence = "MONTHLY",
                nextDueAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
            )
        )
        assertEquals(CurrencyChangeResult.HAS_HISTORY, db.changeAccountCurrencyAtomic("billed", "USD"))
        assertEquals(CurrencyChangeResult.MISSING, db.changeAccountCurrencyAtomic("nope", "USD"))
    }

    @Test
    fun acc05_typeCanBeCorrectedOnlyWithinTheSameSideOfTheBooks() {
        assertTrue(AccountTypeCatalog.canChangeType("CHECKING", "SAVINGS"))
        assertTrue(AccountTypeCatalog.canChangeType("CARD", "DEBIT_CARD"))
        assertTrue(AccountTypeCatalog.canChangeType("CREDIT_CARD", "LOAN"))
        // An asset can never become a debt (or back): that would flip the meaning of its balance.
        assertFalse(AccountTypeCatalog.canChangeType("CHECKING", "CREDIT_CARD"))
        assertFalse(AccountTypeCatalog.canChangeType("LOAN", "SAVINGS"))
        // Legacy types are not offered as a target.
        assertFalse(AccountTypeCatalog.canChangeType("CHECKING", "SHARED"))
        // An overdrawn everyday account can be stated below zero; a debt is always stored negative.
        assertEquals(-5_000L, AccountTypeCatalog.targetBalanceMinor("OVERDRAFT", 5_000L, overdrawn = true))
        assertEquals(-5_000L, AccountTypeCatalog.targetBalanceMinor("CHECKING", 5_000L, overdrawn = true))
        assertEquals(5_000L, AccountTypeCatalog.targetBalanceMinor("CHECKING", 5_000L))
        assertEquals(-5_000L, AccountTypeCatalog.targetBalanceMinor("LOAN", 5_000L, overdrawn = true))
    }

    // ---- F8 / F19: who can be repaid, who can pay, a card paid past zero ----------------------------------

    @Test
    fun acc08_repayBelongsToCreditAndPayersAreSpendableAccounts() {
        assertTrue(AccountTypeCatalog.canRepay("CREDIT_CARD", -100L))
        assertTrue(AccountTypeCatalog.canRepay("LOAN", -100L))
        assertTrue(AccountTypeCatalog.canRepay("OVERDRAFT", -100L))
        assertFalse(AccountTypeCatalog.canRepay("CHECKING", -100L))
        assertFalse(AccountTypeCatalog.canRepay("CASH", -100L))
        assertFalse(AccountTypeCatalog.canRepay("CREDIT_CARD", 0L))
        assertTrue(AccountTypeCatalog.canPayDebtFrom("CHECKING"))
        assertTrue(AccountTypeCatalog.canPayDebtFrom("CASH"))
        assertFalse(AccountTypeCatalog.canPayDebtFrom("INVESTMENT"))
        assertFalse(AccountTypeCatalog.canPayDebtFrom("INSURANCE"))
        assertFalse(AccountTypeCatalog.canPayDebtFrom("CREDIT_CARD"))
        assertFalse(AccountTypeCatalog.canPayDebtFrom("LOAN"))
    }

    @Test
    fun acc19_anOverpaidCardIsInCredit() {
        assertTrue(AccountTypeCatalog.isInCredit("CREDIT_CARD", 1_00L))
        assertFalse(AccountTypeCatalog.isInCredit("CREDIT_CARD", 0L))
        assertFalse(AccountTypeCatalog.isInCredit("CREDIT_CARD", -1_00L))
        assertFalse(AccountTypeCatalog.isInCredit("CHECKING", 1_00L))
    }

    // ---- F9: the detail list adds up to the balance, whatever the rates did since -------------------------

    @Test
    fun acc09_detailRowsUseTheAmountsThatMovedTheBalance() = runTest {
        db.accountDao().upsert(account("inr", 1_000_000L))
        db.accountDao().upsert(account("usd", 0L, "USD"))
        db.recordTransactionAtomic(transfer("t1", "inr", "usd", 844_000L, "INR"), receivedMinor = 9_840L)
        val tx = db.transactionDao().getById("t1")!!
        // Rates move afterwards; the rows must still show what happened.
        FxConverter.updateRatesFromUsdBase(mapOf("INR" to 95.0))
        assertEquals(-844_000L, AccountRules.signedAmountForAccount(tx, "inr", "INR"))
        assertEquals(9_840L, AccountRules.signedAmountForAccount(tx, "usd", "USD"))
        // A row that never got applied amounts falls back to today's rate.
        val bare = expense("e", "inr", 100L)
        assertEquals(-100L, AccountRules.signedAmountForAccount(bare, "inr", "INR"))
    }

    // ---- F2 / F21 / F15 / F12: rate provenance and validation ---------------------------------------------

    @Test
    fun acc02_theNoticeSaysWhetherRatesAreBuiltInStaleOrLive() {
        val now = 10 * 86_400_000L
        assertEquals(FxNoticeKind.BUILT_IN to 0, FxNotice.classify(0L, false, now))
        assertEquals(FxNoticeKind.STALE to 5, FxNotice.classify(now - 5 * 86_400_000L - 1000, false, now))
        assertEquals(FxNoticeKind.LIVE to 0, FxNotice.classify(now - 1000, true, now))
    }

    @Test
    fun acc21_badRatesAreRefusedAndBaselineOnlyCurrenciesAreKnown() {
        val inrBefore = FxConverter.convertMinor(100L, "USD", "INR")
        FxConverter.updateRatesFromUsdBase(mapOf("INR" to Double.POSITIVE_INFINITY, "EUR" to Double.NaN, "GBP" to -1.0), "junk")
        assertEquals(inrBefore, FxConverter.convertMinor(100L, "USD", "INR"))
        assertEquals("Offline baseline", FxConverter.lastRatesSource)
        assertTrue(FxConverter.baselineOnlyCodes().isEmpty())

        // A live table that leaves out AED (ECB does) keeps the built-in AED rate, and says so.
        FxConverter.updateRatesFromUsdBase(mapOf("USD" to 1.0, "INR" to 90.0, "EUR" to 0.9), "ECB (2026-12-04)")
        assertEquals("ECB (2026-12-04)", FxConverter.lastRatesSource)
        assertTrue("AED" in FxConverter.baselineOnlyCodes())
        assertFalse("INR" in FxConverter.baselineOnlyCodes())
    }

    @Test
    fun acc15_everyCurrencyAnAccountCanHoldCanBeChosenAsBase() {
        val picker = FxConverter.pickerCurrencies()
        assertTrue(picker.containsAll(FxConverter.supportedCurrencies()))
        assertEquals(picker.size, picker.distinct().size)
        assertTrue("CHF" in picker && "AED" in picker)
        assertEquals("INR", picker.first())
    }

    @Test
    fun acc12_aCurrencyWithoutARateIsRejectedByTheGuardTheInputPathsUse() {
        assertFalse(FxConverter.hasRate("XYZ"))
        assertTrue(FxConverter.hasRate("chf"))
        // And a stray code is never converted as if it were USD.
        assertEquals(1_234L, FxConverter.convertMinor(1_234L, "XYZ", "INR"))
        assertNotNull(FxConverter.pickerCurrencies())
    }
}
