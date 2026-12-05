package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.TransactionEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** How much the forecast has to go on. */
enum class Readiness { LEARNING, ROUGH, GOOD }

/** One expected movement of money on a known day. Negative amounts go out. */
data class ForecastEvent(
    val date: LocalDate,
    val title: String,
    val amountMinor: Long,
    /** True when it was noticed in past records rather than entered as a schedule. */
    val detected: Boolean = false,
)

data class ForecastPoint(val date: LocalDate, val expectedMinor: Long, val lowMinor: Long, val highMinor: Long)

data class BudgetForecast(
    val name: String,
    val spentMinor: Long,
    val projectedMinor: Long,
    val limitMinor: Long,
    /** The day this month the limit is expected to be reached, when it is not already. */
    val crossesOn: LocalDate?,
)

data class GoalForecast(
    val name: String,
    val remainingMinor: Long,
    /** When it fills at the recent pace; null when nothing was added lately. */
    val reachedOn: LocalDate?,
    val targetDate: LocalDate?,
    val neededPerMonthMinor: Long?,
)

data class Forecast(
    val today: LocalDate,
    val currency: String,
    val readiness: Readiness,
    val daysOfHistory: Int,
    /** Cash and bank money after what is owed on cards. */
    val startMinor: Long,
    val dailySpendMinor: Long,
    val points: List<ForecastPoint>,
    /** Known movements within the horizon, soonest first. */
    val events: List<ForecastEvent>,
    val monthEnd: ForecastPoint,
    val lowest: ForecastPoint,
    /** First day the expected figure drops below zero. */
    val runsOutOn: LocalDate?,
    val budgets: List<BudgetForecast>,
    val goals: List<GoalForecast>,
    val spentThisMonthMinor: Long,
    /** Spending in the same days of last month, or null without records that far back. */
    val spentSameDaysLastMonthMinor: Long?,
    /** Money owed to the user with a date; shown, not counted. */
    val expectedFromOthersMinor: Long,
)

/**
 * Looks ahead from what the records show: schedules and reminders on their dates, payments that
 * repeat monthly, and everyday spending at its recent daily rate. Income that is neither scheduled
 * nor regular is left out, so the picture errs on the careful side.
 */
object ForecastEngine {
    const val HORIZON_DAYS = 90
    private const val LOOKBACK_DAYS = 90
    private const val RECURRING_LOOKBACK_DAYS = 180
    private const val MINIMUM_RATE_DAYS = 14
    private const val DAY_MS = 86_400_000L
    /** How many missed dates of a stale schedule are walked through to reach today. */
    private const val MAX_CATCH_UP_STEPS = 2000

    private val spendable = setOf("CASH", "CHECKING", "SAVINGS", "DEBIT_CARD", "SHARED", "OVERDRAFT")
    private val cards = setOf("CREDIT_CARD", "CARD")

    private data class Movement(val tx: TransactionEntity, val date: LocalDate, val effect: Long, val payee: String)

