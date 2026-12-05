package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.StatementBalance
import com.ledgerflow.app.domain.StatementDuplicates
import com.ledgerflow.app.domain.StatementParser
import com.ledgerflow.app.domain.StatementRow
import com.ledgerflow.app.util.PdfText
import com.ledgerflow.app.util.PdfTextResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatementImportTest {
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

    private val savings = """
        ACME BANK                                   Statement of account
        Date        Narration                              Withdrawal   Deposit    Balance
        Opening Balance                                                           10,000.00
        01/06/2026  UPI/DR/612345678901/SWIGGY LIMITED/HDFC/swiggy@hdfc      450.00               9,550.00
        03/06/2026  NEFT CR-ICIC0000104-ACME PRIVATE LTD-SALARY                       50,000.00    59,550.00
        05/06/2026  ATM WDL 05/06/2026 MG ROAD                              2,000.00              57,550.00
                    BENGALURU
        Page 1 of 2
        Date        Narration                              Withdrawal   Deposit    Balance
        09/06/2026  UPI-RAVI KUMAR-ravik@okaxis-UTIB0000001-612399-rent     1,2,000.00
        10/06/2026  IMPS TRANSFER TO RAVI                                  12,000.00              45,550.00
        Closing Balance                                                                       45,550.00
    """.trimIndent()

    @Test
    fun readsAWithdrawalDepositStatementUsingTheRunningBalance() {
        val parsed = StatementParser.parse(savings.replace("09/06/2026  UPI-RAVI KUMAR-ravik@okaxis-UTIB0000001-612399-rent     1,2,000.00\n", ""))
        assertEquals(listOf(-450_00L, 50_000_00L, -2_000_00L, -12_000_00L), parsed.rows.map { it.amountMinor })
        assertTrue(parsed.rows.all { it.directionSure })
        assertEquals("SWIGGY LIMITED", parsed.rows[0].payee)
        assertEquals("ACME PRIVATE LTD", parsed.rows[1].payee)
        assertEquals(LocalDate.of(2026, 6, 5), parsed.rows[2].date)
        assertTrue(parsed.rows[2].description, parsed.rows[2].description.contains("BENGALURU"))
        assertFalse(parsed.rows[2].description.contains("Page"))
        assertEquals(10_000_00L, parsed.openingMinor)
        assertEquals(45_550_00L, parsed.closingMinor)
        assertEquals(0, parsed.balanceMismatches)
    }

    @Test
    fun readsNewestFirstWithMarkersAndMonthNames() {
        val parsed = StatementParser.parse(
            """
            12-Jun-2026 12-Jun-2026 REFUND AMAZON 300.00 Cr 5,300.00 Cr
            08-Jun-2026 08-Jun-2026 POS 4111 BIG BAZAAR 1,000.00 Dr 5,000.00 Cr
            02-Jun-2026 02-Jun-2026 CASH DEPOSIT 6,000.00 Cr 6,000.00 Cr
            """.trimIndent()
        )
        assertEquals(listOf(6_000_00L, -1_000_00L, 300_00L), parsed.rows.map { it.amountMinor })
        assertEquals(LocalDate.of(2026, 6, 2), parsed.rows.first().date)
        assertEquals(0L, parsed.openingMinor)
        assertEquals(5_300_00L, parsed.closingMinor)
        assertEquals(0, parsed.balanceMismatches)
    }

    @Test
    fun aCardStatementWithoutBalancesMarksCreditsAndDoubts() {
        val parsed = StatementParser.parse(
            """
            02 Jun 26  NETFLIX.COM MUMBAI            649.00
            04 Jun 26  PAYMENT RECEIVED, THANK YOU   5,000.00 CR
            06 Jun 26  UBER INDIA 4529118            213.50 Dr
            """.trimIndent()
        )
        assertEquals(listOf(-649_00L, 5_000_00L, -213_50L), parsed.rows.map { it.amountMinor })
        assertEquals(listOf(false, true, true), parsed.rows.map { it.directionSure })
        assertNull(parsed.balanceMismatches)
    }

    @Test
    fun aBrokenBalanceIsReported() {
        val parsed = StatementParser.parse(
            """
            Opening balance 1,000.00
            01/06/2026 Tea 100.00 900.00
            02/06/2026 Book 200.00 100.00
            """.trimIndent()
        )
        assertEquals(1, parsed.balanceMismatches)
        assertEquals(2, parsed.rows.size)
    }

    @Test
    fun datesInOddShapesAndNonsense() {
        assertEquals(LocalDate.of(2026, 3, 4), StatementParser.readDate("04/03/26"))
        assertEquals(LocalDate.of(2026, 4, 3), StatementParser.readDate("04/03/2026", monthFirst = true))
        assertEquals(LocalDate.of(2026, 9, 1), StatementParser.readDate("01-Sept-2026"))
        assertNull(StatementParser.readDate("31/02/2026"))
        assertTrue(StatementParser.parse("hello\nnothing here 12.00").rows.isEmpty())
    }

    @Test
    fun entriesAlreadyRecordedAreSpottedOnce() {
        fun at(day: Int) = LocalDate.of(2026, 6, day).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun row(day: Int, amount: Long) = StatementRow(LocalDate.of(2026, 6, day), "x", "x", amount, null, true)
        val recorded = TransactionEntity(
            id = "a", accountId = "bank", txType = "EXPENSE", amountMinor = -100_00L, currency = "INR", merchant = "m",
            occurredAtEpochMs = at(2), createdAtEpochMs = 0L, updatedAtEpochMs = 0L,
        )
        val rows = listOf(row(1, -100_00L), row(2, -100_00L), row(2, 100_00L), row(9, -100_00L))
        assertEquals(setOf(1), StatementDuplicates.find(rows, listOf(recorded), "bank"))
        assertTrue(StatementDuplicates.find(rows, listOf(recorded), "other").isEmpty())
    }

    private suspend fun database(type: String = "CHECKING", balance: Long = 8_000_00L): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_700_000_000_000L)
        db.accountDao().upsert(
            AccountEntity(
                "bank", "Bank", accountType = type, currency = "INR", balanceMinor = balance,
                createdAtEpochMs = 1L, updatedAtEpochMs = 1L,
            )
        )
        return db
    }

    private fun entry(id: String, amount: Long) = TransactionEntity(
        id = id, accountId = "bank", txType = if (amount > 0) "INCOME" else "EXPENSE", amountMinor = amount,
        currency = "INR", merchant = id, sourceTag = "IMPORT", occurredAtEpochMs = 1_000L, createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
    )

    @Test
    fun eachBalanceChoiceDoesWhatItSays() = runTest {
        val entries = listOf(entry("a", -1_000_00L), entry("b", 400_00L))
        suspend fun balanceAfter(mode: StatementBalance, closing: Long? = null, type: String = "CHECKING"): Long {
            val db = database(type)
            assertEquals(2, db.importStatementAtomic("bank", entries, mode, closing))
            // The balance must still be explained by the opening figure and the records.
            db.recomputeBalances()
            return db.accountDao().getById("bank")!!.balanceMinor
        }
        assertEquals(8_000_00L, balanceAfter(StatementBalance.KEEP))
        assertEquals(7_400_00L, balanceAfter(StatementBalance.APPLY))
        assertEquals(12_345_00L, balanceAfter(StatementBalance.MATCH_STATEMENT, 12_345_00L))
        assertEquals(-900_00L, balanceAfter(StatementBalance.MATCH_STATEMENT, 900_00L, "CREDIT_CARD"))
        assertEquals(0, database().importStatementAtomic("missing", entries, StatementBalance.KEEP, null))
    }

    private fun pdf(lines: List<String>, password: String? = null): ByteArray {
        PDFBoxResourceLoader.init(context)
        return PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { content ->
                content.setFont(PDType1Font.COURIER, 9f)
                lines.forEachIndexed { index, line ->
                    content.beginText()
                    content.newLineAtOffset(40f, 750f - index * 14f)
                    content.showText(line)
                    content.endText()
                }
            }
            if (password != null) {
                document.protect(
                    StandardProtectionPolicy("owner-$password", password, AccessPermission())
                        .apply { encryptionKeyLength = 128 }
                )
            }
            ByteArrayOutputStream().also { document.save(it) }.toByteArray()
        }
    }

    private val lines = listOf(
        "Date        Narration                    Amount      Balance",
        "Opening Balance                                     1,000.00",
        "01/06/2026  UPI/DR/6123/ZOMATO/YESB       250.00      750.00",
        "02/06/2026  UPI/CR/6124/ASHA/SBIN         100.00      850.00",
    )

    @Test
    fun aRealPdfIsReadFromEndToEnd() {
        val result = PdfText.read(context, pdf(lines), "")
        assertTrue(result.toString(), result is PdfTextResult.Text)
        val parsed = StatementParser.parse((result as PdfTextResult.Text).text)
        assertEquals(listOf(-250_00L, 100_00L), parsed.rows.map { it.amountMinor })
        assertEquals("ZOMATO", parsed.rows.first().payee)
        assertEquals(0, parsed.balanceMismatches)
    }

    @Test
    fun aLockedPdfAsksForItsPassword() {
        val bytes = pdf(lines, password = "0101abcd")
        assertTrue(PdfText.isPdf(bytes))
        assertEquals(PdfTextResult.NeedsPassword(wrong = false), PdfText.read(context, bytes, ""))
        assertEquals(PdfTextResult.NeedsPassword(wrong = true), PdfText.read(context, bytes, "nope"))
        assertTrue(PdfText.read(context, bytes, "0101abcd") is PdfTextResult.Text)
    }

    @Test
    fun ie24_aReadThatIsAbandonedStopsAndNeverTouchesAnotherReadsScratchFiles() {
        val bytes = pdf(lines)
        assertEquals(
            PdfTextResult.Failed(PdfTextResult.Reason.TOO_LONG),
            PdfText.read(context, bytes, "", cancelled = { true }),
        )
        assertEquals(
            PdfTextResult.Failed(PdfTextResult.Reason.TOO_LONG),
            PdfText.read(context, bytes, "", nowMs = run { var t = 0L; { t += 100_000L; t } }),
        )
        // Another read's scratch folder survives this one finishing.
        val other = java.io.File(java.io.File(context.cacheDir, "pdf"), "other-read").apply { mkdirs() }
        val marker = java.io.File(other, "page.tmp").apply { writeText("in use") }
        assertTrue(PdfText.read(context, bytes, "") is PdfTextResult.Text)
        assertTrue(marker.exists())
        other.deleteRecursively()
    }

    @Test
    fun ie21_aCreditCardBillPaymentOnADebitAccountIsMoneyOut() {
        val parsed = StatementParser.parse(
            """
            Date        Narration                    Amount
            01/06/2026  CREDIT CARD BILL PAY HDFC    5,000.00
            03/06/2026  SALARY ACME PRIVATE LTD      40,000.00
            """.trimIndent()
        )
        assertEquals(listOf(-5_000_00L, 40_000_00L), parsed.rows.map { it.amountMinor })
    }

    @Test
    fun ie22_aRowThatEndsWithABalanceIsNotReadAsAnAmountOfThatSize() {
        val parsed = StatementParser.parse(
            """
            Date        Narration        Amount      Balance
            01/06/2026  SHOP A            100.00       900.00
            02/06/2026  SHOP B            200.00
            03/06/2026  SHOP C            300.00
            04/06/2026  SHOP D            400.00
            """.trimIndent()
        )
        assertEquals(-100_00L, parsed.rows.first().amountMinor)
        assertEquals(4, parsed.rows.size)
    }

    @Test
    fun damagedAndEmptyPdfsAreExplained() {
        assertEquals(
            PdfTextResult.Failed(PdfTextResult.Reason.DAMAGED),
            PdfText.read(context, "%PDF-1.7 nonsense".toByteArray(), ""),
        )
        assertEquals(PdfTextResult.Failed(PdfTextResult.Reason.NO_TEXT), PdfText.read(context, pdf(emptyList()), ""))
    }
}
