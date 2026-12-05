package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.TransactionEntity
import java.util.Calendar
import java.util.TimeZone

/**
 * Which records count as spending or income. Balances follow every record; spending figures do not:
 * lending, repayments and goal contributions only move the user's own money around, a pending payment
 * without an account has moved nothing yet, and a record dated after today has not happened.
 */
object CashFlow {
    fun counts(
        tx: TransactionEntity,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Boolean = countsUntil(tx, endOfDay(nowMs, timeZone))

    /** Same as [counts] with the end of today already worked out, for loops over many rows (audit B4). */
    fun countsUntil(tx: TransactionEntity, endOfDayMs: Long): Boolean =
        tx.deletedAtEpochMs == null &&
            tx.linkType.isBlank() &&
            !(tx.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW && (tx.accountId.isBlank() || (tx.isCapturedAwaitingReview() && tx.appliedMinor == null))) &&
            tx.occurredAtEpochMs <= endOfDayMs

    fun endOfDay(nowMs: Long = System.currentTimeMillis(), timeZone: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
}
