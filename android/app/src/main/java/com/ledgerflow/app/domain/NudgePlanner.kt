package com.ledgerflow.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import kotlin.math.abs

/** SYSTEM carries app-health alerts (a failed backup), apart from payment dates. */
enum class NudgeChannel { DUES, BUDGETS, CAPTURED, DIGEST, SYSTEM }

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
    /** Channels switched off in Android: nothing is planned for them, so they never use up a daily slot. */
    val mutedChannels: Set<NudgeChannel> = emptySet(),
    /** When the user last had the app open, or null if unknown. */
    val lastOpenedAtMs: Long? = null,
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
    /** The weekly summary may still go out until this hour on Monday. */
    private const val WEEKLY_CATCH_UP_UNTIL_HOUR = 12
    /** The "stopped adding records" nudge goes with the first run outside quiet hours from this hour on. */
    private const val IDLE_FROM_HOUR = 17
    private const val MAX_NOTICE_DAYS = 60
    /** The come-back nudge goes out from midday, outside quiet hours. */
    private const val COMEBACK_FROM_HOUR = 12
    private const val COMEBACK_EVERY_DAYS = 2
    private const val COMEBACK_WEEKLY_AFTER_DAYS = 14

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
        // Sunday evening, or Monday morning for a run that Doze or standby held back until then.
        val sundayEvening = today.dayOfWeek == DayOfWeek.SUNDAY && local.hour >= 18
        val mondayCatchUp = today.dayOfWeek == DayOfWeek.MONDAY && local.hour < WEEKLY_CATCH_UP_UNTIL_HOUR
        if (prefs.weekly && (sundayEvening || mondayCatchUp) && week.entries > 0) {
            val weekDay = if (mondayCatchUp) today.minusDays(1) else today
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
                "weekly:${weekDay.get(IsoFields.WEEK_BASED_YEAR)}-${weekDay.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}",
                moment, NudgeChannel.DIGEST, "analytics", 70,
                amountMinor = week.thisWeekMinor, currency = input.baseCurrency, percent = abs(change),
                category = week.topCategory,
            )
        }

        // Not opened for a couple of days: a gentle nudge every two days, then weekly after two weeks away.
        val opened = input.lastOpenedAtMs
        var comeback = false
        if (prefs.idle && opened != null && local.hour >= COMEBACK_FROM_HOUR) {
            val away = DueDates.daysBetween(opened, input.nowMs, input.zone)
            if (away >= COMEBACK_EVERY_DAYS) {
                val weekly = away >= COMEBACK_WEEKLY_AFTER_DAYS
                val slot = today.toEpochDay() / (if (weekly) 7 else COMEBACK_EVERY_DAYS)
                found += PlannedNudge("comeback:${if (weekly) "w" else "d"}$slot", Moment.COMEBACK, NudgeChannel.DIGEST, "home", 85, count = away, daysLeft = away)
                comeback = true
            }
        }

        val lastEntry = input.lastEntryAtMs
        // One "you have been away" message a day is enough: the come-back nudge covers this one.
        if (prefs.idle && !comeback && lastEntry != null && local.hour >= IDLE_FROM_HOUR) {
            val days = DueDates.daysBetween(lastEntry, input.nowMs, input.zone)
            if (days >= 3) {
                val since = Instant.ofEpochMilli(lastEntry).atZone(input.zone).toLocalDate()
                // Once for each silence, however long it lasts.
                found += PlannedNudge("idle:$since", Moment.IDLE, NudgeChannel.DIGEST, "home", 90, count = days, daysLeft = days)
            }
        }

        val room = (DAILY_LIMIT - input.sentToday).coerceAtLeast(0)
        return found.filter { it.key !in input.sentKeys && it.channel !in input.mutedChannels }.sortedBy { it.priority }.take(room)
    }

    private fun dueKey(itemKey: String, date: String, stage: String) = "due:$itemKey:$date:$stage"

    /**
     * Every key a due nudge for [itemKey] could have been sent under for the date [dueAtMs], so a
     * delivered notification can be taken down once the item is done or deleted.
     */
    fun dueKeysFor(itemKey: String, dueAtMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<String> {
        val date = Instant.ofEpochMilli(dueAtMs).atZone(zone).toLocalDate().toString()
        val stages = (0..MAX_NOTICE_DAYS).map { it.toString() } + listOf("late", "late1", "late3")
        return stages.map { dueKey(itemKey, date, it) }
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
                // Income that did not come and a goal date that passed give nothing to act on; an
                // auto-pay that never recorded does (it falls through to the bill stages below).
                DueKind.INCOME, DueKind.GOAL -> return null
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
            dueKey(item.key, date.toString(), stage), moment, NudgeChannel.DUES, "dates", priority,
            name = item.title, amountMinor = item.amountMinor, currency = item.currency, daysLeft = days,
        )
    }
}
