package com.ledgerflow.app

import com.ledgerflow.app.i18n.I18n
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.ui.components.AppLockScreen
import com.ledgerflow.app.ui.components.VaultRecoveryScreen
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.AppUpdateDialog
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.SyncBadge
import com.ledgerflow.app.ui.screens.AccountsScreen
import com.ledgerflow.app.ui.screens.AddTransactionScreen
import com.ledgerflow.app.ui.screens.AnalyticsScreen
import com.ledgerflow.app.ui.screens.BudgetsScreen
import com.ledgerflow.app.ui.screens.CategoriesScreen
import com.ledgerflow.app.ui.screens.BackupScreen
import com.ledgerflow.app.ui.screens.StatementImportScreen
import com.ledgerflow.app.ui.screens.UnlockBackupDialog
import com.ledgerflow.app.ui.screens.DatesScreen
import com.ledgerflow.app.ui.screens.NotificationSettingsScreen
import com.ledgerflow.app.i18n.tr
import androidx.compose.material.icons.outlined.CalendarMonth
import com.ledgerflow.app.ui.screens.DebtsScreen
import com.ledgerflow.app.ui.screens.HomeScreen
import com.ledgerflow.app.ui.screens.InvestScreen
import com.ledgerflow.app.ui.screens.OnboardingScreen
import com.ledgerflow.app.ui.screens.CustomizeHomeScreen
import com.ledgerflow.app.ui.screens.PendingTransactionsScreen
import com.ledgerflow.app.ui.screens.RecordsScreen
import com.ledgerflow.app.ui.screens.SettingsScreen
import com.ledgerflow.app.ui.screens.ShoppingListsScreen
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
import com.ledgerflow.app.ui.theme.LedgerFlowTheme
import com.ledgerflow.app.ui.theme.resolveLedgerPalette
import com.ledgerflow.app.update.AppUpdateManager
import com.ledgerflow.app.update.UpdateEventBus
import com.ledgerflow.app.update.UpdateInstallProgress
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val vm: LedgerViewModel by viewModels()
    // The update goes ahead whatever the answer is.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.startUpdateNow() }

    private var pendingWidgetRoute by mutableStateOf<String?>(null)
    private var pendingOpenCreateShoppingList by mutableStateOf(false)
    private var pendingShoppingListId by mutableStateOf<String?>(null)

    // Register at Activity lifecycle level rather than inside Compose DisposableEffect so
    // Settings / install-permission jumps cannot fail due to uninitialized Compose holders.
    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        vm.onInstallPermissionResult(AppUpdateManager.canRequestPackageInstalls(this))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The window and system bars start in the app's own theme, not the phone's, so a phone in light mode
        // with the app on Premium Black does not flash white (and the reverse) before the first frame.
        val phoneIsDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        applyThemeChrome(resolveLedgerPalette(vm.vault.read().themeMode, phoneIsDark))

        // The phone's language may have changed since the app process started.
        I18n.apply(this, vm.vault.read().appLanguage)

        if (savedInstanceState == null) {
            handleIncomingShareIntent(intent)
        }

        setContent {
            val vault by vm.vaultState.collectAsState()
            val palette = resolveLedgerPalette(vault.themeMode)

            // Only when the theme actually changes, not on every recomposition of the root.
            LaunchedEffect(palette) { applyThemeChrome(palette) }

            LedgerFlowTheme(palette = palette) {
                val isLocked by vm.isLocked.collectAsState()
                val vaultUnreadable by vm.vaultUnreadable.collectAsState()
                val isOnline by vm.isOnline.collectAsState()
                val availableUpdate by vm.availableUpdate.collectAsState()
                val updateInstallState by vm.updateInstallState.collectAsState()

                LaunchedEffect(updateInstallState, isLocked) {
                    // The settings page and the installer prompt wait until the app is unlocked.
                    if (vaultUnreadable || (isLocked && vault.appLockEnabled)) return@LaunchedEffect
                    when (val st = updateInstallState) {
                        is UpdateInstallProgress.NeedsInstallPermission -> {
                            launchUnknownSourcesSettings()
                        }
                        is UpdateInstallProgress.AwaitingUserConfirmation -> {
                            val foregroundIntent = Intent(st.intent).apply {
                                flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
                            }
                            val launched = runCatching {
                                startActivity(foregroundIntent)
                                true
                            }.getOrElse {
                                runCatching {
                                    startActivity(st.intent)
                                    true
                                }.getOrDefault(false)
                            }
                            if (launched) {
                                vm.consumeAwaitingConfirmationIntent()
                            } else {
                                val fallback = vm.fallbackSystemInstallerIntent()
                                val fallbackLaunched = fallback != null && runCatching {
                                    startActivity(
                                        Intent(fallback).apply {
                                            flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
                                        }
                                    )
                                    true
                                }.getOrDefault(false)
                                if (fallbackLaunched) {
                                    vm.consumeAwaitingConfirmationIntent()
                                } else {
                                    vm.onInstallLaunchFailed(
                                        tr("Unable to open Android's package installer prompt. Tap Retry or Open System Installer.")
                                    )
                                }
                            }
                        }
                        else -> Unit
                    }
                }

                if (!vaultUnreadable && !(isLocked && vault.appLockEnabled)) {
                    val passphrasePrompt by vm.passphrasePrompt.collectAsState()
                    passphrasePrompt?.let { prompt ->
                        UnlockBackupDialog(
                            wrong = prompt.wrong,
                            onSubmit = { vm.submitPassphrase(it) },
                            onDismiss = { vm.cancelPassphrase() },
                        )
                    }
                    val folderChoice by vm.folderChoice.collectAsState()
                    folderChoice?.let { choice ->
                        AlertDialog(
                            onDismissRequest = { vm.cancelFolderChoice() },
                            containerColor = SurfaceCard,
                            title = { Text(tr("This folder already has a backup"), color = SlateInk) },
                            text = {
                                Column {
                                    Text(choice.found, color = MutedSlate, fontSize = 13.sp)
                                    TextButton(onClick = { vm.restoreFromChosenFolder() }) {
                                        Text(tr("Restore it to this phone"))
                                    }
                                    TextButton(onClick = { vm.keepPhoneData() }) {
                                        Text(tr("Keep this phone's data and back it up here"))
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { vm.cancelFolderChoice() }) { Text(tr("Cancel")) }
                            },
                        )
                    }
                }

                LaunchedEffect(vault.appLockEnabled, vault.blurInSwitcher) {
                    val hide = vault.appLockEnabled && vault.blurInSwitcher
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        // Hides the recent-apps preview and leaves the user's own screenshots alone.
                        setRecentsScreenshotEnabled(!hide)
                    } else if (hide) {
                        window.setFlags(
                            WindowManager.LayoutParams.FLAG_SECURE,
                            WindowManager.LayoutParams.FLAG_SECURE,
                        )
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                if (vaultUnreadable) {
                    VaultRecoveryScreen(
                        onRetry = { vm.retryUnreadableVault() },
                        onReset = { vm.resetUnreadableVault() },
                    )
                } else if (isLocked && vault.appLockEnabled) {
                    AppLockScreen(
                        activity = this@MainActivity,
                        vault = vm.vault,
                        onUnlocked = { vm.unlockViaBiometric() },
                    )
                } else if (!vault.onboardingCompleted) {
                    OnboardingScreen(
                        isOnline = isOnline,
                        onComplete = { name, email, password, currency ->
                            vm.completeOnboarding(name, email, password, currency)
                        },
                        onRestore = { vm.restoreAtStart(it) },
                        onLanguage = {
                            vm.setAppLanguage(it)
                            recreate()
                        },
                    )
                } else {
                    LedgerFlowMainShell(
                        vm = vm,
                        pendingWidgetRoute = pendingWidgetRoute,
                        pendingOpenCreateShoppingList = pendingOpenCreateShoppingList,
                        pendingShoppingListId = pendingShoppingListId,
                        onConsumeWidgetNavigation = {
                            pendingWidgetRoute = null
                            pendingOpenCreateShoppingList = false
                            pendingShoppingListId = null
                        },
                    )

                    // Covers the app while a statement is being previewed.
                    StatementImportScreen(vm)

                    val sharedPayment by vm.sharedPayment.collectAsState()
                    sharedPayment?.let { preview ->
                        AlertDialog(
                            onDismissRequest = { vm.dismissSharedPayment() },
                            containerColor = SurfaceCard,
                            title = { Text(tr("Record this payment?"), color = SlateInk) },
                            text = { Text(preview.summary, color = MutedSlate, fontSize = 13.sp) },
                            confirmButton = {
                                Button(
                                    onClick = { vm.confirmSharedPayment() },
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                ) { Text(tr("Add to review")) }
                            },
                            dismissButton = { TextButton(onClick = { vm.dismissSharedPayment() }) { Text(tr("Discard")) } },
                        )
                    }

                    com.ledgerflow.app.ui.screens.ImportPreviewDialog(vm)

                    val restorePrompt by vm.restorePrompt.collectAsState()
                    restorePrompt?.let { summary ->
                        AlertDialog(
                            onDismissRequest = { vm.cancelRestore() },
                            containerColor = SurfaceCard,
                            title = { Text(tr("Replace your data with this backup?"), color = SlateInk) },
                            text = {
                                Text(
                                    tr("%s\n\nEverything on this device is replaced by the backup, and synced data follows. A copy of what you have now is saved first; you can share it from Settings.", summary),
                                    color = MutedSlate,
                                    fontSize = 13.sp,
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = { vm.confirmRestore() },
                                    colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow, contentColor = OnRose),
                                ) { Text(tr("Back up and restore")) }
                            },
                            dismissButton = { TextButton(onClick = { vm.cancelRestore() }) { Text(tr("Cancel")) } },
                        )
                    }

                    val accountSwitch by vm.accountSwitchPrompt.collectAsState()
                    if (accountSwitch) {
                        AccountSwitchDialog(
                            onConfirm = { vm.confirmAccountSwitch() },
                            onCancel = { vm.cancelAccountSwitch() },
                        )
                    }

                    val updateManifest = availableUpdate
                    if (updateManifest != null && (isOnline || updateInstallState != null)) {
                        AppUpdateDialog(
                            manifest = updateManifest,
                            currentVersionName = vm.installedVersionName(),
                            currentVersionCode = vm.installedVersionCode(),
                            installState = updateInstallState,
                            onUpdateNow = {
                                // Asked here so the "updated" notification can be shown afterwards.
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    vm.startUpdateNow()
                                }
                            },
                            onOpenSystemInstaller = {
                                val fallback = vm.fallbackSystemInstallerIntent()
                                if (fallback != null) {
                                    runCatching {
                                        startActivity(
                                            Intent(fallback).apply {
                                                flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
                                            }
                                        )
                                    }.onFailure { err ->
                                        vm.onInstallLaunchFailed(
                                            err.message ?: tr("Unable to launch system APK installer")
                                        )
                                    }
                                } else {
                                    vm.startUpdateNow()
                                }
                            },
                            onOpenInstallSettings = { launchUnknownSourcesSettings() },
                            showOpenInstallSettings = updateInstallState is UpdateInstallProgress.Failed &&
                                !AppUpdateManager.canRequestPackageInstalls(this@MainActivity),
                            onLater = { vm.dismissUpdateForLater() },
                        )
                    }
                }
            }
        }
    }

    private fun applyThemeChrome(palette: com.ledgerflow.app.ui.theme.LedgerPalette) {
        val bars = if (palette.isDark) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(palette.background.toArgb()))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        intent ?: return
        val launchedFromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (launchedFromHistory) return
        // This activity can be started by any app, so only the app's own screens are accepted as a destination.
        val widgetRoute = sanitizeWidgetRoute(intent.getStringExtra(EXTRA_WIDGET_ROUTE)).orEmpty()
        if (widgetRoute.isNotBlank()) {
            pendingWidgetRoute = widgetRoute
            pendingOpenCreateShoppingList = intent.getBooleanExtra(EXTRA_OPEN_CREATE_SHOPPING_LIST, false)
            pendingShoppingListId = intent.getStringExtra(EXTRA_SHOPPING_LIST_ID)?.trim()?.takeIf { it.isNotEmpty() }
            intent.removeExtra(EXTRA_WIDGET_ROUTE)
            intent.removeExtra(EXTRA_OPEN_CREATE_SHOPPING_LIST)
            intent.removeExtra(EXTRA_SHOPPING_LIST_ID)
        }
        if (intent.action != Intent.ACTION_SEND) return
        val shared = sharedTextOf(intent)
        if (shared.isNotBlank()) {
            // Any app can send this, so nothing is recorded until the user confirms it, after unlocking.
            vm.offerSharedPayment(shared)
            intent.removeExtra(Intent.EXTRA_TEXT)
        }
    }

    companion object {
        const val ROUTE_HOME = "home"
        const val ROUTE_SHOPPING_LISTS = "shopping_lists"
        const val EXTRA_WIDGET_ROUTE = "extra_widget_route"
        const val EXTRA_OPEN_CREATE_SHOPPING_LIST = "extra_open_create_shopping_list"
        const val EXTRA_SHOPPING_LIST_ID = "extra_shopping_list_id"

        /** Every screen a widget, notification or shortcut may open. Anything else is ignored. */
        val WIDGET_ROUTES = setOf(
            ROUTE_HOME, "dates", "notifications", "backup", "records", "debts", "budgets",
            ROUTE_SHOPPING_LISTS, "categories", "analytics", "invest", "accounts", "settings", "pending", "customize_home",
        )

        fun sanitizeWidgetRoute(route: String?): String? = route?.trim()?.takeIf { it in WIDGET_ROUTES }

        /**
         * The text another app shared. Apps may send a Spannable or other CharSequence, for which
         * getStringExtra returns null, so it is read as a CharSequence.
         */
        fun sharedTextOf(intent: Intent): String =
            runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim() }.getOrNull().orEmpty()

        fun sharedTextIntent(context: android.content.Context, text: String): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_SEND
                type = "text/plain"
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(Intent.EXTRA_TEXT, text)
            }

        fun widgetLaunchIntent(
            context: android.content.Context,
            route: String = ROUTE_HOME,
            openCreateShoppingList: Boolean = false,
            shoppingListId: String? = null,
        ): Intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_WIDGET_ROUTE, route)
            putExtra(EXTRA_OPEN_CREATE_SHOPPING_LIST, openCreateShoppingList)
            if (!shoppingListId.isNullOrBlank()) putExtra(EXTRA_SHOPPING_LIST_ID, shoppingListId)
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching { NotificationManagerCompat.from(this).cancel(AppUpdateManager.UPDATE_NOTIFICATION_ID) }
    }

    override fun onStart() {
        super.onStart()
        UpdateEventBus.isForegroundActive = true
        com.ledgerflow.app.notify.AppUsage.markOpened(this)
        // The anonymous daily count (Settings > Privacy and security); at most one small request a day.
        lifecycleScope.launch { com.ledgerflow.app.usage.UsageCount.sendIfDue(applicationContext) }
        vm.onAppForegrounded()
    }

    override fun onStop() {
        UpdateEventBus.isForegroundActive = false
        // Remember when the user left, for the come-back reminder.
        com.ledgerflow.app.notify.AppUsage.markOpened(this)
        super.onStop()
        // A recreate (language change, rotation) is not a trip out of the app, so it must not re-lock.
        vm.onAppBackgrounded(configChange = isChangingConfigurations)
    }

    // The file picker, share sheet and settings pages the app opens itself get a grace period before re-locking.
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        vm.onExternalActivityLaunched()
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun startIntentSenderForResult(
        intent: android.content.IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        vm.onExternalActivityLaunched()
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    internal fun launchUnknownSourcesSettings() {
        val intents = AppUpdateManager.unknownSourcesSettingsIntents(this)
        var lastError: Throwable? = null
        val launched = intents.any { candidate ->
            runCatching {
                installPermissionLauncher.launch(Intent(candidate))
                true
            }.recoverCatching { err ->
                lastError = err
                startActivity(Intent(candidate))
                true
            }.recoverCatching { err ->
                lastError = err
                startActivity(Intent(candidate).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
        if (launched) {
            vm.markInstallPermissionLaunched()
        } else {
            val detail = lastError?.let { " (${it.javaClass.simpleName})" }.orEmpty()
            vm.onInstallPermissionLaunchFailed(
                tr("Could not open Android 'Install unknown apps' Settings automatically%s. Open Settings > Apps > PennyMere > Install unknown apps, then tap Retry.", detail)
            )
        }
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LedgerFlowMainShell(
    vm: LedgerViewModel,
    pendingWidgetRoute: String? = null,
    pendingOpenCreateShoppingList: Boolean = false,
    pendingShoppingListId: String? = null,
    onConsumeWidgetNavigation: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: "home"
    val snackbarHost = remember { SnackbarHostState() }
    val statusMsg by vm.statusMessage.collectAsState()
    val vault by vm.vaultState.collectAsState()
    val isOnline by vm.isOnline.collectAsState()
    val pendingSync by vm.pendingSyncCount.collectAsState()

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var showAddModal by rememberSaveable { mutableStateOf(false) }
    var addInitialType by rememberSaveable { mutableStateOf("EXPENSE") }
    var budgetsInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var debtsAddTrigger by remember { mutableIntStateOf(0) }
    var shoppingAddTrigger by remember { mutableIntStateOf(0) }
    var targetShoppingListId by rememberSaveable { mutableStateOf<String?>(null) }
    var budgetsAddTrigger by remember { mutableIntStateOf(0) }
    var datesAddTrigger by remember { mutableIntStateOf(0) }
    var openAddAccountOnStart by remember { mutableStateOf(false) }
    var openAccountDetailId by remember { mutableStateOf<String?>(null) }
    var showSmartPasteImport by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            val duration = snackbarDurationFor(msg)
            // A long message stays until dismissed, so it can be read (or heard) in full.
            snackbarHost.showSnackbar(
                message = msg,
                actionLabel = if (duration == SnackbarDuration.Indefinite) tr("OK") else null,
                duration = duration,
            )
            vm.clearMessage()
        }
    }

    LaunchedEffect(pendingWidgetRoute, pendingOpenCreateShoppingList, pendingShoppingListId) {
        val target = pendingWidgetRoute
        if (!target.isNullOrBlank()) {
            navController.navigate(target) {
                popUpTo("home") { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            if (target == MainActivity.ROUTE_SHOPPING_LISTS) {
                if (!pendingShoppingListId.isNullOrBlank()) {
                    targetShoppingListId = pendingShoppingListId
                }
                if (pendingOpenCreateShoppingList) {
                    shoppingAddTrigger++
                }
            }
            onConsumeWidgetNavigation()
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    val mainRoutes = setOf(
        "home",
        "records",
        "accounts",
        "debts",
        "budgets",
        "shopping_lists",
        "categories",
        "invest",
        "analytics",
        "dates",
    )
    var shoppingDetailOpen by remember { mutableStateOf(false) }
    // Screens with their own add buttons do not get a second, different one on top.
    val showFab = currentRoute in mainRoutes &&
        currentRoute !in setOf("categories", "invest", "analytics") &&
        !(currentRoute == "shopping_lists" && shoppingDetailOpen)

    val navigateDrawerRoute: (String) -> Unit = { route ->
        scope.launch { drawerState.close() }
        if (route == "settings" || route == "notifications" || route == "backup") {
            navController.navigate(route) { launchSingleTop = true }
        } else {
            navController.navigate(route) {
                popUpTo("home") { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val displayName = remember(vault.userName) {
        MoneyFormatter.toTitleCaseName(vault.userName).ifBlank { tr("Personal Profile") }
    }
    val avatarInitial = remember(displayName) {
        displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "L"
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = currentRoute !in setOf("settings", "notifications", "backup"),
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = SurfaceCard,
                drawerContentColor = SlateInk,
                modifier = Modifier.width(296.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Profile Header inside Drawer
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = avatarInitial,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldDark,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                vault.userEmail?.takeIf { it.isNotBlank() }?.let { email ->
                                    Text(
                                        text = email,
                                        fontSize = 11.sp,
                                        color = MutedSlate,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        SyncBadge(
                            isOnline = isOnline,
                            hasCloudSession = !vault.accessToken.isNullOrBlank(),
                            pendingCount = pendingSync,
                        )
                    }

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 8.dp))

                    val itemColors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = EmeraldSoft,
                        unselectedContainerColor = Color.Transparent,
                        selectedIconColor = EmeraldDark,
                        unselectedIconColor = MutedSlate,
                        selectedTextColor = EmeraldDark,
                        unselectedTextColor = SlateInk,
                    )

                    DrawerNavEntry(tr("Home"), Icons.Outlined.Home, currentRoute == "home", itemColors) {
                        navigateDrawerRoute("home")
                    }
                    DrawerNavEntry(tr("Records"), Icons.AutoMirrored.Outlined.ReceiptLong, currentRoute == "records", itemColors) {
                        navigateDrawerRoute("records")
                    }
                    DrawerNavEntry(tr("Accounts"), Icons.Outlined.AccountBalanceWallet, currentRoute == "accounts", itemColors) {
                        navigateDrawerRoute("accounts")
                    }
                    DrawerNavEntry(tr("Pending review"), Icons.AutoMirrored.Outlined.ReceiptLong, currentRoute == "pending", itemColors) {
                        navigateDrawerRoute("pending")
                    }
                    DrawerNavEntry(tr("Debts"), Icons.Outlined.Payments, currentRoute == "debts", itemColors) {
                        navigateDrawerRoute("debts")
                    }
                    DrawerNavEntry(tr("Budgets & Goals"), Icons.Outlined.PieChart, currentRoute == "budgets", itemColors) {
                        budgetsInitialTab = 0
                        navigateDrawerRoute("budgets")
                    }
                    DrawerNavEntry(tr("Important dates"), Icons.Outlined.CalendarMonth, currentRoute == "dates", itemColors) {
                        navigateDrawerRoute("dates")
                    }
                    DrawerNavEntry(tr("Shopping Lists"), Icons.Outlined.Checklist, currentRoute == "shopping_lists", itemColors) {
                        navigateDrawerRoute("shopping_lists")
                    }
                    DrawerNavEntry(tr("Categories"), Icons.Outlined.Category, currentRoute == "categories", itemColors) {
                        navigateDrawerRoute("categories")
                    }
                    DrawerNavEntry(tr("Investments"), Icons.AutoMirrored.Outlined.TrendingUp, currentRoute == "invest", itemColors) {
                        navigateDrawerRoute("invest")
                    }
                    DrawerNavEntry(tr("Analytics & Insights"), Icons.Outlined.BarChart, currentRoute == "analytics", itemColors) {
                        navigateDrawerRoute("analytics")
                    }

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 8.dp))

                    DrawerNavEntry(tr("Smart paste"), Icons.Outlined.Contactless, false, itemColors) {
                        scope.launch { drawerState.close() }
                        showSmartPasteImport = true
                    }
                    DrawerNavEntry(tr("Settings"), Icons.Outlined.Settings, currentRoute == "settings", itemColors) {
                        navigateDrawerRoute("settings")
                    }
                }
            }
        },
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = AlabasterBg,
            snackbarHost = {
                SnackbarHost(snackbarHost) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        actionColor = EmeraldPrimary,
                    )
                }
            },
            floatingActionButton = {
                if (showFab) {
                    FloatingActionButton(
                        onClick = {
                            when (currentRoute) {
                                "debts" -> debtsAddTrigger++
                                "shopping_lists" -> shoppingAddTrigger++
                                "budgets" -> budgetsAddTrigger++
                                "dates" -> datesAddTrigger++
                                else -> {
                                    addInitialType = "EXPENSE"
                                    showAddModal = true
                                }
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        containerColor = EmeraldPrimary,
                        contentColor = OnEmerald,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = when (currentRoute) {
                                "debts" -> tr("Add Debt")
                                "shopping_lists" -> tr("New Checklist")
                                "budgets" -> tr("Add")
                                "dates" -> tr("New reminder")
                                else -> tr("Add Transaction")
                            },
                        )
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                composable("home") {
                    HomeScreen(
                        vm = vm,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenRecords = {
                            vm.setRecordsFilter("ALL")
                            navigateDrawerRoute("records")
                        },
                        onOpenPendingRecords = { navigateDrawerRoute("pending") },
                        onOpenCustomize = { navController.navigate("customize_home") },
                        onOpenAccountDetail = { id ->
                            openAccountDetailId = id
                            navigateDrawerRoute("accounts")
                        },
                        onOpenBudgets = {
                            budgetsInitialTab = 0
                            navigateDrawerRoute("budgets")
                        },
                        onOpenGoals = {
                            budgetsInitialTab = 1
                            navigateDrawerRoute("budgets")
                        },
                        onOpenPlanned = {
                            budgetsInitialTab = 2
                            navigateDrawerRoute("budgets")
                        },
                        onOpenAccounts = { navigateDrawerRoute("accounts") },
                        onOpenAddAccount = {
                            openAddAccountOnStart = true
                            navigateDrawerRoute("accounts")
                        },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                        onOpenDates = { navigateDrawerRoute("dates") },
                        onOpenNotificationSettings = { navigateDrawerRoute("notifications") },
                    )
                }
                composable("dates") {
                    DatesScreen(
                        vm = vm,
                        addTrigger = datesAddTrigger,
                        onAddHandled = { datesAddTrigger = 0 },
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenNotificationSettings = { navigateDrawerRoute("notifications") },
                        onOpenPlanned = {
                            budgetsInitialTab = 2
                            navigateDrawerRoute("budgets")
                        },
                        onOpenDebts = { navigateDrawerRoute("debts") },
                        onOpenGoals = {
                            budgetsInitialTab = 1
                            navigateDrawerRoute("budgets")
                        },
                    )
                }
                composable("notifications") {
                    NotificationSettingsScreen(vm = vm, onBack = { navController.popBackStack() })
                }
                composable("backup") {
                    BackupScreen(vm = vm, onBack = { navController.popBackStack() })
                }
                composable("customize_home") {
                    CustomizeHomeScreen(vm = vm, onBack = { navController.popBackStack() })
                }
                composable("pending") {
                    PendingTransactionsScreen(vm = vm, onBack = { navController.popBackStack() })
                }
                composable("records") {
                    RecordsScreen(
                        vm = vm,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("debts") {
                    DebtsScreen(
                        vm = vm,
                        addTrigger = debtsAddTrigger,
                        onAddHandled = { debtsAddTrigger = 0 },
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("budgets") {
                    BudgetsScreen(
                        vm = vm,
                        initialTab = budgetsInitialTab,
                        addTrigger = budgetsAddTrigger,
                        onAddHandled = { budgetsAddTrigger = 0 },
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("shopping_lists") {
                    ShoppingListsScreen(
                        vm = vm,
                        addTrigger = shoppingAddTrigger,
                        onAddHandled = { shoppingAddTrigger = 0 },
                        onDetailOpenChange = { shoppingDetailOpen = it },
                        initialListId = targetShoppingListId,
                        onConsumeInitialList = { targetShoppingListId = null },
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("categories") {
                    CategoriesScreen(
                        vm = vm,
                        onNavigateBackOrDrawer = { scope.launch { drawerState.open() } },
                    )
                }
                composable("analytics") {
                    AnalyticsScreen(
                        vm = vm,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("invest") {
                    InvestScreen(
                        vm = vm,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("accounts") {
                    AccountsScreen(
                        vm = vm,
                        openAddOnStart = openAddAccountOnStart,
                        onConsumeOpenAdd = { openAddAccountOnStart = false },
                        openDetailAccountId = openAccountDetailId,
                        onConsumeOpenDetail = { openAccountDetailId = null },
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("settings") {
                    SettingsScreen(
                        vm = vm,
                        onBack = { navController.popBackStack() },
                        onOpenNotifications = { navigateDrawerRoute("notifications") },
                        onOpenBackup = { navigateDrawerRoute("backup") },
                    )
                }
            }
        }
    }

    // The Add screen is drawn over the shell rather than instead of it, so the screen underneath keeps its
    // scroll position, search text and open rows, and a snackbar raised while adding is not held back.
    if (showAddModal) {
        BackHandler(onBack = { showAddModal = false })
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AlabasterBg)
                // Swallows touches so nothing underneath can be tapped through the overlay.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            AddTransactionScreen(
                vm = vm,
                initialType = addInitialType,
                onDismiss = { showAddModal = false },
            )
            SnackbarHost(snackbarHost, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }

    if (showSmartPasteImport) {
        var pasteText by rememberSaveable { mutableStateOf("") }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSmartPasteImport = false },
            sheetState = sheetState,
            containerColor = SurfaceCard,
            contentColor = SlateInk,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(tr("Smart paste"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = SlateInk)

                CleanCard(containerColor = SlateTint, padding = 14.dp) {
                    Text(tr("Smart Paste Payment Alert"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tr("Paste an SMS or notification alert (or use Android Share → PennyMere directly)."),
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text(tr("Payment SMS or alert")) },
                        placeholder = { Text(tr("Paste text containing amount & merchant")) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = pasteText.isNotBlank(),
                        onClick = {
                            vm.capturePaymentAlertText(pasteText, originNote = "")
                            showSmartPasteImport = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                    ) {
                        Icon(Icons.Outlined.Contactless, contentDescription = null, tint = OnEmerald, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Extract & Save"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Short confirmations vanish quickly; results with detail (import, restore, errors) wait to be dismissed. */
internal fun snackbarDurationFor(message: String): SnackbarDuration = when {
    message.length <= 45 -> SnackbarDuration.Short
    message.length <= 110 -> SnackbarDuration.Long
    else -> SnackbarDuration.Indefinite
}

@Composable
private fun DrawerNavEntry(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    colors: androidx.compose.material3.NavigationDrawerItemColors,
    onClick: () -> Unit,
) {
    NavigationDrawerItem(
        label = {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        },
        icon = {
            // The label beside it already names the entry; a description too makes TalkBack read it twice.
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
        },
        selected = selected,
        onClick = onClick,
        colors = colors,
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
private fun AccountSwitchDialog(onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        containerColor = SurfaceCard,
        title = { Text(tr("Replace this device's data?"), color = SlateInk) },
        text = {
            Text(
                tr("This device holds data from another account. Switching replaces it, including debts, goals, shopping lists and unreviewed payments, which are not stored in the cloud.\n\nA backup is saved on this device first. You can share it from Settings."),
                color = MutedSlate,
                fontSize = 13.sp,
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow)) {
                Text(tr("Back up and replace"), color = OnRose)
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(tr("Sign out instead")) } },
    )
}
