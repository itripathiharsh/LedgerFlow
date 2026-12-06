package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.TransactionEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class CapState { UNDER, NEAR, OVER }

/** How this week's spending sits against the cap the user chose. Amounts are in the base currency. */
data class WeekCap(
    val capMinor: Long,
    val spentMinor: Long,
    val daysLeft: Int,
) {
    val remainingMinor: Long get() = capMinor - spentMinor
    val state: CapState
        get() = when {
            spentMinor > capMinor -> CapState.OVER
            spentMinor * 100 >= capMinor * 80 -> CapState.NEAR
            else -> CapState.UNDER
        }

    /** Share of the cap used, 0 to 100, for a meter. */
    val usedPercent: Int get() = if (capMinor <= 0L) 0 else (spentMinor * 100 / capMinor).coerceIn(0L, 100L).toInt()
}

/** Days with no spending, and the weekly cap. Both are worked out from records, so there is nothing extra to keep. */
object SpendingChallenges {
    private fun counted(tx: TransactionEntity) =
        tx.deletedAtEpochMs == null && tx.txType == "EXPENSE" && tx.linkType.isBlank() &&
            tx.reviewStatus == TransactionEntity.STATUS_CONFIRMED && !tx.isRefundOrReversal

    private fun dayOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    /** Spending days, so a day with a counted expense is "spent". */
    private fun spendDays(transactions: List<TransactionEntity>, zone: ZoneId): Set<LocalDate> =
        transactions.filter(::counted).mapTo(HashSet()) { dayOf(it.occurredAtEpochMs, zone) }

    /** The first day the user recorded anything; days before it are not "no-spend", they are just before the app. */
    private fun firstDay(transactions: List<TransactionEntity>, zone: ZoneId): LocalDate? =
        transactions.filter { it.deletedAtEpochMs == null }.minOfOrNull { it.occurredAtEpochMs }?.let { dayOf(it, zone) }

    /** Days in a row, ending today, with nothing spent. Zero when something was spent today. */
    fun noSpendStreak(transactions: List<TransactionEntity>, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val start = firstDay(transactions, zone) ?: return 0
        val spent = spendDays(transactions, zone)
        var day = dayOf(nowMs, zone)
        var streak = 0
        while (!day.isBefore(start) && day !in spent) {
            streak++
            day = day.minusDays(1)
        }
        return streak
    }

    /** No-spend days among the last [days] days (today included), counting only days since the first record. */
    fun noSpendDays(transactions: List<TransactionEntity>, nowMs: Long, days: Int, zone: ZoneId = ZoneId.systemDefault()): Int {
        val start = firstDay(transactions, zone) ?: return 0
        val spent = spendDays(transactions, zone)
        val today = dayOf(nowMs, zone)
        return (0 until days).count {
            val day = today.minusDays(it.toLong())
            !day.isBefore(start) && day !in spent
        }
    }

    /** Monday to Sunday of the week holding [nowMs]. Spending is converted to [baseCurrency]. */
    fun weekCap(
        transactions: List<TransactionEntity>,
        capMinor: Long,
        baseCurrency: String,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WeekCap? {
        if (capMinor <= 0L) return null
        val today = dayOf(nowMs, zone)
        val monday = today.with(DayOfWeek.MONDAY)
        val spent = transactions.filter(::counted)
            .filter { !dayOf(it.occurredAtEpochMs, zone).isBefore(monday) && !dayOf(it.occurredAtEpochMs, zone).isAfter(today) }
            .sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, baseCurrency)) }
        val daysLeft = ChronoUnit.DAYS.between(today, monday.plusDays(6)).toInt()
        return WeekCap(capMinor, spent, daysLeft)
    }
}
