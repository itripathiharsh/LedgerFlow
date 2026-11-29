package com.ledgerflow.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import kotlin.math.abs

enum class NudgeChannel { DUES, BUDGETS, CAPTURED, DIGEST }

data class NudgePrefs(
    val enabled: Boolean = true,
    val dues: Boolean = true,
    val budgets: Boolean = true,
    val weekly: Boolean = true,
    val pending: Boolean = true,
    val idle: Boolean = true,
    /** No notifications from this hour of the day… */
    val quietStartHour: Int = 22,
    /** …until this one. Equal hours mean no quiet time. */
    val quietEndHour: Int = 8,
)

data class BudgetState(val id: String, val name: String, val spentMinor: Long, val limitMinor: Long, val currency: String)

data class WeekSummary(
    val thisWeekMinor: Long,
    val lastWeekMinor: Long,
    val topCategory: String,
    val entries: Int,
)

data class NudgeInput(
    val nowMs: Long,
    val baseCurrency: String,
    val due: List<DueItem>,
    val budgets: List<BudgetState>,
    val pendingCount: Int,
    val oldestPendingAtMs: Long?,
    val week: WeekSummary,
    val lastEntryAtMs: Long?,
    val sentKeys: Set<String>,
    /** How many have already gone out today. */
    val sentToday: Int,
    val prefs: NudgePrefs,
    val zone: ZoneId = ZoneId.systemDefault(),
)

/**
 * Something worth telling the user. Amounts stay as numbers so the sender can format or hide them.
 */
data class PlannedNudge(
    val key: String,
    val moment: Moment,
    val channel: NudgeChannel,
    /** The screen a tap opens. */
    val route: String,
    val priority: Int,
    val name: String = "",
    val amountMinor: Long = 0L,
    val leftMinor: Long = 0L,
    val currency: String = "",
    val daysLeft: Int = 0,
    val percent: Int = 0,
    val count: Int = 0,
    val category: String = "",
)

/** Decides what is worth a notification right now. It sends little: at most [DAILY_LIMIT] a day. */
object NudgePlanner {
    const val DAILY_LIMIT = 3
    private const val OVERDUE_WINDOW_DAYS = 7

    fun isQuiet(hour: Int, prefs: NudgePrefs): Boolean {
        val start = prefs.quietStartHour
        val end = prefs.quietEndHour
        return when {
            start == end -> false
            start < end -> hour in start until end
            else -> hour >= start || hour < end
        }
    }

    fun plan(input: NudgeInput): List<PlannedNudge> {
        val prefs = input.prefs
        if (!prefs.enabled) return emptyList()
        val local = Instant.ofEpochMilli(input.nowMs).atZone(input.zone)
        if (isQuiet(local.hour, prefs)) return emptyList()
        val today = local.toLocalDate()
        val found = mutableListOf<PlannedNudge>()

        if (prefs.dues) input.due.mapNotNullTo(found) { dueNudge(it, input.zone) }

        if (prefs.budgets) {
            val month = "${today.year}-${today.monthValue}"
            input.budgets.filter { it.limitMinor > 0L }.forEach { budget ->
                val percent = (budget.spentMinor.toDouble() * 100.0 / budget.limitMinor).toInt()
                if (budget.spentMinor > budget.limitMinor) {
                    found += PlannedNudge(
                        "budget:${budget.id}:$month:over", Moment.BUDGET_OVER, NudgeChannel.BUDGETS, "budgets", 35,
                        name = budget.name, category = budget.name, percent = percent,
                        amountMinor = budget.spentMinor - budget.limitMinor, currency = budget.currency,
                    )
                } else if (percent >= 80) {
                    found += PlannedNudge(
                        "budget:${budget.id}:$month:80", Moment.BUDGET_WARNING, NudgeChannel.BUDGETS, "budgets", 55,
                        name = budget.name, category = budget.name, percent = percent,
                        amountMinor = budget.spentMinor, leftMinor = budget.limitMinor - budget.spentMinor,
                        currency = budget.currency,
                    )
                }
            }
        }

        val waitedADay = input.oldestPendingAtMs?.let { input.nowMs - it >= 86_400_000L } == true
        if (prefs.pending && input.pendingCount >= 3 && waitedADay) {
            // At most one reminder about the pile every three days.
            found += PlannedNudge(
                "pending:${today.toEpochDay() / 3}", Moment.PENDING_PILE, NudgeChannel.CAPTURED, "records", 60,
                count = input.pendingCount,
            )
        }

        val week = input.week
        if (prefs.weekly && today.dayOfWeek == DayOfWeek.SUNDAY && local.hour >= 18 && week.entries > 0) {
            val change = if (week.lastWeekMinor > 0L) {
                ((week.thisWeekMinor - week.lastWeekMinor).toDouble() * 100.0 / week.lastWeekMinor).toInt()
            } else {
                0
            }
            val moment = when {
                week.lastWeekMinor > 0L && change <= -5 -> Moment.WEEK_LESS
                week.lastWeekMinor > 0L && change >= 5 -> Moment.WEEK_MORE
                else -> Moment.WEEK_SAME
            }
            found += PlannedNudge(
                "weekly:${today.get(IsoFields.WEEK_BASED_YEAR)}-${today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}",
                moment, NudgeChannel.DIGEST, "analytics", 70,
                amountMinor = week.thisWeekMinor, currency = input.baseCurrency, percent = abs(change),
                category = week.topCategory,
            )
        }

        val lastEntry = input.lastEntryAtMs
        if (prefs.idle && lastEntry != null && local.hour in 19..21) {
            val days = DueDates.daysBetween(lastEntry, input.nowMs, input.zone)
            if (days >= 3) {
                val since = Instant.ofEpochMilli(lastEntry).atZone(input.zone).toLocalDate()
                // Once for each silence, however long it lasts.
                found += PlannedNudge("idle:$since", Moment.IDLE, NudgeChannel.DIGEST, "home", 90, count = days, daysLeft = days)
            }
        }

        val room = (DAILY_LIMIT - input.sentToday).coerceAtLeast(0)
        return found.filter { it.key !in input.sentKeys }.sortedBy { it.priority }.take(room)
    }

