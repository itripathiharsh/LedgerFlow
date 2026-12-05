package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.TransactionEntity
import java.util.Calendar
import kotlin.math.abs

/**
 * The numbers behind the optional Home charts. Pure functions over the records already shown elsewhere, so each
 * figure follows the same rules as spending everywhere else: pending, linked and future records do not count.
 */
object HomeChartData {
    data class Month(val startMs: Long, val inflowMinor: Long, val outflowMinor: Long) {
        val netMinor: Long get() = inflowMinor - outflowMinor
    }

    private fun inBase(tx: TransactionEntity, base: String) =
        abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, base))

    private fun counted(txs: List<TransactionEntity>, nowMs: Long): List<TransactionEntity> {
        val end = CashFlow.endOfDay(nowMs)
        return txs.filter { CashFlow.countsUntil(it, end) && (it.txType == "EXPENSE" || it.txType == "INCOME") }
    }

    private fun startOfMonth(nowMs: Long, monthsBack: Int): Long = Calendar.getInstance().apply {
        timeInMillis = nowMs
        add(Calendar.MONTH, -monthsBack)
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Income and spending for each of the last [months] months, oldest first, this month last. */
    fun monthly(txs: List<TransactionEntity>, base: String, nowMs: Long, months: Int = 6): List<Month> {
        val rows = counted(txs, nowMs)
        return (months - 1 downTo 0).map { back ->
            val start = startOfMonth(nowMs, back)
            val end = startOfMonth(nowMs, back - 1)
            val inMonth = rows.filter { it.occurredAtEpochMs in start until end }
            Month(
                start,
                inMonth.filter { it.txType == "INCOME" }.sumOf { inBase(it, base) },
                inMonth.filter { it.txType == "EXPENSE" }.sumOf { inBase(it, base) },
            )
        }
    }

    /** Spending for each of the last [days] days, oldest first. Empty days are zero, so the line keeps its shape. */
    fun dailySpend(txs: List<TransactionEntity>, base: String, nowMs: Long, days: Int = 30): List<TrendPoint> {
        val rows = counted(txs, nowMs).filter { it.txType == "EXPENSE" }
        return (days - 1 downTo 0).map { back ->
            val start = Calendar.getInstance().apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, -back)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val end = start + 24L * 3_600_000L
            TrendPoint(
                label = "",
                epochMs = start,
                valueMinor = rows.filter { it.occurredAtEpochMs in start until end }.sumOf { inBase(it, base) },
            )
        }
    }

    /** Total spending per day of week over the last [days] days, Monday first. */
    fun weekday(txs: List<TransactionEntity>, base: String, nowMs: Long, days: Int = 90): List<Pair<Int, Long>> {
        val from = nowMs - days * 24L * 3_600_000L
        val totals = HashMap<Int, Long>()
        counted(txs, nowMs).filter { it.txType == "EXPENSE" && it.occurredAtEpochMs >= from }.forEach {
            val dow = Calendar.getInstance().apply { timeInMillis = it.occurredAtEpochMs }.get(Calendar.DAY_OF_WEEK)
            totals[dow] = (totals[dow] ?: 0L) + inBase(it, base)
        }
        val order = listOf(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
            Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY,
        )
        return order.map { it to (totals[it] ?: 0L) }
    }

    /** The places money went most since [sinceMs], biggest first. Records with no name are grouped as blank and skipped. */
    fun topMerchants(txs: List<TransactionEntity>, base: String, nowMs: Long, sinceMs: Long, limit: Int = 5): List<Pair<String, Long>> =
        counted(txs, nowMs)
            .filter { it.txType == "EXPENSE" && it.occurredAtEpochMs >= sinceMs && it.merchant.isNotBlank() }
            .groupBy { it.merchant.trim().lowercase() }
            .map { (_, rows) -> rows.first().merchant.trim() to rows.sumOf { inBase(it, base) } }
            .sortedByDescending { it.second }
            .take(limit)

    /** Spending since [sinceMs] per top-level category id (sub-categories fold into their parent), biggest first. */
    fun spendByCategory(
        txs: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        base: String,
        nowMs: Long,
        sinceMs: Long,
    ): List<Pair<String, Long>> {
        val byId = categories.associateBy { it.id }
        return counted(txs, nowMs)
            .filter { it.txType == "EXPENSE" && it.occurredAtEpochMs >= sinceMs }
            .groupBy { tx ->
                val id = tx.categoryId.orEmpty()
                byId[id]?.let { it.parentCategoryId ?: it.id } ?: id
            }
            .mapValues { (_, rows) -> rows.sumOf { inBase(it, base) } }
            .filterValues { it > 0L }
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    /** What each account with money in it holds, in the base currency, biggest first. Debts and empty accounts are left out. */
    fun accountSplit(accounts: List<AccountEntity>, base: String): List<Pair<AccountEntity, Long>> =
        accounts.filter { it.deletedAtEpochMs == null }
            .map { it to FxConverter.convertMinor(it.balanceMinor, it.currency, base) }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }
}
