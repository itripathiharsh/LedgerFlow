package com.ledgerflow.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Internal non-exported BroadcastReceiver handling direct shopping-item checkbox taps from
 * Widget B without launching any Activity.
 */
class WidgetShoppingActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TOGGLE_SHOPPING_ITEM) return
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID)?.trim().orEmpty()
        if (itemId.isBlank()) return
        // A tap on a locked phone must not edit the list behind the lock screen unless the user allows widgets there.
        if (LedgerWidgetCoordinator.isDeviceLocked(context) && !VaultStore(context).read().showWidgetsOnLockScreen) return
        val targetChecked = if (intent.hasExtra(EXTRA_TARGET_CHECKED)) intent.getBooleanExtra(EXTRA_TARGET_CHECKED, false) else null
        if (!inFlightItemIds.add(itemId)) return

        val appContext = context.applicationContext
        val pendingResult: PendingResult? = goAsync()
        receiverScope.launch {
            try {
                val db = LedgerDatabase.getInstance(appContext)
                // Shopping lists are not cloud-synced, so there is nothing to upload here.
                db.toggleShoppingItemCheckedAtomic(itemId, desiredChecked = targetChecked)
                LedgerWidgetCoordinator.refreshAllWidgetsNow(appContext)
            } finally {
                inFlightItemIds.remove(itemId)
                pendingResult?.finish()
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_SHOPPING_ITEM = "com.ledgerflow.app.widget.ACTION_TOGGLE_SHOPPING_ITEM"
        const val EXTRA_ITEM_ID = "extra_shopping_item_id"
        const val EXTRA_TARGET_CHECKED = "extra_shopping_target_checked"

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val inFlightItemIds = ConcurrentHashMap.newKeySet<String>()

        /** [targetChecked] makes the tap idempotent: set the item to that state instead of flipping whatever it is now. */
        fun toggleIntent(context: Context, itemId: String, targetChecked: Boolean? = null): Intent =
            Intent(context, WidgetShoppingActionReceiver::class.java).apply {
                action = ACTION_TOGGLE_SHOPPING_ITEM
                putExtra(EXTRA_ITEM_ID, itemId)
                if (targetChecked != null) putExtra(EXTRA_TARGET_CHECKED, targetChecked)
            }
    }
}
