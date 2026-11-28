package com.ledgerflow.app

import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.ui.components.AppLockScreen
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
import androidx.compose.material3.SnackbarHostState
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
import com.ledgerflow.app.ui.screens.DebtsScreen
import com.ledgerflow.app.ui.screens.HomeScreen
import com.ledgerflow.app.ui.screens.InvestScreen
import com.ledgerflow.app.ui.screens.OnboardingScreen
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
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT,
            ),
        )

        if (savedInstanceState == null) {
            handleIncomingShareIntent(intent)
        }

        setContent {
            val vault by vm.vaultState.collectAsState()
            val palette = resolveLedgerPalette(vault.themeMode)
            val isDark = palette.isDark

            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            AndroidColor.TRANSPARENT,
                            AndroidColor.TRANSPARENT,
                        )
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            AndroidColor.TRANSPARENT,
                            AndroidColor.TRANSPARENT,
                        )
                    },
                )
            }

            LedgerFlowTheme(palette = palette) {
                val isLocked by vm.isLocked.collectAsState()
                val isOnline by vm.isOnline.collectAsState()
                val availableUpdate by vm.availableUpdate.collectAsState()
                val updateInstallState by vm.updateInstallState.collectAsState()

                LaunchedEffect(updateInstallState) {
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
                                        "Unable to open Android's package installer prompt. Tap Retry or Open System Installer."
                                    )
                                }
                            }
                        }
                        else -> Unit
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

                if (isLocked && vault.appLockEnabled) {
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

                    val sharedPayment by vm.sharedPayment.collectAsState()
                    sharedPayment?.let { preview ->
                        AlertDialog(
                            onDismissRequest = { vm.dismissSharedPayment() },
                            containerColor = SurfaceCard,
                            title = { Text("Record this payment?", color = SlateInk) },
                            text = { Text(preview.summary, color = MutedSlate, fontSize = 13.sp) },
                            confirmButton = {
                                Button(
                                    onClick = { vm.confirmSharedPayment() },
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                ) { Text("Add to review") }
                            },
                            dismissButton = { TextButton(onClick = { vm.dismissSharedPayment() }) { Text("Discard") } },
                        )
                    }

                    val restorePrompt by vm.restorePrompt.collectAsState()
                    restorePrompt?.let { summary ->
                        AlertDialog(
                            onDismissRequest = { vm.cancelRestore() },
                            containerColor = SurfaceCard,
                            title = { Text("Replace your data with this backup?", color = SlateInk) },
                            text = {
                                Text(
                                    "$summary\n\nEverything on this device is replaced by the backup, and synced " +
                                        "data follows. A copy of what you have now is saved first; you can share " +
                                        "it from Settings.",
                                    color = MutedSlate,
                                    fontSize = 13.sp,
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = { vm.confirmRestore() },
                                    colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow, contentColor = OnRose),
                                ) { Text("Back up and restore") }
                            },
                            dismissButton = { TextButton(onClick = { vm.cancelRestore() }) { Text("Cancel") } },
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
                                            err.message ?: "Unable to launch system APK installer"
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        intent ?: return
        val launchedFromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (launchedFromHistory) return
        val widgetRoute = intent.getStringExtra(EXTRA_WIDGET_ROUTE)?.trim().orEmpty()
        if (widgetRoute.isNotBlank()) {
            pendingWidgetRoute = widgetRoute
            pendingOpenCreateShoppingList = intent.getBooleanExtra(EXTRA_OPEN_CREATE_SHOPPING_LIST, false)
            pendingShoppingListId = intent.getStringExtra(EXTRA_SHOPPING_LIST_ID)?.trim()?.takeIf { it.isNotEmpty() }
            intent.removeExtra(EXTRA_WIDGET_ROUTE)
            intent.removeExtra(EXTRA_OPEN_CREATE_SHOPPING_LIST)
            intent.removeExtra(EXTRA_SHOPPING_LIST_ID)
        }
        if (intent.action != Intent.ACTION_SEND) return
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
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
        vm.onAppForegrounded()
    }

    override fun onStop() {
        UpdateEventBus.isForegroundActive = false
        super.onStop()
        vm.onAppBackgrounded()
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
                "Could not open Android 'Install unknown apps' Settings automatically$detail. Open Settings > Apps > LedgerFlow > Install unknown apps, then tap Retry."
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
    var openAddAccountOnStart by remember { mutableStateOf(false) }
    var showSmartPasteImport by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHost.showSnackbar(msg)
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

    if (showAddModal) {
        BackHandler(onBack = { showAddModal = false })
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AlabasterBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            AddTransactionScreen(
                vm = vm,
                initialType = addInitialType,
                onDismiss = { showAddModal = false },
            )
        }
        return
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
    )
    var shoppingDetailOpen by remember { mutableStateOf(false) }
    // Screens with their own add buttons do not get a second, different one on top.
    val showFab = currentRoute in mainRoutes &&
        currentRoute !in setOf("categories", "invest", "analytics") &&
        !(currentRoute == "shopping_lists" && shoppingDetailOpen)

    val navigateDrawerRoute: (String) -> Unit = { route ->
        scope.launch { drawerState.close() }
        if (route == "settings") {
            navController.navigate("settings") { launchSingleTop = true }
        } else {
            navController.navigate(route) {
                popUpTo("home") { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val displayName = remember(vault.userName) {
        MoneyFormatter.toTitleCaseName(vault.userName).ifBlank { "Personal Profile" }
    }
    val avatarInitial = remember(displayName) {
        displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "L"
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = currentRoute != "settings",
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

                    DrawerNavEntry("Home", Icons.Outlined.Home, currentRoute == "home", itemColors) {
                        navigateDrawerRoute("home")
                    }
                    DrawerNavEntry("Records", Icons.AutoMirrored.Outlined.ReceiptLong, currentRoute == "records", itemColors) {
                        navigateDrawerRoute("records")
                    }
                    DrawerNavEntry("Accounts", Icons.Outlined.AccountBalanceWallet, currentRoute == "accounts", itemColors) {
                        navigateDrawerRoute("accounts")
                    }
                    DrawerNavEntry("Debts", Icons.Outlined.Payments, currentRoute == "debts", itemColors) {
                        navigateDrawerRoute("debts")
                    }
                    DrawerNavEntry("Budgets & Goals", Icons.Outlined.PieChart, currentRoute == "budgets", itemColors) {
                        budgetsInitialTab = 0
                        navigateDrawerRoute("budgets")
                    }
                    DrawerNavEntry("Shopping Lists", Icons.Outlined.Checklist, currentRoute == "shopping_lists", itemColors) {
                        navigateDrawerRoute("shopping_lists")
                    }
                    DrawerNavEntry("Categories", Icons.Outlined.Category, currentRoute == "categories", itemColors) {
                        navigateDrawerRoute("categories")
                    }
                    DrawerNavEntry("Investments", Icons.AutoMirrored.Outlined.TrendingUp, currentRoute == "invest", itemColors) {
                        navigateDrawerRoute("invest")
                    }
                    DrawerNavEntry("Analytics & Insights", Icons.Outlined.BarChart, currentRoute == "analytics", itemColors) {
                        navigateDrawerRoute("analytics")
                    }

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 8.dp))

                    DrawerNavEntry("Smart paste", Icons.Outlined.Contactless, false, itemColors) {
                        scope.launch { drawerState.close() }
                        showSmartPasteImport = true
                    }
                    DrawerNavEntry("Settings", Icons.Outlined.Settings, currentRoute == "settings", itemColors) {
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
                                "debts" -> "Add Debt"
                                "shopping_lists" -> "New Checklist"
                                "budgets" -> "Add"
                                else -> "Add Transaction"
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
                        onOpenPendingRecords = {
                            vm.setRecordsFilter("PENDING_REVIEW")
                            navigateDrawerRoute("records")
                        },
                        onOpenBudgets = {
                            budgetsInitialTab = 0
                            navigateDrawerRoute("budgets")
                        },
                        onOpenGoals = {
                            budgetsInitialTab = 1
                            navigateDrawerRoute("budgets")
                        },
                        onOpenAccounts = { navigateDrawerRoute("accounts") },
                        onOpenAddAccount = {
                            openAddAccountOnStart = true
                            navigateDrawerRoute("accounts")
                        },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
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
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { navigateDrawerRoute("settings") },
                    )
                }
                composable("settings") {
                    SettingsScreen(
                        vm = vm,
                        onBack = { navController.popBackStack() },
                    )
                }
            }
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
                Text("Smart paste", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = SlateInk)

                CleanCard(containerColor = SlateTint, padding = 14.dp) {
                    Text("Smart Paste Payment Alert", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Paste an SMS or notification alert (or use Android Share → LedgerFlow directly).",
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text("Payment SMS or alert") },
                        placeholder = { Text("Paste text containing amount & merchant") },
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
                        Text("Extract & Save", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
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
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(20.dp))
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
        title = { Text("Replace this device's data?", color = SlateInk) },
        text = {
            Text(
                "This device holds data from another account. Switching replaces it, including debts, goals, " +
                    "shopping lists and unreviewed payments, which are not stored in the cloud.\n\n" +
                    "A backup is saved on this device first. You can share it from Settings.",
                color = MutedSlate,
                fontSize = 13.sp,
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow)) {
                Text("Back up and replace", color = OnRose)
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Sign out instead") } },
    )
}
