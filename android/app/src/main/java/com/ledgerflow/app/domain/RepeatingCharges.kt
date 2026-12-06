package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.TransactionEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** How often a charge comes back. */
enum class RepeatCadence(val days: Int, val tolerance: Int) {
    WEEKLY(7, 1), MONTHLY(30, 4), QUARTERLY(91, 7), YEARLY(365, 12);

    /** What one payment costs per month, for adding different cadences together. */
    fun monthlyOf(amountMinor: Long): Long = when (this) {
        WEEKLY -> amountMinor * 52 / 12
        MONTHLY -> amountMinor
        QUARTERLY -> amountMinor / 3
        YEARLY -> amountMinor / 12
    }
}

/** A payee that has been paid again and again for about the same amount. */
data class RepeatingCharge(
    val payee: String,
    val currency: String,
    val cadence: RepeatCadence,
    val amountMinor: Long,
    val count: Int,
    val lastAtEpochMs: Long,
    val nextAtEpochMs: Long,
    /** True when a reminder with this name already exists, so nothing needs adding. */
    val scheduled: Boolean,
) {
    val monthlyMinor: Long get() = cadence.monthlyOf(amountMinor)
}

/**
 * Spots charges that repeat on their own (a streaming plan, a SIP, a gym) from past spending, so the user
 * is warned before the next one. It only reads records already confirmed; it never changes anything.
 */
object RepeatingCharges {
    private const val DAY_MS = 86_400_000L
    private const val AMOUNT_SLACK_PERCENT = 15L
    private const val MAX_RESULTS = 12

    fun find(
        transactions: List<TransactionEntity>,
        planned: List<PlannedPaymentEntity>,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<RepeatingCharge> {
        val groups = transactions
            .filter {
                it.deletedAtEpochMs == null && it.txType == "EXPENSE" && it.linkType.isBlank() &&
                    it.reviewStatus == TransactionEntity.STATUS_CONFIRMED && !it.isRefundOrReversal && it.amountMinor != 0L
            }
            .groupBy { CategorySuggester.normalize(it.merchant) to it.currency }
            .filterKeys { (payee, _) -> payee.length >= 3 }

        val reminders = planned.filter { it.deletedAtEpochMs == null }.map { CategorySuggester.normalize(it.title) }

        return groups.mapNotNull { (key, rows) -> read(key.first, key.second, rows, reminders, nowMs, zone) }
            .sortedByDescending { it.monthlyMinor }
            .take(MAX_RESULTS)
    }

    private fun read(
        payee: String,
        currency: String,
        rows: List<TransactionEntity>,
        reminders: List<String>,
        nowMs: Long,
        zone: ZoneId,
    ): RepeatingCharge? {
        // One payment a day at most: two taps on the same day are one charge.
        val byDay = rows.sortedBy { it.occurredAtEpochMs }
            .distinctBy { Instant.ofEpochMilli(it.occurredAtEpochMs).atZone(zone).toLocalDate() }
        if (byDay.size < 3) return null

        val gaps = byDay.zipWithNext { a, b ->
            val from = Instant.ofEpochMilli(a.occurredAtEpochMs).atZone(zone).toLocalDate().toEpochDay()
            val to = Instant.ofEpochMilli(b.occurredAtEpochMs).atZone(zone).toLocalDate().toEpochDay()
            (to - from).toInt()
        }
        val typical = gaps.sorted()[gaps.size / 2]
        val cadence = RepeatCadence.entries.firstOrNull { abs(typical - it.days) <= it.tolerance } ?: return null
        val onBeat = gaps.count { abs(it - cadence.days) <= cadence.tolerance * 2 }
        if (onBeat * 100 < gaps.size * 70) return null

        val amounts = byDay.map { abs(it.amountMinor) }.sorted()
        val typicalAmount = amounts[amounts.size / 2]
        val steady = amounts.count { abs(it - typicalAmount) * 100 <= typicalAmount * AMOUNT_SLACK_PERCENT }
        if (steady * 100 < amounts.size * 70) return null

        val last = byDay.last().occurredAtEpochMs
        val next = last + cadence.days * DAY_MS
        // Nothing for two beats means it has stopped.
        if (nowMs - last > 2L * cadence.days * DAY_MS) return null

        val scheduled = reminders.any { it.isNotEmpty() && (it == payee || it.contains(payee) || payee.contains(it)) }
        return RepeatingCharge(payee, currency, cadence, typicalAmount, byDay.size, last, next, scheduled)
    }
}
