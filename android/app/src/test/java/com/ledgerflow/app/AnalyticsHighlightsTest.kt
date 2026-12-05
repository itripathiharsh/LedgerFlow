package com.ledgerflow.app

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.AnalyticsHighlights
import com.ledgerflow.app.domain.AnalyticsRangePreset
import com.ledgerflow.app.domain.HighlightKind
import com.ledgerflow.app.domain.HighlightTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AnalyticsHighlightsTest {
    private fun at(y: Int, m: Int, d: Int): Long =
        Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0, 0) }.timeInMillis

    private val now = at(2026, 12, 20)
    private val bank = AccountEntity(
        "A", "A", accountType = "CHECKING", currency = "INR", balanceMinor = 500_000L,
        createdAtEpochMs = at(2026, 1, 1), updatedAtEpochMs = at(2026, 1, 1),
    )

    private fun tx(id: String, type: String, amount: Long, whenMs: Long) = TransactionEntity(
        id = id, accountId = "A", txType = type, amountMinor = if (type == "EXPENSE") -amount else amount,
        currency = "INR", merchant = id, occurredAtEpochMs = whenMs, createdAtEpochMs = whenMs, updatedAtEpochMs = whenMs,
    )

    private fun bundle(txs: List<TransactionEntity>): AnalyticsBundle = AnalyticsEngine.computeFullAnalytics(
        listOf(bank), emptyList(), txs, emptyList(), emptyList(), "INR",
        AnalyticsEngine.buildDateRange(AnalyticsRangePreset.MONTH_1, now), now,
    )

    @Test
    fun anEmptyPeriodHasNothingToSay() {
        assertTrue(AnalyticsHighlights.from(bundle(emptyList())).none { it.kind == HighlightKind.OVERSPENT })
    }

    @Test
    fun spendingMoreThanEarnedIsFlaggedFirst() {
        val found = AnalyticsHighlights.from(
            bundle(listOf(tx("pay", "INCOME", 10_000L, at(2026, 12, 2)), tx("rent", "EXPENSE", 30_000L, at(2026, 12, 3)))),
        )
        assertEquals(HighlightKind.OVERSPENT, found.first().kind)
        assertEquals(HighlightTone.WATCH, found.first().tone)
        assertEquals(20_000L, found.first().amountMinor)
    }

    @Test
    fun aHealthySavingRateIsGoodNews() {
        val found = AnalyticsHighlights.from(
            bundle(listOf(tx("pay", "INCOME", 100_000L, at(2026, 12, 2)), tx("food", "EXPENSE", 40_000L, at(2026, 12, 3)))),
        )
        val saving = found.first { it.kind == HighlightKind.SAVING_WELL }
        assertEquals(60, saving.percent)
        assertEquals(HighlightTone.GOOD, saving.tone)
    }

    @Test
    fun theListIsCappedAndWatchItemsComeFirst() {
        val found = AnalyticsHighlights.from(
            bundle(listOf(tx("pay", "INCOME", 10_000L, at(2026, 12, 2)), tx("rent", "EXPENSE", 30_000L, at(2026, 12, 3)))),
            max = 2,
        )
        assertTrue(found.size <= 2)
        assertEquals(found.sortedBy { it.tone.ordinal }, found)
    }
}
