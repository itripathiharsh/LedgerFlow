package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.TransactionEntity
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** What importing old entries should do to the account's balance. */
enum class StatementBalance {
    /** Today's balance is already right; the entries only explain how it got there. */
    KEEP,

    /** Set the balance to the statement's closing figure. */
    MATCH_STATEMENT,

    /** Add the entries on top of the balance. */
    APPLY,
}

object StatementDuplicates {
    /**
     * Rows that look like something already recorded: the same account, the same money in the same
     * direction, a day apart at most. Each record can stand for only one row.
     */
    fun find(
        rows: List<StatementRow>,
        transactions: List<TransactionEntity>,
        accountId: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Set<Int> {
        data class Known(val signed: Long, val date: java.time.LocalDate, var used: Boolean = false)
        val known = transactions.filter { it.deletedAtEpochMs == null }.mapNotNull { tx ->
            val magnitude = abs(tx.appliedMinor ?: tx.amountMinor)
            val signed = when {
                tx.txType == "TRANSFER" && tx.transferAccountId == accountId ->
                    abs(tx.appliedTransferMinor ?: tx.amountMinor)
                tx.accountId != accountId -> return@mapNotNull null
                tx.txType == "INCOME" -> magnitude
                else -> -magnitude
            }
            Known(signed, Instant.ofEpochMilli(tx.occurredAtEpochMs).atZone(zone).toLocalDate())
        }.groupBy { it.signed }
        val found = HashSet<Int>()
        // Same-day matches are claimed first, so a neighbour a day away cannot take them.
        for (reach in 0L..1L) {
            rows.forEachIndexed { index, row ->
                if (index in found) return@forEachIndexed
                val match = known[row.amountMinor]?.firstOrNull {
                    !it.used && abs(ChronoUnit.DAYS.between(it.date, row.date)) <= reach
                } ?: return@forEachIndexed
                match.used = true
                found += index
            }
        }
        return found
    }
}
