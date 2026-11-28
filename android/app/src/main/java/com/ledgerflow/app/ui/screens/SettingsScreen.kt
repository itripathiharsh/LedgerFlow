package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.ui.components.SwitchRow
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.SettingsGroup
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.RowDivider
import com.ledgerflow.app.ui.components.ActionRow
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Timer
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

private val autoLockOptions = listOf(0 to "Immediately", 10 to "After 10 seconds", 60 to "After 1 minute")

private fun Context.open(intent: Intent, onFailure: () -> Unit) {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { onFailure() }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: LedgerViewModel,
    onBack: () -> Unit,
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

    var showProfileDialog by remember { mutableStateOf(false) }
    var showCurrencyDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showAuthDialog by remember { mutableStateOf(false) }
    var showClearDataSheet by remember { mutableStateOf(false) }
    var selectedClearSections by remember { mutableStateOf<Set<ClearDataSection>>(emptySet()) }
    var zeroKeptAccountBalances by remember { mutableStateOf(false) }
    var deleteFromCloud by remember { mutableStateOf(true) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var showNotificationDisclosure by remember { mutableStateOf(false) }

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

    val fmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }
    val currencies = listOf("INR", "USD", "EUR", "GBP", "JPY", "CAD", "AUD", "SGD")
    val normalizedTheme = ThemeModes.normalize(vault.themeMode)
    val signedIn = !vault.accessToken.isNullOrBlank()
    val displayName = MoneyFormatter.toTitleCaseName(vault.userName).ifBlank { "Personal profile" }

    fun openNotificationSettings() {
        context.open(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) {
            vm.showMessage("Open Android Settings > Notification access > LedgerFlow")
        }
    }

    fun export(asCsv: Boolean) {
        vm.exportAndShare(asCsv = asCsv) { intent ->
            context.open(intent) { vm.showMessage("No app found to share the file") }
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
                title = "Settings",
                onNavigate = onBack,
                navigationIcon = Icons.AutoMirrored.Outlined.ArrowBack,
                navigationLabel = "Back",
            )
        }

        item {
            SettingsGroup("Profile and sync") {
                ActionRow(
                    icon = Icons.Outlined.Person,
                    title = displayName,
                    subtitle = "Edit your name",
                    onClick = { showProfileDialog = true },
                )
                RowDivider()
                if (signedIn) {
                    val lastSync = if (vault.lastSyncEpochMs > 0L) fmt.format(Date(vault.lastSyncEpochMs)) else "never"
                    ActionRow(
                        icon = Icons.Outlined.CloudSync,
                        title = if (syncBusy) "Syncing…" else "Sync now",
                        subtitle = listOfNotNull(
                            "Last synced $lastSync",
                            "$pending waiting".takeIf { pending > 0 },
                            "offline".takeIf { !isOnline },
                        ).joinToString(" • "),
                        enabled = !syncBusy,
                        onClick = { vm.syncNow() },
                    )
                    RowDivider()
                    ActionRow(
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        title = "Sign out",
                        subtitle = vault.userEmail,
                        onClick = { vm.signOutSupabase() },
                    )
                } else {
                    ActionRow(
                        icon = Icons.Outlined.CloudSync,
                        title = "Sign in to cloud sync",
                        subtitle = "Your records are only on this phone",
                        onClick = { showAuthDialog = true },
                    )
                }
            }
        }

        item {
            SettingsGroup("Preferences") {
                ActionRow(
                    icon = Icons.Outlined.Payments,
                    title = "Currency",
                    subtitle = "For totals, budgets and reports",
                    value = vault.baseCurrency,
                    onClick = { showCurrencyDialog = true },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.DarkMode,
                    title = "Theme",
                    value = ThemeModes.displayLabel(normalizedTheme),
                    onClick = { showThemeDialog = true },
                )
            }
        }

        item {
            SettingsGroup(
                title = "Payment detection",
                footnote = "Alerts from payment and bank apps are read on this phone, wait for your review, " +
                    "and are never uploaded.",
            ) {
                ActionRow(
                    icon = Icons.Outlined.Notifications,
                    title = "Notification access",
                    subtitle = if (supportsOsListener) null else "Not available in this version",
                    value = when {
                        listenerEnabled && vault.payAndTrackEnabled -> "On"
                        listenerEnabled -> "Paused"
                        else -> "Off"
                    },
                    enabled = supportsOsListener,
                    onClick = { if (listenerEnabled) openNotificationSettings() else showNotificationDisclosure = true },
                )
                if (listenerEnabled) {
                    RowDivider()
                    SwitchRow(
                        icon = Icons.Outlined.Bolt,
                        title = "Detect payments",
                        checked = vault.payAndTrackEnabled,
                        onCheckedChange = { vm.setPayAndTrackEnabled(it) },
                    )
                }
            }
        }

        item {
            SettingsGroup("Privacy and security") {
                SwitchRow(
                    icon = Icons.Outlined.Lock,
                    title = "App lock",
                    subtitle = "PIN, fingerprint or screen lock",
                    checked = vault.appLockEnabled,
                    onCheckedChange = { enable -> if (enable) showPinDialog = true else vm.disablePinLock() },
                )
                if (vault.appLockEnabled) {
                    RowDivider()
                    ActionRow(
                        icon = Icons.Outlined.Timer,
                        title = "Lock",
                        value = autoLockOptions.firstOrNull { it.first == vault.autoLockSeconds }?.second,
                        onClick = { showAutoLockDialog = true },
                    )
                    RowDivider()
                    SwitchRow(
                        icon = Icons.Outlined.VisibilityOff,
                        title = "Hide in recent apps",
                        subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            null
                        } else {
                            "This Android version also blocks screenshots"
                        },
                        checked = vault.blurInSwitcher,
                        onCheckedChange = { vm.setBlurInSwitcher(it) },
                    )
                }
                RowDivider()
                SwitchRow(
                    icon = Icons.Outlined.Widgets,
                    title = "Widget balances when locked",
                    subtitle = "Show amounts on widgets while the phone is locked",
                    checked = vault.showWidgetsOnLockScreen,
                    onCheckedChange = { vm.setShowWidgetsOnLockScreen(it) },
                )
                if (AdMobGate.offersPrivacyChoices(context)) {
                    RowDivider()
                    ActionRow(
                        icon = Icons.Outlined.Campaign,
                        title = "Ad privacy choices",
                        onClick = { AdMobGate.showPrivacyChoices(context) },
                    )
                }
            }
        }

        item {
            SettingsGroup("Your data") {
                ActionRow(
                    icon = Icons.Outlined.FileUpload,
                    title = if (importBusy) "Importing…" else "Import",
                    subtitle = "A CSV or JSON file, or a LedgerFlow backup",
                    enabled = !importBusy,
                    onClick = { launchImportPicker() },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.TableChart,
                    title = "Export spreadsheet",
                    subtitle = "Your transactions as CSV",
                    onClick = { export(asCsv = true) },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Save,
                    title = "Back up everything",
                    subtitle = "A file you can restore from",
                    onClick = { export(asCsv = false) },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.History,
                    title = "Share last automatic backup",
                    subtitle = "Saved before a restore or an account switch",
                    onClick = { vm.shareSavedBackup { context.startActivity(it) } },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    title = "Delete data",
                    subtitle = "Choose what to remove",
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
            val version = "LedgerFlow ${vm.installedVersionName()} (${vm.installedVersionCode()})"
            if (BuildConfig.SELF_UPDATE) {
                SettingsGroup("About") {
                    ActionRow(
                        icon = Icons.Outlined.SystemUpdate,
                        title = if (updateChecking) "Checking…" else "Check for updates",
                        subtitle = if (vault.lastUpdateCheckEpochMs > 0L) {
                            "$version • checked ${fmt.format(Date(vault.lastUpdateCheckEpochMs))}"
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
            title = "Theme",
            options = themeOptions,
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
            title = "Lock the app",
            options = autoLockOptions.map { Triple(it.first, it.second, null) },
            selected = vault.autoLockSeconds,
            onSelect = {
                vm.setAutoLockSeconds(it)
                showAutoLockDialog = false
            },
            onDismiss = { showAutoLockDialog = false },
        )
    }

    if (showProfileDialog) {
        var nameInput by remember(vault.userName) { mutableStateOf(vault.userName) }
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text("Edit Profile Name") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Full Name") },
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
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showProfileDialog = false }) { Text("Cancel") } },
        )
    }

    if (showCurrencyDialog) {
        AlertDialog(
            onDismissRequest = { showCurrencyDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Select Default Currency") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "All screens, totals, budgets, and reports display in this currency.",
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
                                    if (!active) vm.setBaseCurrency(code)
                                    showCurrencyDialog = false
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
                TextButton(onClick = { showCurrencyDialog = false }) { Text("Close") }
            },
        )
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        var pinAgain by remember { mutableStateOf("") }
        val pinsMatch = pin.length >= 4 && pin == pinAgain
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Set App Lock PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                        label = { Text("4–6 digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = pinAgain,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pinAgain = it },
                        label = { Text("Enter it again") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinAgain.length >= pin.length && pinAgain.isNotEmpty() && pin != pinAgain,
                        singleLine = true,
                    )
                    Text(
                        "A forgotten PIN can only be reset by erasing the app's data, unless your phone's screen lock is available.",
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
                ) { Text("Enable Lock") }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("Cancel") } },
        )
    }

    if (showAuthDialog) {
        var email by remember(vault.userEmail) { mutableStateOf(vault.userEmail.orEmpty()) }
        var password by remember { mutableStateOf("") }
        var createAccount by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showAuthDialog = false },
            title = { Text(if (createAccount) "Create Cloud Sync Account" else "Sign In to Cloud Sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true)
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (min 6 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    TextButton(onClick = { createAccount = !createAccount }) {
                        Text(if (createAccount) "Already have an account? Sign In" else "New here? Create account")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (createAccount) vm.signUpSupabase(email, password) else vm.signInSupabase(email, password)
                        showAuthDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(if (createAccount) "Sign Up" else "Sign In") }
            },
            dismissButton = { TextButton(onClick = { showAuthDialog = false }) { Text("Cancel") } },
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
                ClearDataSection.CATEGORIES -> "$customCatCount custom"
                ClearDataSection.BUDGETS -> "${budgets.size}"
                ClearDataSection.PLANNED_PAYMENTS -> "${plannedPayments.size}"
                ClearDataSection.HOLDINGS -> "${holdings.size}"
                ClearDataSection.MAGIC_RULES -> "${magicRules.size}"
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
                            text = "Clear App Data",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateInk,
                        )
                        Text(
                            text = "Choose specific sections to delete, or select all",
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
                        .clickable {
                            selectedClearSections = if (allSelected) emptySet() else allSections.toSet()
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
                            onCheckedChange = { checked ->
                                selectedClearSections = if (checked) allSections.toSet() else emptySet()
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = RoseOutflow,
                                uncheckedColor = MutedSlate,
                                checkmarkColor = OnRose,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Select All (All App Data)",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = SlateInk,
                            )
                            Text(
                                text = "Wipes all 11 data sections cleanly & disconnects cloud sync",
                                fontSize = 11.sp,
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
                                .clickable {
                                    selectedClearSections = if (checked) {
                                        selectedClearSections - section
                                    } else {
                                        ClearDataSection.withRequired(selectedClearSections + section)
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
                                    onCheckedChange = { isChecked ->
                                        selectedClearSections = if (isChecked) {
                                            ClearDataSection.withRequired(selectedClearSections + section)
                                        } else {
                                            selectedClearSections - section
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = RoseOutflow,
                                        uncheckedColor = MutedSlate,
                                        checkmarkColor = OnRose,
                                    ),
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = section.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SlateInk,
                                    )
                                    Text(
                                        text = section.subtitle,
                                        fontSize = 11.sp,
                                        color = MutedSlate,
                                        maxLines = 2,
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
                                    .clickable { zeroKeptAccountBalances = !zeroKeptAccountBalances },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = zeroKeptAccountBalances,
                                        onCheckedChange = { zeroKeptAccountBalances = it },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = EmeraldPrimary,
                                            uncheckedColor = MutedSlate,
                                            checkmarkColor = OnEmerald,
                                        ),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Reset kept account balances to zero",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SlateInk,
                                        )
                                        Text(
                                            text = "Unchecked reverses cleared transaction amounts while preserving manual opening balances",
                                            fontSize = 10.sp,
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
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Cancel", color = SlateInk, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        enabled = selectedClearSections.isNotEmpty(),
                        onClick = { showResetConfirm = true },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RoseOutflow,
                            contentColor = OnRose,
                            disabledContainerColor = SlateTint,
                            disabledContentColor = MutedSlate,
                        ),
                    ) {
                        Text(
                            text = if (allSelected) "Delete Everything" else "Clear Selected (${selectedClearSections.size})",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        val allSelected = selectedClearSections.size == ClearDataSection.entries.size
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = SurfaceCard,
            title = {
                Text(
                    if (allSelected) "Delete All Data & Start Fresh?" else "Clear Selected Data?",
                    color = SlateInk,
                )
            },
            text = {
                val linked = !vault.userId.isNullOrBlank() || !vault.lastCloudUserId.isNullOrBlank()
                val summary = if (allSelected) {
                    "This clears all 11 data sections and signs this device out, so your ledger starts at zero balance (${MoneyFormatter.formatMinor(0L, vault.baseCurrency)})."
                } else {
                    "The following sections will be permanently removed from this device" +
                        (if (linked) " and from your cloud copy" else "") + ":\n\n" +
                        selectedClearSections.joinToString("\n") { "• ${it.title}" }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(summary, fontSize = 13.sp, color = MutedSlate)
                    if (allSelected && linked) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { deleteFromCloud = !deleteFromCloud },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = deleteFromCloud, onCheckedChange = { deleteFromCloud = it })
                            Column {
                                Text("Also delete my cloud copy", fontSize = 13.sp, color = SlateInk, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (deleteFromCloud) "Nothing comes back when you sign in again." else "Signing in again will restore it.",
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
                    Text(if (allSelected) "Delete Everything" else "Confirm Clear", color = OnRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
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
                    vm.showMessage("Open Android Settings > Notification Access > LedgerFlow")
                }
            },
        )
    }
}

/** A short list of mutually exclusive settings, applied as soon as one is tapped. */
@Composable
private fun <T> ChoiceDialog(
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
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