    fun compute(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        planned: List<PlannedPaymentEntity>,
        reminders: List<ReminderEntity>,
        debts: List<DebtEntity>,
        goals: List<SavingsGoalEntity>,
        budgets: List<BudgetEntity>,
        categories: List<CategoryEntity>,
        baseCurrency: String,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Forecast {
        fun dateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        fun base(minor: Long, currency: String) = FxConverter.convertMinor(minor, currency, baseCurrency)
        val today = dateOf(nowMs)
        val horizonEnd = today.plusDays(HORIZON_DAYS.toLong())

        val included = StatsScope.accounts(accounts).filter { it.deletedAtEpochMs == null }
        val pool = included.filter { AccountTypeCatalog.normalize(it.accountType).let { t -> t in spendable || t in cards } }
        val poolIds = pool.mapTo(HashSet()) { it.id }
        // Removed accounts still decide how their old records are read.
        val everPool = accounts.filter {
            !it.excludeFromStats && AccountTypeCatalog.normalize(it.accountType).let { t -> t in spendable || t in cards }
        }.mapTo(HashSet()) { it.id }

        val start = pool.sumOf { account ->
            val balance = base(account.balanceMinor, account.currency)
            // A card only ever takes away: its unused limit is not money.
            if (AccountTypeCatalog.normalize(account.accountType) in cards) minOf(balance, 0L) else balance
        }

        val past = transactions.mapNotNull { tx ->
            if (tx.deletedAtEpochMs != null || tx.occurredAtEpochMs > nowMs + DAY_MS) return@mapNotNull null
            if (tx.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW && (tx.accountId.isBlank() || (tx.isCapturedAwaitingReview() && tx.appliedMinor == null))) return@mapNotNull null
            val date = dateOf(tx.occurredAtEpochMs)
            if (date.isAfter(today)) return@mapNotNull null
            val magnitude = abs(base(tx.amountMinor, tx.currency))
            val from = tx.accountId in everPool
            val effect = when (tx.txType) {
                "EXPENSE" -> if (from) -magnitude else 0L
                "INCOME" -> if (from) magnitude else 0L
                "TRANSFER" -> {
                    val to = tx.transferAccountId in everPool
                    if (from && !to) -magnitude else if (!from && to) magnitude else 0L
                }
                else -> 0L
            }
            if (effect == 0L) null else Movement(tx, date, effect, CategorySuggester.normalize(tx.merchant))
        }

        // ---- Known schedules ----
        val events = mutableListOf<ForecastEvent>()
        val scheduledNames = HashSet<String>()
        val livePlanned = planned.filter { it.deletedAtEpochMs == null }
        livePlanned.forEach { item ->
            scheduledNames += CategorySuggester.normalize(item.title)
            if (item.accountId != null && item.accountId !in poolIds) return@forEach
            val amount = abs(base(item.amountMinor, item.currency))
            if (amount == 0L) return@forEach
            val signed = if (item.txType.equals("INCOME", ignoreCase = true)) amount else -amount
            var due = item.nextDueAtEpochMs
            var guard = 0
            var overdueCounted = false
            while (!dateOf(due).isAfter(horizonEnd) && guard++ < MAX_CATCH_UP_STEPS) {
                val date = dateOf(due)
                // A bill whose date has passed is still to be paid; expected income that did not come is not assumed.
                // A stale schedule is still ONE bill to pay, however many of its dates were missed.
                if (!date.isBefore(today)) {
                    events += ForecastEvent(date, item.title, signed)
                } else if (signed < 0 && !overdueCounted) {
                    events += ForecastEvent(today, item.title, signed)
                    overdueCounted = true
                }
                val next = AnalyticsCalculator.advanceDueDate(due, item.cadence, AnalyticsCalculator.anchorDayOf(item))
                if (next <= due) break
                due = next
            }
        }

        fun duplicatesSchedule(date: LocalDate, amount: Long) = events.any {
            !it.detected && it.amountMinor == amount && abs(ChronoUnit.DAYS.between(it.date, date)) <= 3
        }

        reminders.filter { it.deletedAtEpochMs == null && it.completedAtEpochMs == null }.forEach { reminder ->
            scheduledNames += CategorySuggester.normalize(reminder.title)
            // What is owed on a card is already taken off the starting figure, so its date is listed
            // without moving any money. So is a date that came with no amount.
            // A reminder pointing at an account outside the pool (a loan, an investment) moves no pooled money.
            val outsidePool = reminder.accountId != null && reminder.accountId !in poolIds
            val amount = if (reminder.kind == ReminderEntity.KIND_CARD_DUE || outsidePool) {
                0L
            } else {
                abs(base(reminder.amountMinor, reminder.currency))
            }
            val title = CategorySuggester.normalize(reminder.title)
            var due = reminder.dueAtEpochMs
            var guard = 0
            var overdueCounted = false
            while (!dateOf(due).isAfter(horizonEnd) && guard++ < MAX_CATCH_UP_STEPS) {
                val late = dateOf(due).isBefore(today)
                val date = maxOf(dateOf(due), today)
                val sameAsBill = title.isNotEmpty() &&
                    events.any { !it.detected && CategorySuggester.normalize(it.title) == title && abs(ChronoUnit.DAYS.between(it.date, date)) <= 20 }
                // Missed dates of a stale repeating reminder collapse into one entry on today.
                if (!(late && overdueCounted) && !sameAsBill && (amount == 0L || !duplicatesSchedule(date, -amount))) {
                    events += ForecastEvent(date, reminder.title, -amount)
                    if (late) overdueCounted = true
                }
                if (reminder.repeat == ReminderEntity.REPEAT_NONE) break
                val next = AnalyticsCalculator.advanceDueDate(due, reminder.repeat, reminder.anchorDay)
                if (next <= due) break
                due = next
            }
        }

        var fromOthers = 0L
        debts.filter { it.deletedAtEpochMs == null && it.remainingAmountMinor > 0L && it.dueAtEpochMs != null }.forEach {
            val date = dateOf(it.dueAtEpochMs!!)
            if (date.isAfter(horizonEnd)) return@forEach
            val amount = base(it.remainingAmountMinor, it.currency)
            if (it.direction.equals("BORROWED", ignoreCase = true)) {
                val name = CategorySuggester.normalize(it.personName)
                val alreadyListed = name.isNotEmpty() && events.any {
                    e -> !e.detected && CategorySuggester.normalize(e.title) == name && abs(ChronoUnit.DAYS.between(e.date, maxOf(date, today))) <= 20
                }
                if (!alreadyListed) events += ForecastEvent(maxOf(date, today), it.personName, -amount)
            } else {
                fromOthers += amount
            }
        }

        // ---- Monthly patterns nobody entered as a schedule ----
        val regular = HashSet<String>()
        // Detected bills with their category, so a budget's projection can include them too.
        val detectedBills = mutableListOf<Triple<String?, Long, LocalDate>>()
        past.filter {
            it.tx.sourceTag != "PLANNED" && it.tx.linkType.isBlank() && it.payee.isNotEmpty() &&
                ChronoUnit.DAYS.between(it.date, today) <= RECURRING_LOOKBACK_DAYS
        }
            .groupBy { (if (it.effect > 0) "+" else "-") + it.payee }
            .forEach { (_, group) ->
                val rows = group.sortedBy { it.date }
                if (rows.size < 3) return@forEach
                val last = rows.takeLast(4)
                val gaps = last.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.date, b.date) }
                if (gaps.any { it !in 25L..35L }) return@forEach
                val amounts = last.map { abs(it.effect) }.sorted()
                val median = amounts[amounts.size / 2]
                if (amounts.any { abs(it - median) > median / 5 }) return@forEach
                rows.forEach { regular += it.tx.id }
                val latest = rows.last()
                if (latest.payee in scheduledNames) return@forEach
                val signed = if (latest.effect > 0) median else -median
                var step = 1L
                while (true) {
                    var date = latest.date.plusMonths(step++)
                    if (date.isAfter(horizonEnd)) break
                    // More than a week late means it has probably stopped.
                    if (date.isBefore(today.minusDays(7))) {
                        if (step == 2L) break else continue
                    }
                    if (date.isBefore(today)) date = today
                    if (!duplicatesSchedule(date, signed)) {
                        events += ForecastEvent(date, latest.tx.merchant, signed, detected = true)
                        if (signed < 0) detectedBills += Triple(latest.tx.categoryId, -signed, date)
                    }
                }
            }
        events.sortWith(compareBy<ForecastEvent> { it.date }.thenBy { it.title })

