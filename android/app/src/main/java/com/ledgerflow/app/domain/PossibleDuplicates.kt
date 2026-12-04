package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.TransactionEntity
import kotlin.math.abs

/**
 * One payment often reaches the phone twice: from the payment app and again from the bank. The two
 * alerts rarely share a merchant spelling or a reference, so they cannot be merged safely. Instead
 * a waiting payment is compared with the rest of the records and the user is told about a likely twin.
 */
object PossibleDuplicates {
    const val WINDOW_MS = 5 * 60_000L

    /** The record that most likely describes the same payment as [target], or null. */
    fun find(target: TransactionEntity, all: List<TransactionEntity>): TransactionEntity? {
        if (target.reviewStatus != TransactionEntity.STATUS_PENDING_REVIEW) return null
        return all.asSequence()
            .filter { it.id != target.id && it.deletedAtEpochMs == null }
            .filter { it.txType == target.txType && it.currency == target.currency }
            .filter { sameAmount(it, target) }
            .filter { abs(it.occurredAtEpochMs - target.occurredAtEpochMs) <= WINDOW_MS }
            // Two different references are two different payments.
            .filter { it.referenceId.isBlank() || target.referenceId.isBlank() || it.referenceId == target.referenceId }
            .minByOrNull { abs(it.occurredAtEpochMs - target.occurredAtEpochMs) }
    }

    private fun sameAmount(a: TransactionEntity, b: TransactionEntity): Boolean {
        val first = setOf(abs(a.amountMinor), abs(a.originalParsedAmountMinor ?: a.amountMinor))
        return abs(b.amountMinor) in first || abs(b.originalParsedAmountMinor ?: b.amountMinor) in first
    }
}
