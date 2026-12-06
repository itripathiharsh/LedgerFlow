package com.ledgerflow.app.ui.screens

import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.BarChart
import com.ledgerflow.app.usage.UsageCount
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MailOutline
import com.ledgerflow.app.support.SUPPORT_EMAIL
import com.ledgerflow.app.support.SupportTopic
import com.ledgerflow.app.support.supportMailIntent
import com.ledgerflow.app.support.supportMailUri
import com.ledgerflow.app.update.AppUpdateManager
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.ui.components.ConfirmItsYouDialog
import com.ledgerflow.app.ui.components.SwitchRow
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.SettingsGroup
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.RowDivider
import com.ledgerflow.app.ui.components.ActionRow
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Fingerprint
import com.ledgerflow.app.ui.components.biometricAvailable
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import android.os.Build
import android.content.Context
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.BuildConfig
import com.ledgerflow.app.ui.ads.AdMobGate
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ledgerflow.app.data.local.ClearDataSection
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.i18n.tr
import androidx.compose.material.icons.outlined.Backup
import com.ledgerflow.app.service.PayAndTrackCapture
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.NotificationAccessPrivacyDialog
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.components.rememberDataImportPicker
import com.ledgerflow.app.ui.theme.OnRose
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.ThemeModes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val themeOptions = listOf(
    Triple(ThemeModes.SYSTEM, "System", "Follows your phone"),
    Triple(ThemeModes.LIGHT, "Light", "Bright background"),
    Triple(ThemeModes.FLOW_DARK, "Flow Dark", "Dark with a green tint"),
    Triple(ThemeModes.PREMIUM_DARK, "Premium Black", "True black for OLED screens"),
)

/** Wiping everything needs the word typed, so it cannot happen on two stray taps. */
internal const val DELETE_EVERYTHING_WORD = "DELETE"

internal fun isDeleteEverythingConfirmed(typed: String): Boolean =
    typed.trim().equals(DELETE_EVERYTHING_WORD, ignoreCase = true)

private val autoLockOptions = listOf(
    0 to "Immediately",
    10 to "After 10 seconds",
    60 to "After 1 minute",
    300 to "After 5 minutes",
)

/** Keeps the chosen clear-data sections across a recreate (the enum names are stored). */
private fun clearDataSectionsSaver() = androidx.compose.runtime.saveable.Saver<Set<ClearDataSection>, List<String>>(
    save = { set -> set.map { it.name } },
    restore = { names -> names.mapNotNull { n -> ClearDataSection.entries.firstOrNull { it.name == n } }.toSet() },
)

