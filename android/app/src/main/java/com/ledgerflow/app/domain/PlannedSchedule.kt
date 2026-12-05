package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.PlannedPaymentEntity
import java.util.Calendar

/** Due payments waiting for the user to record or skip them. */
data class AutoPayDecision(
    val plannedId: String,
    val title: String,
    val count: Int,
    val amountMinor: Long,
    val currency: String,
    val enableAutoPay: Boolean,
)

/** Which occurrences of a scheduled payment are due, and which of them need the user's say. */
object PlannedSchedule {
    /** Auto-pay records a short gap by itself. A longer backlog waits until the user decides. */
    const val AUTO_POST_LIMIT = 2
    private const val MAX_OCCURRENCES = 600

    /** Start of the local day containing [epochMs]. */
    fun startOfDay(epochMs: Long): Long = Calendar.getInstance().apply {
        timeInMillis = epochMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /**
     * A bill is due for the whole of its due day. Older bills carry the clock time of the moment they were
     * created, which must not decide whether a bill due today has been posted yet (audit P3).
     */
    fun isDue(dueMs: Long, nowMs: Long): Boolean = dueMs <= nowMs || startOfDay(dueMs) <= nowMs

    /** Due moments of [item] up to [nowMs], oldest first. */
    fun due(item: PlannedPaymentEntity, nowMs: Long): List<Long> {
        val anchor = AnalyticsCalculator.anchorDayOf(item)
        val result = mutableListOf<Long>()
        var cursor = item.nextDueAtEpochMs
        while (isDue(cursor, nowMs) && result.size < MAX_OCCURRENCES) {
            result += cursor
            val next = AnalyticsCalculator.advanceDueDate(cursor, item.cadence, anchor)
            if (next <= cursor) break
            cursor = next
        }
        return result
    }

    /** The first due moment after [nowMs]. */
    fun nextAfter(item: PlannedPaymentEntity, nowMs: Long): Long {
        val last = due(item, nowMs).lastOrNull() ?: return item.nextDueAtEpochMs
        return AnalyticsCalculator.advanceDueDate(last, item.cadence, AnalyticsCalculator.anchorDayOf(item))
    }

    /** Occurrences due before today: turning auto-pay on must not record these unasked. */
    fun missed(item: PlannedPaymentEntity, nowMs: Long): List<Long> {
        val todayStart = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return due(item, nowMs).filter { it < todayStart }
    }

    /** What an auto-pay item is holding back, or nothing when it can carry on by itself. */
    fun waiting(item: PlannedPaymentEntity, nowMs: Long): List<Long> {
        if (!item.autoPay || item.deletedAtEpochMs != null) return emptyList()
        return due(item, nowMs).takeIf { it.size > AUTO_POST_LIMIT }.orEmpty()
    }
}
