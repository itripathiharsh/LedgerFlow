package com.ledgerflow.app.notify

import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.i18n.I18n
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ledgerflow.app.MainActivity
import com.ledgerflow.app.R
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.Moment
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.NudgeChannel
import com.ledgerflow.app.domain.NudgeCopy
import com.ledgerflow.app.domain.NudgePlanner
import com.ledgerflow.app.domain.NudgePrefs
import com.ledgerflow.app.domain.NudgeVoice
import com.ledgerflow.app.domain.PlannedNudge
import com.ledgerflow.app.security.VaultSessionState
import java.util.Calendar

fun VaultSessionState.nudgePrefs() = NudgePrefs(
    enabled = nudgesEnabled,
    dues = nudgeDues,
    budgets = nudgeBudgets,
    weekly = nudgeWeekly,
    pending = nudgeCaptured,
    idle = nudgeIdle,
    quietStartHour = quietStartHour,
    quietEndHour = quietEndHour,
)

fun VaultSessionState.voice(): NudgeVoice = NudgeVoice.resolve(nudgeVoice, I18n.voiceLanguage, baseCurrency)

/** Puts the app's messages on the notification shade. */
object Notifier {
    private const val GROUP_ID = 7000

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun channelId(channel: NudgeChannel) = "ledger_${channel.name.lowercase()}"

