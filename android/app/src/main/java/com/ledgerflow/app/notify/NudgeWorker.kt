package com.ledgerflow.app.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.NudgeLogEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.BudgetState
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.CategoryHierarchy
import com.ledgerflow.app.domain.DueDates
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.NudgeInput
import com.ledgerflow.app.domain.NudgePlanner
import com.ledgerflow.app.domain.StatsScope
import com.ledgerflow.app.domain.WeekSummary
import com.ledgerflow.app.security.VaultSessionState
import com.ledgerflow.app.security.VaultStore
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Reads what the planner needs from the database. */
object NudgeData {
    private const val DAY_MS = 86_400_000L

    suspend fun input(
        db: LedgerDatabase,
        vault: VaultSessionState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): NudgeInput {
        val base = vault.baseCurrency
        val accounts = db.accountDao().getAllIncludingDeleted()
        val categories = db.categoryDao().getAllIncludingDeleted().associateBy { it.id }
        val transactions = db.transactionDao().getAllActive()
        val due = DueDates.collect(
            nowMs,
            db.plannedPaymentDao().getAllActive(),
            db.reminderDao().getAllActive(),
            db.debtDao().getAllActive(),
            db.savingsGoalDao().getAllActive(),
            accounts,
            zone,
        )

        val monthStart = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            .withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val monthFraction = calendar.get(Calendar.DAY_OF_MONTH).toFloat() /
            calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        val budgets = AnalyticsCalculator.computeBudgets(
            db.budgetDao().getAllActive(), transactions, base, monthStart, monthFraction, categories.values.toList(),
        ).map {
            BudgetState(
                it.budget.id, it.budget.name, it.spentMinor,
                FxConverter.convertMinor(it.budget.limitMinor, it.budget.currency, base), base,
            )
        }

        val todayEnd = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val spending = StatsScope.transactions(transactions, accounts)
            .filter { CashFlow.counts(it, nowMs) && it.txType == "EXPENSE" }
        fun between(from: Long, to: Long) = spending.filter { it.occurredAtEpochMs in from until to }
        fun total(rows: List<TransactionEntity>) =
            rows.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, base)) }
        val thisWeek = between(todayEnd - 7 * DAY_MS, todayEnd)
        val lastWeek = between(todayEnd - 14 * DAY_MS, todayEnd - 7 * DAY_MS)
        val top = thisWeek
            .groupBy { CategoryHierarchy.resolveTopLevelCategory(it.categoryId, categories)?.name ?: "Other" }
            .maxByOrNull { (_, rows) -> total(rows) }?.key.orEmpty()

        val waiting = transactions.filter { it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW }
        // Entries the user (or payment detection) added; bills that record themselves do not count.
        val lastEntry = transactions.filter { it.sourceTag != "PLANNED" }.maxOfOrNull { it.createdAtEpochMs }

        val todayStart = todayEnd - DAY_MS
        val log = db.nudgeLogDao()
        return NudgeInput(
            nowMs = nowMs,
            baseCurrency = base,
            due = due,
            budgets = budgets,
            pendingCount = waiting.size,
            oldestPendingAtMs = waiting.minOfOrNull { it.createdAtEpochMs },
            week = WeekSummary(total(thisWeek), total(lastWeek), top, thisWeek.size),
            lastEntryAtMs = lastEntry,
            sentKeys = log.allKeys().toHashSet(),
            sentToday = log.since(todayStart).size,
            prefs = vault.nudgePrefs(),
            zone = zone,
        )
    }
}

/** Looks every couple of hours for something worth saying. */
class NudgeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val vault = VaultStore(app).read()
        if (!vault.nudgesEnabled || !Notifier.canPost(app)) return Result.success()
        val db = LedgerDatabase.getInstance(app)
        run(db, vault) { Notifier.post(app, it, vault) }
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "ledger_nudges"
        private const val NOW = "ledger_nudges_now"
        private const val LOG_DAYS = 500L

        /** Plans and sends. Only what was actually shown is remembered, so the rest is tried again. */
        suspend fun run(
            db: LedgerDatabase,
            vault: VaultSessionState,
            nowMs: Long = System.currentTimeMillis(),
            send: (com.ledgerflow.app.domain.PlannedNudge) -> Boolean,
        ): Int {
            var sent = 0
            NudgePlanner.plan(NudgeData.input(db, vault, nowMs)).forEach { nudge ->
                if (send(nudge)) {
                    db.nudgeLogDao().add(NudgeLogEntity(nudge.key, nowMs))
                    sent++
                }
            }
            db.nudgeLogDao().deleteBefore(nowMs - LOG_DAYS * 86_400_000L)
            return sent
        }

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NudgeWorker>(2, TimeUnit.HOURS).build(),
            )
        }

        fun runSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<NudgeWorker>().build(),
            )
        }
    }
}
