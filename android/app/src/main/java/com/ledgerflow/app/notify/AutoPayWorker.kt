package com.ledgerflow.app.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ledgerflow.app.LedgerFlowApplication
import com.ledgerflow.app.work.SyncWorker
import java.util.concurrent.TimeUnit

/**
 * Records auto-pay bills that have come due even when LedgerFlow stays closed (audit P2). It does not
 * depend on reminders or notification permission. Posting is idempotent per occurrence, so it may overlap
 * the start-up and resume passes safely.
 */
class AutoPayWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? LedgerFlowApplication ?: return Result.success()
        // Rates first: a payment in another currency is converted with them.
        app.syncRepository.restoreCachedFxRates()
        val run = app.database.runDueAutoPay()
        if (run.posted > 0 || run.switchedOffTitles.isNotEmpty()) SyncWorker.enqueueWhenOnline(app)
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "ledger_autopay"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<AutoPayWorker>(6, TimeUnit.HOURS).build(),
            )
        }
    }
}
