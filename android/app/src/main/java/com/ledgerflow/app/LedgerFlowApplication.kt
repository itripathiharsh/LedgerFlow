package com.ledgerflow.app

import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.util.ExportCache
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.room.InvalidationTracker
import androidx.work.Configuration
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.update.AppUpdateManager
import com.ledgerflow.app.widget.LedgerWidgetCoordinator
import com.ledgerflow.app.work.SyncWorker
import com.ledgerflow.app.work.UpdateCheckWorker
import com.ledgerflow.app.backup.BackupWorker
import com.ledgerflow.app.notify.Notifier
import com.ledgerflow.app.data.local.releaseContributionsOfDeletedGoals
import com.ledgerflow.app.notify.AutoPayWorker
import com.ledgerflow.app.notify.NudgeWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LedgerFlowApplication : Application(), Configuration.Provider {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: LedgerDatabase
        private set
    lateinit var vaultStore: VaultStore
        private set
    lateinit var remoteClient: SupabaseSyncClient
        private set
    lateinit var syncRepository: LedgerSyncRepository
        private set
    lateinit var updateManager: AppUpdateManager
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        database = LedgerDatabase.getInstance(this)
        vaultStore = VaultStore(this)
        I18n.apply(this, vaultStore.read().appLanguage)
        remoteClient = SupabaseSyncClient()
        syncRepository = LedgerSyncRepository(this, database, vaultStore, remoteClient)
        updateManager = AppUpdateManager(this, vaultStore)

        applicationScope.launch {
            // Shared reports and backups are plain text, so copies do not stay around.
            ExportCache.purge(this@LedgerFlowApplication)
            // Cleared first, before any slower database work, so it cannot remove a newer download.
            updateManager.expireStalePendingRelaunch()
            if (!vaultStore.read().pendingUpdateRelaunch) {
                AppUpdateManager.cleanupUpdateCache(this@LedgerFlowApplication)
            }
            SeedData.ensureMinimalSetup(database, defaultCurrency = vaultStore.read().baseCurrency)
            database.restoreMissingAccounts()
            database.releaseContributionsOfDeletedGoals()
            database.refreshLinkedRecords()
            // Rates first: payments recorded automatically are converted with them.
            syncRepository.restoreCachedFxRates()
            val autoPay = database.runDueAutoPay()
            if (autoPay.posted > 0 || autoPay.switchedOffTitles.isNotEmpty()) SyncWorker.enqueueWhenOnline(this@LedgerFlowApplication)
            LedgerWidgetCoordinator.retireUnusedLegacyWidgets(this@LedgerFlowApplication)
            LedgerWidgetCoordinator.refreshAllWidgetsNow(this@LedgerFlowApplication)
            // Watching starts after start-up tidying, so opening the app alone does not ask for a copy.
            BackupWorker.watch(this@LedgerFlowApplication, database, vaultStore)
            if (vaultStore.read().autoBackupFolder.isNotBlank()) BackupWorker.scheduleDaily(this@LedgerFlowApplication)
        }
        database.invalidationTracker.addObserver(
            object : InvalidationTracker.Observer(
                arrayOf("transactions", "accounts", "shopping_lists", "shopping_items")
            ) {
                override fun onInvalidated(tables: Set<String>) {
                    LedgerWidgetCoordinator.requestRefresh(this@LedgerFlowApplication)
                }
            }
        )
        registerLockScreenPrivacyReceiver()
        LedgerWidgetCoordinator.scheduleDayChangeRefresh(this)
        SyncWorker.schedulePeriodic(this)
        Notifier.ensureChannels(this)
        NudgeWorker.schedule(this)
        AutoPayWorker.schedule(this)
        // Builds that never update themselves (Play, the test app) have nothing for this job to do.
        if (AppUpdateManager.selfUpdateAllowed) UpdateCheckWorker.schedulePeriodic(this) else UpdateCheckWorker.cancel(this)
    }

    /** A system dark-mode flip changes how "System" theme widgets must be drawn; nothing else would redraw them. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        LedgerWidgetCoordinator.requestRefresh(this)
    }

    private fun registerLockScreenPrivacyReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> LedgerWidgetCoordinator.onScreenOff(context)
                    Intent.ACTION_USER_PRESENT -> LedgerWidgetCoordinator.onUserPresent(context)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, filter)
        }
    }
}
