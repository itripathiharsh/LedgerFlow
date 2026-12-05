package com.ledgerflow.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ledgerflow.app.domain.Moment
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.NudgeCopy
import com.ledgerflow.app.i18n.I18n
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import com.ledgerflow.app.domain.NudgeVoice
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.notify.Notifier
import com.ledgerflow.app.notify.voice
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.ActionRow
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.RowDivider
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.SettingsGroup
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.SwitchRow
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk

/** Quiet hours offered as start and end hour; equal hours mean no quiet time. */
private val quietChoices = listOf(22 to 8, 23 to 7, 21 to 9, 0 to 0)

private fun hourLabel(hour: Int): String =
    // The am/pm marker follows the app's language.
    DateTimeFormatter.ofPattern("h a", I18n.dateLocale()).format(LocalTime.of(hour.coerceIn(0, 23), 0))

private fun quietLabel(start: Int, end: Int): String =
    if (start == end) tr("Off") else tr("%s to %s", hourLabel(start), hourLabel(end))

@Composable
fun NotificationSettingsScreen(vm: LedgerViewModel, onBack: () -> Unit) {
    val vault by vm.vaultState.collectAsState()
    val context = LocalContext.current
    var pickVoice by rememberSaveable { mutableStateOf(false) }
    var pickQuiet by rememberSaveable { mutableStateOf(false) }
    // Read again after returning from the permission prompt or Android settings.
    var checked by remember { mutableStateOf(0) }
    val allowed = remember(checked, vault.nudgesEnabled) { Notifier.canPost(context) }
    // Set once the user has said no, so the way to Android's settings stays on screen even when the
    // system will no longer show its dialog (after two refusals it just answers "denied").
    var refused by rememberSaveable { mutableStateOf(false) }

    // Coming back from Android's settings: look again, whatever happened there.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) checked++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        checked++
        if (granted) {
            refused = false
            vm.updateNudgeSettings { it.copy(nudgesEnabled = true) }
        } else {
            refused = true
            vm.showMessage(tr("Notifications stay off until you allow them"))
        }
    }

    fun turnOn() {
        val needsAsking = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsAsking) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.updateNudgeSettings { it.copy(nudgesEnabled = true) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.screen)
            .padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenGroups),
    ) {
        ScreenHeader(
            title = tr("Notifications"),
            onNavigate = onBack,
            navigationIcon = Icons.AutoMirrored.Outlined.ArrowBack,
            navigationLabel = tr("Back"),
        )

        SettingsGroup(
            title = tr("Reminders and alerts"),
            footnote = tr("At most three reminders a day, not counting payments we detect. Everything is worked out on this phone."),
        ) {
            SwitchRow(
                icon = Icons.Outlined.Notifications,
                title = tr("Send notifications"),
                checked = vault.nudgesEnabled,
                onCheckedChange = { on ->
                    if (on) turnOn() else vm.updateNudgeSettings { it.copy(nudgesEnabled = false) }
                },
            )
            if (!allowed && (vault.nudgesEnabled || refused)) {
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.NotificationsActive,
                    title = tr("Allow in Android settings"),
                    subtitle = tr("Android is blocking notifications for LedgerFlow"),
                    onClick = {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        runCatching { context.startActivity(intent) }
                        checked++
                    },
                )
            }
        }

        val voice = vault.voice()
        SettingsGroup(title = tr("Style")) {
            ActionRow(
                icon = Icons.Outlined.Campaign,
                title = tr("How should we talk?"),
                value = tr(voice.label),
                onClick = { pickVoice = true },
            )
        }

        CleanCard {
            val sample = NudgeCopy.render(
                voice, Moment.DUE_TOMORROW, 1,
                mapOf(
                    "name" to tr("Rent"),
                    // In the user's own currency, not a hardcoded rupee sign.
                    "amount" to MoneyFormatter.formatMinor(1_200_000L, vault.baseCurrency),
                    "when" to NudgeCopy.whenText(voice, 1),
                ),
            )
            Text(tr("Preview"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Spacer(Modifier.height(4.dp))
            Text(sample.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SlateInk)
            Text(sample.body, fontSize = 13.sp, color = MutedSlate, modifier = Modifier.fillMaxWidth())
        }

        if (vault.nudgesEnabled) {
            SettingsGroup(title = tr("What to tell you about")) {
                SwitchRow(
                    icon = Icons.Outlined.CalendarMonth,
                    title = tr("Payment dates and last dates"),
                    subtitle = tr("Bills, card dues, renewals, debts and goals"),
                    checked = vault.nudgeDues,
                    onCheckedChange = { on -> vm.updateNudgeSettings { it.copy(nudgeDues = on) } },
                )
                RowDivider()
                SwitchRow(
                    icon = Icons.Outlined.PieChart,
                    title = tr("Budget alerts"),
                    subtitle = tr("At 80% and when a budget is crossed"),
                    checked = vault.nudgeBudgets,
                    onCheckedChange = { on -> vm.updateNudgeSettings { it.copy(nudgeBudgets = on) } },
                )
                RowDivider()
                SwitchRow(
                    icon = Icons.Outlined.Contactless,
                    title = tr("Detected payments"),
                    subtitle = tr("Confirm the category right from the notification"),
                    checked = vault.nudgeCaptured,
                    onCheckedChange = { on -> vm.updateNudgeSettings { it.copy(nudgeCaptured = on) } },
                )
                RowDivider()
                SwitchRow(
                    icon = Icons.Outlined.AccountBalanceWallet,
                    title = tr("Weekly summary"),
                    subtitle = tr("Sunday evening"),
                    checked = vault.nudgeWeekly,
                    onCheckedChange = { on -> vm.updateNudgeSettings { it.copy(nudgeWeekly = on) } },
                )
                RowDivider()
                SwitchRow(
                    icon = Icons.Outlined.EditNote,
                    title = tr("Nudge me if I stop adding records"),
                    subtitle = tr("After three quiet days"),
                    checked = vault.nudgeIdle,
                    onCheckedChange = { on -> vm.updateNudgeSettings { it.copy(nudgeIdle = on) } },
                )
            }
            SettingsGroup(title = tr("Timing")) {
                ActionRow(
                    icon = Icons.Outlined.Bedtime,
                    title = tr("Quiet hours"),
                    value = quietLabel(vault.quietStartHour, vault.quietEndHour),
                    onClick = { pickQuiet = true },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.NotificationsActive,
                    title = tr("Send a test notification"),
                    onClick = { vm.sendTestNotification() },
                )
            }
        }
    }

    if (pickVoice) {
        ChoiceDialog(
            title = tr("How should we talk?"),
            options = NudgeVoice.entries.map { Triple(it, tr(it.label), null) },
            selected = vault.voice(),
            onSelect = { chosen ->
                vm.updateNudgeSettings { it.copy(nudgeVoice = chosen.name) }
                pickVoice = false
            },
            onDismiss = { pickVoice = false },
        )
    }
    if (pickQuiet) {
        ChoiceDialog(
            title = tr("Quiet hours"),
            options = quietChoices.map { Triple(it, quietLabel(it.first, it.second), null) },
            selected = vault.quietStartHour to vault.quietEndHour,
            onSelect = { (start, end) ->
                vm.updateNudgeSettings { it.copy(quietStartHour = start, quietEndHour = end) }
                pickQuiet = false
            },
            onDismiss = { pickQuiet = false },
        )
    }
}
