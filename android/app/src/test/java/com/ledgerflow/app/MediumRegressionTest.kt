package com.ledgerflow.app

import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.ImportDates
import com.ledgerflow.app.domain.ImportParser
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.ParsedImportResult
import com.ledgerflow.app.domain.SpokenAmountParser
import com.ledgerflow.app.domain.TextSearch
import com.ledgerflow.app.domain.VoiceShoppingParser
import com.ledgerflow.app.data.local.TransactionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar

class MediumRegressionTest {
    private val utc = ZoneId.of("UTC")

    private fun date(raw: String, order: ImportDates.Order = ImportDates.Order.DAY_FIRST) =
        ImportDates.parseOrNull(raw, order, utc)?.let { Instant.ofEpochMilli(it).atZone(utc).toLocalDateTime().toString() }

    @Test
    fun monthlyBillsReturnToTheirDay() {
        var due = Calendar.getInstance().apply { clear(); set(2027, Calendar.JANUARY, 31, 9, 0) }.timeInMillis
        val days = (1..3).map {
            due = AnalyticsCalculator.advanceDueDate(due, "MONTHLY", 31)
            AnalyticsCalculator.dayOfMonth(due)
        }
        assertEquals(listOf(28, 31, 30), days)
    }

    @Test
    fun importReadsCommonDateSpellings() {
        listOf("28.11.2026", "28/11/26", "Nov 28 2026", "November 28, 2026", "28 Nov 2026", "28-Nov-26",
            "2026.11.28", "20261128", "Saturday, 28 November 2026").forEach {
            assertEquals(it, "2026-11-28T00:00", date(it))
        }
        assertEquals("2026-11-28T17:05", date("28/11/2026 5:05 PM"))
        assertEquals("2026-04-03T00:00", date("03/04/2026"))
        assertEquals("2026-03-04T00:00", date("03/04/2026", ImportDates.Order.MONTH_FIRST))
        listOf("31/02/2026", "soon", "13/13/2026", "").forEach { assertNull(it, date(it)) }
    }

    @Test
    fun aFileSettlesItsOwnDayMonthOrder() {
        assertEquals(ImportDates.Order.MONTH_FIRST, ImportDates.detectOrder(listOf("03/04/2026", "11/28/2026")))
        assertEquals(
            ImportDates.Order.DAY_FIRST,
            ImportDates.detectOrder(listOf("03/04/2026", "28/11/2026"), ImportDates.Order.MONTH_FIRST),
        )
    }

    @Test
    fun unreadableDatesAreReportedNotDatedToday() {
        val result = ImportParser.parseTransactionsCsvOrJson("Date,Merchant,Amount\nsoon,Tea,-2\n28.11.2026,Rice,-5")
        result as ParsedImportResult.Transactions
        assertEquals(listOf("Rice"), result.drafts.map { it.merchant })
        assertEquals(1, result.unreadableDates)
        assertEquals("soon", result.unreadableExample)
    }

    @Test
    fun searchFindsPartsOfWordsInAnyScript() {
        fun finds(query: String, text: String) = TextSearch.matches(TextSearch.terms(query), text)
        assertTrue(finds("cafe", "Café Coffee Day"))
        assertTrue(finds("ffee", "Café Coffee Day"))
        assertTrue(finds("दूध", "अमूल दूध"))
        assertTrue(finds("コー", "コーヒー"))
        assertFalse(finds("दूध", "दाल"))
        assertFalse(finds("tea", "Café Coffee Day"))
    }

    @Test
    fun spokenAmountsReadWholeNumbers() {
        assertEquals("100000" to "rent", SpokenAmountParser.parse("1,00,000 rent"))
        assertEquals("100000" to "rent", SpokenAmountParser.parse("100,000 rent"))
        assertEquals("200000" to "car", SpokenAmountParser.parse("2 lakh car"))
        assertEquals("250" to "Swiggy dinner", SpokenAmountParser.parse("250 Swiggy dinner"))
    }

    @Test
    fun spokenHalvesStayOneItem() {
        val onions = VoiceShoppingParser.parse("one and a half kilo onions").single()
        assertEquals("Onions", onions.name)
        assertEquals("1.5 kg", onions.quantityLabel)
        val rice = VoiceShoppingParser.parse("2 kg and a half rice and milk")
        assertEquals(listOf("Rice", "Milk"), rice.map { it.name })
        assertEquals("2.5 kg", rice.first().quantityLabel)
    }

    @Test
    fun spendingLeavesOutTransfersOfOwnMoney() {
        val now = System.currentTimeMillis()
        val tx = TransactionEntity(
            id = "t", accountId = "a", txType = "EXPENSE", amountMinor = -1L, currency = "INR", merchant = "m",
            occurredAtEpochMs = now, createdAtEpochMs = now, updatedAtEpochMs = now,
        )
        assertTrue(CashFlow.counts(tx, now))
        assertFalse(CashFlow.counts(tx.copy(linkType = TransactionEntity.LINK_GOAL, linkId = "g"), now))
        assertFalse(CashFlow.counts(tx.copy(occurredAtEpochMs = now + 3L * 86_400_000L), now))
        assertFalse(
            CashFlow.counts(tx.copy(accountId = "", reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW), now)
        )
    }

    @Test
    fun namesKeepTheirOwnCapitals() {
        assertEquals("TestUser McKay", MoneyFormatter.toTitleCaseName("TestUser McKay"))
        assertEquals("Asha Rao", MoneyFormatter.toTitleCaseName("asha RAO"))
    }
}