        // ---- Everyday spending ----
        val firstRecord = past.minOfOrNull { it.date }
        val history = firstRecord?.let { ChronoUnit.DAYS.between(it, today).toInt() + 1 } ?: 0
        val observed = history.coerceAtMost(LOOKBACK_DAYS)
        // Money the user keeps putting into a goal, or paying towards a debt that has no due date, really
        // leaves the accounts every week, so it counts as ongoing spending. Debts with a date are already
        // listed in full on it, and a debt's opening is a one-off.
        val activeGoalIds = goals.filter { it.deletedAtEpochMs == null && it.status == "ACTIVE" }.mapTo(HashSet()) { it.id }
        val dateless = debts.filter {
            it.deletedAtEpochMs == null && it.remainingAmountMinor > 0L && it.dueAtEpochMs == null &&
                it.direction.equals("BORROWED", ignoreCase = true)
        }.mapTo(HashSet()) { it.id }
        fun ongoingLink(tx: TransactionEntity) = tx.linkType.isBlank() ||
            (tx.linkType == TransactionEntity.LINK_GOAL && tx.linkId in activeGoalIds) ||
            (tx.linkType == TransactionEntity.LINK_DEBT_REPAYMENT && tx.linkId in dateless)
        val everyday = past.filter {
            it.effect < 0 && it.tx.txType == "EXPENSE" && ongoingLink(it.tx) && it.tx.sourceTag != "PLANNED" &&
                it.tx.id !in regular && (it.payee.isEmpty() || it.payee !in scheduledNames) &&
                ChronoUnit.DAYS.between(it.date, today) < LOOKBACK_DAYS
        }
        // A rare very large purchase is not a daily habit.
        val sizes = everyday.map { -it.effect }.sorted()
        val ceiling = if (sizes.size >= 10) sizes[sizes.size / 2] * 10 else Long.MAX_VALUE
        val habitual = everyday.filter { -it.effect <= ceiling }
        val rateDays = observed.coerceAtLeast(MINIMUM_RATE_DAYS)
        val dailyRate = habitual.sumOf { -it.effect }.toDouble() / rateDays

