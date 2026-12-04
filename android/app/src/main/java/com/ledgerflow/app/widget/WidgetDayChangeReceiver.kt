package com.ledgerflow.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fired by the once-a-day alarm set in [LedgerWidgetCoordinator.scheduleDayChangeRefresh] so the widgets
 * roll over to the new day (and a changed system theme) without waiting for the platform's update tick.
 * Not exported: only this app's own PendingIntent reaches it.
 */
class WidgetDayChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_DAY_CHANGED) return
        val appContext = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                // Refreshing re-arms the next alarm.
                runCatching { LedgerWidgetCoordinator.refreshAllWidgetsNow(appContext) }
                LedgerWidgetCoordinator.scheduleDayChangeRefresh(appContext)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DAY_CHANGED = "com.ledgerflow.app.widget.ACTION_DAY_CHANGED"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
