package com.ledgerflow.app.service

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ledgerflow.app.domain.SupportedPaymentApps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PayAndTrackNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == applicationContext.packageName) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val app = SupportedPaymentApps.resolve(pkg) ?: return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = bigText.ifBlank { extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty() }
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val key = sbn.key.orEmpty()
        val postTime = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val appContext = applicationContext

        // The scope outlives this service: the system can stop the service at any moment, and a
        // capture that is half done must finish rather than be lost.
        captureScope.launch {
            retryOnce {
                PayAndTrackCapture.capturePaymentDetailed(
                    context = appContext,
                    title = title,
                    text = text,
                    packageName = app.packageName,
                    appName = app.displayName,
                    subText = subText,
                    notificationKey = key,
                    occurredAtEpochMs = postTime,
                    manualEntry = false,
                )
            }
        }
    }

    // The system (or an aggressive battery manager) can drop the connection; without asking to be
    // bound again, detection would stay dead until the user toggled notification access by hand.
    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        requestRebind(ComponentName(this, PayAndTrackNotificationListenerService::class.java))
    }

    companion object {
        private val captureScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val RETRY_DELAY_MS = 3_000L

        /**
         * Runs [block]; if it fails (the database busy or the vault not readable for a moment), tries once
         * more after [delayMs]. Returns null when both attempts fail. Notifications are not stored
         * anywhere before this, so a failure that is not retried loses the payment.
         */
        internal suspend fun <T> retryOnce(delayMs: Long = RETRY_DELAY_MS, block: suspend () -> T): T? {
            repeat(2) { attempt ->
                try {
                    return block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (attempt == 0) delay(delayMs)
                }
            }
            return null
        }
    }
}