        val weeks = observed / 7
        val weeklyDeviation = if (weeks >= 2) {
            val totals = DoubleArray(weeks)
            habitual.forEach {
                val week = (ChronoUnit.DAYS.between(it.date, today) / 7).toInt()
                if (week < weeks) totals[week] += -it.effect.toDouble()
            }
            val mean = totals.average()
            sqrt(totals.sumOf { (it - mean) * (it - mean) } / (weeks - 1))
        } else {
            dailyRate * 7 * 0.6
        }

        val byDay = events.groupBy { it.date }
        var scheduled = 0L
        val points = (0..HORIZON_DAYS).map { offset ->
            val date = today.plusDays(offset.toLong())
            scheduled += byDay[date]?.sumOf { it.amountMinor } ?: 0L
            val expected = start + scheduled - (dailyRate * offset).roundToLong()
            val spread = (1.28 * weeklyDeviation * sqrt(offset / 7.0)).roundToLong()
            ForecastPoint(date, expected, expected - spread, expected + spread)
        }
        val daysToMonthEnd = ChronoUnit.DAYS.between(today, today.withDayOfMonth(today.lengthOfMonth())).toInt()
        // The lowest point of the coming month is the one worth acting on.
        val lowest = points.take(31).minByOrNull { it.expectedMinor }!!
        val runsOut = points.firstOrNull { it.expectedMinor < 0L }?.date