private fun Context.open(intent: Intent, onFailure: () -> Unit) {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { onFailure() }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: LedgerViewModel,
    onBack: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
) {
    val context = LocalContext.current
    val vault by vm.vaultState.collectAsState()
    val categories by vm.categories.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val allTransactions by vm.allTransactions.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val plannedPayments by vm.plannedPayments.collectAsState()
    val holdings by vm.holdings.collectAsState()
    val magicRules by vm.magicRules.collectAsState()
    val debts by vm.debts.collectAsState()
    val reminders by vm.reminders.collectAsState()
    val savingsGoals by vm.savingsGoals.collectAsState()
    val shoppingLists by vm.shoppingLists.collectAsState()
    val shoppingItems by vm.shoppingItems.collectAsState()
    val pending by vm.pendingSyncCount.collectAsState()
    val syncBusy by vm.syncInProgress.collectAsState()
    val isOnline by vm.isOnline.collectAsState()
    val updateChecking by vm.updateCheckInProgress.collectAsState()
    val importBusy by vm.importInProgress.collectAsState()

    val launchImportPicker = rememberDataImportPicker(
        onUriSelected = { vm.importCsvUri(it) },
        onLaunchFailed = { vm.showMessage(it) },
    )

    // Dialogs and the clear-data sheet survive a rotation, a language switch and process death.
    var showProfileDialog by rememberSaveable { mutableStateOf(false) }
    var showCurrencyDialog by rememberSaveable { mutableStateOf(false) }
    var pendingCurrency by rememberSaveable { mutableStateOf<String?>(null) }
    var showSignOutConfirm by rememberSaveable { mutableStateOf(false) }
    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showLanguageDialog by rememberSaveable { mutableStateOf(false) }
    if (showLanguageDialog) {
        val activity = context as? android.app.Activity
        ChoiceDialog(
            title = "भाषा • Language",
            options = I18n.languages.map { Triple(it.tag, tr(it.label), null) },
            selected = vault.appLanguage,
            onSelect = { tag ->
                showLanguageDialog = false
                vm.setAppLanguage(tag)
                activity?.recreate()
            },
            onDismiss = { showLanguageDialog = false },
        )
    }
    var showAutoLockDialog by rememberSaveable { mutableStateOf(false) }
    var showPinDialog by rememberSaveable { mutableStateOf(false) }
    // Turning the lock off (or replacing the PIN) asks for the current PIN or screen lock first.
    var confirmBeforeLockOff by rememberSaveable { mutableStateOf(false) }
    var showAuthDialog by rememberSaveable { mutableStateOf(false) }
    var showClearDataSheet by rememberSaveable { mutableStateOf(false) }
    var selectedClearSections by rememberSaveable(stateSaver = clearDataSectionsSaver()) {
        mutableStateOf<Set<ClearDataSection>>(emptySet())
    }
    var zeroKeptAccountBalances by rememberSaveable { mutableStateOf(false) }
    var deleteFromCloud by rememberSaveable { mutableStateOf(true) }
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }
    var deleteConfirmWord by rememberSaveable { mutableStateOf("") }
    var showDeleteAccountConfirm by rememberSaveable { mutableStateOf(false) }
    var showNotificationDisclosure by rememberSaveable { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val supportsOsListener = remember(context) { PayAndTrackCapture.isOsListenerAvailable(context) }
    var listenerEnabled by remember { mutableStateOf(PayAndTrackCapture.isOsListenerEnabled(context)) }
    DisposableEffect(lifecycleOwner, vault.payAndTrackEnabled) {
        listenerEnabled = PayAndTrackCapture.isOsListenerEnabled(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerEnabled = PayAndTrackCapture.isOsListenerEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val fmt = remember { SimpleDateFormat("MMM d, h:mm a", I18n.dateLocale()) }
    val currencies = com.ledgerflow.app.domain.FxConverter.pickerCurrencies()
    val normalizedTheme = ThemeModes.normalize(vault.themeMode)
    val signedIn = !vault.accessToken.isNullOrBlank()
    val displayName = MoneyFormatter.toTitleCaseName(vault.userName).ifBlank { tr("Personal profile") }

    fun openNotificationSettings() {
        context.open(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) {
            vm.showMessage(tr("Open Android Settings > Notification access > PennyMere"))
        }
    }

    fun export(asCsv: Boolean) {
        vm.exportAndShare(asCsv = asCsv) { intent ->
            context.open(intent) { vm.showMessage(tr("No app found to share the file")) }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenGroups),
    ) {
        item {
            ScreenHeader(
                title = tr("Settings"),
                onNavigate = onBack,
                navigationIcon = Icons.AutoMirrored.Outlined.ArrowBack,
                navigationLabel = tr("Back"),
            )
        }

        item {
            SettingsGroup(tr("Profile and sync")) {
                ActionRow(
                    icon = Icons.Outlined.Person,
                    title = displayName,
                    subtitle = tr("Edit your name"),
                    onClick = { showProfileDialog = true },
                )
                RowDivider()
                if (signedIn) {
                    val lastSync = if (vault.lastSyncEpochMs > 0L) fmt.format(Date(vault.lastSyncEpochMs)) else tr("never")
                    ActionRow(
                        icon = Icons.Outlined.CloudSync,
                        title = if (syncBusy) tr("Syncing…") else tr("Sync now"),
                        subtitle = listOfNotNull(
                            tr("Last synced %s", lastSync),
                            tr("%s waiting", pending).takeIf { pending > 0 },
                            tr("offline").takeIf { !isOnline },
                            vault.lastSyncIssue,
                        ).joinToString(" • "),
                        enabled = !syncBusy,
                        onClick = { vm.syncNow() },
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        title = tr("Sign out"),
                        subtitle = vault.userEmail,
                        // Changes still waiting to upload stay on the phone, but sync stops: ask first.
                        onClick = { if (pending > 0) showSignOutConfirm = true else vm.signOutSupabase() },
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Outlined.DeleteOutline,
                        title = tr("Delete cloud account"),
                        subtitle = tr("Removes your account and cloud copy; this phone keeps its data"),
                        danger = true,
                        enabled = isOnline,
                        onClick = { showDeleteAccountConfirm = true },
                    )
                    RowDivider()
                    Text(
                        tr("Cloud sync covers accounts, records, categories, budgets, bills, investments and rules. Debts, goals, shopping lists and reminders stay on this phone."),
                        fontSize = 11.sp,
                        color = MutedSlate,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                } else {
                    ActionRow(
                        icon = Icons.Outlined.CloudSync,
                        title = tr("Sign in to cloud sync"),
                        subtitle = tr("Your records are only on this phone"),
                        onClick = { showAuthDialog = true },
                    )
                }
            }
        }

        item {
            SettingsGroup(tr("Preferences")) {
                ActionRow(
                    icon = Icons.Outlined.Payments,
                    title = tr("Currency"),
                    subtitle = tr("For totals, budgets and reports"),
                    value = vault.baseCurrency,
                    onClick = { showCurrencyDialog = true },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.DarkMode,
                    title = tr("Theme"),
                    value = ThemeModes.displayLabel(normalizedTheme),
                    onClick = { showThemeDialog = true },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Translate,
                    title = "भाषा • Language",
                    value = I18n.languages.firstOrNull { it.tag == vault.appLanguage }?.let { tr(it.label) },
                    onClick = { showLanguageDialog = true },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Notifications,
                    title = tr("Reminders and alerts"),
                    value = if (vault.nudgesEnabled) tr("On") else tr("Off"),
                    onClick = onOpenNotifications,
                )
            }
        }

        item {
            SettingsGroup(
                title = tr("Payment detection"),
                footnote = tr("Alerts from payment and bank apps are read on this phone, wait for your review, and are never uploaded."),
            ) {
                ActionRow(
                    icon = Icons.Outlined.Notifications,
                    title = tr("Notification access"),
                    subtitle = if (supportsOsListener) null else tr("Not available in this version"),
                    value = when {
                        listenerEnabled && vault.payAndTrackEnabled && vault.notificationDisclosureAccepted -> tr("On")
                        listenerEnabled -> tr("Paused")
                        else -> tr("Off")
                    },
                    enabled = supportsOsListener,
                    onClick = { if (listenerEnabled) openNotificationSettings() else showNotificationDisclosure = true },
                )
                if (listenerEnabled) {
                    RowDivider()
                    SwitchRow(
                        icon = Icons.Outlined.Bolt,
                        title = tr("Detect payments"),
                        checked = vault.payAndTrackEnabled && vault.notificationDisclosureAccepted,
                        onCheckedChange = { on ->
                            // Turning detection on without having seen the privacy notice shows it first.
                            if (on && !vault.notificationDisclosureAccepted) showNotificationDisclosure = true else vm.setPayAndTrackEnabled(on)
                        },
                    )
                }
            }
        }

        item {
            SettingsGroup(tr("Privacy and security")) {
                SwitchRow(
                    icon = Icons.Outlined.Lock,
                    title = tr("App lock"),
                    subtitle = tr("PIN, fingerprint or screen lock"),
                    checked = vault.appLockEnabled,
                    onCheckedChange = { enable -> if (enable) showPinDialog = true else confirmBeforeLockOff = true },
                )
                if (vault.appLockEnabled) {
                    RowDivider()
                    ActionRow(
                        icon = Icons.Outlined.Timer,
                        title = tr("Lock"),
                        value = autoLockOptions.firstOrNull { it.first == vault.autoLockSeconds }?.second?.let { tr(it) },
                        onClick = { showAutoLockDialog = true },
                    )
                    RowDivider()
                    val fingerprintReady = remember { biometricAvailable(context) }
                    SwitchRow(
                        icon = Icons.Outlined.Fingerprint,
                        title = tr("Unlock with fingerprint"),
                        subtitle = if (fingerprintReady) {
                            tr("Use an enrolled fingerprint or face instead of typing the PIN")
                        } else {
                            tr("Add a fingerprint in Android settings to use this")
                        },
                        checked = vault.biometricUnlock && fingerprintReady,
                        onCheckedChange = { if (fingerprintReady) vm.setBiometricUnlock(it) },
                    )
                    RowDivider()
                    SwitchRow(
                        icon = Icons.Outlined.VisibilityOff,
                        title = tr("Hide in recent apps"),
                        subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            null
                        } else {
                            tr("This Android version also blocks screenshots")
                        },
                        checked = vault.blurInSwitcher,
                        onCheckedChange = { vm.setBlurInSwitcher(it) },
                    )
                }
                RowDivider()
                SwitchRow(
                    icon = Icons.Outlined.Widgets,
                    title = tr("Widget balances when locked"),
                    subtitle = tr("Show amounts on widgets while the phone is locked"),
                    checked = vault.showWidgetsOnLockScreen,
                    onCheckedChange = { vm.setShowWidgetsOnLockScreen(it) },
                )
                RowDivider()
                var usageCountOn by remember { mutableStateOf(UsageCount.isEnabled(context)) }
                SwitchRow(
                    icon = Icons.Outlined.BarChart,
                    title = tr("Share anonymous usage count"),
                    subtitle = tr("Once a day: app version, language and Android version, with a random id. Never your money or records."),
                    checked = usageCountOn,
                    onCheckedChange = {
                        UsageCount.setEnabled(context, it)
                        usageCountOn = it
                    },
                )
                if (AdMobGate.offersPrivacyChoices(context)) {
                    RowDivider()
                    ActionRow(
                        icon = Icons.Outlined.Campaign,
                        title = tr("Ad privacy choices"),
                        onClick = { AdMobGate.showPrivacyChoices(context) },
                    )
                }
            }
        }

        if (com.ledgerflow.app.dev.DemoData.available) {
            item {
                SettingsGroup(tr("Test data (Dev build only)")) {
                    ActionRow(
                        icon = Icons.Outlined.Backup,
                        title = tr("Load fake test data"),
                        subtitle = tr("Accounts, records, budgets, goals, bills, debts, lists and more"),
                        onClick = { vm.loadDemoData() },
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.Outlined.Timer,
                        title = tr("Remove fake test data"),
                        subtitle = tr("Only the fake rows go; what you typed stays"),
                        onClick = { vm.removeDemoData() },
                    )
                }
            }
        }

        item {
            SettingsGroup(tr("Your data")) {
                ActionRow(
                    icon = Icons.Outlined.Backup,
                    title = tr("Automatic backup"),
                    subtitle = if (vault.autoBackupError.isNotBlank()) tr("Backup is not working") else null,
                    value = if (vault.autoBackupFolder.isBlank()) tr("Off") else tr("On"),
                    onClick = onOpenBackup,
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.FileUpload,
                    title = if (importBusy) tr("Importing…") else tr("Import"),
                    subtitle = tr("A bank statement PDF, a CSV or JSON file, or a backup"),
                    enabled = !importBusy,
                    onClick = { launchImportPicker() },
                )
                val lastImport by vm.lastImport.collectAsState()
                lastImport?.let { last ->
                    RowDivider()
                    ActionRow(
                        icon = Icons.Outlined.History,
                        title = tr("Undo last import"),
                        subtitle = tr("Removes the %d records it added and restores the balances", last.ids.size),
                        onClick = { vm.undoLastImport() },
                    )
                }
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.TableChart,
                    title = tr("Export spreadsheet"),
                    subtitle = tr("Your transactions as CSV for a spreadsheet. It is not a full backup."),
                    onClick = { export(asCsv = true) },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Save,
                    title = tr("Back up everything"),
                    subtitle = tr("Records, accounts and settings in one file you can restore from. Protected by your backup password if one is set."),
                    onClick = { export(asCsv = false) },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.History,
                    title = tr("Share safety copy"),
                    subtitle = tr("Saved before a restore, an account switch or a delete"),
                    onClick = {
                        vm.shareSavedBackup { intent ->
                            context.open(intent) { vm.showMessage(tr("No app found to share the file")) }
                        }
                    },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    title = tr("Delete data"),
                    subtitle = tr("Choose what to remove"),
                    danger = true,
                    onClick = {
                        selectedClearSections = emptySet()
                        zeroKeptAccountBalances = false
                        showClearDataSheet = true
                    },
                )
            }
        }

        item {
            val writeToUs: (SupportTopic) -> Unit = { topic ->
                val uri = supportMailUri(
                    topic = topic,
                    versionName = vm.installedVersionName(),
                    versionCode = vm.installedVersionCode(),
                    androidRelease = Build.VERSION.RELEASE.orEmpty(),
                    device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    bodyIntro = when (topic) {
                        SupportTopic.BUG -> tr("What happened, and what did you expect?")
                        SupportTopic.FEATURE -> tr("What would you like PennyMere to do?")
                        SupportTopic.QUESTION -> tr("Your question:")
                    },
                )
                context.open(supportMailIntent(uri)) {
                    vm.showMessage(tr("No email app found. Write to %s", SUPPORT_EMAIL))
                }
            }
            SettingsGroup(tr("Help & feedback")) {
                ActionRow(
                    icon = Icons.Outlined.BugReport,
                    title = tr("Report a bug"),
                    subtitle = tr("Something broke or looks wrong"),
                    onClick = { writeToUs(SupportTopic.BUG) },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Lightbulb,
                    title = tr("Suggest a feature"),
                    subtitle = tr("Tell us what would help you"),
                    onClick = { writeToUs(SupportTopic.FEATURE) },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.MailOutline,
                    title = tr("Ask a question"),
                    subtitle = SUPPORT_EMAIL,
                    onClick = { writeToUs(SupportTopic.QUESTION) },
                )
            }
        }

        item {
            val version = tr("PennyMere %s (%s)", vm.installedVersionName(), vm.installedVersionCode())
            if (AppUpdateManager.selfUpdateAllowed) {
                SettingsGroup(tr("About")) {
                    ActionRow(
                        icon = Icons.Outlined.SystemUpdate,
                        title = if (updateChecking) tr("Checking…") else tr("Check for updates"),
                        subtitle = if (vault.lastUpdateCheckEpochMs > 0L) {
                            tr("%s • checked %s", version, fmt.format(Date(vault.lastUpdateCheckEpochMs)))
                        } else {
                            version
                        },
                        enabled = !updateChecking,
                        onClick = { vm.checkForUpdates(manual = true) },
                    )
                }
            } else {
                Text(version, fontSize = 12.sp, color = MutedSlate, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }

    if (showThemeDialog) {
        ChoiceDialog(
            title = tr("Theme"),
            options = themeOptions.map { Triple(it.first, tr(it.second), tr(it.third.orEmpty())) },
            selected = normalizedTheme,
            onSelect = {
                vm.setThemeMode(it)
                showThemeDialog = false
            },
            onDismiss = { showThemeDialog = false },
        )
    }

    if (showAutoLockDialog) {
        ChoiceDialog(
            title = tr("Lock the app"),
            options = autoLockOptions.map { Triple(it.first, tr(it.second), null) },
            selected = vault.autoLockSeconds,
            onSelect = {
                vm.setAutoLockSeconds(it)
                showAutoLockDialog = false
            },
            onDismiss = { showAutoLockDialog = false },
        )
    }

    if (showProfileDialog) {
        var nameInput by rememberSaveable(vault.userName) { mutableStateOf(vault.userName) }
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text(tr("Edit Profile Name")) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text(tr("Full Name")) },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    enabled = nameInput.isNotBlank(),
                    onClick = {
                        vm.updateProfileName(nameInput)
                        showProfileDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { showProfileDialog = false }) { Text(tr("Cancel")) } },
        )
    }

    if (showCurrencyDialog) {
        AlertDialog(
            onDismissRequest = { showCurrencyDialog = false },
            containerColor = SurfaceCard,
            title = { Text(tr("Select Default Currency")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = tr("All screens, totals, budgets, and reports display in this currency."),
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        currencies.forEach { code ->
                            val active = vault.baseCurrency == code
                            FilterChip(
                                selected = active,
                                onClick = {
                                    showCurrencyDialog = false
                                    // A different currency changes how everything is totalled, so say what it does first.
                                    if (!active) pendingCurrency = code
                                },
                                label = {
                                    val sym = MoneyFormatter.currencySymbol(code).trim()
                                    Text("$sym $code", fontSize = 12.sp)
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldSoft,
                                    selectedLabelColor = EmeraldDark,
                                ),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCurrencyDialog = false }) { Text(tr("Close")) }
            },
        )
    }

    pendingCurrency?.let { code ->
        AlertDialog(
            onDismissRequest = { pendingCurrency = null },
            containerColor = SurfaceCard,
            title = { Text(tr("Switch to %s?", code), color = SlateInk) },
            text = {
                Text(
                    tr("Totals, budgets and reports will be shown in %s. Your existing records, accounts, budgets and goals keep the currency they were saved in and are converted when added up. Shopping list prices are converted now.", code),
                    fontSize = 13.sp,
                    color = MutedSlate,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.setBaseCurrency(code)
                        pendingCurrency = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Switch currency")) }
            },
            dismissButton = { TextButton(onClick = { pendingCurrency = null }) { Text(tr("Cancel")) } },
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            containerColor = SurfaceCard,
            title = { Text(tr("Sign out of cloud sync?"), color = SlateInk) },
            text = {
                Text(
                    tr("Changes not yet uploaded: %s. They stay on this phone, but nothing syncs until you sign in again.", pending),
                    fontSize = 13.sp,
                    color = MutedSlate,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirm = false
                        vm.signOutSupabase()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow),
                ) { Text(tr("Sign out"), color = OnRose) }
            },
            dismissButton = { TextButton(onClick = { showSignOutConfirm = false }) { Text(tr("Cancel")) } },
        )
    }

    if (confirmBeforeLockOff) {
        val lockActivity = context as? androidx.fragment.app.FragmentActivity
        if (lockActivity != null) {
            ConfirmItsYouDialog(
                activity = lockActivity,
                verifyPin = { vm.reauthenticateWithPin(it) },
                onConfirmed = {
                    vm.markReauthenticated()
                    confirmBeforeLockOff = false
                    vm.disablePinLock()
                },
                onDismiss = { confirmBeforeLockOff = false },
            )
        }
    }

    if (showPinDialog) {
        // Plain remember on purpose: a PIN must not be written into the saved-instance-state bundle.
        var pin by remember { mutableStateOf("") }
        var pinAgain by remember { mutableStateOf("") }
        val pinsMatch = pin.length >= 4 && pin == pinAgain
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text(tr("Set App Lock PIN")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                        label = { Text(tr("4–6 digit PIN")) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = pinAgain,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pinAgain = it },
                        label = { Text(tr("Enter it again")) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinAgain.length >= pin.length && pinAgain.isNotEmpty() && pin != pinAgain,
                        singleLine = true,
                    )
                    Text(
                        tr("A forgotten PIN can only be reset by erasing the app's data, unless your phone's screen lock is available."),
                        fontSize = 11.sp,
                        color = MutedSlate,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pinsMatch,
                    onClick = {
                        vm.configurePinLock(pin)
                        showPinDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Enable Lock")) }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text(tr("Cancel")) } },
        )
    }

    if (showAuthDialog) {
        var email by rememberSaveable(vault.userEmail) { mutableStateOf(vault.userEmail.orEmpty()) }
        // Plain remember on purpose: a password must not be written into the saved-instance-state bundle.
        var password by remember { mutableStateOf("") }
        var createAccount by rememberSaveable { mutableStateOf(false) }
        var authError by remember { mutableStateOf<String?>(null) }
        var authBusy by remember { mutableStateOf(false) }
        // A sign-in that finished while the screen was being rebuilt leaves nothing to show.
        LaunchedEffect(signedIn) { if (signedIn) showAuthDialog = false }

        AlertDialog(
            onDismissRequest = { if (!authBusy) showAuthDialog = false },
            title = { Text(if (createAccount) tr("Create Cloud Sync Account") else tr("Sign In to Cloud Sync")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it; authError = null },
                        label = { Text(tr("Email")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; authError = null },
                        label = { Text(tr("Password (min 6 chars)")) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                    )
                    authError?.let { Text(it, fontSize = 12.sp, color = RoseOutflow) }
                    TextButton(onClick = { createAccount = !createAccount; authError = null }) {
                        Text(if (createAccount) tr("Already have an account? Sign In") else tr("New here? Create account"))
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !authBusy,
                    onClick = {
                        authBusy = true
                        authError = null
                        // The form stays open until the attempt is over, so a typo does not cost the typing.
                        val done: (String?) -> Unit = { error ->
                            authBusy = false
                            if (error == null) showAuthDialog = false else authError = error
                        }
                        if (createAccount) vm.signUpSupabase(email, password, done) else vm.signInSupabase(email, password, done)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(if (authBusy) tr("Please wait…") else if (createAccount) tr("Sign Up") else tr("Sign In")) }
            },
            dismissButton = { TextButton(enabled = !authBusy, onClick = { showAuthDialog = false }) { Text(tr("Cancel")) } },
        )
    }

    if (showClearDataSheet) {
        val allSections = ClearDataSection.entries
        val allSelected = selectedClearSections.size == allSections.size
        val confirmedCount = remember(allTransactions) {
            allTransactions.count { it.reviewStatus != TransactionEntity.STATUS_PENDING_REVIEW }
        }
        val pendingCount = remember(allTransactions) {
            allTransactions.count { it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW }
        }
        val customCatCount = remember(categories) {
            categories.count { it.id !in SeedData.fixedStarterIds }
        }
        val sectionCountLabel: (ClearDataSection) -> String = { section ->
            when (section) {
                ClearDataSection.CONFIRMED_TRANSACTIONS -> "$confirmedCount"
                ClearDataSection.PENDING_REVIEW_PAYMENTS -> "$pendingCount"
                ClearDataSection.ACCOUNTS -> "${accounts.size}"
                ClearDataSection.CATEGORIES -> tr("%s custom", customCatCount)
                ClearDataSection.BUDGETS -> "${budgets.size}"
                ClearDataSection.PLANNED_PAYMENTS -> "${plannedPayments.size}"
                ClearDataSection.HOLDINGS -> "${holdings.size}"
                ClearDataSection.MAGIC_RULES -> "${magicRules.size}"
                ClearDataSection.REMINDERS -> "${reminders.size}"
                ClearDataSection.DEBTS -> "${debts.size}"
                ClearDataSection.SAVINGS_GOALS -> "${savingsGoals.size}"
                ClearDataSection.SHOPPING_LISTS -> "${shoppingLists.size} (${countOf(shoppingItems.size, "item")})"
            }
        }

        ModalBottomSheet(
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            onDismissRequest = { showClearDataSheet = false },
            containerColor = SurfaceCard,
            contentColor = SlateInk,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("Clear App Data"),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateInk,
                        )
                        Text(
                            text = tr("Choose specific sections to delete, or select all"),
                            fontSize = 12.sp,
                            color = MutedSlate,
                        )
                    }
                    StatusPill(
                        text = "${selectedClearSections.size}/${allSections.size}",
                        containerColor = if (selectedClearSections.isNotEmpty()) RoseOutflow.copy(alpha = 0.14f) else SlateTint,
                        contentColor = if (selectedClearSections.isNotEmpty()) RoseOutflow else MutedSlate,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (allSelected) RoseOutflow.copy(alpha = 0.12f) else SlateTint,
                    border = BorderStroke(
                        1.dp,
                        if (allSelected) RoseOutflow.copy(alpha = 0.5f) else BorderSubtle,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        // One control per row for TalkBack: the row toggles, the checkbox only shows the state.
                        .toggleable(value = allSelected, role = Role.Checkbox) { checked ->
                            selectedClearSections = if (checked) allSections.toSet() else emptySet()
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = allSelected,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(
                                checkedColor = RoseOutflow,
                                uncheckedColor = MutedSlate,
                                checkmarkColor = OnRose,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("Select All (All App Data)"),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = SlateInk,
                            )
                            Text(
                                text = tr("Wipes all %d data sections cleanly & disconnects cloud sync", allSections.size),
                                fontSize = 12.sp,
                                color = MutedSlate,
                            )
                        }
                    }
                }

                HorizontalDivider(color = BorderSubtle)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    allSections.forEach { section ->
                        val checked = section in selectedClearSections
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (checked) RoseOutflow.copy(alpha = 0.08f) else AlabasterBg,
                            border = BorderStroke(
                                1.dp,
                                if (checked) RoseOutflow.copy(alpha = 0.4f) else BorderSubtle,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .toggleable(value = checked, role = Role.Checkbox) { isChecked ->
                                    selectedClearSections = if (isChecked) {
                                        ClearDataSection.withRequired(selectedClearSections + section)
                                    } else {
                                        selectedClearSections - section
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = null,
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = RoseOutflow,
                                        uncheckedColor = MutedSlate,
                                        checkmarkColor = OnRose,
                                    ),
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr(section.title),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SlateInk,
                                    )
                                    Text(
                                        text = tr(section.subtitle),
                                        fontSize = 12.sp,
                                        color = MutedSlate,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                StatusPill(
                                    text = sectionCountLabel(section),
                                    containerColor = SlateTint,
                                    contentColor = MutedSlate,
                                )
                            }
                        }

                        if (
                            section == ClearDataSection.CONFIRMED_TRANSACTIONS &&
                            ClearDataSection.CONFIRMED_TRANSACTIONS in selectedClearSections &&
                            ClearDataSection.ACCOUNTS !in selectedClearSections
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SlateTint,
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .toggleable(value = zeroKeptAccountBalances, role = Role.Checkbox) { zeroKeptAccountBalances = it },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = zeroKeptAccountBalances,
                                        onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = EmeraldPrimary,
                                            uncheckedColor = MutedSlate,
                                            checkmarkColor = OnEmerald,
                                        ),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = tr("Reset kept account balances to zero"),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SlateInk,
                                        )
                                        Text(
                                            text = tr("Checked: every kept account goes to zero. Unchecked: only the cleared transactions are reversed and manual opening balances stay."),
                                            fontSize = 12.sp,
                                            color = MutedSlate,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { showClearDataSheet = false },
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(tr("Cancel"), color = SlateInk, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        enabled = selectedClearSections.isNotEmpty(),
                        onClick = {
                            deleteConfirmWord = ""
                            showResetConfirm = true
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RoseOutflow,
                            contentColor = OnRose,
                            disabledContainerColor = SlateTint,
                            disabledContentColor = MutedSlate,
                        ),
                    ) {
                        Text(
                            text = if (allSelected) tr("Delete Everything") else tr("Clear Selected (%s)", selectedClearSections.size),
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }

    if (showDeleteAccountConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountConfirm = false },
            containerColor = SurfaceCard,
            title = { Text(tr("Delete your cloud account?"), color = SlateInk) },
            text = {
                Text(
                    tr("Your account and every record in the cloud will be deleted for good. Other phones signed in to it will stop syncing. The data on this phone stays."),
                    fontSize = 13.sp,
                    color = MutedSlate,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteCloudAccount()
                        showDeleteAccountConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow),
                ) {
                    Text(tr("Delete account"), color = OnRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountConfirm = false }) { Text(tr("Cancel")) }
            },
        )
    }

    if (showResetConfirm) {
        val allSelected = selectedClearSections.size == ClearDataSection.entries.size
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = SurfaceCard,
            title = {
                Text(
                    if (allSelected) tr("Delete All Data & Start Fresh?") else tr("Clear Selected Data?"),
                    color = SlateInk,
                )
            },
            text = {
                val linked = !vault.userId.isNullOrBlank() || !vault.lastCloudUserId.isNullOrBlank()
                val sectionList = selectedClearSections.joinToString("\n") { "• ${tr(it.title)}" }
                val summary = when {
                    allSelected -> tr(
                        "This clears all %d data sections and signs this device out, so your ledger starts at zero balance (%s). No safety copy is kept.",
                        ClearDataSection.entries.size,
                        MoneyFormatter.formatMinor(0L, vault.baseCurrency),
                    )
                    linked -> tr("The following sections will be permanently removed from this device and from your cloud copy:\n\n%s", sectionList)
                    else -> tr("The following sections will be permanently removed from this device:\n\n%s", sectionList)
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(summary, fontSize = 13.sp, color = MutedSlate)
                    if (allSelected) {
                        // Everything goes and no safety copy is kept, so the way to keep one is to export it first.
                        OutlinedButton(onClick = { export(asCsv = false) }, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Back up first"), color = SlateInk)
                        }
                        OutlinedTextField(
                            value = deleteConfirmWord,
                            onValueChange = { deleteConfirmWord = it },
                            label = { Text(tr("Type DELETE to confirm")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (allSelected && linked) {
                        Row(
                            modifier = Modifier.fillMaxWidth().toggleable(value = deleteFromCloud, role = Role.Checkbox) { deleteFromCloud = it },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = deleteFromCloud, onCheckedChange = null)
                            Column {
                                Text(tr("Also delete my cloud copy"), fontSize = 13.sp, color = SlateInk, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (deleteFromCloud) tr("Nothing comes back when you sign in again.") else tr("Signing in again will restore it."),
                                    fontSize = 11.sp,
                                    color = MutedSlate,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !allSelected || isDeleteEverythingConfirmed(deleteConfirmWord),
                    onClick = {
                        vm.clearSelectedData(
                            sections = selectedClearSections,
                            zeroKeptAccountBalances = zeroKeptAccountBalances,
                            deleteFromCloud = deleteFromCloud,
                        )
                        showResetConfirm = false
                        showClearDataSheet = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow),
                ) {
                    Text(if (allSelected) tr("Delete Everything") else tr("Confirm Clear"), color = OnRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text(tr("Cancel")) }
            },
        )
    }

    if (showNotificationDisclosure) {
        NotificationAccessPrivacyDialog(
            onDismiss = { showNotificationDisclosure = false },
            onContinueToSettings = {
                vm.setNotificationDisclosureAccepted(true)
                vm.setPayAndTrackEnabled(true)
                showNotificationDisclosure = false
                runCatching {
                    context.startActivity(
                        Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }.onFailure {
                    vm.showMessage(tr("Open Android Settings > Notification Access > PennyMere"))
                }
            },
        )
    }
}

/** A short list of mutually exclusive settings, applied as soon as one is tapped. */
@Composable
internal fun <T> ChoiceDialog(
    title: String,
    options: List<Triple<T, String, String?>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(title, color = SlateInk) },
        text = {
            Column {
                options.forEach { (key, label, detail) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = key == selected, role = Role.RadioButton) { onSelect(key) }
                            .heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = key == selected, onClick = null)
                        Column {
                            Text(label, fontSize = 15.sp, color = SlateInk)
                            if (detail != null) Text(detail, fontSize = 12.sp, color = MutedSlate)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
    )
}