    /** True when the user switched this channel off in Android's settings (a muted channel shows nothing). */
    fun isChannelMuted(context: Context, channel: NudgeChannel): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val importance = manager.getNotificationChannel(channelId(channel))?.importance ?: return false
        return importance == NotificationManager.IMPORTANCE_NONE
    }

    fun mutedChannels(context: Context): Set<NudgeChannel> =
        NudgeChannel.entries.filterTo(HashSet()) { isChannelMuted(context, it) }

    /** Channel for "update ready" and "updated" messages from the in-app updater. */
    const val UPDATES_CHANNEL_ID = "ledgerflow_updates"

    fun ensureUpdateChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(UPDATES_CHANNEL_ID, tr("App updates"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = tr("Tells you when a LedgerFlow update is ready or has finished installing")
            },
        )
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        listOf(
            Triple(NudgeChannel.DUES, "Payment dates", NotificationManager.IMPORTANCE_HIGH),
            Triple(NudgeChannel.BUDGETS, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT),
            Triple(NudgeChannel.CAPTURED, "Detected payments", NotificationManager.IMPORTANCE_DEFAULT),
            Triple(NudgeChannel.DIGEST, "Weekly summary and nudges", NotificationManager.IMPORTANCE_LOW),
            Triple(NudgeChannel.SYSTEM, "Backup and app alerts", NotificationManager.IMPORTANCE_DEFAULT),
        ).forEach { (channel, name, importance) ->
            manager.createNotificationChannel(NotificationChannel(channelId(channel), tr(name), importance))
        }
        ensureUpdateChannel(context)
    }

    private fun openApp(context: Context, route: String, requestCode: Int): PendingIntent {
        val intent = MainActivity.widgetLaunchIntent(context, route)
            // A distinct address keeps one notification's intent from replacing another's.
            .setData(Uri.parse("ledgerflow://open/$route/$requestCode"))
        return PendingIntent.getActivity(
            context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun builder(
        context: Context,
        channel: NudgeChannel,
        title: String,
        body: String,
        route: String,
        id: Int,
    ): NotificationCompat.Builder {
        // A locked screen shows only that there is something to see.
        val hidden = NotificationCompat.Builder(context, channelId(channel))
            .setSmallIcon(R.drawable.ic_stat_ledger)
            .setContentTitle("LedgerFlow")
            .setContentText(tr("You have a money reminder"))
            .build()
        return NotificationCompat.Builder(context, channelId(channel))
            .setSmallIcon(R.drawable.ic_stat_ledger)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context, route, id))
            .setAutoCancel(true)
            .setColor(0xFF047857.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setPriority(
                if (channel == NudgeChannel.DUES) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
    }

    private fun show(context: Context, id: Int, channel: NudgeChannel, builder: NotificationCompat.Builder): Boolean {
        // A channel the user muted would swallow the notification yet look like success.
        if (!canPost(context) || isChannelMuted(context, channel)) return false
        return try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** Returns false when the phone would not show it, so it can be tried again later. */
    fun post(context: Context, nudge: PlannedNudge, vault: VaultSessionState): Boolean {
        ensureChannels(context)
        val voice = vault.voice()
        fun money(minor: Long) = if (minor <= 0L || nudge.currency.isBlank()) {
            ""
        } else {
            MoneyFormatter.formatMinor(minor, nudge.currency, masked = vault.hideBalances)
        }
        val text = NudgeCopy.render(
            voice, nudge.moment, nudge.key.hashCode(),
            mapOf(
                "name" to nudge.name,
                "amount" to money(nudge.amountMinor),
                // Exactly on the limit leaves 0, which should read "₹0 left", not an empty gap.
                "left" to if (nudge.currency.isBlank()) "" else {
                    MoneyFormatter.formatMinor(nudge.leftMinor.coerceAtLeast(0L), nudge.currency, masked = vault.hideBalances)
                },
                "when" to NudgeCopy.whenText(voice, nudge.daysLeft),
                "days" to kotlin.math.abs(nudge.daysLeft).toString(),
                "percent" to nudge.percent.toString(),
                "count" to nudge.count.toString(),
                "category" to nudge.category.ifBlank { nudge.name },
            ),
        )
        val id = nudge.key.hashCode()
        val builder = builder(context, nudge.channel, text.title, text.body, nudge.route, id)
        // A backup warning does not need to wake anyone.
        if (nudge.moment == Moment.BACKUP_FAILED &&
            NudgePlanner.isQuiet(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), vault.nudgePrefs())
        ) {
            builder.setSilent(true)
        }
        return show(context, id, nudge.channel, builder)
    }

    /** Takes down the delivered notifications for one date once it is done or deleted. */
    fun cancelDue(context: Context, itemKey: String, dueAtMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()) {
        val manager = NotificationManagerCompat.from(context)
        NudgePlanner.dueKeysFor(itemKey, dueAtMs, zone).forEach { manager.cancel(it.hashCode()) }
    }

    fun test(context: Context, vault: VaultSessionState): Boolean = post(
        context,
        PlannedNudge("test:${System.currentTimeMillis()}", Moment.TEST, NudgeChannel.DUES, "dates", 0),
        vault,
    )

    fun capturedId(transactionId: String): Int = GROUP_ID + transactionId.hashCode()

    /**
     * Tells the user about a payment just detected, with a button that files it under the suggested
     * category. The button is left out when the record cannot be confirmed in one step.
     */
    fun captured(
        context: Context,
        tx: TransactionEntity,
        categoryId: String?,
        categoryName: String?,
        vault: VaultSessionState,
    ): Boolean {
        if (!vault.nudgesEnabled || !vault.nudgeCaptured) return false
        ensureChannels(context)
        val voice = vault.voice()
        val amount = MoneyFormatter.formatMinor(
            kotlin.math.abs(tx.amountMinor), tx.currency, masked = vault.hideBalances,
        )
        val moment = if (categoryName != null) Moment.CAPTURED else Moment.CAPTURED_ASK
        val text = NudgeCopy.render(
            voice, moment, tx.id.hashCode(),
            mapOf(
                "amount" to amount,
                "name" to tx.merchant.ifBlank { tx.paymentAppName },
                "category" to categoryName.orEmpty(),
            ),
        )
        val id = capturedId(tx.id)
        val builder = builder(context, NudgeChannel.CAPTURED, text.title, text.body, "records", id)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (NudgePlanner.isQuiet(hour, vault.nudgePrefs())) builder.setSilent(true)
        // With the app lock on, the button needs the phone unlocked, which only newer Android can ask for.
        val canAskForUnlock = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        if (categoryId != null && categoryName != null && tx.accountId.isNotBlank() &&
            (!vault.appLockEnabled || canAskForUnlock)
        ) {
            val confirm = PendingIntent.getBroadcast(
                context, id, NudgeActionReceiver.confirmIntent(context, tx.id, categoryId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                NotificationCompat.Action.Builder(0, "✓ $categoryName", confirm)
                    .setAuthenticationRequired(vault.appLockEnabled)
                    .build()
            )
        }
        builder.addAction(0, tr("Change"), openApp(context, "records", id + 1))
        return show(context, id, NudgeChannel.CAPTURED, builder)
    }

    /** Replaces a payment's notification when the one-tap filing could not be done, so the tap is not lost. */
    fun needsReview(context: Context, id: Int) {
        val note = builder(
            context, NudgeChannel.CAPTURED, tr("Could not file it"), tr("Open this record to review it"), "records", id,
        )
        show(context, id, NudgeChannel.CAPTURED, note)
    }

    /** Replaces a payment's notification with a short receipt of what was saved. */
    fun confirmed(context: Context, id: Int, categoryName: String) {
        val receipt = builder(
            context, NudgeChannel.CAPTURED, "✓ $categoryName", tr("Saved to your records"), "records", id,
        ).setSilent(true).setTimeoutAfter(6_000L)
        show(context, id, NudgeChannel.CAPTURED, receipt)
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)
}