    private fun dueNudge(item: DueItem, zone: ZoneId): PlannedNudge? {
        val days = item.daysLeft
        val stage = if (days >= 0) {
            val offsets = when (item.kind) {
                DueKind.INCOME, DueKind.COLLECT_DEBT -> listOf(0)
                DueKind.AUTO_BILL -> listOf(1)
                DueKind.GOAL -> listOf(item.remindDaysBefore, 0)
                else -> listOf(item.remindDaysBefore, 1, 0)
            }
            // The closest notice that applies, so a run that was missed is not sent twice.
            offsets.filter { it >= days }.minOrNull()?.toString() ?: return null
        } else {
            if (-days > OVERDUE_WINDOW_DAYS) return null
            when (item.kind) {
                DueKind.INCOME, DueKind.GOAL, DueKind.AUTO_BILL -> return null
                DueKind.COLLECT_DEBT -> "late"
                else -> if (-days >= 3) "late3" else "late1"
            }
        }
        val moment = when {
            item.kind == DueKind.INCOME -> Moment.INCOME_DAY
            item.kind == DueKind.COLLECT_DEBT -> Moment.COLLECT_DEBT
            days < 0 -> Moment.OVERDUE
            item.kind == DueKind.AUTO_BILL -> Moment.AUTO_BILL
            item.kind == DueKind.PAY_DEBT -> Moment.PAY_DEBT
            item.kind == DueKind.GOAL -> Moment.GOAL_DATE
            item.kind == DueKind.CARD_DUE -> Moment.CARD_DUE
            item.kind == DueKind.INSURANCE -> Moment.INSURANCE
            item.kind == DueKind.TAX -> Moment.TAX
            item.kind == DueKind.SUBSCRIPTION -> Moment.SUBSCRIPTION
            days == 0 -> Moment.DUE_TODAY
            days == 1 -> Moment.DUE_TOMORROW
            else -> Moment.DUE_LATER
        }
        val priority = when {
            days == 0 && !item.isMoneyIn -> 10
            days < 0 -> 20
            days == 1 -> 30
            item.isMoneyIn -> 45
            else -> 40
        }
        val date = Instant.ofEpochMilli(item.dueAtEpochMs).atZone(zone).toLocalDate()
        return PlannedNudge(
            "due:${item.key}:$date:$stage", moment, NudgeChannel.DUES, "dates", priority,
            name = item.title, amountMinor = item.amountMinor, currency = item.currency, daysLeft = days,
        )
    }
}
