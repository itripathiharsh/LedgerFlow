package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class DueSource { PLANNED, REMINDER, DEBT, GOAL }

enum class DueKind {
    BILL, AUTO_BILL, INCOME, CARD_DUE, EMI, INSURANCE, TAX, SUBSCRIPTION, DOCUMENT, OTHER,
    PAY_DEBT, COLLECT_DEBT, GOAL,
}

/** One date that matters, wherever in the app it was entered. */
data class DueItem(
    val source: DueSource,
    val sourceId: String,
    val kind: DueKind,
    val title: String,
    val dueAtEpochMs: Long,
    /** 0 when no amount is known. */
    val amountMinor: Long,
    val currency: String,
    /** Calendar days from today; negative once the date has passed. */
    val daysLeft: Int,
    val remindDaysBefore: Int,
) {
    val key: String get() = "${source.name}:$sourceId"
    val isMoneyIn: Boolean get() = kind == DueKind.INCOME || kind == DueKind.COLLECT_DEBT
}

/** Gathers scheduled bills, the user's own reminders, debts and goals into one timeline. */
object DueDates {
    fun daysBetween(fromMs: Long, toMs: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        return ChronoUnit.DAYS.between(day(fromMs), day(toMs)).toInt()
    }

    fun collect(
        nowMs: Long,
        planned: List<PlannedPaymentEntity>,
        reminders: List<ReminderEntity>,
        debts: List<DebtEntity>,
        goals: List<SavingsGoalEntity>,
        accounts: List<AccountEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<DueItem> {
        val items = mutableListOf<DueItem>()
        fun add(
            source: DueSource, id: String, kind: DueKind, title: String, dueMs: Long, amount: Long,
            currency: String, remind: Int,
        ) {
            items += DueItem(source, id, kind, title, dueMs, abs(amount), currency, daysBetween(nowMs, dueMs, zone), remind)
        }
        planned.filter { it.deletedAtEpochMs == null }.forEach {
            val income = it.txType.equals("INCOME", ignoreCase = true)
            val kind = if (income) DueKind.INCOME else if (it.autoPay) DueKind.AUTO_BILL else DueKind.BILL
            add(
                DueSource.PLANNED, it.id, kind, it.title, it.nextDueAtEpochMs, it.amountMinor, it.currency,
                if (income) 0 else 3,
            )
        }
        val accountById = accounts.associateBy { it.id }
        // A reminder for a bill that is already scheduled (same name, dates within 20 days) is the
        // same date entered twice; the schedule wins, as in the forecast.
        val scheduled = items.filter { it.source == DueSource.PLANNED }
            .map { CategorySuggester.normalize(it.title) to it.dueAtEpochMs }
            .filter { it.first.isNotEmpty() }
        fun sameAsScheduledBill(title: String, dueMs: Long): Boolean {
            val name = CategorySuggester.normalize(title)
            return name.isNotEmpty() && scheduled.any { (other, otherDue) ->
                other == name && abs(daysBetween(otherDue, dueMs, zone)) <= 20
            }
        }
        reminders.filter {
            it.deletedAtEpochMs == null && it.completedAtEpochMs == null && !sameAsScheduledBill(it.title, it.dueAtEpochMs)
        }.forEach { reminder ->
            val card = reminder.accountId?.let { accountById[it] }
            // A card's last date to pay carries whatever the card owes right now.
            val owed = if (reminder.kind == ReminderEntity.KIND_CARD_DUE && reminder.amountMinor == 0L && card != null) {
                (-card.balanceMinor).coerceAtLeast(0L)
            } else {
                null
            }
            val kind = DueKind.entries.firstOrNull { it.name == reminder.kind } ?: DueKind.OTHER
            add(
                DueSource.REMINDER, reminder.id, kind, reminder.title, reminder.dueAtEpochMs,
                owed ?: reminder.amountMinor, if (owed != null) card!!.currency else reminder.currency,
                reminder.remindDaysBefore,
            )
        }
        debts.filter { it.deletedAtEpochMs == null && it.remainingAmountMinor > 0L && it.dueAtEpochMs != null }
            .forEach {
                val kind = if (it.direction.equals("BORROWED", ignoreCase = true)) {
                    DueKind.PAY_DEBT
                } else {
                    DueKind.COLLECT_DEBT
                }
                add(
                    DueSource.DEBT, it.id, kind, it.personName, it.dueAtEpochMs!!, it.remainingAmountMinor,
                    it.currency, 3,
                )
            }
        goals.filter { it.deletedAtEpochMs == null && it.targetDateEpochMs != null && it.status == "ACTIVE" }
            .forEach {
                add(
                    DueSource.GOAL, it.id, DueKind.GOAL, it.name, it.targetDateEpochMs!!,
                    (it.targetAmountMinor - it.savedAmountMinor).coerceAtLeast(0L), it.currency, 7,
                )
            }
        return items.sortedWith(compareBy<DueItem> { it.dueAtEpochMs }.thenBy { it.title })
    }
}
