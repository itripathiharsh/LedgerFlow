package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.BillSplit
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.FriendShare
import com.ledgerflow.app.domain.UpiLink
import com.ledgerflow.app.util.QrImage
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
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplitAndUpiTest {
    private lateinit var context: Context
    private val databases = mutableListOf<LedgerDatabase>()

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        databases.forEach { it.close() }
    }

    private suspend fun database(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_700_000_000_000L)
        val now = System.currentTimeMillis()
        db.accountDao().upsert(
            AccountEntity(
                "bank", "Bank", accountType = "CHECKING", currency = "INR", balanceMinor = 10_000_00L,
                createdAtEpochMs = now, updatedAtEpochMs = now,
            )
        )
        return db
    }

    @Test
    fun anEvenSplitLosesNoPaise() {
        val shares = BillSplit.equalShares(100_00L, 3)
        assertEquals(listOf(3_334L, 3_333L, 3_333L), shares)
        assertEquals(100_00L, shares.sum())
        assertTrue(BillSplit.equalShares(100L, 0).isEmpty())
    }

    @Test
    fun aSplitThatDoesNotAddUpIsRefused() {
        val friends = listOf(FriendShare("Ravi", 40_00L), FriendShare("Meena", 30_00L))
        assertNull(BillSplit.problem(100_00L, 30_00L, friends))
        assertNotNull(BillSplit.problem(100_00L, 20_00L, friends))
        assertNotNull(BillSplit.problem(100_00L, -10_00L, friends + FriendShare("Zed", 40_00L)))
        assertNotNull(BillSplit.problem(80_00L, 0L, listOf(FriendShare("Ravi", 40_00L), FriendShare("ravi ", 40_00L))))
        assertNotNull(BillSplit.problem(80_00L, 80_00L, emptyList()))
    }

    @Test
    fun aSplitBillCountsOnlyMyShareAsSpending() = runTest {
        val db = database()
        val friends = listOf(FriendShare("Ravi", 400_00L), FriendShare("Meena", 300_00L))
        assertTrue(db.splitBillAtomic("Dinner", "bank", SeedData.CAT_DINING, 1_000_00L, 300_00L, friends))
        assertEquals(9_000_00L, db.accountDao().getById("bank")!!.balanceMinor)
        val spending = db.transactionDao().getAllActive().filter { CashFlow.counts(it) && it.txType == "EXPENSE" }
        assertEquals(300_00L, spending.sumOf { abs(it.amountMinor) })
        val debts = db.debtDao().getAllActive()
        assertEquals(700_00L, debts.sumOf { it.remainingAmountMinor })
        assertTrue(debts.all { it.direction == "LENT" })
        // A friend paying back returns the money and closes their part.
        val ravi = debts.first { it.personName == "Ravi" }
        assertTrue(db.recordDebtRepaymentAtomic(ravi.id, 400_00L, "bank", recordTransaction = true))
        assertEquals(9_400_00L, db.accountDao().getById("bank")!!.balanceMinor)
        assertEquals("CLOSED", db.debtDao().getById(ravi.id)!!.status)
    }

    @Test
    fun aRefusedSplitChangesNothing() = runTest {
        val db = database()
        assertFalse(db.splitBillAtomic("Dinner", "gone", null, 100_00L, 0L, listOf(FriendShare("Ravi", 100_00L))))
        assertFalse(db.splitBillAtomic("Dinner", "bank", null, 100_00L, 0L, listOf(FriendShare("Ravi", 90_00L))))
        assertTrue(db.debtDao().getAllActive().isEmpty())
        assertTrue(db.transactionDao().getAllActive().isEmpty())
    }

    @Test
    fun theUpiIdOfADebtIsRemembered() = runTest {
        val db = database()
        db.splitBillAtomic("Cab", "bank", null, 200_00L, 100_00L, listOf(FriendShare("Ravi", 100_00L)))
        val id = db.debtDao().getAllActive().single().id
        db.setDebtUpiIdAtomic(id, "ravi@okbank")
        assertEquals("ravi@okbank", db.debtDao().getById(id)!!.upiId)
        assertEquals(
            TransactionEntity.LINK_DEBT_OPEN,
            db.transactionDao().getAllActive().first { it.linkId == id }.linkType,
        )
    }

    @Test
    fun upiLinksAreBuiltOnlyFromUsableDetails() {
        assertEquals(
            "upi://pay?pa=ravi.k@okbank&pn=Ravi%20%26%20Co&am=12.50&cu=INR&tn=Dinner%20%231",
            UpiLink.build("ravi.k@okbank", "Ravi & Co", 1_250L, "Dinner #1"),
        )
        assertEquals("upi://pay?pa=a1@upi&am=0.05&cu=INR", UpiLink.build("a1@upi", "", 5L, ""))
        // Nothing typed as an ID may add its own parameters to the link.
        assertNull(UpiLink.build("ravi@okbank&am=9999", "Ravi", 100L, ""))
        assertNull(UpiLink.build("not-an-id", "Ravi", 100L, ""))
        assertNull(UpiLink.build("ravi@okbank", "Ravi", 0L, ""))
    }

    @Test
    fun theQrCodeReadsBackAsTheSameLink() {
        val link = UpiLink.build("ravi@okbank", "Ravi", 45_000L, "Trip")!!
        val image = QrImage.draw(link, 400)!!
        val pixels = IntArray(400 * 400).also { image.getPixels(it, 0, 400, 0, 0, 400, 400) }
        val read = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(400, 400, pixels))))
        assertEquals(link, read.text)
    }
}
