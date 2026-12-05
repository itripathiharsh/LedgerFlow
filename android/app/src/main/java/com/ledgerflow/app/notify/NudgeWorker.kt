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
import com.ledgerflow.app.domain.NudgeChannel
import com.ledgerflow.app.domain.NudgeInput
import com.ledgerflow.app.i18n.tr
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
    /** Log keys of backup-failure alerts, which do not count against the daily limit. */
    const val BACKUP_ALERT_KEY_PREFIX = "backup_failed:"

    suspend fun input(
        db: LedgerDatabase,
        vault: VaultSessionState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        mutedChannels: Set<NudgeChannel> = emptySet(),
        lastOpenedAtMs: Long? = null,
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

        // Whole calendar days in the user's zone, so a 23- or 25-hour day does not shift the windows.
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        fun startOfDay(offset: Long) = today.plusDays(offset).atStartOfDay(zone).toInstant().toEpochMilli()
        val todayStart = startOfDay(0)
        val todayEnd = startOfDay(1)
        val spending = StatsScope.transactions(transactions, accounts)
            .filter { CashFlow.counts(it, nowMs) && it.txType == "EXPENSE" }
        fun between(from: Long, to: Long) = spending.filter { it.occurredAtEpochMs in from until to }
        fun total(rows: List<TransactionEntity>) =
            rows.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, base)) }
        val thisWeek = between(startOfDay(-6), todayEnd)
        val lastWeek = between(startOfDay(-13), startOfDay(-6))
        val top = thisWeek
            .groupBy { CategoryHierarchy.resolveTopLevelCategory(it.categoryId, categories)?.name ?: tr("Other") }
            .maxByOrNull { (_, rows) -> total(rows) }?.key.orEmpty()

        val waiting = transactions.filter { it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW }
        // Entries the user made or confirmed. Bills that record themselves and detected payments still
        // waiting for review are not the user keeping their books, so they do not count.
        val lastEntry = transactions
            .filter { it.sourceTag != "PLANNED" && !it.isCapturedAwaitingReview() }
            .maxOfOrNull { it.createdAtEpochMs }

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
            lastOpenedAtMs = lastOpenedAtMs,
            sentKeys = log.allKeys().toHashSet(),
            // The cap is for reminders; a backup warning shares the log but not the three slots.
            sentToday = log.since(todayStart).count { !it.key.startsWith(BACKUP_ALERT_KEY_PREFIX) },
            prefs = vault.nudgePrefs(),
            zone = zone,
            mutedChannels = mutedChannels,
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
        run(db, vault, mutedChannels = Notifier.mutedChannels(app), lastOpenedAtMs = AppUsage.lastOpenedAtMs(app)) { Notifier.post(app, it, vault) }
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
            mutedChannels: Set<NudgeChannel> = emptySet(),
            lastOpenedAtMs: Long? = null,
            send: (com.ledgerflow.app.domain.PlannedNudge) -> Boolean,
        ): Int {
            var sent = 0
            val log = db.nudgeLogDao()
            NudgePlanner.plan(NudgeData.input(db, vault, nowMs, mutedChannels = mutedChannels, lastOpenedAtMs = lastOpenedAtMs)).forEach { nudge ->
                // Claim the key first: a second worker running at the same time, or a run restarted after
                // it was cancelled mid-way, then finds it taken instead of alerting twice.
                if (log.add(NudgeLogEntity(nudge.key, nowMs)) == -1L) return@forEach
                if (send(nudge)) {
                    sent++
                } else {
                    // Not shown: give the key back so it is tried again (cancellation must not skip this).
                    withContext(NonCancellable) { log.remove(nudge.key) }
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
                // Queued behind a run in progress rather than cancelling it half-way.
                NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<NudgeWorker>().build(),
            )
        }
    }
}
