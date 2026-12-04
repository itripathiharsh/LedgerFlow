package com.ledgerflow.app

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.SpannableString
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.LedgerDatabase.DetectedCaptureAction
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.AccountMatcher
import com.ledgerflow.app.domain.AlertDate
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.NotificationParser
import com.ledgerflow.app.domain.NotificationParser.NotificationParseKind
import com.ledgerflow.app.domain.PossibleDuplicates
import com.ledgerflow.app.domain.SupportedPaymentApps
import com.ledgerflow.app.security.VaultSessionState
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.service.PayAndTrackCapture
import com.ledgerflow.app.service.PayAndTrackNotificationListenerService
import com.ledgerflow.app.widget.SmartPasteOutcome
import com.ledgerflow.app.widget.SmartPasteProcessor
import com.ledgerflow.app.widget.SmartPasteTrampolineActivity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.Key
import java.security.Security
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Regression tests for audit report 07 (payment detection and Pending Review). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaymentDetectionRegressionTest {
    private lateinit var context: Context
    private lateinit var db: LedgerDatabase
    private lateinit var vault: VaultStore

    companion object {
        private val testKeys = ConcurrentHashMap<String, Key>()
        private const val GPAY = "com.google.android.apps.nbu.paisa.user"
        private const val BANK = "com.snapwork.hdfc"

        @JvmStatic
        @BeforeClass
        fun installKeyStore() {
            testKeys.clear()
            if (Security.getProvider("AndroidKeyStore") == null) {
                Security.insertProviderAt(RobolectricAndroidKeyStoreProvider(testKeys), 1)
            }
        }

        @JvmStatic
        @AfterClass
        fun removeKeyStore() {
            Security.removeProvider("AndroidKeyStore")
            testKeys.clear()
        }
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "ledgerflow_vault.enc").delete()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
        vault = VaultStore(context)
        setVault(accepted = true, enabled = true)
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "ledgerflow_vault.enc").delete()
        VaultStore.clearCacheForTests()
    }

    private fun setVault(accepted: Boolean, enabled: Boolean) {
        vault.update {
            VaultSessionState(
                baseCurrency = "INR",
                onboardingCompleted = true,
                payAndTrackEnabled = enabled,
                notificationDisclosureAccepted = accepted,
            )
        }
    }

    private suspend fun hdfcAccount(balance: Long = 500_000L): AccountEntity {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val acct = AccountEntity("a_hdfc", "HDFC Bank", "HDFC", "CHECKING", "INR", balance, "4821", 0L, "MANUAL", "OK", null, 1L, 1L)
        db.accountDao().upsert(acct)
        return acct
    }

    private fun draft(
        id: String,
        amount: Long = -50_000L,
        merchant: String = "Swiggy",
        type: String = "EXPENSE",
        ref: String = "",
        at: Long = 1_000_000L,
        account: String = "a_hdfc",
        fingerprint: String = id,
        key: String = "",
        pkg: String = "",
    ) = TransactionEntity(
        id = id, accountId = account, categoryId = null, txType = type, amountMinor = amount, currency = "INR",
        merchant = merchant, sourceTag = "BANK_SYNC", occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
        reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW, paymentAppName = "PhonePe", paymentAppPackage = pkg,
        referenceId = ref, notificationKey = key, notificationFingerprint = fingerprint, originalParsedAmountMinor = amount,
    )

    // ---- P-03 reference id ----

    @Test
    fun p03_referenceIdIsFoundAfterTheWordReference() {
        for (text in listOf(
            "Rs 500 debited from a/c XX1234. Transaction reference number 412345678901",
            "Rs 500 debited from a/c XX1234. Reference: 412345678901",
            "Rs 500 debited from a/c XX1234. Ref no 412345678901",
            "Rs 500 debited from a/c XX1234. UPI Reference 412345678901",
        )) {
            assertEquals(text, "412345678901", NotificationParser.inspectNotification("Alert", text).payment?.referenceId)
        }
    }

    // ---- P-06 currency ----

    @Test
    fun p06_unreadableCurrencyIsIgnoredNotRecordedAsBase() {
        val aed = NotificationParser.inspectNotification("Alert", "Debited 50 AED from your card at Noon", defaultCurrency = "INR")
        assertNull(aed.payment)
        assertEquals(NotificationParseKind.IGNORED, aed.kind)
        // A code the app does read after a bare number is honoured, not replaced by the base currency.
        assertEquals("INR", NotificationParser.inspectNotification("Alert", "Debited 500 INR from a/c XX1234", defaultCurrency = "USD").payment?.currency)
        assertEquals("CAD", NotificationParser.inspectNotification("Alert", "Paid CAD 20 to Tim Hortons", defaultCurrency = "INR").payment?.currency)
    }

    @Test
    fun p06_dollarSignFollowsADollarBaseCurrency() {
        assertEquals("CAD", NotificationParser.inspectNotification("Alert", "Paid $20 to Tim Hortons", defaultCurrency = "CAD").payment?.currency)
        assertEquals("USD", NotificationParser.inspectNotification("Alert", "Paid $20 to Tim Hortons", defaultCurrency = "INR").payment?.currency)
    }

    // ---- P-13 word boundary ----

    @Test
    fun p13_currencyWordNeedsABoundary() {
        assertNull(NotificationParser.inspectNotification("Alert", "Cars 50 hours 12 debited").payment)
        assertEquals(-5_000L, NotificationParser.inspectNotification("Alert", "Rs 50 debited at Cafe").payment?.amountMinor)
    }

    // ---- P-15 / P-16 failure wording ----

    @Test
    fun p15_failureWordInASideRemarkDoesNotDropACompletedPayment() {
        val ok = NotificationParser.inspectNotification(
            "Alert", "Rs 500 debited to Swiggy. Earlier failed payments are refunded in 5-7 days.",
        )
        assertEquals(NotificationParseKind.PAYMENT, ok.kind)
        assertEquals(-50_000L, ok.payment?.amountMinor)
        assertEquals(NotificationParseKind.FAILURE_OR_DECLINED, NotificationParser.inspectNotification("Alert", "Payment of Rs 500 to Swiggy failed.").kind)
        assertEquals(NotificationParseKind.FAILURE_OR_DECLINED, NotificationParser.inspectNotification("Alert", "Rs 500 debited to Swiggy. Payment failed. Amount will be refunded.").kind)
    }

    @Test
    fun p16_codesAndRequestsAreNotFailedPayments() {
        val otp = NotificationParser.inspectNotification("Alert", "Your OTP is 123456 for txn of Rs 500")
        assertEquals(NotificationParseKind.FAILURE_OR_DECLINED, otp.kind)
        assertTrue(otp.notAPayment)
        assertFalse(NotificationParser.inspectNotification("Alert", "Payment of Rs 500 to Zomato failed").notAPayment)
    }

    @Test
    fun p16_captureReportsADistinctActionWhenNothingWasCancelled() = runTest {
        hdfcAccount()
        val otp = PayAndTrackCapture.capturePaymentDetailed(
            context, "Alert", "Your OTP is 123456 for txn of Rs 500", packageName = GPAY, dbOverride = db,
        )
        assertEquals(DetectedCaptureAction.IGNORED_NOT_A_PAYMENT, otp.action)
        val failed = PayAndTrackCapture.capturePaymentDetailed(
            context, "Alert", "Payment of Rs 500 to Zomato failed", packageName = GPAY, dbOverride = db,
        )
        assertEquals(DetectedCaptureAction.IGNORED_FAILED_PAYMENT, failed.action)
        // A failure alert for a waiting payment does cancel it.
        PayAndTrackCapture.capturePaymentDetailed(
            context, "Google Pay", "Paid Rs 300 to Zomato UPI Ref 998877665544", packageName = GPAY,
            notificationKey = "k1", occurredAtEpochMs = 5_000_000L, dbOverride = db,
        )
        val cancelled = PayAndTrackCapture.capturePaymentDetailed(
            context, "Google Pay", "Payment of Rs 300 to Zomato failed UPI Ref 998877665544", packageName = GPAY,
            notificationKey = "k1", dbOverride = db,
        )
        assertEquals(DetectedCaptureAction.CANCELLED_BY_FAILURE, cancelled.action)
    }

    // ---- P-10 bank hint / generic names ----

    @Test
    fun p10_aBankNamedAsTheMerchantIsNotTheAccount() {
        val hint = NotificationParser.inspectNotification("Alert", "Paid Rs 5,000 to HDFC Bank Credit Card via UPI").payment?.bankOrAccountHint
        assertNull(hint)
        assertEquals("HDFC", NotificationParser.inspectNotification("Alert", "Rs 500 debited from HDFC Bank a/c to Swiggy").payment?.bankOrAccountHint)
    }

    @Test
    fun p10_genericAccountWordsNeedTheWholeName() {
        fun acct(id: String, name: String) = AccountEntity(id, name, "", "CHECKING", "INR", 0L, "", 0L, "MANUAL", "OK", null, 1L, 1L)
        val plus = acct("plus", "Savings Plus")
        val plain = acct("plain", "Savings")
        assertEquals("", AccountMatcher.matchAccountId(listOf(plus), "Savings", null))
        assertEquals("plain", AccountMatcher.matchAccountId(listOf(plus, plain), "Savings", null))
    }

    @Test
    fun p10_capturedPaymentMovesNoBalanceUntilConfirmedThenExactlyOnce() = runTest {
        hdfcAccount()
        val r = db.upsertDetectedPaymentAtomic(draft("p1", fingerprint = "fp1"), nowMs = 1_000_000L)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, r.action)
        assertEquals(500_000L, db.accountDao().getById("a_hdfc")!!.balanceMinor)
        assertTrue(
            db.confirmOrUpdateTransactionAtomic(
                "p1", "EXPENSE", 50_000L, "INR", "a_hdfc", null, SeedData.CAT_DINING, SeedData.CAT_DINING,
                "", "Swiggy", "", "", true, "INR",
            )
        )
        assertEquals(450_000L, db.accountDao().getById("a_hdfc")!!.balanceMinor)
        // Deleting the confirmed record gives the money back once.
        db.softDeleteTransactionAtomic("p1")
        assertEquals(500_000L, db.accountDao().getById("a_hdfc")!!.balanceMinor)
    }

    @Test
    fun p10_deletingOrCancellingAWaitingPaymentLeavesBalancesAlone() = runTest {
        hdfcAccount()
        db.upsertDetectedPaymentAtomic(draft("p1", fingerprint = "fp1", key = "k1"), nowMs = 1_000_000L)
        db.upsertDetectedPaymentAtomic(draft("p2", amount = -10_000L, merchant = "Cab", fingerprint = "fp2", key = "k2"), nowMs = 1_000_000L)
        db.softDeleteTransactionAtomic("p1")
        assertTrue(db.handleDetectedFailureNotificationAtomic("k2", "", nowMs = 1_000_500L))
        assertEquals(500_000L, db.accountDao().getById("a_hdfc")!!.balanceMinor)
    }

    @Test
    fun p10_aWaitingPaymentAppliedByAnEarlierVersionIsStillReversedOnDelete() = runTest {
        val acct = hdfcAccount(balance = 450_000L)
        // Earlier versions applied the amount when the payment was captured.
        db.transactionDao().upsert(draft("legacy", fingerprint = "fpL").copy(appliedMinor = -50_000L))
        db.softDeleteTransactionAtomic("legacy")
        assertEquals(500_000L, db.accountDao().getById(acct.id)!!.balanceMinor)
    }

    @Test
    fun p10_waitingCapturedPaymentsStayOutOfCashFlowButLegacyAppliedOnesCount() {
        val captured = draft("c")
        assertFalse(CashFlow.counts(captured, nowMs = 2_000_000L))
        assertTrue(CashFlow.counts(captured.copy(appliedMinor = -50_000L), nowMs = 2_000_000L))
        // A row the user typed in without a category has moved money, so it counts.
        assertTrue(CashFlow.counts(captured.copy(notificationFingerprint = ""), nowMs = 2_000_000L))
    }

    // ---- P-01 / P-02 duplicates ----

    @Test
    fun p02_twoSameShopPaymentsAMinuteApartAreBothKept() = runTest {
        hdfcAccount()
        val first = db.upsertDetectedPaymentAtomic(draft("t1", amount = -2_000L, merchant = "Chai Stall", at = 1_000_000L, fingerprint = "n1"), 1_000_000L)
        val second = db.upsertDetectedPaymentAtomic(draft("t2", amount = -2_000L, merchant = "Chai Stall", at = 1_060_000L, fingerprint = "n2"), 1_060_000L)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, first.action)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, second.action)
        assertEquals(2, db.transactionDao().getAllActive().size)
    }

    @Test
    fun p02_aBlankMerchantAlertIsNotSwallowedByAManualRowOfTheSameAmount() = runTest {
        hdfcAccount()
        db.recordTransactionAtomic(draft("manual", merchant = "", fingerprint = "").copy(sourceTag = "MANUAL", reviewStatus = TransactionEntity.STATUS_CONFIRMED, categoryId = SeedData.CAT_DINING))
        val alert = db.upsertDetectedPaymentAtomic(draft("alert", merchant = "", fingerprint = "n1"), 1_000_000L)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, alert.action)
    }

    @Test
    fun p02_theSameNotificationDeliveredAgainIsStillOneRow_evenAfterTheUserDeletedIt() = runTest {
        hdfcAccount()
        val one = draft("n1", fingerprint = "same", pkg = GPAY)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, db.upsertDetectedPaymentAtomic(one, 1_000_000L).action)
        assertEquals(DetectedCaptureAction.IGNORED_DUPLICATE, db.upsertDetectedPaymentAtomic(one.copy(id = "n1b"), 1_000_100L).action)
        db.softDeleteTransactionAtomic("n1")
        // The listener reconnecting delivers it again: it must not come back.
        assertEquals(DetectedCaptureAction.IGNORED_DUPLICATE, db.upsertDetectedPaymentAtomic(one.copy(id = "n1c"), 1_000_200L).action)
        assertEquals(0, db.transactionDao().getAllActive().size)
    }

    @Test
    fun p02_captureTellsNotificationsApartByPostTime() = runTest {
        hdfcAccount()
        suspend fun post(at: Long, key: String = "k") = PayAndTrackCapture.capturePaymentDetailed(
            context, "Google Pay", "Paid Rs 20 to Chai Stall", packageName = GPAY, notificationKey = key, occurredAtEpochMs = at, dbOverride = db,
        )
        assertEquals(DetectedCaptureAction.CREATED_PENDING, post(9_000_000L).action)
        assertEquals(DetectedCaptureAction.IGNORED_DUPLICATE, post(9_000_000L).action) // redelivery
        // Same text under another key a minute later is a second payment: kept, and flagged for the user in review.
        assertEquals(DetectedCaptureAction.CREATED_PENDING, post(9_060_000L, key = "k2").action)
        val rows = db.transactionDao().getAllActive()
        assertEquals(2, rows.size)
        assertNotNull(PossibleDuplicates.find(rows.first(), rows))
    }

    @Test
    fun p01_paymentAppAndBankAlertsForOnePaymentAreFlaggedNotDropped() = runTest {
        hdfcAccount()
        val gpay = draft("g", merchant = "Swiggy", at = 1_000_000L, fingerprint = "fg")
        val bank = draft("b", merchant = "", ref = "412345678901", at = 1_030_000L, fingerprint = "fb")
        assertEquals(DetectedCaptureAction.CREATED_PENDING, db.upsertDetectedPaymentAtomic(gpay, 1_000_000L).action)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, db.upsertDetectedPaymentAtomic(bank, 1_030_000L).action)
        val rows = db.transactionDao().getAllActive()
        assertEquals("b", PossibleDuplicates.find(rows.first { it.id == "g" }, rows)?.id)
        assertEquals("g", PossibleDuplicates.find(rows.first { it.id == "b" }, rows)?.id)
        // Confirmed rows are not flagged, other amounts and different references are not twins.
        assertNull(PossibleDuplicates.find(rows.first { it.id == "g" }.copy(reviewStatus = TransactionEntity.STATUS_CONFIRMED), rows))
        assertNull(PossibleDuplicates.find(gpay.copy(amountMinor = -1L, originalParsedAmountMinor = -1L), rows))
        assertNull(PossibleDuplicates.find(bank.copy(id = "x", referenceId = "999999999999"), listOf(bank.copy(referenceId = "111111111111"))))
    }

    @Test
    fun p14_aCorrectedAmountOnAReusedKeyWithoutReferenceIsKeptAsASeparateRow() = runTest {
        hdfcAccount()
        db.upsertDetectedPaymentAtomic(draft("a", amount = -50_000L, key = "k", fingerprint = "f1"), 1_000_000L)
        val second = db.upsertDetectedPaymentAtomic(draft("b", amount = -52_000L, key = "k", fingerprint = "f2", at = 1_030_000L), 1_030_000L)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, second.action)
        assertEquals(500_000L, db.accountDao().getById("a_hdfc")!!.balanceMinor)
    }

    // ---- P-08 refunds quoting the original reference ----

    @Test
    fun p08_aRefundQuotingTheOriginalReferenceIsANewIncomeRow() = runTest {
        hdfcAccount()
        db.upsertDetectedPaymentAtomic(draft("pay", amount = -50_000L, ref = "412345678901", fingerprint = "f1"), 1_000_000L)
        db.confirmOrUpdateTransactionAtomic(
            "pay", "EXPENSE", 50_000L, "INR", "a_hdfc", null, SeedData.CAT_DINING, SeedData.CAT_DINING, "", "Swiggy", "", "", true, "INR",
        )
        val refund = db.upsertDetectedPaymentAtomic(
            draft("ref", amount = 20_000L, type = "INCOME", ref = "412345678901", fingerprint = "f2", at = 2_000_000L), 2_000_000L,
        )
        assertEquals(DetectedCaptureAction.CREATED_PENDING, refund.action)
        // The same payment alert again is still a duplicate.
        val again = db.upsertDetectedPaymentAtomic(draft("pay2", amount = -50_000L, ref = "412345678901", fingerprint = "f3"), 3_000_000L)
        assertEquals(DetectedCaptureAction.IGNORED_DUPLICATE, again.action)
    }

    // ---- P-09 consent / P-04 source tag / P-12 date ----

    @Test
    fun p09_detectionReadsNothingUntilThePrivacyNoticeWasAccepted() = runTest {
        hdfcAccount()
        setVault(accepted = false, enabled = true)
        val blocked = PayAndTrackCapture.capturePaymentDetailed(context, "Google Pay", "Paid Rs 20 to Chai Stall", packageName = GPAY, dbOverride = db)
        assertFalse(blocked.captured)
        assertEquals(0, db.transactionDao().getAllActive().size)
        setVault(accepted = true, enabled = false)
        assertFalse(PayAndTrackCapture.capturePaymentDetailed(context, "Google Pay", "Paid Rs 20 to Chai Stall", packageName = GPAY, dbOverride = db).captured)
        setVault(accepted = true, enabled = true)
        assertTrue(PayAndTrackCapture.capturePaymentDetailed(context, "Google Pay", "Paid Rs 20 to Chai Stall", packageName = GPAY, dbOverride = db).captured)
        // Pasting or sharing is the user's own action and never needs the notification-access consent.
        setVault(accepted = false, enabled = false)
        assertTrue(
            PayAndTrackCapture.capturePaymentDetailed(context, "Alert", "Paid Rs 35 to Bakery", manualEntry = true, appName = "Smart Paste", dbOverride = db).captured
        )
    }

    @Test
    fun p04_pastedAndSharedRowsAreNotTaggedAsAutoDetected() = runTest {
        hdfcAccount()
        PayAndTrackCapture.capturePaymentDetailed(context, "Alert", "Paid Rs 35 to Bakery", manualEntry = true, appName = "Smart Paste", dbOverride = db)
        PayAndTrackCapture.capturePaymentDetailed(context, "Google Pay", "Paid Rs 20 to Chai Stall", packageName = GPAY, dbOverride = db)
        val rows = db.transactionDao().getAllActive()
        val pasted = rows.single { it.merchant == "Bakery" }
        val detected = rows.single { it.merchant == "Chai Stall" }
        assertEquals("MANUAL", pasted.sourceTag)
        assertFalse(SupportedPaymentApps.isAutoDetected(pasted))
        assertEquals("GPAY_AUTO", detected.sourceTag)
        assertTrue(SupportedPaymentApps.isAutoDetected(detected))
        // Rows pasted by earlier versions carry GPAY_AUTO and the app name Smart Paste.
        assertFalse(SupportedPaymentApps.isAutoDetected(pasted.copy(sourceTag = "GPAY_AUTO")))
    }

    @Test
    fun p12_aPastedAlertIsDatedByWhatItSays() = runTest {
        hdfcAccount()
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone).minusDays(3)
        val text = "Rs 640 debited from a/c XX4821 to Cafe on ${day.format(DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH))}"
        PayAndTrackCapture.capturePaymentDetailed(context, "Alert", text, manualEntry = true, appName = "Smart Paste", dbOverride = db)
        val saved = db.transactionDao().getAllActive().single()
        assertEquals(day, java.time.Instant.ofEpochMilli(saved.occurredAtEpochMs).atZone(zone).toLocalDate())
    }

    @Test
    fun p12_alertDateParsingKeepsOnlyTrustworthyDates() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = LocalDate.of(2026, 3, 20).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        fun day(ms: Long?) = ms?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        assertEquals(LocalDate.of(2026, 3, 18), day(AlertDate.parse("debited on 18-Mar-26", now, zone)))
        assertEquals(LocalDate.of(2026, 3, 15), day(AlertDate.parse("on 15/03/2026 at 10:32", now, zone)))
        assertEquals(LocalDate.of(2026, 3, 10), day(AlertDate.parse("2026-03-10 txn", now, zone)))
        assertNull(AlertDate.parse("on 03/04/2026", now, zone)) // ambiguous
        assertNull(AlertDate.parse("on 25-Mar-2026", now, zone)) // future
        assertNull(AlertDate.parse("on 01-Jan-2026", now, zone)) // too old
        assertNull(AlertDate.parse("on 20-Mar-2026", now, zone)) // today: keep the time of the paste
        assertNull(AlertDate.parse("no date here", now, zone))
    }

    // ---- P-05 / P-17 Smart Paste fallback ----

    @Test
    fun p05_p17_smartPasteFallbackCarriesNoRawTextAndIgnoresPromos() = runTest {
        hdfcAccount()
        val ambiguous = SmartPasteProcessor.evaluateAndCapture(context, "Order bill total Rs. 320.00 A/c XX4821 Avl bal Rs 12,000", db, vault)
        assertTrue(ambiguous is SmartPasteOutcome.NeedsConfirmation)
        assertEquals("", (ambiguous as SmartPasteOutcome.NeedsConfirmation).prefillMerchant)
        assertEquals(
            SmartPasteOutcome.UnsupportedContent,
            SmartPasteProcessor.evaluateAndCapture(context, "Rs 500 off on your next order", db, vault),
        )
        assertEquals(
            SmartPasteOutcome.UnsupportedContent,
            SmartPasteProcessor.evaluateAndCapture(context, "Get Rs 200 cashback", db, vault),
        )
    }

    // ---- P-11 / P-18 / P-20 / P-07 ----

    @Test
    fun p11_sharedTextIsReadEvenWhenTheSenderUsesASpannable() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, SpannableString("  Paid Rs 20 to Cafe "))
        assertEquals("Paid Rs 20 to Cafe", MainActivity.sharedTextOf(intent))
        assertEquals("", MainActivity.sharedTextOf(Intent(Intent.ACTION_SEND)))
    }

    @Test
    fun p18_clipboardFallbackWaitsLongerWhereAndroidHidesTheClipboardWithoutFocus() {
        assertEquals(450L, SmartPasteTrampolineActivity.focusWaitMs(sdkInt = 28))
        assertTrue(SmartPasteTrampolineActivity.focusWaitMs(sdkInt = 34) > 450L)
    }

    @Test
    fun p20_listenerEnabledMatchesTheComponentNotASubstring() {
        fun enabled(flat: String): Boolean {
            Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", flat)
            return PayAndTrackCapture.isOsListenerEnabled(context)
        }
        val service = "${context.packageName}/com.ledgerflow.app.service.PayAndTrackNotificationListenerService"
        assertFalse(enabled("x${context.packageName}/com.other.Service"))
        assertFalse(enabled("com.other/${context.packageName}.Service"))
        assertTrue(enabled("com.other/com.other.S:$service"))
    }

    @Test
    fun p07_aFailedCaptureIsTriedOnceMore() = runTest {
        var calls = 0
        val result = PayAndTrackNotificationListenerService.retryOnce(delayMs = 1L) {
            calls++
            if (calls == 1) error("database busy")
            "saved"
        }
        assertEquals("saved", result)
        assertEquals(2, calls)
        var always = 0
        assertNull(PayAndTrackNotificationListenerService.retryOnce(delayMs = 1L) { always++; error("down") })
        assertEquals(2, always)
    }
}