        // ---- Budgets ----
        val categoryMap = categories.associateBy { it.id }
        val monthStart = today.withDayOfMonth(1)
        val monthEnd = today.withDayOfMonth(today.lengthOfMonth())
        // Budgets count every account (see StatsScope); so does this forecast, or the two would disagree (audit B6).
        val scoped = transactions
            .filter { CashFlow.counts(it, nowMs) && it.txType == "EXPENSE" }
        val scopedFirst = scoped.minOfOrNull { dateOf(it.occurredAtEpochMs) }
        val scopedDays = scopedFirst?.let { ChronoUnit.DAYS.between(it, today).toInt() + 1 } ?: 0
        fun share(tx: TransactionEntity, budget: BudgetEntity): Long {
            val total = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, budget.currency))
            val wanted = budget.categoryId ?: return total
            val assigned = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
            return CategoryHierarchy.allocateAcrossIds(total, assigned).sumOf { (id, part) ->
                if (id != null && (id == wanted || CategoryHierarchy.isDescendantOrSelf(id, wanted, categoryMap))) part else 0L
            }
        }
        val budgetForecasts = budgets.filter { it.deletedAtEpochMs == null && it.limitMinor > 0L }.map { budget ->
            val spent = scoped.filter { !dateOf(it.occurredAtEpochMs).isBefore(monthStart) }.sumOf { share(it, budget) }
            val recent = scoped.filter {
                it.sourceTag != "PLANNED" && it.id !in regular &&
                    ChronoUnit.DAYS.between(dateOf(it.occurredAtEpochMs), today) < LOOKBACK_DAYS
            }.sumOf { share(it, budget) }
            val rate = recent.toDouble() / scopedDays.coerceIn(MINIMUM_RATE_DAYS, LOOKBACK_DAYS)
            val upcoming = livePlanned.filter {
                !it.txType.equals("INCOME", ignoreCase = true) &&
                    (budget.categoryId == null || (it.categoryId != null &&
                        CategoryHierarchy.isDescendantOrSelf(it.categoryId, budget.categoryId, categoryMap)))
            }.flatMap { item ->
                val amount = abs(FxConverter.convertMinor(item.amountMinor, item.currency, budget.currency))
                val dues = generateSequence(item.nextDueAtEpochMs) { due ->
                    AnalyticsCalculator.advanceDueDate(due, item.cadence, AnalyticsCalculator.anchorDayOf(item))
                        .takeIf { it > due }
                }.takeWhile { !dateOf(it).isAfter(monthEnd) }.take(MAX_CATCH_UP_STEPS).toList()
                // Missed dates of a stale schedule are one bill still to pay, not one per missed date.
                val missed = dues.filter { dateOf(it).isBefore(today) }
                val coming = dues.filter { !dateOf(it).isBefore(today) }
                (missed.take(1) + coming).map { maxOf(dateOf(it), today) to amount }
            } + detectedBills.filter { (categoryId, _, date) ->
                !date.isAfter(monthEnd) &&
                    (budget.categoryId == null || (categoryId != null &&
                        CategoryHierarchy.isDescendantOrSelf(categoryId, budget.categoryId, categoryMap)))
            }.map { (_, amount, date) -> date to abs(FxConverter.convertMinor(amount, baseCurrency, budget.currency)) }
            var running = spent.toDouble()
            var crosses: LocalDate? = null
            for (offset in 0..daysToMonthEnd) {
                val date = today.plusDays(offset.toLong())
                if (offset > 0) running += rate
                running += upcoming.filter { it.first == date }.sumOf { it.second }
                if (crosses == null && spent < budget.limitMinor && running >= budget.limitMinor) crosses = date
            }
            BudgetForecast(
                budget.name,
                base(spent, budget.currency),
                base(running.roundToLong(), budget.currency),
                base(budget.limitMinor, budget.currency),
                crosses,
            )
        }

        // ---- Goals ----
        val goalForecasts = goals.filter { it.deletedAtEpochMs == null && it.status == "ACTIVE" }.mapNotNull { goal ->
            val remaining = goal.targetAmountMinor - goal.savedAmountMinor
            if (remaining <= 0L) return@mapNotNull null
            val added = transactions.filter {
                it.deletedAtEpochMs == null && it.linkType == TransactionEntity.LINK_GOAL && it.linkId == goal.id &&
                    it.txType == "EXPENSE" && ChronoUnit.DAYS.between(dateOf(it.occurredAtEpochMs), today) in 0L..89L
            }
            val reached = if (added.isEmpty()) {
                null
            } else {
                val total = added.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, goal.currency)) }
                val span = ChronoUnit.DAYS.between(added.minOf { dateOf(it.occurredAtEpochMs) }, today).toInt() + 1
                val perDay = total.toDouble() / span.coerceAtLeast(30)
                val days = ceil(remaining / perDay)
                if (days.isFinite() && days <= 3650) today.plusDays(days.toLong()) else null
            }
            val target = goal.targetDateEpochMs?.let { dateOf(it) }
            val needed = target?.takeIf { it.isAfter(today) }?.let {
                val months = (ChronoUnit.DAYS.between(today, it) / 30.44).coerceAtLeast(1.0)
                base((remaining / months).roundToLong(), goal.currency)
            }
            GoalForecast(goal.name, base(remaining, goal.currency), reached, target, needed)
        }

        // ---- This month against last ----
        fun spentBetween(from: LocalDate, to: LocalDate) = scoped.filter {
            val date = dateOf(it.occurredAtEpochMs)
            !date.isBefore(from) && !date.isAfter(to)
        }.sumOf { abs(base(it.amountMinor, it.currency)) }
        val previousStart = monthStart.minusMonths(1)
        val previousSame = if (scopedFirst != null && !scopedFirst.isAfter(previousStart.plusDays(2))) {
            spentBetween(previousStart, today.minusMonths(1))
        } else {
            null
        }

        val spendingRecords = past.count { it.effect < 0 }
        val readiness = when {
            history < 14 || spendingRecords < 10 -> Readiness.LEARNING
            history < 60 -> Readiness.ROUGH
            else -> Readiness.GOOD
        }
        return Forecast(
            today = today,
            currency = baseCurrency,
            readiness = readiness,
            daysOfHistory = history,
            startMinor = start,
            dailySpendMinor = dailyRate.roundToLong(),
            points = points,
            events = events,
            monthEnd = points[daysToMonthEnd],
            lowest = lowest,
            runsOutOn = runsOut,
            budgets = budgetForecasts,
            goals = goalForecasts,
            spentThisMonthMinor = spentBetween(monthStart, today),
            spentSameDaysLastMonthMinor = previousSame,
            expectedFromOthersMinor = fromOthers,
        )
    }
}
