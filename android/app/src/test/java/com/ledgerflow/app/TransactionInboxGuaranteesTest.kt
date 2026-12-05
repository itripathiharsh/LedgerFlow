package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.LedgerDatabase.DetectedCaptureAction
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.NotificationParser
import com.ledgerflow.app.domain.NotificationParser.NotificationParseKind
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
import java.io.File

/**
 * The rules of the Transaction Inbox, pinned end to end: a detected payment is only a candidate;
 * the user's approval creates exactly one ledger movement; rejecting or repeating changes nothing.
 * SMS-style and notification-style wordings go through the same parser, so both are covered here.
 * Payloads are representative test inputs, not captured messages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransactionInboxGuaranteesTest {
    private lateinit var context: Context
    private lateinit var db: LedgerDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun account(balance: Long = 500_000L): AccountEntity {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val a = AccountEntity("a_hdfc", "HDFC Bank", "HDFC", "CHECKING", "INR", balance, "4821", 0L, "MANUAL", "OK", null, 1L, 1L)
        db.accountDao().upsert(a)
        return a
    }

    private fun candidate(
        id: String,
        amount: Long = -50_000L,
        merchant: String = "Swiggy",
        ref: String = "",
        key: String = "",
        fingerprint: String = id,
        account: String = "a_hdfc",
        at: Long = 1_000_000L,
        pkg: String = "com.google.android.apps.nbu.paisa.user",
    ) = TransactionEntity(
        id = id, accountId = account, categoryId = null, txType = if (amount < 0) "EXPENSE" else "INCOME",
        amountMinor = amount, currency = "INR", merchant = merchant, sourceTag = "GPAY_AUTO",
        occurredAtEpochMs = at, createdAtEpochMs = at, updatedAtEpochMs = at,
        reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW, paymentAppName = "Google Pay", paymentAppPackage = pkg,
        referenceId = ref, notificationKey = key, notificationFingerprint = fingerprint, originalParsedAmountMinor = amount,
    )

    private suspend fun approve(id: String, type: String = "EXPENSE", magnitude: Long = 50_000L, merchant: String = "Swiggy", account: String = "a_hdfc") =
        db.confirmOrUpdateTransactionAtomic(
            id, type, magnitude, "INR", account, null, SeedData.CAT_DINING, SeedData.CAT_DINING,
            "", merchant, "", "", true, "INR",
        )

    private suspend fun balance() = db.accountDao().getById("a_hdfc")!!.balanceMinor

    // ---- the candidate never moves money; approval does, once ----

    @Test
    fun detectionOnlyCreatesACandidateAndMovesNoBalance() = runTest {
        account()
        val r = db.upsertDetectedPaymentAtomic(candidate("c1"), nowMs = 1_000_000L)
        assertEquals(DetectedCaptureAction.CREATED_PENDING, r.action)
        assertEquals(500_000L, balance())
        assertEquals(TransactionEntity.STATUS_PENDING_REVIEW, db.transactionDao().getAllActive().single().reviewStatus)
    }

    @Test
    fun approvingTwiceMovesTheMoneyOnlyOnce() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("c1"), nowMs = 1_000_000L)
        approve("c1")
        approve("c1")
        assertEquals(450_000L, balance())
        assertEquals(1, db.transactionDao().getAllActive().size)
    }

    @Test
    fun editingBeforeApprovalCreatesNoSecondCandidateAndPostsTheEditedAmount() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("c1"), nowMs = 1_000_000L)
        approve("c1", magnitude = 30_000L, merchant = "Swiggy Instamart")
        assertEquals(470_000L, balance())
        val all = db.transactionDao().getAllActive()
        assertEquals(1, all.size)
        assertEquals("Swiggy Instamart", all.single().merchant)
        assertEquals(TransactionEntity.STATUS_CONFIRMED, all.single().reviewStatus)
    }

    @Test
    fun rejectingACandidateChangesNoBalanceAndRemovesItFromTheInbox() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("c1"), nowMs = 1_000_000L)
        db.softDeleteTransactionAtomic("c1")
        assertEquals(500_000L, balance())
        assertTrue(db.transactionDao().getAllActive().isEmpty())
    }

    @Test
    fun aRejectedCandidateDoesNotComeBackWhenTheSameAlertIsSeenAgain() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("c1", ref = "555500001111", key = "k-rej", fingerprint = "fp-rej"), nowMs = 1_000_000L)
        db.softDeleteTransactionAtomic("c1")
        val again = db.upsertDetectedPaymentAtomic(candidate("c2", ref = "555500001111", key = "k-rej2", fingerprint = "fp-rej2"), nowMs = 1_000_500L)
        assertTrue("action=${again.action}", db.transactionDao().getAllActive().isEmpty())
        assertEquals(500_000L, balance())
    }

    @Test
    fun anIncomingCandidateAddsMoneyOnlyAfterApproval() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("in1", amount = 2_000L, merchant = "Mr Kshitij Tripathi"), nowMs = 1_000_000L)
        assertEquals(500_000L, balance())
        approve("in1", type = "INCOME", magnitude = 2_000L, merchant = "Mr Kshitij Tripathi")
        assertEquals(502_000L, balance())
    }

    @Test
    fun aCandidateWithNoKnownAccountWaitsAndMovesNothing() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("u1", account = ""), nowMs = 1_000_000L)
        assertEquals(500_000L, balance())
        assertEquals(1, db.transactionDao().getAllActive().size)
    }

    @Test
    fun aCandidateWithNoRecipientIsKeptNotInvented() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("m1", merchant = ""), nowMs = 1_000_000L)
        assertEquals("", db.transactionDao().getAllActive().single().merchant)
    }

    // ---- duplicates: the same payment seen twice (SMS and notification, or a re-posted alert) ----

    @Test
    fun theSameReferenceSeenTwiceIsOneCandidate() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("n1", ref = "412345678901", key = "notif-1", fingerprint = "fp-notif"), nowMs = 1_000_000L)
        db.upsertDetectedPaymentAtomic(candidate("s1", ref = "412345678901", key = "sms-1", fingerprint = "fp-sms", pkg = "sms"), nowMs = 1_000_100L)
        assertEquals(1, db.transactionDao().getAllActive().size)
        approve(db.transactionDao().getAllActive().single().id)
        assertEquals(450_000L, balance())
    }

    @Test
    fun theSameNotificationKeyPostedTwiceIsOneCandidate() = runTest {
        account()
        db.upsertDetectedPaymentAtomic(candidate("a", key = "k1", fingerprint = "fp1"), nowMs = 1_000_000L)
        db.upsertDetectedPaymentAtomic(candidate("b", key = "k1", fingerprint = "fp1"), nowMs = 1_000_200L)
        assertEquals(1, db.transactionDao().getAllActive().size)
    }

    // ---- restart persistence: a candidate survives the app being closed ----

    @Test
    fun aPendingCandidateSurvivesRestartAndStillMovesNoBalance() = runTest {
        val file = File(context.cacheDir, "restart-test.db").also { it.delete() }
        var disk = Room.databaseBuilder(context, LedgerDatabase::class.java, file.absolutePath).allowMainThreadQueries().build()
        SeedData.ensureMinimalSetup(disk, defaultCurrency = "INR", nowMs = 1_000L)
        disk.accountDao().upsert(AccountEntity("a_hdfc", "HDFC Bank", "HDFC", "CHECKING", "INR", 500_000L, "4821", 0L, "MANUAL", "OK", null, 1L, 1L))
        disk.upsertDetectedPaymentAtomic(candidate("c1", ref = "9988776655"), nowMs = 1_000_000L)
        disk.close()
        disk = Room.databaseBuilder(context, LedgerDatabase::class.java, file.absolutePath).allowMainThreadQueries().build()
        val pending = disk.transactionDao().getAllActive().single()
        assertEquals(TransactionEntity.STATUS_PENDING_REVIEW, pending.reviewStatus)
        assertEquals("9988776655", pending.referenceId)
        assertEquals(500_000L, disk.accountDao().getById("a_hdfc")!!.balanceMinor)
        disk.close()
        file.delete()
    }

    // ---- reading SMS-style and notification-style messages from different banks ----

    private fun parse(text: String, title: String = "") = NotificationParser.inspectNotification(title, text, defaultCurrency = "INR")

    @Test
    fun outgoingBankMessagesAreExpenses() {
        val hdfc = parse("Rs.500.00 debited from a/c XX1234 on 05-12-26 to VPA swiggy@icici (UPI Ref No 412345678901).")
        assertEquals(NotificationParseKind.PAYMENT, hdfc.kind)
        assertEquals("EXPENSE", hdfc.payment!!.txType)
        assertEquals(-50_000L, hdfc.payment!!.amountMinor)
        assertEquals("412345678901", hdfc.payment!!.referenceId)

        val sbi = parse("Dear UPI user A/C X1234 debited by 150.0 on date 05Dec26 trf to RAHUL SHARMA Refno 412345678903")
        assertEquals("EXPENSE", sbi.payment!!.txType)
        assertEquals(-15_000L, sbi.payment!!.amountMinor)

        val icici = parse("ICICI Bank Acct XX123 debited for Rs 99.00 on 05-Dec-26; Swiggy credited. UPI:412345678904")
        assertEquals("EXPENSE", icici.payment!!.txType)
        assertEquals(-9_900L, icici.payment!!.amountMinor)
    }

    @Test
    fun incomingBankMessagesAreIncome() {
        val axis = parse("Rs 2,000.00 credited to a/c XX1234 on 05-Dec-26 by UPI Ref 412345678902 from rahul@okaxis")
        assertEquals("INCOME", axis.payment!!.txType)
        assertEquals(200_000L, axis.payment!!.amountMinor)
        assertEquals("412345678902", axis.payment!!.referenceId)
        val gpay = parse("Mr KSHITIJ TRIPATHI paid you ₹20.00", title = "Google Pay")
        assertEquals("INCOME", gpay.payment!!.txType)
        assertEquals(2_000L, gpay.payment!!.amountMinor)
    }

    @Test
    fun missingDetailsAreLeftBlankNotInvented() {
        val p = parse("Rs 75 debited from your account").payment!!
        assertEquals(-7_500L, p.amountMinor)
        assertNull(p.referenceId)
        assertNull(p.accountLastFour)
    }

    // ---- privacy: codes, PINs and passwords never become a candidate ----

    @Test
    fun otpsAndPinMessagesAreNeverCandidates() = runTest {
        account()
        for (text in listOf(
            "123456 is your OTP for UPI txn of Rs 500. Do not share it with anyone.",
            "Your UPI PIN reset code is 482913. Rs 1 will be debited to verify.",
            "OTP 998877 to pay Rs 2,000 to Swiggy. Never share your PIN or password.",
        )) {
            assertNull(text, parse(text).payment)
        }
        assertTrue(db.transactionDao().getAllActive().isEmpty())
    }

    // ---- compliance: no SMS permission is requested ----

    @Test
    fun theManifestRequestsNoSmsOrCallLogPermission() {
        val manifest = File("src/main/AndroidManifest.xml").takeIf { it.exists() } ?: File("app/src/main/AndroidManifest.xml")
        assertTrue("manifest not found from ${File(".").absolutePath}", manifest.exists())
        val text = manifest.readText()
        for (p in listOf("READ_SMS", "RECEIVE_SMS", "SEND_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH", "READ_CALL_LOG")) {
            assertFalse("manifest must not request $p until Play approval exists", text.contains("android.permission.$p"))
        }
        assertNotNull(text)
    }
}
