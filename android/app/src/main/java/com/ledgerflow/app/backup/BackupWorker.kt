package com.ledgerflow.app.backup

import android.content.Context
import android.net.Uri
import androidx.room.InvalidationTracker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ledgerflow.app.LedgerFlowApplication
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.NudgeLogEntity
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.domain.Moment
import com.ledgerflow.app.domain.NudgeChannel
import com.ledgerflow.app.domain.PlannedNudge
import com.ledgerflow.app.notify.Notifier
import com.ledgerflow.app.notify.NudgeData
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Runs one backup to the chosen folder and records how it went. */
object BackupRunner {
    private val mutex = Mutex()

    /**
     * Runs [block] while no backup is running and none can start. Changing the password goes through here,
     * so a backup already in flight finishes under the old one and the next starts under the new one.
     */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Returns null when automatic backup is switched off. */
    suspend fun run(
        db: LedgerDatabase,
        repo: LedgerSyncRepository,
        vault: VaultStore,
        folderFor: (String) -> BackupFolder,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): BackupResult? = mutex.withLock {
        val settings = vault.read()
        if (settings.autoBackupFolder.isBlank()) return null
        val result = try {
            val snapshot = if (db.hasUserData()) repo.backupSnapshot() else null
            AutoBackup.write(
                folderFor(settings.autoBackupFolder), snapshot, settings.autoBackupPassphrase,
                settings.autoBackupDigest, nowMs, force = force,
            )
        } catch (error: Exception) {
            BackupResult.Failed(error.message ?: "The backup could not be made.")
        }
        vault.update {
            // The folder may have been changed or switched off while this ran.
            if (it.autoBackupFolder != settings.autoBackupFolder) return@update it
            when (result) {
                is BackupResult.Written ->
                    it.copy(autoBackupAtEpochMs = result.atEpochMs, autoBackupDigest = result.digest, autoBackupError = "")
                is BackupResult.Failed -> it.copy(autoBackupError = result.reason)
                BackupResult.Unchanged -> it.copy(autoBackupError = "")
                BackupResult.NothingToSave -> it
            }
        }
        result
    }
}

class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? LedgerFlowApplication ?: return Result.success()
        val result = BackupRunner.run(
            app.database, app.syncRepository, app.vaultStore,
            { TreeBackupFolder(app, Uri.parse(it)) },
        )
        if (result is BackupResult.Failed) tellUser(app)
        return Result.success()
    }

    /** A backup that quietly stopped working is worse than none, so say so, once a day at most. */
    private suspend fun tellUser(app: LedgerFlowApplication) {
        val vault = VaultStore(app).read()
        if (!vault.nudgesEnabled) return
        val key = "${NudgeData.BACKUP_ALERT_KEY_PREFIX}${LocalDate.now().toEpochDay()}"
        val log = app.database.nudgeLogDao()
        if (key in log.allKeys()) return
        val shown = Notifier.post(
            app, PlannedNudge(key, Moment.BACKUP_FAILED, NudgeChannel.SYSTEM, "backup", 0), vault,
        )
        if (shown) log.add(NudgeLogEntity(key, System.currentTimeMillis()))
    }

    companion object {
        private const val SOON = "ledger_backup_soon"
        private const val DAILY = "ledger_backup_daily"
        private const val SETTLE_SECONDS = 45L

        /** The tables whose changes belong in a backup. */
        private val tables = arrayOf(
            "accounts", "categories", "transactions", "budgets", "planned_payments", "holdings", "magic_rules",
            "debts", "savings_goals", "shopping_lists", "shopping_items", "reminders",
        )

        /** Waits for a burst of changes to settle, then saves once. */
        fun requestSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                SOON,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<BackupWorker>().setInitialDelay(SETTLE_SECONDS, TimeUnit.SECONDS).build(),
            )
        }

        fun scheduleDaily(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                DAILY,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS).build(),
            )
        }

        /** Asks for a backup after any change to the user's data. Call off the main thread. */
        fun watch(context: Context, db: LedgerDatabase, vault: VaultStore) {
            db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(tables) {
                override fun onInvalidated(tables: Set<String>) {
                    if (vault.read().autoBackupFolder.isNotBlank()) requestSoon(context)
                }
            })
        }
    }
}
