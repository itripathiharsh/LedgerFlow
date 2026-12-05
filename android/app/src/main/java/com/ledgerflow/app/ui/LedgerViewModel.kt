package com.ledgerflow.app.ui

import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.domain.isValidEmail
import com.ledgerflow.app.domain.AppUpdatePolicy
import com.ledgerflow.app.domain.CategorySuggester
import com.ledgerflow.app.domain.DueDates
import com.ledgerflow.app.domain.HoldingMath
import com.ledgerflow.app.domain.DueItem
import com.ledgerflow.app.domain.DueSource
import com.ledgerflow.app.domain.FriendShare
import com.ledgerflow.app.domain.UpiLink
import com.ledgerflow.app.domain.Forecast
import com.ledgerflow.app.domain.ForecastEngine
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.notify.NudgeActionReceiver
import com.ledgerflow.app.notify.NudgeWorker
import com.ledgerflow.app.notify.Notifier
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.ledgerflow.app.domain.ParsedStatement
import com.ledgerflow.app.domain.StatementBalance
import com.ledgerflow.app.domain.StatementParser
import com.ledgerflow.app.domain.StatementRow
import com.ledgerflow.app.domain.SuggestionSource
import com.ledgerflow.app.util.PdfText
import com.ledgerflow.app.util.PdfTextResult
import kotlinx.coroutines.Job
import java.time.ZoneId
import com.ledgerflow.app.backup.AutoBackup
import com.ledgerflow.app.backup.BackupCrypto
import com.ledgerflow.app.backup.FoundBackup
import com.ledgerflow.app.backup.BackupResult
import com.ledgerflow.app.backup.BackupRunner
import com.ledgerflow.app.backup.BackupWorker
import com.ledgerflow.app.backup.TreeBackupFolder
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.util.ExportCache
import kotlinx.coroutines.flow.flowOn
import com.ledgerflow.app.domain.NotificationParser
import com.ledgerflow.app.domain.AccountMatcher
import com.ledgerflow.app.domain.SupportedPaymentApps
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope as lifecycleViewModelScope
import com.ledgerflow.app.data.local.deleteShoppingListAtomic
import com.ledgerflow.app.data.local.isOnlyActiveAccount
import com.ledgerflow.app.data.local.recordTransactionWithBillAtomic
import com.ledgerflow.app.data.local.savePlannedPaymentAtomic
import com.ledgerflow.app.data.local.softDeleteDebtAtomic
import com.ledgerflow.app.data.local.softDeleteSavingsGoalAtomic
import com.ledgerflow.app.data.local.updateAccountAtomic
import com.ledgerflow.app.data.local.CurrencyChangeResult
import com.ledgerflow.app.data.local.adjustAccountBalanceAtomic
import com.ledgerflow.app.data.local.changeAccountCurrencyAtomic
import com.ledgerflow.app.domain.AccountRules
import com.ledgerflow.app.data.local.updatePlannedPaymentAtomic
import com.ledgerflow.app.data.local.updateSavingsGoalFieldsAtomic
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.shareIn
import com.ledgerflow.app.LedgerFlowApplication
import com.ledgerflow.app.data.local.AccountDeletionImpact
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.ClearDataSection
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.TransactionEntry
import com.ledgerflow.app.data.local.buildEnteredTransaction
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.ShoppingItemEntity
import com.ledgerflow.app.data.local.ShoppingListEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.ImportPreview
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.data.sync.SyncOutcome
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.CalculatorEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MagicRuleEngine
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.PlannedSchedule
import com.ledgerflow.app.domain.AutoPayDecision
import com.ledgerflow.app.domain.ShoppingUnitCatalog
import com.ledgerflow.app.domain.UpdateManifest
import com.ledgerflow.app.security.AppLockController
import com.ledgerflow.app.security.LockChange
import com.ledgerflow.app.security.PinAttempt
import com.ledgerflow.app.security.VaultSessionState
import com.ledgerflow.app.service.PayAndTrackCapture
import com.ledgerflow.app.ui.theme.ThemeModes
import com.ledgerflow.app.update.AppUpdateManager
import com.ledgerflow.app.update.UpdateCheckOutcome
import com.ledgerflow.app.update.UpdateEventBus
import com.ledgerflow.app.update.UpdateInstallEvent
import com.ledgerflow.app.update.UpdateInstallProgress
import com.ledgerflow.app.util.NetworkMonitor
import com.ledgerflow.app.work.SyncWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import com.ledgerflow.app.domain.RecordSearch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs

private const val MAX_IMPORT_BYTES = 40 * 1024 * 1024

/** How long "Undo last import" stays available. */
private const val UNDO_IMPORT_MS = 7L * 24 * 60 * 60 * 1000

class LedgerViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LedgerFlowApplication
    private val db = app.database
    val vault = app.vaultStore
    private val remote = app.remoteClient
    private val repo = app.syncRepository
    private val updater = app.updateManager

    /**
     * Every `viewModelScope.launch` in this class resolves to THIS member (a member wins over the
     * lifecycle extension of the same name), so a failing database write anywhere shows a message
     * instead of crashing the app. See [withUiErrorHandler].
     */
    private val viewModelScope: CoroutineScope
        get() = lifecycleViewModelScope.withUiErrorHandler { error ->
            android.util.Log.e("LedgerViewModel", "Background action failed", error)
            _statusMessage.value = tr("Something went wrong and that could not be completed. Please try again.")
        }

    /** Keeps a double tap from running the same action twice at once (see [ActionGuard]). */
    private val actionGuard = ActionGuard()

    private val _vaultState = MutableStateFlow(vault.read())
    val vaultState: StateFlow<VaultSessionState> = _vaultState.asStateFlow()

    private val _isLocked = MutableStateFlow(vault.read().appLockEnabled)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val lockController = AppLockController(vault)

    /** True while the saved settings cannot be read; the screen then offers retry or an explicit reset. */
    private val _vaultUnreadable = MutableStateFlow(vault.isUnreadable())
    val vaultUnreadable: StateFlow<Boolean> = _vaultUnreadable.asStateFlow()

    private val _availableUpdate = MutableStateFlow<UpdateManifest?>(null)
    val availableUpdate: StateFlow<UpdateManifest?> = _availableUpdate.asStateFlow()

    private val _updateCheckInProgress = MutableStateFlow(false)
    val updateCheckInProgress: StateFlow<Boolean> = _updateCheckInProgress.asStateFlow()

    private val _updateInstallState = MutableStateFlow<UpdateInstallProgress?>(null)
    val updateInstallState: StateFlow<UpdateInstallProgress?> = _updateInstallState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _recordsFilter = MutableStateFlow("ALL") // ALL, MANUAL, GPAY_AUTO, PLANNED, IMPORT, MULTIFX
    val recordsFilter: StateFlow<String> = _recordsFilter.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _syncInProgress = MutableStateFlow(false)
    val syncInProgress: StateFlow<Boolean> = _syncInProgress.asStateFlow()

    /** A payment alert handed over by another app, waiting for the user to accept or discard it. */
    data class SharedPaymentPreview(val text: String, val summary: String)

    private val _sharedPayment = MutableStateFlow<SharedPaymentPreview?>(null)
    val sharedPayment: StateFlow<SharedPaymentPreview?> = _sharedPayment.asStateFlow()

    fun offerSharedPayment(rawText: String) {
        val cleaned = rawText.trim().take(4_000)
        if (cleaned.isBlank()) return
        viewModelScope.launch {
            val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val parsed = NotificationParser.inspectNotification(
                title = lines.firstOrNull().orEmpty(),
                text = lines.drop(1).joinToString(" ").ifBlank { cleaned },
                defaultCurrency = vault.read().baseCurrency,
            ).payment
            if (parsed == null) {
                _statusMessage.value = tr("No completed payment was found in that text")
                return@launch
            }
            val matchedId = AccountMatcher.matchAccountId(
                accounts = db.accountDao().getAllActive(),
                bankHint = parsed.bankOrAccountHint,
                lastFour = parsed.accountLastFour,
            )
            val account = db.accountDao().getById(matchedId)
            val kind = if (parsed.txType == "INCOME") tr("Money in") else tr("Money out")
            val summary = buildString {
                append(kind).append(": ").append(MoneyFormatter.formatMinor(abs(parsed.amountMinor), parsed.currency))
                parsed.merchant?.takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
                append('\n')
                append(
                    account?.let { tr("Matched account: %s. Nothing changes until you confirm it.", it.name) }
                        ?: tr("No account matched. Choose one when you review it.")
                )
            }
            _sharedPayment.value = SharedPaymentPreview(cleaned, summary)
        }
    }

    fun confirmSharedPayment() {
        val preview = _sharedPayment.value ?: return
        _sharedPayment.value = null
        capturePaymentAlertText(preview.text)
    }

    fun dismissSharedPayment() {
        _sharedPayment.value = null
    }

    private val _autoPayDecision = MutableStateFlow<AutoPayDecision?>(null)

    /** Set while payments that are already due wait for the user to record or skip them. */
    val autoPayDecision: StateFlow<AutoPayDecision?> = _autoPayDecision.asStateFlow()

    /** Asks what to do with the due payments of a bill, turning auto-pay on afterwards if [enable]. */
    fun askAboutDuePayments(plannedId: String, enable: Boolean = false) {
        viewModelScope.launch {
            val item = db.plannedPaymentDao().getById(plannedId)?.takeIf { it.deletedAtEpochMs == null }
                ?: return@launch
            val count = PlannedSchedule.due(item, System.currentTimeMillis()).size
            if (count > 0) {
                _autoPayDecision.value = AutoPayDecision(item.id, item.title, count, item.amountMinor, item.currency, enable)
            }
        }
    }

    fun resolveAutoPayDecision(record: Boolean) {
        val decision = _autoPayDecision.value ?: return
        _autoPayDecision.value = null
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (record) {
                val posted = db.recordWaitingPlannedAtomic(decision.plannedId, now, decision.enableAutoPay)
                _statusMessage.value = if (posted > 0) {
                    tr("%s recorded", countOf(posted, "payment"))
                } else {
                    tr("Nothing new was recorded. Check the bill and its account")
                }
            } else if (db.skipWaitingPlannedAtomic(decision.plannedId, now, decision.enableAutoPay)) {
                _statusMessage.value = tr("Moved to the next due date. Nothing was recorded")
            }
            SyncWorker.enqueueWhenOnline(app)
        }
    }

    fun dismissAutoPayDecision() {
        _autoPayDecision.value = null
    }

    private val _accountSwitchPrompt = MutableStateFlow(false)
    val accountSwitchPrompt: StateFlow<Boolean> = _accountSwitchPrompt.asStateFlow()

    private val _importInProgress = MutableStateFlow(false)
    val importInProgress: StateFlow<Boolean> = _importInProgress.asStateFlow()

    val isOnline: StateFlow<Boolean> = NetworkMonitor.observeOnline(app)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetworkMonitor.isOnline(app))

    // One Room observer per table, shared by every flow below that needs it. Each used to open its own,
    // so every transaction write re-ran and re-materialised the whole table four times over.
    private fun <T> shared(source: kotlinx.coroutines.flow.Flow<List<T>>) =
        source.shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val sharedTransactions = shared(db.transactionDao().observeActive())
    private val sharedPlanned = shared(db.plannedPaymentDao().observeActive())
    private val sharedReminders = shared(db.reminderDao().observeActive())
    private val sharedDebts = shared(db.debtDao().observeActive())
    private val sharedGoals = shared(db.savingsGoalDao().observeActive())
    private val sharedBudgets = shared(db.budgetDao().observeActive())
    private val sharedAccountsAll = shared(db.accountDao().observeAllIncludingDeleted())
    private val sharedCategories = shared(db.categoryDao().observeActive())
    private val sharedRules = shared(db.magicRuleDao().observeActive())

    val accounts: StateFlow<List<AccountEntity>> = db.accountDao().observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** For naming the account on a record whose account has since been removed. */
    val accountsIncludingDeleted: StateFlow<List<AccountEntity>> = sharedAccountsAll
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categories: StateFlow<List<CategoryEntity>> = sharedCategories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categoriesIncludingDeleted: StateFlow<List<CategoryEntity>> = db.categoryDao().observeAllIncludingDeleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allTransactions: StateFlow<List<TransactionEntity>> = sharedTransactions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pendingReviewTransactions: StateFlow<List<TransactionEntity>> = db.transactionDao().observePendingReview()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // The searchable text of every record, rebuilt only when the data changes (not on each keystroke).
    private val searchIndex = combine(
        sharedTransactions,
        db.categoryDao().observeAllIncludingDeleted(),
        sharedAccountsAll,
    ) { rows, cats, accs -> RecordSearch.index(rows, cats, accs.associate { it.id to it.name }) }
        .flowOn(Dispatchers.Default)

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val filteredTransactions: StateFlow<List<TransactionEntity>> = combine(
        combine(
            searchIndex,
            // Typing is applied after a short pause; clearing the box is immediate.
            _searchQuery.debounce { if (it.isBlank()) 0L else 200L },
        ) { index, query -> RecordSearch.filter(index, query) }.flowOn(Dispatchers.Default),
        _recordsFilter,
        _vaultState,
    ) { list, filter, v ->
        when (filter) {
            "PENDING_REVIEW" -> list.filter { it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW }
            "MANUAL" -> list.filter { it.sourceTag == "MANUAL" || (it.sourceTag == "GPAY_AUTO" && !SupportedPaymentApps.isAutoDetected(it)) }
            "GPAY_AUTO", "AUTO" -> list.filter { SupportedPaymentApps.isAutoDetected(it) }
            "PLANNED" -> list.filter { it.sourceTag == "PLANNED" }
            "IMPORT" -> list.filter { it.sourceTag == "IMPORT" }
            "MULTIFX" -> list.filter { it.currency != v.baseCurrency }
            else -> list
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val budgets: StateFlow<List<BudgetEntity>> = sharedBudgets
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val plannedPayments: StateFlow<List<PlannedPaymentEntity>> = sharedPlanned
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val holdings: StateFlow<List<HoldingEntity>> = db.holdingDao().observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val magicRules: StateFlow<List<MagicRuleEntity>> = sharedRules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val debts: StateFlow<List<DebtEntity>> = sharedDebts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val savingsGoals: StateFlow<List<SavingsGoalEntity>> = sharedGoals
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val shoppingLists: StateFlow<List<ShoppingListEntity>> = db.shoppingListDao().observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val shoppingItems: StateFlow<List<ShoppingItemEntity>> = db.shoppingItemDao().observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---- Important dates ----

    /** Moved forward whenever the app comes to the front, so "in 3 days" stays true. */
    private val clock = MutableStateFlow(System.currentTimeMillis())

    val reminders: StateFlow<List<ReminderEntity>> = sharedReminders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dueItems: StateFlow<List<DueItem>> = combine(
        combine(sharedPlanned, sharedReminders, clock, ::Triple),
        sharedDebts,
        sharedGoals,
        sharedAccountsAll,
    ) { (planned, reminderRows, now), debtRows, goals, accountRows ->
        DueDates.collect(now, planned, reminderRows, debtRows, goals, accountRows)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveReminder(reminder: ReminderEntity) {
        viewModelScope.launch {
            val saved = db.saveReminderAtomic(reminder, System.currentTimeMillis())
            _statusMessage.value = if (saved) tr("Reminder saved") else tr("Give the reminder a name and a date")
            if (saved) afterReminderChange()
        }
    }

    fun completeReminder(id: String) {
        viewModelScope.launch {
            val before = db.reminderDao().getById(id)
            if (db.completeReminderAtomic(id, System.currentTimeMillis())) {
                before?.let { Notifier.cancelDue(app, "${DueSource.REMINDER.name}:${it.id}", it.dueAtEpochMs) }
                val next = db.reminderDao().getById(id)?.takeIf { it.completedAtEpochMs == null }
                _statusMessage.value = if (next == null) {
                    tr("Marked done")
                } else {
                    tr("Done. Next one: %s", SimpleDateFormat("d MMM yyyy", I18n.dateLocale()).format(Date(next.dueAtEpochMs)))
                }
                afterReminderChange()
            }
        }
    }

    fun deleteReminder(id: String) {
        viewModelScope.launch {
            val before = db.reminderDao().getById(id)
            db.deleteReminderAtomic(id, System.currentTimeMillis())
            before?.let { Notifier.cancelDue(app, "${DueSource.REMINDER.name}:${it.id}", it.dueAtEpochMs) }
            _statusMessage.value = tr("Reminder deleted")
            afterReminderChange()
        }
    }

    private fun afterReminderChange() {
        SyncWorker.enqueueWhenOnline(app)
        if (_vaultState.value.nudgesEnabled) NudgeWorker.runSoon(app)
    }

    // ---- Forecast ----

    /** Looks ahead from the current records; recalculated when any of them changes. */
    val forecast: StateFlow<Forecast?> = combine(
        combine(sharedAccountsAll, sharedTransactions, clock, ::Triple),
        combine(sharedPlanned, sharedReminders, sharedDebts, ::Triple),
        combine(sharedGoals, sharedBudgets, ::Pair),
        db.categoryDao().observeAllIncludingDeleted(),
        // Only the currency matters here; other settings changing must not recalculate.
        _vaultState.map { it.baseCurrency }.distinctUntilChanged(),
    ) { (accountRows, rows, now), (planned, reminderRows, debtRows), (goals, budgetRows), cats, currency ->
        // Nothing to look ahead from until there is an account.
        if (accountRows.none { it.deletedAtEpochMs == null }) {
            null
        } else {
            ForecastEngine.compute(
                accountRows, rows, planned, reminderRows, debtRows, goals, budgetRows, cats, currency, now,
            )
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun markStorySeen(key: String, today: String) {
        if (key in _vaultState.value.seenStories) return
        // Only today's marks matter, so older ones are dropped.
        _vaultState.value = vault.update { state ->
            state.copy(seenStories = state.seenStories.filterTo(HashSet()) { it.endsWith(today) } + key)
        }
    }

    // ---- Home layout (what Home shows, in which order) ----

    private val homeLayoutStore = HomeLayoutStore(app)
    private val _homeLayout = MutableStateFlow(homeLayoutStore.load())
    val homeLayout: StateFlow<com.ledgerflow.app.domain.HomeLayout> = _homeLayout

    /** Dev build only: fills the app with fake records so every screen can be tried. Does nothing in a release. */
    fun loadDemoData() {
        if (!com.ledgerflow.app.dev.DemoData.available) return
        viewModelScope.launch {
            val count = com.ledgerflow.app.dev.DemoData.load(db)
            _statusMessage.value = tr("Loaded fake test data: %d records", count)
        }
    }

    fun removeDemoData() {
        if (!com.ledgerflow.app.dev.DemoData.available) return
        viewModelScope.launch {
            com.ledgerflow.app.dev.DemoData.remove(db)
            _statusMessage.value = tr("Removed the fake test data")
        }
    }

    fun updateHomeLayout(change: (com.ledgerflow.app.domain.HomeLayout) -> com.ledgerflow.app.domain.HomeLayout) {
        val next = change(_homeLayout.value)
        _homeLayout.value = next
        homeLayoutStore.save(next)
    }

    // ---- Language ----

    /** Blank follows the phone. Screens are rebuilt by the caller afterwards. */
    fun setAppLanguage(tag: String) {
        // Picking a language also lets the stories and reminders speak it (an old voice choice would override it).
        _vaultState.value = vault.update { it.copy(appLanguage = tag, nudgeVoice = "") }
        I18n.apply(app, tag)
        Notifier.ensureChannels(app)
        com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
    }

    // ---- Notifications ----

    fun updateNudgeSettings(transform: (VaultSessionState) -> VaultSessionState) {
        val before = _vaultState.value.nudgesEnabled
        _vaultState.value = vault.update(transform)
        if (_vaultState.value.nudgesEnabled) {
            Notifier.ensureChannels(app)
            if (!before) NudgeWorker.runSoon(app)
        }
    }

    fun dismissReminderOffer() {
        _vaultState.value = vault.update { it.copy(reminderOfferDismissed = true) }
    }

    fun sendTestNotification() {
        if (!Notifier.test(app, _vaultState.value)) {
            _statusMessage.value = tr("Android is blocking notifications for LedgerFlow")
        }
    }

    // ---- Category suggestions ----

    /** Learns from the user's confirmed records; rebuilt when they, the categories or rules change. */
    val categorySuggester: StateFlow<CategorySuggester?> = combine(
        sharedTransactions,
        sharedCategories,
        sharedRules,
    ) { rows, cats, rules -> CategorySuggester(rows, cats, rules) as CategorySuggester? }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Files one waiting payment under the category the user just tapped. */
    fun confirmSuggested(transactionId: String, categoryId: String) {
        viewModelScope.launch {
            val name = NudgeActionReceiver.confirm(db, transactionId, categoryId, _vaultState.value.baseCurrency)
            if (name != null) {
                Notifier.cancel(app, Notifier.capturedId(transactionId))
                _statusMessage.value = tr("Saved under %s", name)
                SyncWorker.enqueueWhenOnline(app)
            } else {
                _statusMessage.value = tr("Open this record to review it")
            }
        }
    }

    /** Confirms several waiting payments at once, each under its own suggestion. */
    fun confirmSuggestedAll(choices: List<Pair<String, String>>) {
        viewModelScope.launch {
            var saved = 0
            choices.forEach { (transactionId, categoryId) ->
                if (NudgeActionReceiver.confirm(db, transactionId, categoryId, _vaultState.value.baseCurrency) != null) {
                    Notifier.cancel(app, Notifier.capturedId(transactionId))
                    saved++
                }
            }
            _statusMessage.value = tr("Confirmed %d of %d", saved, choices.size)
            if (saved > 0) SyncWorker.enqueueWhenOnline(app)
        }
    }

    /** Rows waiting to upload, deleted ones included (they must reach the cloud too). Counted in SQL. */
    val pendingSyncCount: StateFlow<Int> = db.syncStatusDao().observePendingUploadCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    init {
        val currentVault = _vaultState.value
        currentVault.justUpdatedVersionName?.let { newVersion ->
            _statusMessage.value = tr("Updated to LedgerFlow v%s", newVersion)
            _vaultState.value = vault.update { it.copy(justUpdatedVersionName = null) }
        }

        viewModelScope.launch {
            runAutoPay()
            repo.refreshFxRatesIfOnline()
        }

        viewModelScope.launch {
            UpdateEventBus.events.collect { event ->
                when (event) {
                    is UpdateInstallEvent.UserConfirmationRequired -> {
                        _updateInstallState.value = UpdateInstallProgress.AwaitingUserConfirmation(event.intent)
                    }
                    is UpdateInstallEvent.Success -> {
                        _updateInstallState.value = UpdateInstallProgress.Installing
                    }
                    is UpdateInstallEvent.Failed -> {
                        _updateInstallState.value = UpdateInstallProgress.Failed(event.message)
                    }
                }
            }
        }

        viewModelScope.launch {
            isOnline.collect { online ->
                if (!online) {
                    val activeTransfer = _updateInstallState.value is UpdateInstallProgress.Downloading ||
                        _updateInstallState.value is UpdateInstallProgress.VerifyingSignature ||
                        _updateInstallState.value is UpdateInstallProgress.Installing
                    if (!activeTransfer) {
                        // Offline-first UX: never show update popups while offline.
                        _availableUpdate.value = null
                    }
                } else {
                    if (_availableUpdate.value == null) {
                        updater.loadCachedEligibleManifest(ignoreDismissed = false)?.let { cached ->
                            _availableUpdate.value = cached
                        }
                    }
                    maybeCheckForUpdatesSilently()
                }
            }
        }
    }

    fun currentMonthStartEpochMs(): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun currentMonthEndEpochMs(): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return cal.timeInMillis
    }

    fun currentMonthFraction(): Float {
        val cal = Calendar.getInstance()
        val day = cal.get(Calendar.DAY_OF_MONTH).toFloat()
        val max = cal.getActualMaximum(Calendar.DAY_OF_MONTH).toFloat().coerceAtLeast(1f)
        return (day / max).coerceIn(0f, 1f)
    }

    /** Days left in the month counting today, which is still there to spend in (audit B3). */
    fun daysLeftInMonthInclToday(): Int {
        val cal = Calendar.getInstance()
        return (cal.getActualMaximum(Calendar.DAY_OF_MONTH) - cal.get(Calendar.DAY_OF_MONTH) + 1).coerceAtLeast(1)
    }

    fun daysRemainingInMonth(): Int {
        val cal = Calendar.getInstance()
        val max = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return (max - day).coerceAtLeast(1)
    }

    /** Posts auto-pay bills that came due, queues them for sync, and says so when one had to stop (audit S2, P4). */
    private suspend fun runAutoPay() {
        val run = db.runDueAutoPay()
        if (run.posted > 0 || run.switchedOffTitles.isNotEmpty()) SyncWorker.enqueueWhenOnline(app)
        if (run.switchedOffTitles.isNotEmpty()) {
            _statusMessage.value = tr(
                "Auto-pay was turned off for %s because it has no account. Choose one on the Planned tab",
                run.switchedOffTitles.joinToString(", "),
            )
        }
    }

    fun clearMessage() {
        _statusMessage.value = null
    }

    fun showMessage(message: String) {
        if (message.isNotBlank()) {
            _statusMessage.value = message
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setRecordsFilter(filter: String) {
        _recordsFilter.value = filter
    }

    fun toggleHideBalances() {
        _vaultState.value = vault.update { it.copy(hideBalances = !it.hideBalances) }
    }

    fun setShowWidgetsOnLockScreen(enabled: Boolean) {
        _vaultState.value = vault.update { it.copy(showWidgetsOnLockScreen = enabled) }
    }

    fun setThemeMode(mode: String) {
        val clean = ThemeModes.normalize(mode)
        _vaultState.value = vault.update { it.copy(themeMode = clean) }
    }

    fun toggleDarkLightMode(currentlyDark: Boolean) {
        val current = ThemeModes.normalize(_vaultState.value.themeMode)
        val next = when {
            !currentlyDark -> ThemeModes.FLOW_DARK
            current == ThemeModes.FLOW_DARK -> ThemeModes.PREMIUM_DARK
            else -> ThemeModes.LIGHT
        }
        setThemeMode(next)
    }

    fun setBaseCurrency(code: String) {
        val clean = code.trim().uppercase()
        if (clean.length != 3) return
        if (!FxConverter.hasRate(clean)) {
            // Without a rate nothing could be converted into it; every total would be silently wrong.
            _statusMessage.value = tr("Currency %s is not supported", clean)
            return
        }
        val previous = _vaultState.value.baseCurrency
        _vaultState.value = vault.update { it.copy(baseCurrency = clean) }
        viewModelScope.launch {
            db.convertShoppingPrices(previous, clean)
            db.alignStarterWalletCurrencyIfEmpty(clean)
            SyncWorker.enqueueWhenOnline(app)
        }
        _statusMessage.value = tr("Default currency set to %s", clean)
    }

    fun updateProfileName(name: String) {
        val clean = MoneyFormatter.toTitleCaseName(name)
        if (clean.isBlank()) {
            _statusMessage.value = tr("Name cannot be empty")
            return
        }
        _vaultState.value = vault.update { it.copy(userName = clean) }
        _statusMessage.value = tr("Profile updated")
    }

    fun completeOnboarding(
        name: String,
        email: String,
        password: String,
        currency: String,
    ) {
        val cleanName = MoneyFormatter.toTitleCaseName(name)
        val cleanEmail = email.trim().lowercase()
        val cleanCur = currency.trim().uppercase()
        if (cleanName.isBlank()) {
            _statusMessage.value = tr("Enter your name")
            return
        }
        val wantsAccount = cleanEmail.isNotEmpty() || password.isNotEmpty()
        if (wantsAccount && !com.ledgerflow.app.domain.isValidEmail(cleanEmail)) {
            _statusMessage.value = tr("Enter a valid email address")
            return
        }
        if (wantsAccount && password.length < 6) {
            _statusMessage.value = tr("Password must be at least 6 characters")
            return
        }
        if (cleanCur.length != 3 || !FxConverter.hasRate(cleanCur)) {
            _statusMessage.value = tr("Choose your currency")
            return
        }

        _vaultState.value = vault.update {
            it.copy(
                onboardingCompleted = true,
                userName = cleanName,
                userEmail = cleanEmail.ifBlank { null },
                baseCurrency = cleanCur,
            )
        }

        viewModelScope.launch {
            db.alignStarterWalletCurrencyIfEmpty(cleanCur)
            if (!wantsAccount) {
                _statusMessage.value = tr("Welcome, %s!", cleanName)
            } else if (isOnline.value) {
                var authRes = remote.signUp(cleanEmail, password)
                var signInFailedOnPassword = false
                if (!authRes.success || authRes.accessToken.isNullOrBlank()) {
                    val signInAttempt = remote.signIn(cleanEmail, password)
                    if (signInAttempt.success && !signInAttempt.accessToken.isNullOrBlank()) {
                        authRes = signInAttempt
                    } else if (!signInAttempt.success && !signInAttempt.networkError && !signInAttempt.rateLimited) {
                        // Sign-up did not take and the server rejects this password for the email: most likely
                        // the email already has an account with another password.
                        signInFailedOnPassword = true
                    }
                }
                if (authRes.success && !authRes.accessToken.isNullOrBlank()) {
                    _vaultState.value = vault.update {
                        it.copy(
                            userId = authRes.userId,
                            userEmail = authRes.email ?: cleanEmail,
                            accessToken = authRes.accessToken,
                            refreshToken = authRes.refreshToken,
                        )
                    }
                    syncNow()
                } else if (authRes.success) {
                    _statusMessage.value = tr("Welcome, %s! Verify your email to enable cloud sync.", cleanName)
                } else if (signInFailedOnPassword) {
                    _statusMessage.value =
                        tr("Welcome, %s! This email may already have an account with a different password. Sign in from Settings.", cleanName)
                } else {
                    _statusMessage.value =
                        tr("Welcome, %s! Cloud sign-up didn't work. Try again from Settings.", cleanName)
                }
            } else {
                _statusMessage.value =
                    tr("Welcome, %s! You're offline, so no cloud account was created. Sign in from Settings later.", cleanName)
            }
        }
    }

    fun addTransaction(
        txType: String,
        amountExpr: String,
        currency: String,
        accountId: String,
        transferAccountId: String?,
        manualCategoryId: String?,
        merchant: String,
        note: String,
        labelsCsv: String,
        recurringMonthly: Boolean,
        fallbackCategoryId: String? = null,
        selectedCategoryIds: List<String> = emptyList(),
        occurredAtEpochMs: Long? = null,
        receivedAmountExpr: String = "",
    ): Boolean {
        val magnitudeMinor = CalculatorEngine.evaluateToMinor(amountExpr, currency)
        if (magnitudeMinor == null || magnitudeMinor <= 0L) {
            _statusMessage.value = tr("Enter a valid non-zero amount")
            return false
        }
        if (txType == "TRANSFER" && (transferAccountId.isNullOrBlank() || transferAccountId == accountId)) {
            _statusMessage.value = tr("Choose a different destination account for transfer")
            return false
        }

        val baseCurrency = _vaultState.value.baseCurrency

        viewModelScope.launch {
            // A fast double tap must not save the entry twice.
            actionGuard.runOnce("add-transaction", cooldownMs = 1200L) {
            val activeAccountIds = db.accountDao().getAllActive().map { it.id }.toSet()
            if (accountId !in activeAccountIds || (txType == "TRANSFER" && transferAccountId !in activeAccountIds)) {
                _statusMessage.value = tr("That account was removed. Choose another account")
                return@runOnce
            }
            // One shared build path for the app sheet and the widget overlay (rules, fallback category, sign, FX).
            val tx = db.buildEnteredTransaction(
                TransactionEntry(
                    txType = txType,
                    amountExpr = amountExpr,
                    currency = currency,
                    accountId = accountId,
                    transferAccountId = transferAccountId,
                    manualCategoryId = manualCategoryId,
                    merchant = merchant,
                    note = note,
                    labelsCsv = labelsCsv,
                    fallbackCategoryId = fallbackCategoryId,
                    selectedCategoryIds = selectedCategoryIds,
                    occurredAtEpochMs = occurredAtEpochMs,
                ),
                baseCurrency = baseCurrency,
            ) ?: run {
                _statusMessage.value = tr("Could not save that entry. Check the amount and accounts")
                return@runOnce
            }
            val now = tx.updatedAtEpochMs
            val effectiveCategoryId = tx.categoryId
            val cleanMerchant = tx.merchant

            // The entry and the recurring bill made from it are saved together or not at all.
            val recurringBill = if (recurringMonthly && txType != "TRANSFER") {
                // The next bill is the first monthly occurrence after both the entry and today.
                val anchor = AnalyticsCalculator.dayOfMonth(tx.occurredAtEpochMs)
                var nextDue = LedgerDatabase.advanceDueDateEpochMs(tx.occurredAtEpochMs, "MONTHLY", anchor)
                while (nextDue <= now) nextDue = LedgerDatabase.advanceDueDateEpochMs(nextDue, "MONTHLY", anchor)
                PlannedPaymentEntity(
                    id = UUID.randomUUID().toString(),
                    accountId = accountId,
                    categoryId = effectiveCategoryId,
                    title = cleanMerchant,
                    amountMinor = abs(magnitudeMinor),
                    currency = currency,
                    txType = txType,
                    cadence = "MONTHLY",
                    nextDueAtEpochMs = nextDue,
                    anchorDay = anchor,
                    autoPay = false,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            } else {
                null
            }
            // A transfer between currencies can carry what actually arrived (the bank's rate and fees).
            val receivedMinor = if (txType == "TRANSFER" && receivedAmountExpr.isNotBlank()) {
                val destinationCurrency = db.accountDao().getById(transferAccountId.orEmpty())?.currency
                if (destinationCurrency != null && !destinationCurrency.equals(currency, ignoreCase = true)) {
                    CalculatorEngine.evaluateToMinor(receivedAmountExpr, destinationCurrency)?.takeIf { it > 0L }
                } else {
                    null
                }
            } else {
                null
            }
            db.recordTransactionWithBillAtomic(tx, recurringBill, receivedMinor)

            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = if (tx.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW) {
                tr("Sent to Pending Review. Approve it to update your balance")
            } else {
                tr("Saved")
            }
            }
        }
        return true
    }

    /** Approves a pending record exactly as it stands (account and category already set). False if it still needs details. */
    fun approvePending(tx: TransactionEntity, onNeedsDetails: () -> Unit) {
        val needsCategory = tx.txType != "TRANSFER" && tx.categoryId.isNullOrBlank()
        if (tx.accountId.isBlank() || needsCategory) {
            onNeedsDetails()
            return
        }
        viewModelScope.launch {
            val ok = db.confirmOrUpdateTransactionAtomic(
                txId = tx.id,
                txType = tx.txType,
                magnitudeMinor = kotlin.math.abs(tx.amountMinor),
                currency = tx.currency,
                accountId = tx.accountId,
                transferAccountId = tx.transferAccountId,
                categoryId = tx.categoryId,
                categoryIdsCsv = tx.categoryIdsCsv,
                spendingPurpose = tx.spendingPurpose,
                merchant = tx.merchant,
                note = tx.note,
                labelsCsv = tx.labelsCsv,
                markConfirmed = true,
                baseCurrency = _vaultState.value.baseCurrency,
            )
            if (ok) {
                Notifier.cancel(app, Notifier.capturedId(tx.id))
                _statusMessage.value = tr("Approved. Your balance is updated")
                SyncWorker.enqueueWhenOnline(app)
            } else {
                _statusMessage.value = tr("Open this record to review it")
            }
        }
    }

    fun deleteTransaction(txId: String) {
        viewModelScope.launch {
            db.softDeleteTransactionAtomic(txId)
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Transaction deleted and balance updated")
        }
    }

    fun confirmOrUpdateTransaction(
        txId: String,
        txType: String,
        magnitudeMinor: Long,
        currency: String,
        accountId: String,
        transferAccountId: String?,
        categoryId: String?,
        categoryIdsCsv: String,
        spendingPurpose: String,
        merchant: String,
        note: String,
        labelsCsv: String,
        markConfirmed: Boolean = true,
        occurredAtEpochMs: Long? = null,
    ) {
        viewModelScope.launch {
            val ok = db.confirmOrUpdateTransactionAtomic(
                txId = txId,
                txType = txType,
                magnitudeMinor = magnitudeMinor,
                currency = currency,
                accountId = accountId,
                transferAccountId = transferAccountId,
                categoryId = categoryId,
                categoryIdsCsv = categoryIdsCsv,
                spendingPurpose = spendingPurpose,
                merchant = merchant,
                note = note,
                labelsCsv = labelsCsv,
                markConfirmed = markConfirmed,
                baseCurrency = _vaultState.value.baseCurrency,
                occurredAtEpochMs = occurredAtEpochMs,
            )
            if (ok) {
                SyncWorker.enqueueWhenOnline(app)
                _statusMessage.value = if (markConfirmed) {
                    tr("Transaction classified and confirmed")
                } else {
                    tr("Transaction updated")
                }
            } else {
                _statusMessage.value = tr("Select an account, category, and positive amount")
            }
        }
    }

    fun addBudget(name: String, categoryId: String?, limitMinor: Long, currency: String) {
        val cleanName = name.trim()
        val cleanCur = currency.trim().uppercase()
        if (cleanName.isBlank() || limitMinor <= 0L || cleanCur.length != 3) {
            _statusMessage.value = tr("Enter a valid budget name and positive limit")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            // One budget per scope: a second one would show the same spending twice (audit B5).
            if (budgets.value.any { it.deletedAtEpochMs == null && it.categoryId == categoryId }) {
                _statusMessage.value = tr("A budget for this category already exists. Edit it instead")
                return@launch
            }
            db.budgetDao().upsert(
                BudgetEntity(
                    id = UUID.randomUUID().toString(),
                    categoryId = categoryId,
                    name = cleanName,
                    limitMinor = limitMinor,
                    currency = cleanCur,
                    period = "MONTHLY",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Budget \"%s\" added", cleanName)
        }
    }

    /** Changes the name and monthly limit of a budget (audit B5); its scope stays as it was. */
    fun updateBudget(budgetId: String, name: String, limitMinor: Long) {
        val cleanName = name.trim()
        if (cleanName.isBlank() || limitMinor <= 0L) {
            _statusMessage.value = tr("Enter a valid budget name and positive limit")
            return
        }
        viewModelScope.launch {
            val existing = budgets.value.firstOrNull { it.id == budgetId && it.deletedAtEpochMs == null } ?: return@launch
            val now = System.currentTimeMillis()
            db.budgetDao().upsert(
                existing.copy(name = cleanName, limitMinor = limitMinor, updatedAtEpochMs = maxOf(now, existing.updatedAtEpochMs + 1L), pendingSync = true)
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Budget updated")
        }
    }

    fun addPlannedPayment(
        title: String,
        amountMinor: Long,
        currency: String,
        accountId: String?,
        categoryId: String?,
        cadence: String,
        txType: String = "EXPENSE",
        nextDueAtEpochMs: Long? = null,
        autoPay: Boolean = false,
    ) {
        val cleanTitle = title.trim()
        val cleanCur = currency.trim().uppercase()
        if (cleanTitle.isBlank() || amountMinor <= 0L || cleanCur.length != 3) {
            _statusMessage.value = tr("Enter valid planned payment title & amount")
            return
        }
        val normCadence = when (cadence.trim().uppercase()) {
            "WEEKLY" -> "WEEKLY"
            "YEARLY" -> "YEARLY"
            else -> "MONTHLY"
        }
        val normType = if (txType.trim().equals("INCOME", ignoreCase = true)) "INCOME" else "EXPENSE"
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            // A bill falls due on a day, not at the minute it happened to be created (audit P3).
            val dueAt = PlannedSchedule.startOfDay(nextDueAtEpochMs ?: LedgerDatabase.advanceDueDateEpochMs(now, normCadence))
            val resolvedAccountId = accountId
                ?.takeIf { id -> accounts.value.any { it.id == id && it.deletedAtEpochMs == null } }
                ?: accounts.value.firstOrNull { !AccountTypeCatalog.isLiability(it.accountType) }?.id
                ?: accounts.value.firstOrNull()?.id
            val effectiveAutoPay = autoPay && resolvedAccountId != null
            val plannedId = UUID.randomUUID().toString()
            val anchor = AnalyticsCalculator.dayOfMonth(dueAt)
            val alreadyMissed = effectiveAutoPay && PlannedSchedule.missed(
                PlannedPaymentEntity(
                    id = plannedId, title = cleanTitle, amountMinor = abs(amountMinor), cadence = normCadence,
                    nextDueAtEpochMs = dueAt, anchorDay = anchor, createdAtEpochMs = now, updatedAtEpochMs = now,
                ),
                now,
            ).isNotEmpty()
            db.savePlannedPaymentAtomic(
                PlannedPaymentEntity(
                    id = plannedId,
                    accountId = resolvedAccountId,
                    categoryId = categoryId,
                    title = cleanTitle,
                    amountMinor = abs(amountMinor),
                    currency = cleanCur,
                    txType = normType,
                    cadence = normCadence,
                    nextDueAtEpochMs = dueAt,
                    anchorDay = anchor,
                    autoPay = effectiveAutoPay && !alreadyMissed,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                ),
                postDueAutoPayNowMs = if (!alreadyMissed && effectiveAutoPay && PlannedSchedule.isDue(dueAt, now)) now else null,
            )
            if (alreadyMissed) askAboutDuePayments(plannedId, enable = true)
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = when {
                autoPay && !effectiveAutoPay -> tr("Saved without auto-pay: it needs an account")
                normType == "INCOME" -> tr("Scheduled income added")
                else -> tr("Planned payment added")
            }
        }
    }

    /**
     * [expectedDueAtEpochMs] is the due date the screen showed. A second tap (or another phone) that
     * finds the bill already moved on does nothing, instead of posting the following occurrence.
     */
    fun payPlannedNow(plannedId: String, expectedDueAtEpochMs: Long? = null) {
        viewModelScope.launch {
            actionGuard.runOnce("planned:$plannedId", cooldownMs = 800L) {
                val bill = db.plannedPaymentDao().getById(plannedId) ?: return@runOnce
                if (expectedDueAtEpochMs != null && bill.nextDueAtEpochMs != expectedDueAtEpochMs) return@runOnce
                if (bill.accountId.isNullOrBlank()) {
                    // Money is never taken from an account the user did not choose.
                    _statusMessage.value = tr("Choose an account for this bill first")
                    return@runOnce
                }
                when (db.payPlannedAtomic(plannedId, null, expectedDueAtEpochMs)) {
                    LedgerDatabase.PlannedPayResult.RECORDED -> {
                        SyncWorker.enqueueWhenOnline(app)
                        _statusMessage.value = tr("Planned payment recorded")
                    }
                    LedgerDatabase.PlannedPayResult.ALREADY_RECORDED -> {
                        // Another phone had already posted this one; the bill only moved on.
                        SyncWorker.enqueueWhenOnline(app)
                        _statusMessage.value = tr("This payment was already recorded")
                    }
                    LedgerDatabase.PlannedPayResult.STALE, LedgerDatabase.PlannedPayResult.MISSING -> Unit
                    LedgerDatabase.PlannedPayResult.NO_ACTIVE_ACCOUNT -> {
                        val linked = db.plannedPaymentDao().getById(plannedId)?.accountId
                            ?.let { db.accountDao().getById(it) }
                        _statusMessage.value = if (linked?.deletedAtEpochMs != null) {
                            tr("\"%s\" was removed. Choose another account for this bill", linked.name)
                        } else {
                            tr("Add an active account first to record planned payments")
                        }
                    }
                }
            }
        }
    }

    fun skipPlannedPayment(plannedId: String, expectedDueAtEpochMs: Long? = null) {
        viewModelScope.launch {
            actionGuard.runOnce("planned:$plannedId", cooldownMs = 800L) {
                if (db.skipPlannedPaymentAtomic(plannedId, expectedDueAtEpochMs = expectedDueAtEpochMs)) {
                    SyncWorker.enqueueWhenOnline(app)
                    _statusMessage.value = tr("Skipped to next due date")
                }
            }
        }
    }

    fun togglePlannedAutoPay(plannedId: String, enabled: Boolean) {
        viewModelScope.launch {
            val existing = db.plannedPaymentDao().getById(plannedId) ?: return@launch
            if (existing.deletedAtEpochMs != null) return@launch
            val linked = existing.accountId?.let { db.accountDao().getById(it) }
            if (enabled && (linked == null || linked.deletedAtEpochMs != null)) {
                _statusMessage.value = tr("Choose an account for this bill before turning on Auto-Pay")
                return@launch
            }
            val now = System.currentTimeMillis()
            if (enabled && PlannedSchedule.missed(existing, now).isNotEmpty()) {
                // Earlier due dates are never recorded without the user saying so.
                askAboutDuePayments(plannedId, enable = true)
                return@launch
            }
            // Changes only the switch, on the bill as it is now (auto-pay may have moved its due date).
            db.updatePlannedPaymentAtomic(plannedId, now) { it.copy(autoPay = enabled) } ?: return@launch
            if (enabled && existing.nextDueAtEpochMs <= now) {
                db.processDueAutoPayPlannedPayments(now)
            }
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = if (enabled) tr("Auto-Pay enabled") else tr("Auto-Pay paused")
        }
    }

    fun addAccount(
        name: String,
        institution: String,
        type: String,
        currency: String,
        balanceMinor: Long,
        lastFour: String,
        creditLimitMinor: Long = 0L,
        excludeFromStats: Boolean = false,
    ) {
        val normType = AccountTypeCatalog.normalize(type)
        val cleanName = if (normType == "CASH") name.trim().ifBlank { "Cash Wallet" } else name.trim()
        if (cleanName.isBlank()) {
            _statusMessage.value = tr("Account name required")
            return
        }
        val cleanCur = currency.trim().uppercase()
        if (cleanCur.length != 3) return
        if (!FxConverter.hasRate(cleanCur)) {
            _statusMessage.value = tr("Currency %s is not supported", cleanCur)
            return
        }
        val cleanLastFour = if (AccountTypeCatalog.supportsLastFour(normType)) {
            lastFour.filter(Char::isDigit).take(4)
        } else {
            ""
        }
        val normalizedMinor = AccountTypeCatalog.normalizeOpeningBalanceMinor(normType, balanceMinor)
        val safeLimit = if (AccountTypeCatalog.hasCreditLimit(normType)) creditLimitMinor.coerceAtLeast(0L) else 0L
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            db.accountDao().upsert(
                AccountEntity(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    institution = institution.trim(),
                    accountType = normType,
                    currency = cleanCur,
                    balanceMinor = normalizedMinor,
                    lastFour = cleanLastFour,
                    creditLimitMinor = safeLimit,
                    excludeFromStats = excludeFromStats,
                    sourceType = "MANUAL",
                    syncStatus = "OK",
                    lastSyncedAtEpochMs = now,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("%s \"%s\" added", AccountTypeCatalog.displayLabel(normType), cleanName)
        }
    }

    fun updateAccountCreditLimit(accountId: String, creditLimitMinor: Long) {
        val safeLimit = creditLimitMinor.coerceAtLeast(0L)
        viewModelScope.launch {
            // Read and write happen in one transaction; the balance is never written from here.
            val existing = db.updateAccountAtomic(accountId) { it.copy(creditLimitMinor = safeLimit) } ?: return@launch
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Credit limit updated for \"%s\"", existing.name)
        }
    }

    fun updateAccount(
        accountId: String,
        name: String,
        institution: String,
        lastFour: String,
        creditLimitMinor: Long,
        excludeFromStats: Boolean,
        type: String? = null,
        currency: String? = null,
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _statusMessage.value = tr("Account name required")
            return
        }
        viewModelScope.launch {
            // Fixing the currency is only possible while the account has no history; say so if not.
            val newCurrency = currency?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            if (newCurrency != null) {
                when (db.changeAccountCurrencyAtomic(accountId, newCurrency)) {
                    CurrencyChangeResult.HAS_HISTORY -> {
                        _statusMessage.value = tr("The currency can only be changed before the account has records or bills")
                        return@launch
                    }
                    CurrencyChangeResult.UNSUPPORTED -> {
                        _statusMessage.value = tr("Currency %s is not supported", newCurrency)
                        return@launch
                    }
                    CurrencyChangeResult.MISSING -> return@launch
                    CurrencyChangeResult.CHANGED, CurrencyChangeResult.UNCHANGED -> Unit
                }
            }
            val saved = db.updateAccountAtomic(accountId) { existing ->
                val currentType = AccountTypeCatalog.normalize(existing.accountType)
                // A type may only be corrected within the same side of the books (see canChangeType).
                val normType = type?.takeIf { AccountTypeCatalog.canChangeType(currentType, it) }
                    ?.let { AccountTypeCatalog.normalize(it) } ?: currentType
                val cleanLastFour = if (AccountTypeCatalog.supportsLastFour(normType)) {
                    lastFour.filter(Char::isDigit).take(4)
                } else {
                    ""
                }
                val safeLimit = if (AccountTypeCatalog.hasCreditLimit(normType)) creditLimitMinor.coerceAtLeast(0L) else 0L
                existing.copy(
                    name = cleanName,
                    accountType = if (normType != currentType) normType else existing.accountType,
                    institution = if (normType == "CASH") "" else institution.trim(),
                    lastFour = cleanLastFour,
                    creditLimitMinor = safeLimit,
                    excludeFromStats = excludeFromStats,
                )
            } ?: return@launch
            SyncWorker.enqueueWhenOnline(app)
            // The widget's totals follow "exclude from statistics", whichever screen changed it.
            com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
            _statusMessage.value = tr("Account \"%s\" updated", saved.name)
        }
    }

    /**
     * Makes an account match its real balance by posting a visible "Balance adjustment" entry. [enteredMinor]
     * is the figure the user reads off their bank (the amount owed, for a card or loan).
     */
    fun adjustAccountBalance(accountId: String, enteredMinor: Long, overdrawn: Boolean = false) {
        viewModelScope.launch {
            val account = db.accountDao().getById(accountId)?.takeIf { it.deletedAtEpochMs == null } ?: return@launch
            val target = AccountTypeCatalog.targetBalanceMinor(account.accountType, enteredMinor, overdrawn)
            val delta = db.adjustAccountBalanceAtomic(accountId, target) ?: return@launch
            if (delta == 0L) {
                _statusMessage.value = tr("The balance already matches")
                return@launch
            }
            SyncWorker.enqueueWhenOnline(app)
            com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
            _statusMessage.value = tr("Balance adjusted for \"%s\"", account.name)
        }
    }

    /** Where the exchange rates behind every converted figure came from and how old they are. */
    fun currentFxStatus(): LedgerSyncRepository.FxStatus = repo.fxStatus()

    fun addCategory(
        name: String,
        kind: String,
        parentCategoryId: String?,
        iconKey: String = "category",
        colorHex: String = "#059669",
        description: String = "",
        onResult: (Boolean, String?) -> Unit = { _, _ -> },
        onCreated: (CategoryEntity) -> Unit = {},
        spendingPriority: String? = null,
    ) {
        viewModelScope.launch {
            when (
                val outcome = db.upsertCategorySafeAtomic(
                    categoryId = null,
                    spendingPriority = spendingPriority,
                    name = name,
                    kind = kind,
                    parentCategoryId = parentCategoryId,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    description = description,
                )
            ) {
                is LedgerDatabase.CategoryMutationResult.Success -> {
                    val created = outcome.category
                    SyncWorker.enqueueWhenOnline(app)
                    _statusMessage.value = if (created.parentCategoryId != null) {
                        tr("Subcategory \"%s\" created", created.name)
                    } else {
                        tr("Category \"%s\" created", created.name)
                    }
                    onCreated(created)
                    onResult(true, null)
                }
                is LedgerDatabase.CategoryMutationResult.Error -> {
                    _statusMessage.value = outcome.message
                    onResult(false, outcome.message)
                }
            }
        }
    }

    fun updateCategory(
        categoryId: String,
        name: String,
        kind: String,
        parentCategoryId: String?,
        iconKey: String = "category",
        colorHex: String = "#059669",
        description: String = "",
        onResult: (Boolean, String?) -> Unit = { _, _ -> },
        spendingPriority: String? = null,
    ) {
        viewModelScope.launch {
            when (
                val outcome = db.upsertCategorySafeAtomic(
                    categoryId = categoryId,
                    spendingPriority = spendingPriority,
                    name = name,
                    kind = kind,
                    parentCategoryId = parentCategoryId,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    description = description,
                )
            ) {
                is LedgerDatabase.CategoryMutationResult.Success -> {
                    SyncWorker.enqueueWhenOnline(app)
                    _statusMessage.value = tr("Updated \"%s\"", outcome.category.name)
                    onResult(true, null)
                }
                is LedgerDatabase.CategoryMutationResult.Error -> {
                    _statusMessage.value = outcome.message
                    onResult(false, outcome.message)
                }
            }
        }
    }

    suspend fun inspectCategoryDeletionImpact(categoryId: String): LedgerDatabase.CategoryDeletionImpact? =
        db.inspectCategoryDeletionImpact(categoryId)

    fun deleteCategoryWithSafeguards(
        categoryId: String,
        childStrategy: LedgerDatabase.ChildDeleteStrategy,
        moveChildrenTargetParentId: String?,
        usageStrategy: LedgerDatabase.UsageDeleteStrategy,
        reassignCategoryId: String?,
        onComplete: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val res = db.deleteCategoryWithSafeguardsAtomic(
                categoryId = categoryId,
                childStrategy = childStrategy,
                moveChildrenTargetParentId = moveChildrenTargetParentId,
                usageStrategy = usageStrategy,
                reassignCategoryId = reassignCategoryId,
            )
            if (res.deletedCount > 0) {
                SyncWorker.enqueueWhenOnline(app)
                _statusMessage.value = buildString {
                    append(if (res.deletedCount == 1) tr("Deleted 1 category") else tr("Deleted %s categories", res.deletedCount))
                    if (res.movedChildrenCount > 0) append(tr(" • moved %s subcategories", res.movedChildrenCount))
                    if (res.reassignedUsagesCount > 0) append(tr(" • reassigned %s linked items", res.reassignedUsagesCount))
                }
            }
            onComplete()
        }
    }

    suspend fun inspectCategoryBatchDeletion(ids: Set<String>): LedgerDatabase.BatchCategoryImpact =
        db.inspectCategoryBatchDeletion(ids)

    fun deleteCategories(ids: Set<String>, reassignCategoryId: String?) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = db.deleteCategoriesAtomic(ids, reassignCategoryId)
            if (result.deletedCount > 0) {
                SyncWorker.enqueueWhenOnline(app)
                _statusMessage.value = buildString {
                    append(if (result.deletedCount == 1) tr("Removed 1 category") else tr("Removed %s categories", result.deletedCount))
                    if (result.reassignedUsagesCount > 0) append(tr(" • moved %s linked items", result.reassignedUsagesCount))
                }
            }
        }
    }

    fun shareTextReport(title: String, fileName: String, contents: String, mimeType: String = "text/csv", onShareIntent: (Intent) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dir = ExportCache.also { it.purge(app) }.directory(app)
                val file = File(dir, fileName)
                file.writeText(contents, Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, title)
                withContext(Dispatchers.Main) { onShareIntent(chooser) }
            }.onFailure { err ->
                withContext(Dispatchers.Main) {
                    _statusMessage.value = tr("Failed to export report: %s", err.message ?: "error")
                }
            }
        }
    }

    fun saveReportToUri(uri: Uri, contents: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(contents.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open destination file")
            }.onSuccess {
                withContext(Dispatchers.Main) {
                    _statusMessage.value = tr("Report saved")
                }
            }.onFailure { err ->
                withContext(Dispatchers.Main) {
                    _statusMessage.value = tr("Save failed: %s", err.message ?: "error")
                }
            }
        }
    }

    fun repayDebtAccount(
        fromAccountId: String,
        debtAccountId: String,
        amountMinor: Long,
        note: String = "",
    ): Boolean {
        if (amountMinor <= 0L || fromAccountId == debtAccountId) {
            _statusMessage.value = tr("Select a source account and positive repayment amount")
            return false
        }
        val fromAcc = accounts.value.firstOrNull { it.id == fromAccountId } ?: return false
        val debtAcc = accounts.value.firstOrNull { it.id == debtAccountId } ?: return false
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val tx = TransactionEntity(
                id = UUID.randomUUID().toString(),
                accountId = fromAcc.id,
                transferAccountId = debtAcc.id,
                categoryId = null,
                txType = "TRANSFER",
                amountMinor = abs(amountMinor),
                currency = fromAcc.currency,
                merchant = "Repay ${debtAcc.name}",
                note = note.trim().ifBlank { "${AccountTypeCatalog.displayLabel(debtAcc.accountType)} repayment" },
                labelsCsv = "repayment",
                sourceTag = "MANUAL",
                occurredAtEpochMs = now,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                pendingSync = true,
            )
            // Paying a whole debt across currencies settles it to exactly zero instead of leaving a rounding residue.
            val owed = (db.accountDao().getById(debtAcc.id)?.balanceMinor ?: debtAcc.balanceMinor).let { if (it < 0L) -it else 0L }
            val received = if (owed > 0L && !fromAcc.currency.equals(debtAcc.currency, ignoreCase = true)) {
                AccountRules.repaymentCreditMinor(abs(amountMinor), fromAcc.currency, debtAcc.currency, owed)
            } else {
                null
            }
            db.recordTransactionAtomic(tx, received)
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Repayment recorded for \"%s\"", debtAcc.name)
        }
        return true
    }

    /** Whether an account is counted in analytics, reports and spending summaries. */
    fun setAccountExcludedFromStats(accountId: String, excluded: Boolean) {
        viewModelScope.launch {
            val existing = db.updateAccountAtomic(accountId) { it.copy(excludeFromStats = excluded) } ?: return@launch
            SyncWorker.enqueueWhenOnline(app)
            com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
            _statusMessage.value = if (excluded) {
                tr("\"%s\" is left out of statistics", existing.name)
            } else {
                tr("\"%s\" is counted in statistics", existing.name)
            }
        }
    }

    suspend fun accountDeletionImpact(accountId: String): AccountDeletionImpact? =
        db.inspectAccountDeletionImpact(accountId)

    /** Removes an account, moving its records to [moveToAccountId] or keeping them as history. */
    fun deleteAccount(accountId: String, moveToAccountId: String?) {
        viewModelScope.launch {
            val acc = db.accountDao().getById(accountId) ?: return@launch
            if (db.isOnlyActiveAccount(accountId)) {
                // With no account left there is nowhere to record anything and bills cannot be paid.
                _statusMessage.value = tr("Keep at least one account. Add another before removing this one")
                return@launch
            }
            if (db.deleteAccountAtomic(accountId, moveToAccountId)) {
                SyncWorker.enqueueWhenOnline(app)
                val target = moveToAccountId?.let { db.accountDao().getById(it)?.name }
                _statusMessage.value = if (target != null) {
                    tr("\"%s\" removed. Its records moved to \"%s\"", acc.name, target)
                } else {
                    tr("\"%s\" removed. Its history is kept", acc.name)
                }
            }
        }
    }

    /** Points a bill whose account was removed at another one. */
    fun assignPlannedAccount(plannedId: String, accountId: String) {
        viewModelScope.launch {
            db.updatePlannedPaymentAtomic(plannedId) { it.copy(accountId = accountId) } ?: return@launch
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Account changed")
        }
    }

    fun deleteBudget(budgetId: String) {
        viewModelScope.launch {
            val existing = budgets.value.firstOrNull { it.id == budgetId } ?: return@launch
            val now = System.currentTimeMillis()
            db.budgetDao().upsert(existing.copy(deletedAtEpochMs = now, updatedAtEpochMs = now, pendingSync = true))
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Budget deleted")
        }
    }

    fun deletePlannedPayment(plannedId: String) {
        viewModelScope.launch {
            val existing = db.plannedPaymentDao().getById(plannedId) ?: return@launch
            val now = System.currentTimeMillis()
            db.plannedPaymentDao().upsert(existing.copy(deletedAtEpochMs = now, updatedAtEpochMs = now, pendingSync = true))
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Planned bill deleted")
        }
    }

    fun addHolding(
        symbol: String,
        name: String,
        assetClass: String,
        exchange: String,
        quantity: Double,
        avgCostMinor: Long,
        currentPriceMinor: Long,
        currency: String,
    ) {
        if (symbol.isBlank() || !quantity.isFinite() || quantity <= 0.0 || quantity > 1_000_000_000.0 || currentPriceMinor <= 0L) {
            _statusMessage.value = tr("Enter valid asset symbol, quantity, and price")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            // Buying more of a holding already tracked adds to it at a quantity-weighted average cost,
            // instead of listing the same symbol twice.
            val sameSymbol = holdings.value.firstOrNull {
                it.symbol.equals(symbol.trim(), ignoreCase = true) &&
                    it.currency.equals(currency, ignoreCase = true) && it.assetClass == assetClass
            }
            if (sameSymbol != null) {
                db.holdingDao().upsert(
                    sameSymbol.copy(
                        quantity = sameSymbol.quantity + quantity,
                        avgCostMinor = HoldingMath.mergedAverageCost(
                            sameSymbol.quantity, sameSymbol.avgCostMinor, quantity, avgCostMinor.coerceAtLeast(1L),
                        ),
                        currentPriceMinor = currentPriceMinor,
                        updatedAtEpochMs = now,
                        pendingSync = true,
                    )
                )
                SyncWorker.enqueueWhenOnline(app)
                _statusMessage.value = tr("Added to your existing %s", sameSymbol.symbol)
                return@launch
            }
            db.holdingDao().upsert(
                HoldingEntity(
                    id = UUID.randomUUID().toString(),
                    symbol = symbol.trim().uppercase(),
                    name = name.trim().ifBlank { symbol.trim().uppercase() },
                    assetClass = assetClass,
                    exchange = exchange.trim().uppercase(),
                    quantity = quantity,
                    avgCostMinor = avgCostMinor.coerceAtLeast(1L),
                    currentPriceMinor = currentPriceMinor,
                    currency = currency.uppercase(),
                    dayChangeBps = 0,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Holding %s saved", symbol.trim().uppercase())
        }
    }

    fun updateHoldingPrice(holdingId: String, newPriceMinor: Long) {
        if (newPriceMinor <= 0L) {
            _statusMessage.value = tr("Enter a valid positive unit price")
            return
        }
        viewModelScope.launch {
            val existing = holdings.value.firstOrNull { it.id == holdingId } ?: return@launch
            val now = System.currentTimeMillis()
            db.holdingDao().upsert(
                existing.copy(
                    currentPriceMinor = newPriceMinor,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("%s price updated", existing.symbol)
        }
    }

    /** Corrects a holding: name, class, exchange, quantity, average cost and price can all be changed. */
    fun updateHolding(
        holdingId: String,
        name: String,
        assetClass: String,
        exchange: String,
        quantity: Double,
        avgCostMinor: Long,
        currentPriceMinor: Long,
    ) {
        if (!quantity.isFinite() || quantity <= 0.0 || quantity > 1_000_000_000.0 || currentPriceMinor <= 0L || avgCostMinor <= 0L) {
            _statusMessage.value = tr("Enter valid asset symbol, quantity, and price")
            return
        }
        viewModelScope.launch {
            val existing = holdings.value.firstOrNull { it.id == holdingId } ?: return@launch
            db.holdingDao().upsert(
                existing.copy(
                    name = name.trim().ifBlank { existing.symbol },
                    assetClass = assetClass,
                    exchange = exchange.trim().uppercase(),
                    quantity = quantity,
                    avgCostMinor = avgCostMinor,
                    currentPriceMinor = currentPriceMinor,
                    updatedAtEpochMs = System.currentTimeMillis(),
                    pendingSync = true,
                )
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("%s updated", existing.symbol)
        }
    }

    fun deleteHolding(holdingId: String) {
        viewModelScope.launch {
            val existing = holdings.value.firstOrNull { it.id == holdingId } ?: return@launch
            val now = System.currentTimeMillis()
            db.holdingDao().upsert(existing.copy(deletedAtEpochMs = now, updatedAtEpochMs = now, pendingSync = true))
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("%s deleted", existing.symbol)
        }
    }

    /** Saves an auto-category rule. Returns false (and says why) when the keywords are unusable or the rule already exists. */
    fun addMagicRule(pattern: String, categoryId: String?, label: String): Boolean {
        MagicRuleEngine.patternProblem(pattern)?.let { _statusMessage.value = tr(it); return false }
        if (categoryId == null && label.isBlank()) {
            _statusMessage.value = tr("Choose a category or a tag for the rule")
            return false
        }
        val keywords = MagicRuleEngine.keywords(pattern)
        if (magicRules.value.any { it.matchPattern.let(MagicRuleEngine::keywords) == keywords && it.targetCategoryId == categoryId && it.targetLabel == label.trim() }) {
            _statusMessage.value = tr("That rule already exists")
            return false
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            db.magicRuleDao().upsert(
                MagicRuleEntity(
                    id = UUID.randomUUID().toString(),
                    matchPattern = pattern.trim().lowercase(),
                    targetCategoryId = categoryId,
                    targetLabel = label.trim(),
                    enabled = true,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Auto-rule saved")
        }
        return true
    }

    fun setMagicRuleEnabled(ruleId: String, enabled: Boolean) {
        viewModelScope.launch {
            val existing = magicRules.value.firstOrNull { it.id == ruleId } ?: return@launch
            if (existing.enabled == enabled) return@launch
            db.magicRuleDao().upsert(existing.copy(enabled = enabled, updatedAtEpochMs = System.currentTimeMillis(), pendingSync = true))
            SyncWorker.enqueueWhenOnline(app)
        }
    }

    fun deleteMagicRule(ruleId: String) {
        viewModelScope.launch {
            val existing = magicRules.value.firstOrNull { it.id == ruleId } ?: return@launch
            val now = System.currentTimeMillis()
            db.magicRuleDao().upsert(existing.copy(deletedAtEpochMs = now, updatedAtEpochMs = now, pendingSync = true))
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Auto-rule deleted")
        }
    }

    // ---- Debts (Lent & Borrowed) ----

    fun addDebt(
        personName: String,
        direction: String,
        amountMinor: Long,
        currency: String,
        accountId: String?,
        dueAtEpochMs: Long?,
        note: String,
        createInitialTransaction: Boolean,
    ) {
        // Same capitalisation as Split a bill, so "ravi" and "Ravi" are one person.
        val cleanPerson = MoneyFormatter.toTitleCaseName(personName)
        val cleanCur = currency.trim().uppercase()
        if (cleanPerson.isBlank() || amountMinor <= 0L || cleanCur.length != 3) {
            _statusMessage.value = tr("Enter a valid person name and positive amount")
            return
        }
        viewModelScope.launch {
            actionGuard.runOnce("addDebt", cooldownMs = 800L) {
            val now = System.currentTimeMillis()
            val debt = DebtEntity(
                id = UUID.randomUUID().toString(),
                personName = cleanPerson,
                direction = if (direction.equals("BORROWED", ignoreCase = true)) "BORROWED" else "LENT",
                totalAmountMinor = abs(amountMinor),
                remainingAmountMinor = abs(amountMinor),
                currency = cleanCur,
                accountId = accountId,
                dueAtEpochMs = dueAtEpochMs,
                note = note.trim(),
                status = "ACTIVE",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                pendingSync = true,
            )
            if (db.createDebtAtomic(debt, createInitialTransaction = createInitialTransaction)) {
                SyncWorker.enqueueWhenOnline(app)
                _statusMessage.value = if (debt.direction == "LENT") {
                    tr("Logged amount lent to %s", cleanPerson)
                } else {
                    tr("Logged amount borrowed from %s", cleanPerson)
                }
            }
            }
        }
    }

    fun updateDebt(
        debtId: String,
        personName: String,
        direction: String,
        totalAmountMinor: Long,
        accountId: String?,
        dueAtEpochMs: Long?,
        note: String,
        createOpeningTransaction: Boolean = false,
    ) {
        val cleanPerson = MoneyFormatter.toTitleCaseName(personName)
        if (cleanPerson.isBlank() || totalAmountMinor <= 0L) {
            _statusMessage.value = tr("Enter a valid name and positive amount")
            return
        }
        viewModelScope.launch {
            val result = actionGuard.runOnce("updateDebt:$debtId", cooldownMs = 800L) {
                db.updateDebtAtomic(
                    debtId = debtId,
                    personName = cleanPerson,
                    direction = direction,
                    totalAmountMinor = totalAmountMinor,
                    accountId = accountId,
                    dueAtEpochMs = dueAtEpochMs,
                    note = note,
                    createOpeningTransaction = createOpeningTransaction,
                )
            } ?: return@launch
            when (result) {
                LedgerDatabase.DebtUpdateResult.TOTAL_BELOW_REPAID -> {
                    _statusMessage.value = tr("The total cannot be less than what is already repaid")
                }
                LedgerDatabase.DebtUpdateResult.SAVED -> {
                    SyncWorker.enqueueWhenOnline(app)
                    _statusMessage.value = tr("Debt record updated")
                }
                LedgerDatabase.DebtUpdateResult.DIRECTION_LOCKED -> {
                    _statusMessage.value = tr("Part of this debt is repaid, so lent and borrowed cannot be swapped")
                }
                LedgerDatabase.DebtUpdateResult.MISSING -> Unit
            }
        }
    }

    fun recordDebtRepayment(
        debtId: String,
        amountMinor: Long,
        accountId: String?,
        recordTransaction: Boolean,
    ) {
        if (amountMinor <= 0L) {
            _statusMessage.value = tr("Enter a positive repayment amount")
            return
        }
        viewModelScope.launch {
            val outcome = actionGuard.runOnce("repay:$debtId", cooldownMs = 800L) {
                db.repayDebtAtomic(
                    debtId = debtId,
                    amountMinor = amountMinor,
                    accountId = accountId,
                    recordTransaction = recordTransaction,
                )
            } ?: return@launch
            when (outcome.status) {
                LedgerDatabase.RepaymentStatus.RECORDED -> {
                    SyncWorker.enqueueWhenOnline(app)
                    val updated = db.debtDao().getById(debtId)
                    _statusMessage.value = when {
                        outcome.cappedToRemaining -> tr(
                            "Repayment recorded. Only %s was still owed, so that is what was applied",
                            MoneyFormatter.formatMinor(outcome.appliedMinor, updated?.currency ?: _vaultState.value.baseCurrency),
                        )
                        updated?.status == "CLOSED" -> tr("Debt settled and moved to Closed")
                        else -> tr("Repayment recorded")
                    }
                }
                // Nothing was changed: the money did not move, so nothing is claimed.
                LedgerDatabase.RepaymentStatus.NO_ACTIVE_ACCOUNT ->
                    _statusMessage.value = tr("That account was removed. Choose another account to record the repayment")
                else -> _statusMessage.value = tr("Unable to record repayment")
            }
        }
    }

    fun splitBill(
        title: String,
        accountId: String,
        categoryId: String?,
        totalMinor: Long,
        myShareMinor: Long,
        friends: List<FriendShare>,
    ) {
        viewModelScope.launch {
            actionGuard.runOnce("splitBill", cooldownMs = 1_500L) {
                // The all-or-nothing transaction throws to roll back; say so instead of a generic error.
                val saved = try {
                    db.splitBillAtomic(title, accountId, categoryId, totalMinor, myShareMinor, friends)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (saved) {
                    SyncWorker.enqueueWhenOnline(app)
                    _statusMessage.value = tr("Bill split with %s", countOf(friends.size, "friend"))
                } else {
                    _statusMessage.value = tr("The bill could not be split")
                }
            }
        }
    }

    fun saveDebtUpiId(debtId: String, upiId: String) {
        if (!UpiLink.isValidId(upiId)) return
        viewModelScope.launch {
            db.setDebtUpiIdAtomic(debtId, upiId.trim())
            SyncWorker.enqueueWhenOnline(app)
        }
    }

    fun saveMyUpiId(upiId: String) {
        if (!UpiLink.isValidId(upiId)) return
        _vaultState.value = vault.update { it.copy(myUpiId = upiId.trim()) }
    }

    fun deleteDebt(debtId: String) {
        viewModelScope.launch {
            if (!db.softDeleteDebtAtomic(debtId)) return@launch
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Debt deleted")
        }
    }

    // ---- Savings Goals ----

    fun addSavingsGoal(
        name: String,
        targetAmountMinor: Long,
        alreadySavedMinor: Long,
        currency: String,
        targetDateEpochMs: Long?,
        iconKey: String,
        colorHex: String,
        linkedAccountId: String?,
    ) {
        val cleanName = name.trim()
        val cleanCur = currency.trim().uppercase()
        if (cleanName.isBlank() || targetAmountMinor <= 0L || cleanCur.length != 3) {
            _statusMessage.value = tr("Enter a valid goal name and positive target")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val target = abs(targetAmountMinor)
            val saved = abs(alreadySavedMinor)
            val status = if (saved >= target) "REACHED" else "ACTIVE"
            db.savingsGoalDao().upsert(
                SavingsGoalEntity(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    targetAmountMinor = target,
                    savedAmountMinor = saved,
                    currency = cleanCur,
                    targetDateEpochMs = targetDateEpochMs,
                    iconKey = iconKey.ifBlank { "savings" },
                    colorHex = colorHex.ifBlank { "#059669" },
                    linkedAccountId = linkedAccountId,
                    status = status,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                    unlinkedSavedMinor = saved,
                )
            )
            _statusMessage.value = tr("Goal \"%s\" created", cleanName)
        }
    }

    fun updateSavingsGoal(
        goalId: String,
        name: String,
        targetAmountMinor: Long,
        alreadySavedMinor: Long,
        targetDateEpochMs: Long?,
        iconKey: String,
        colorHex: String,
        linkedAccountId: String?,
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank() || targetAmountMinor <= 0L) {
            _statusMessage.value = tr("Enter a valid goal name and target")
            return
        }
        viewModelScope.launch {
            val existing = db.savingsGoalDao().getById(goalId) ?: return@launch
            if (existing.deletedAtEpochMs != null) return@launch
            val now = System.currentTimeMillis()
            val target = abs(targetAmountMinor)
            val saved = abs(alreadySavedMinor)
            val status = when {
                saved >= target -> "REACHED"
                existing.status == "PAUSED" -> "PAUSED"
                else -> "ACTIVE"
            }
            db.updateSavingsGoalAtomic(
                existing.copy(
                    name = cleanName,
                    targetAmountMinor = target,
                    savedAmountMinor = saved,
                    targetDateEpochMs = targetDateEpochMs,
                    iconKey = iconKey.ifBlank { existing.iconKey },
                    colorHex = colorHex.ifBlank { existing.colorHex },
                    linkedAccountId = linkedAccountId,
                    status = status,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            )
            SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = tr("Goal updated")
        }
    }

    fun addGoalFunds(
        goalId: String,
        amountMinor: Long,
        accountId: String?,
        deductFromAccount: Boolean,
    ) {
        if (amountMinor <= 0L) {
            _statusMessage.value = tr("Enter a positive contribution amount")
            return
        }
        viewModelScope.launch {
            val status = db.contributeToGoalAtomic(
                goalId = goalId,
                amountMinor = amountMinor,
                accountId = accountId,
                deductFromAccount = deductFromAccount,
            )
            when (status) {
                LedgerDatabase.GoalContributionStatus.ADDED -> {
                    // A deduction is a ledger record, and ledger records are what sync carries.
                    if (deductFromAccount) SyncWorker.enqueueWhenOnline(app)
                    val updated = db.savingsGoalDao().getById(goalId)
                    val source = if (deductFromAccount) {
                        (accountId ?: updated?.linkedAccountId)?.let { db.accountDao().getById(it) }
                    } else {
                        null
                    }
                    // Nothing stops a contribution that takes a bank account below zero, so say it happened (audit G2).
                    val overdrawn = source != null && !AccountTypeCatalog.isLiability(source.accountType) && source.balanceMinor < 0L
                    _statusMessage.value = when {
                        overdrawn -> tr("Contribution added. %s is now below zero", source!!.name)
                        updated?.status == "REACHED" && updated.savedAmountMinor > updated.targetAmountMinor ->
                            tr("Goal reached! You have saved more than the target")
                        updated?.status == "REACHED" -> tr("Goal reached!")
                        else -> tr("Contribution added to goal")
                    }
                }
                // Nothing was changed: no money moved, so nothing is claimed.
                LedgerDatabase.GoalContributionStatus.NO_ACTIVE_ACCOUNT ->
                    _statusMessage.value = tr("That account was removed. Choose another account to take the contribution from")
                else -> Unit
            }
        }
    }

    fun setGoalPaused(goalId: String, paused: Boolean) {
        viewModelScope.launch {
            // Decided on the goal as it is now, so a contribution landing meanwhile is not undone.
            val saved = db.updateSavingsGoalFieldsAtomic(goalId) { existing ->
                existing.copy(
                    status = when {
                        existing.savedAmountMinor >= existing.targetAmountMinor -> "REACHED"
                        paused -> "PAUSED"
                        else -> "ACTIVE"
                    }
                )
            } ?: return@launch
            _statusMessage.value = if (saved.status == "PAUSED") tr("Goal paused") else tr("Goal resumed")
        }
    }

    fun deleteSavingsGoal(goalId: String) {
        viewModelScope.launch {
            val released = db.softDeleteSavingsGoalAtomic(goalId) ?: return@launch
            if (released > 0) SyncWorker.enqueueWhenOnline(app)
            _statusMessage.value = if (released > 0) {
                tr("Goal deleted. Its %s contributions are now ordinary expenses", released)
            } else {
                tr("Goal deleted")
            }
        }
    }

    // ---- Shopping Lists ----

    fun createShoppingList(
        title: String,
        defaultCategoryId: String?,
        onCreated: (String) -> Unit = {},
    ) {
        val cleanTitle = title.trim().take(ShoppingUnitCatalog.MAX_NAME_LENGTH)
        if (cleanTitle.isBlank()) {
            _statusMessage.value = tr("Enter a checklist name")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            db.shoppingListDao().upsert(
                ShoppingListEntity(
                    id = id,
                    title = cleanTitle,
                    defaultCategoryId = defaultCategoryId,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    pendingSync = true,
                )
            )
            _statusMessage.value = tr("Checklist \"%s\" created", cleanTitle)
            onCreated(id)
        }
    }

    fun deleteShoppingList(listId: String) {
        viewModelScope.launch {
            if (!db.deleteShoppingListAtomic(listId)) return@launch
            // Forget any widget that was pinned to this list so it falls back instead of pointing at nothing.
            _vaultState.value = vault.update { state ->
                state.copy(widgetListSelections = state.widgetListSelections.filterValues { it != listId })
            }
            _statusMessage.value = tr("Checklist deleted")
        }
    }

    fun addShoppingItem(
        listId: String,
        name: String,
        estimatedPriceMinor: Long = 0L,
        quantityValue: Double? = null,
        quantityUnit: String = "",
        quantityLabel: String = "",
        onAdded: (Boolean) -> Unit = {},
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _statusMessage.value = tr("Enter an item name")
            onAdded(false)
            return
        }
        viewModelScope.launch {
            val created = db.addShoppingItemAtomic(
                listId = listId,
                name = cleanName,
                quantityValue = quantityValue,
                quantityUnit = quantityUnit,
                estimatedPriceMinor = estimatedPriceMinor,
                legacyQuantityLabel = quantityLabel,
            )
            if (created != null) {
                onAdded(true)
            } else {
                _statusMessage.value = tr("Could not add item to checklist")
                onAdded(false)
            }
        }
    }

    fun updateShoppingItem(
        itemId: String,
        name: String,
        quantityValue: Double?,
        quantityUnit: String,
        estimatedPriceMinor: Long,
        onUpdated: (Boolean) -> Unit = {},
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _statusMessage.value = tr("Enter an item name")
            onUpdated(false)
            return
        }
        viewModelScope.launch {
            val updated = db.updateShoppingItemAtomic(
                itemId = itemId,
                name = cleanName,
                quantityValue = quantityValue,
                quantityUnit = quantityUnit,
                estimatedPriceMinor = estimatedPriceMinor,
            )
            if (updated != null) {
                _statusMessage.value = tr("Updated \"%s\"", updated.name)
                onUpdated(true)
            } else {
                _statusMessage.value = tr("Could not update item")
                onUpdated(false)
            }
        }
    }

    fun toggleShoppingItem(itemId: String) {
        viewModelScope.launch {
            db.toggleShoppingItemCheckedAtomic(itemId)
        }
    }

    fun deleteShoppingItem(itemId: String) {
        viewModelScope.launch {
            db.deleteShoppingItemAtomic(itemId)
        }
    }

    fun clearCompletedShoppingItems(listId: String) {
        viewModelScope.launch {
            val removed = db.clearCompletedShoppingItemsAtomic(listId)
            if (removed > 0) {
                _statusMessage.value = tr("Cleared %s", countOf(removed, "completed item"))
            }
        }
    }

    fun clearAllShoppingItems(listId: String) {
        viewModelScope.launch {
            val removed = db.clearAllShoppingItemsAtomic(listId)
            if (removed > 0) {
                _statusMessage.value = tr("Checklist cleared")
            }
        }
    }

    fun convertCheckedShoppingToExpense(
        listId: String,
        itemIds: List<String>,
        accountId: String,
        categoryId: String?,
        totalMinor: Long,
        currency: String,
        merchantTitle: String,
        removeConvertedItems: Boolean = false,
        allowDuplicate: Boolean = false,
        onDuplicateBlocked: () -> Unit = {},
        onSuccess: () -> Unit = {},
    ) {
        if (totalMinor <= 0L || itemIds.isEmpty()) {
            _statusMessage.value = tr("Enter a valid positive total to log as expense")
            return
        }
        viewModelScope.launch {
            val outcome = db.convertShoppingItemsToExpenseAtomic(
                listId = listId,
                itemIds = itemIds,
                accountId = accountId,
                categoryId = categoryId,
                totalMinor = totalMinor,
                currency = currency,
                merchantTitle = merchantTitle,
                removeConvertedItems = removeConvertedItems,
                allowDuplicate = allowDuplicate,
            )
            when (outcome.status) {
                LedgerDatabase.ConvertShoppingOutcomeStatus.SUCCESS -> {
                    SyncWorker.enqueueWhenOnline(app)
                    val formatted = MoneyFormatter.formatMinor(totalMinor, currency, masked = _vaultState.value.hideBalances)
                    _statusMessage.value = tr("Logged %s expense from checklist", formatted)
                    onSuccess()
                }
                LedgerDatabase.ConvertShoppingOutcomeStatus.DUPLICATE_ALREADY_CONVERTED -> {
                    _statusMessage.value = tr("Already logged as an expense (no duplicate created)")
                    onDuplicateBlocked()
                }
                LedgerDatabase.ConvertShoppingOutcomeStatus.MISSING_ACCOUNT -> {
                    _statusMessage.value = tr("Select an active account first")
                }
                LedgerDatabase.ConvertShoppingOutcomeStatus.INVALID_INPUT,
                LedgerDatabase.ConvertShoppingOutcomeStatus.NO_MATCHING_ITEMS -> {
                    _statusMessage.value = tr("Select at least one valid item to convert")
                }
            }
        }
    }

    fun capturePaymentAlertText(rawText: String, originNote: String = "") {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) {
            _statusMessage.value = tr("Paste a payment SMS or alert containing amount and merchant")
            return
        }
        viewModelScope.launch {
            val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val title = lines.firstOrNull().orEmpty()
            val body = lines.drop(1).joinToString(" ").ifBlank { cleaned }
            val outcome = PayAndTrackCapture.capturePaymentDetailed(
                context = app,
                title = title,
                text = body,
                manualEntry = true,
                noteText = originNote,
            )
            _statusMessage.value = when {
                outcome.captured -> {
                    val formatted = MoneyFormatter.formatMinor(outcome.amountMinor, outcome.currency)
                    val target = outcome.merchant ?: tr("Pending Review")
                    tr("Detected %s (%s) — review on Home", formatted, target)
                }
                outcome.action == LedgerDatabase.DetectedCaptureAction.IGNORED_DUPLICATE ->
                    tr("Duplicate payment alert skipped")
                outcome.action == LedgerDatabase.DetectedCaptureAction.CANCELLED_BY_FAILURE ->
                    tr("Failed payment alert: the waiting payment was removed")
                outcome.action == LedgerDatabase.DetectedCaptureAction.IGNORED_FAILED_PAYMENT ->
                    tr("Failed/declined alert ignored")
                else ->
                    tr("Could not extract a completed payment amount")
            }
        }
    }

    // ---- Automatic backup ----

    /** A password is needed to open a backup; [wrong] after a failed try. */
    data class PassphrasePrompt(val wrong: Boolean = false)

    /** The folder just chosen already holds a backup, so the user decides which data wins. */
    data class FolderChoice(val folder: String, val passphrase: String, val found: String)

    private val _passphrasePrompt = MutableStateFlow<PassphrasePrompt?>(null)
    val passphrasePrompt: StateFlow<PassphrasePrompt?> = _passphrasePrompt.asStateFlow()
    private var lockedBackup: ByteArray? = null
    private var afterUnlock: (suspend (ByteArray) -> Unit)? = null

    private val _folderChoice = MutableStateFlow<FolderChoice?>(null)
    val folderChoice: StateFlow<FolderChoice?> = _folderChoice.asStateFlow()
    private var foundInFolder: ByteArray? = null

    /** Runs once the restore that is waiting for confirmation has finished. */
    private var afterRestore: (suspend () -> Unit)? = null

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    /** Called with a folder from Android's chooser. Nothing is written until any old backup is dealt with. */
    fun chooseBackupFolder(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                if (!TreeBackupFolder.keepAccess(app, uri)) {
                    _statusMessage.value = tr("Android did not grant access to that folder")
                    return@launch
                }
                val folder = TreeBackupFolder(app, uri)
                val (reachable, found) = withContext(Dispatchers.IO) {
                    (folder.names() != null) to AutoBackup.find(folder, listOf(passphrase))
                }
                if (!reachable) {
                    _statusMessage.value = tr("That folder cannot be opened. Choose another one.")
                    return@launch
                }
                if (found == null) {
                    startBackups(uri.toString(), passphrase)
                } else {
                    foundInFolder = found.bytes
                    val readable = if (found.encrypted) null else repo.readBackup(found.bytes)
                    val summary = if (readable != null) {
                        tr(
                            "It has %d records across %d accounts, saved %s.",
                            readable.transactions.size, readable.accounts.size, readable.exportedAt.take(10),
                        )
                    } else {
                        tr("It is protected with a password.")
                    }
                    _folderChoice.value = FolderChoice(uri.toString(), passphrase, summary)
                }
            } finally {
                _backupBusy.value = false
            }
        }
    }

    /** Keeps what is on this phone; the folder's older backup stays beside the new one. */
    fun keepPhoneData() {
        val choice = _folderChoice.value ?: return
        _folderChoice.value = null
        val older = foundInFolder
        foundInFolder = null
        viewModelScope.launch {
            // The folder's own backup is set aside where the rotation never replaces it (the three newest
            // are kept), so it really does stay beside the new ones.
            if (older != null) {
                withContext(Dispatchers.IO) {
                    AutoBackup.preserve(
                        TreeBackupFolder(app, Uri.parse(choice.folder)), FoundBackup("", older), System.currentTimeMillis(),
                    )
                }
            }
            startBackups(choice.folder, choice.passphrase)
        }
    }

    fun restoreFromChosenFolder() {
        val choice = _folderChoice.value ?: return
        val bytes = foundInFolder ?: return
        _folderChoice.value = null
        foundInFolder = null
        openBackup(bytes, listOf(choice.passphrase)) { plain ->
            restorePlain(plain) { startBackups(choice.folder, choice.passphrase) }
        }
    }

    fun cancelFolderChoice() {
        val choice = _folderChoice.value ?: return
        _folderChoice.value = null
        foundInFolder = null
        if (choice.folder != _vaultState.value.autoBackupFolder) TreeBackupFolder.releaseAccess(app, choice.folder)
    }

    private suspend fun startBackups(folder: String, passphrase: String) {
        val previous = _vaultState.value.autoBackupFolder
        if (previous.isNotBlank() && previous != folder) TreeBackupFolder.releaseAccess(app, previous)
        _vaultState.value = BackupRunner.exclusive {
            vault.update {
                it.copy(
                    autoBackupFolder = folder, autoBackupPassphrase = passphrase, autoBackupAtEpochMs = 0L,
                    autoBackupDigest = "", autoBackupError = "",
                )
            }
        }
        BackupWorker.scheduleDaily(app)
        runBackup()
    }

    fun backupNow() {
        viewModelScope.launch { runBackup() }
    }

    private suspend fun runBackup() {
        _backupBusy.value = true
        try {
            val result = withContext(Dispatchers.IO) {
                // Unchanged data is not rewritten, so pressing again cannot push the earlier copy out.
                BackupRunner.run(db, repo, vault, { TreeBackupFolder(app, Uri.parse(it)) })
            }
            _vaultState.value = vault.read()
            _statusMessage.value = when (result) {
                // Says whether the files are protected, so a password that went missing cannot go unnoticed.
                is BackupResult.Written ->
                    if (_vaultState.value.autoBackupPassphrase.isEmpty()) {
                        tr("Backup saved. The files are not password protected.")
                    } else {
                        tr("Backup saved and password protected.")
                    }
                is BackupResult.Failed -> result.reason
                BackupResult.NothingToSave -> tr("Backup is on. It starts once you add your own data.")
                BackupResult.Unchanged -> tr("Backup is up to date")
                null -> return
            }
        } finally {
            _backupBusy.value = false
        }
    }

    /** An empty password stores readable files. */
    fun setBackupPassphrase(passphrase: String) {
        val folderUri = _vaultState.value.autoBackupFolder
        if (folderUri.isBlank()) return
        viewModelScope.launch {
            _backupBusy.value = true
            val failed = try {
                withContext(Dispatchers.IO) {
                    // A backup in flight finishes first; the files already in the folder are re-saved under the
                    // new password, so the old one stops opening old history.
                    BackupRunner.exclusive {
                        val old = vault.read().autoBackupPassphrase
                        vault.update { it.copy(autoBackupPassphrase = passphrase, autoBackupDigest = "") }
                        if (old != passphrase) {
                            AutoBackup.rekey(TreeBackupFolder(app, Uri.parse(folderUri)), old, passphrase)
                        } else {
                            0
                        }
                    }
                }
            } finally {
                _backupBusy.value = false
            }
            _vaultState.value = vault.read()
            runBackup()
            if (failed > 0) {
                _statusMessage.value = tr("Some older copies could not be re-saved under the new password and still need the old one.")
            }
        }
    }

    fun turnOffBackup() {
        TreeBackupFolder.releaseAccess(app, _vaultState.value.autoBackupFolder)
        _vaultState.value = vault.update {
            it.copy(
                autoBackupFolder = "", autoBackupPassphrase = "", autoBackupAtEpochMs = 0L,
                autoBackupDigest = "", autoBackupError = "",
            )
        }
        _statusMessage.value = tr("Automatic backup is off. Files already saved are still in the folder.")
    }

    fun restoreFromBackupFolder() {
        val folder = _vaultState.value.autoBackupFolder
        if (folder.isBlank()) return
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                AutoBackup.find(TreeBackupFolder(app, Uri.parse(folder)), listOf(_vaultState.value.autoBackupPassphrase))
            }
            if (found == null) {
                _statusMessage.value = tr("No backup was found in the folder")
                return@launch
            }
            openBackup(found.bytes, listOf(_vaultState.value.autoBackupPassphrase)) { restorePlain(it, null) }
        }
    }

    /** Hands [then] the readable bytes, asking for the password only if the known ones do not open it. */
    private fun openBackup(bytes: ByteArray, known: List<String>, then: suspend (ByteArray) -> Unit) {
        viewModelScope.launch {
            if (!BackupCrypto.isEncrypted(bytes)) {
                then(bytes)
                return@launch
            }
            val plain = withContext(Dispatchers.Default) {
                known.filter { it.isNotEmpty() }.firstNotNullOfOrNull { BackupCrypto.decrypt(bytes, it) }
            }
            if (plain != null) {
                then(plain)
            } else {
                lockedBackup = bytes
                afterUnlock = then
                _passphrasePrompt.value = PassphrasePrompt()
            }
        }
    }

    fun submitPassphrase(passphrase: String) {
        val bytes = lockedBackup ?: return
        viewModelScope.launch {
            val plain = withContext(Dispatchers.Default) { BackupCrypto.decrypt(bytes, passphrase) }
            if (plain == null) {
                _passphrasePrompt.value = PassphrasePrompt(wrong = true)
                return@launch
            }
            val then = afterUnlock
            cancelPassphrase()
            then?.invoke(plain)
        }
    }

    fun cancelPassphrase() {
        lockedBackup = null
        afterUnlock = null
        _passphrasePrompt.value = null
    }

    private suspend fun restorePlain(bytes: ByteArray, done: (suspend () -> Unit)?) {
        try {
            val outcome = withContext(Dispatchers.IO) {
                repo.importExternalDataOffline(rawBytes = bytes, defaultCurrency = _vaultState.value.baseCurrency)
            }
            if (outcome.needsReplaceConfirmation) {
                pendingRestore = bytes
                afterRestore = done
                _restorePrompt.value = outcome.message
                return
            }
            _vaultState.value = vault.read()
            _statusMessage.value = outcome.message
            runCatching { SyncWorker.enqueueWhenOnline(app) }
            done?.invoke()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            _statusMessage.value = tr("Restore failed: %s", t.message ?: "")
        }
    }

    // ---- Bank statement PDF ----

    /** A statement being read: waiting for a password, being read, or ready to preview. */
    data class StatementImport(
        val password: PdfTextResult.NeedsPassword? = null,
        val parsed: ParsedStatement? = null,
        val saving: Boolean = false,
    )

    private val _statementImport = MutableStateFlow<StatementImport?>(null)
    val statementImport: StateFlow<StatementImport?> = _statementImport.asStateFlow()

    /** Held in memory only while the preview is open. */
    private var statementBytes: ByteArray? = null
    private var statementJob: Job? = null

    private fun readStatement(password: String) {
        val bytes = statementBytes ?: return
        _statementImport.value = StatementImport()
        statementJob?.cancel()
        statementJob = viewModelScope.launch {
            val (result, parsed) = withContext(Dispatchers.Default) {
                val result = PdfText.read(app, bytes, password, cancelled = { !isActive })
                result to (result as? PdfTextResult.Text)?.let { StatementParser.parse(it.text) }
            }
            when (result) {
                is PdfTextResult.NeedsPassword -> _statementImport.value = StatementImport(password = result)
                is PdfTextResult.Failed -> {
                    cancelStatement()
                    _statusMessage.value = when (result.reason) {
                        PdfTextResult.Reason.TOO_LONG -> tr("That PDF is too large. Download a shorter period.")
                        PdfTextResult.Reason.NO_TEXT ->
                            tr("That PDF is a picture of a page. Download the statement from your bank instead of a scan.")
                        PdfTextResult.Reason.DAMAGED -> tr("That PDF could not be opened")
                    }
                }
                is PdfTextResult.Text -> {
                    if (parsed == null || parsed.rows.isEmpty()) {
                        cancelStatement()
                        _statusMessage.value = tr("No transactions were recognised in that PDF. Try your bank's CSV export.")
                    } else {
                        _statementImport.value = StatementImport(parsed = parsed)
                    }
                }
            }
        }
    }

    fun unlockStatement(password: String) = readStatement(password)

    fun cancelStatement() {
        statementJob?.cancel()
        statementBytes = null
        _statementImport.value = null
    }

    fun importStatement(accountId: String, rows: List<StatementRow>, balance: StatementBalance, closingMinor: Long?) {
        val state = _statementImport.value ?: return
        if (state.saving) return
        _statementImport.value = state.copy(saving = true)
        viewModelScope.launch {
            try {
                val added = withContext(Dispatchers.IO) {
                    val account = db.accountDao().getById(accountId) ?: return@withContext 0
                    val categories = db.categoryDao().getAllActive()
                    val suggester = CategorySuggester(
                        db.transactionDao().getAllActive(), categories, db.magicRuleDao().getAllActive(),
                    )
                    val now = System.currentTimeMillis()
                    val entries = rows.map { row ->
                        val type = if (row.amountMinor > 0L) "INCOME" else "EXPENSE"
                        val suggestion = suggester.suggest(row.payee, type)
                        val general = categories.firstOrNull {
                            it.name.equals("General", ignoreCase = true) && (it.kind == "INCOME") == (type == "INCOME")
                        } ?: categories.firstOrNull { (it.kind == "INCOME") == (type == "INCOME") }
                        val categoryId = suggestion?.categoryId ?: general?.id
                        TransactionEntity(
                            id = UUID.randomUUID().toString(),
                            accountId = account.id,
                            categoryId = categoryId,
                            categoryIdsCsv = categoryId.orEmpty(),
                            txType = type,
                            amountMinor = row.amountMinor,
                            currency = account.currency,
                            merchant = row.payee,
                            note = row.description,
                            sourceTag = "IMPORT",
                            autoRuleApplied = suggestion?.source == SuggestionSource.RULE,
                            // Midday keeps the date the same in neighbouring time zones.
                            occurredAtEpochMs = row.date.atTime(12, 0).atZone(ZoneId.systemDefault())
                                .toInstant().toEpochMilli(),
                            createdAtEpochMs = now,
                            updatedAtEpochMs = now,
                            pendingSync = true,
                        )
                    }
                    db.importStatementAtomic(account.id, entries, balance, closingMinor, now)
                }
                cancelStatement()
                _statusMessage.value = if (added > 0) {
                    SyncWorker.enqueueWhenOnline(app)
                    tr("Imported %d entries. Check their categories in Records.", added)
                } else {
                    tr("Nothing was imported")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _statementImport.value = state.copy(saving = false)
                _statusMessage.value = tr("Import failed: %s", t.message ?: "")
            }
        }
    }

    /** Sets up a new phone from a backup file instead of starting empty. */
    fun restoreAtStart(uri: Uri) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) { readLimited(uri) }
            if (bytes == null) {
                _statusMessage.value = tr("That file could not be read")
                return@launch
            }
            openBackup(bytes, emptyList()) { plain ->
                val backup = repo.readBackup(plain)
                if (backup == null) {
                    _statusMessage.value = tr("That file is not a LedgerFlow backup")
                    return@openBackup
                }
                val currency = backup.baseCurrency.ifBlank { "INR" }
                _vaultState.value = vault.update { it.copy(baseCurrency = currency) }
                // Nothing of the user's is on this phone yet, so there is nothing to ask about.
                val outcome = try {
                    withContext(Dispatchers.IO) {
                        repo.importExternalDataOffline(
                            rawBytes = plain, defaultCurrency = currency, replaceExisting = true,
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    // Setup stays open, so the user can pick another file or start fresh.
                    _statusMessage.value = tr("Restore failed: %s", t.message ?: tr("Unsupported file"))
                    return@openBackup
                }
                _vaultState.value = vault.update {
                    it.copy(onboardingCompleted = true, userName = backup.userName)
                }
                _statusMessage.value = outcome.message
                com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
            }
        }
    }

    private fun readLimited(uri: Uri): ByteArray? = runCatching {
        app.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > MAX_IMPORT_BYTES) return null
            }
            out.toByteArray()
        }
    }.getOrNull()

    private var pendingRestore: ByteArray? = null
    private val _restorePrompt = MutableStateFlow<String?>(null)

    /** Set while a picked backup waits for the user to agree to replace this device's data. */
    val restorePrompt: StateFlow<String?> = _restorePrompt.asStateFlow()

    fun confirmRestore() {
        val rawBytes = pendingRestore ?: return
        cancelRestore()
        if (_importInProgress.value) return
        _importInProgress.value = true
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    repo.importExternalDataOffline(
                        rawBytes = rawBytes,
                        defaultCurrency = _vaultState.value.baseCurrency,
                        replaceExisting = true,
                    )
                }
                runCatching { SyncWorker.enqueueWhenOnline(app) }
                _vaultState.value = vault.read()
                com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
                _statusMessage.value = outcome.message
                val done = afterRestore
                afterRestore = null
                done?.invoke()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _statusMessage.value = tr("Restore failed: %s", t.message ?: tr("Unsupported file"))
            } finally {
                _importInProgress.value = false
            }
        }
    }

    fun cancelRestore() {
        afterRestore = null
        pendingRestore = null
        _restorePrompt.value = null
    }

    // ---- Transaction file import: preview first, undo afterwards ----

    /** A transaction file waiting for the user to look at what it would do. */
    data class ImportPrompt(val preview: ImportPreview, val flipped: Boolean, val accountId: String)

    /** The last file import, so it can be taken back for a while. */
    data class LastImport(val ids: List<String>, val createdAccountIds: List<String>, val atEpochMs: Long)

    private val _importPrompt = MutableStateFlow<ImportPrompt?>(null)
    val importPrompt: StateFlow<ImportPrompt?> = _importPrompt.asStateFlow()
    private var pendingImportBytes: ByteArray? = null

    private val undoStore = app.getSharedPreferences("import_undo", android.content.Context.MODE_PRIVATE)
    private val _lastImport = MutableStateFlow(loadLastImport())
    val lastImport: StateFlow<LastImport?> = _lastImport.asStateFlow()

    private fun loadLastImport(): LastImport? {
        val at = undoStore.getLong("at", 0L)
        val ids = undoStore.getString("ids", "").orEmpty().split(',').filter { it.isNotBlank() }
        if (ids.isEmpty() || System.currentTimeMillis() - at !in 0 until UNDO_IMPORT_MS) return null
        val accounts = undoStore.getString("accounts", "").orEmpty().split(',').filter { it.isNotBlank() }
        return LastImport(ids, accounts, at)
    }

    private fun rememberLastImport(value: LastImport?) {
        _lastImport.value = value
        undoStore.edit().apply {
            if (value == null) clear() else {
                putLong("at", value.atEpochMs)
                putString("ids", value.ids.joinToString(","))
                putString("accounts", value.createdAccountIds.joinToString(","))
            }
        }.apply()
    }

    /** Re-reads the waiting file with the user's choices (which account, which direction). */
    private fun refreshImportPrompt(flipped: Boolean, accountId: String?) {
        val bytes = pendingImportBytes ?: return
        viewModelScope.launch {
            val preview = withContext(Dispatchers.IO) {
                repo.previewExternalImport(bytes, accountId, _vaultState.value.baseCurrency, flipped)
            } ?: return@launch
            _importPrompt.value = ImportPrompt(preview, flipped, preview.accountId)
        }
    }

    fun setImportFlipped(flipped: Boolean) {
        val prompt = _importPrompt.value ?: return
        refreshImportPrompt(flipped, prompt.accountId)
    }

    fun setImportAccount(accountId: String) {
        val prompt = _importPrompt.value ?: return
        refreshImportPrompt(prompt.flipped, accountId)
    }

    fun cancelImportPrompt() {
        pendingImportBytes = null
        _importPrompt.value = null
    }

    fun confirmImportPrompt() {
        val prompt = _importPrompt.value ?: return
        val bytes = pendingImportBytes ?: return
        cancelImportPrompt()
        if (_importInProgress.value) return
        _importInProgress.value = true
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    repo.importExternalDataOffline(
                        rawBytes = bytes,
                        preferredAccountId = prompt.accountId.takeIf { it.isNotBlank() },
                        defaultCurrency = _vaultState.value.baseCurrency,
                        flipDirection = prompt.flipped,
                    )
                }
                if (outcome.importedIds.isNotEmpty()) {
                    rememberLastImport(LastImport(outcome.importedIds, outcome.createdAccountIds, System.currentTimeMillis()))
                    runCatching { SyncWorker.enqueueWhenOnline(app) }
                }
                com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
                _statusMessage.value = outcome.message
            } finally {
                _importInProgress.value = false
            }
        }
    }

    /** Takes the last file import back: its records go, balances follow, and accounts it created are removed. */
    fun undoLastImport() {
        val last = _lastImport.value ?: return
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { repo.undoImport(last.ids, last.createdAccountIds) }
            rememberLastImport(null)
            runCatching { SyncWorker.enqueueWhenOnline(app) }
            com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
            _statusMessage.value = tr("Import undone: %d records removed and balances restored", removed)
        }
    }

    fun importCsvUri(uri: Uri) {
        if (_importInProgress.value) return
        _importInProgress.value = true
        viewModelScope.launch {
            try {
                val baseCur = _vaultState.value.baseCurrency
                val preferredAccId = accounts.value.firstOrNull()?.id
                val outcomeMsg = withContext(Dispatchers.IO) {
                    var readError: String? = null
                    var exceededLimit = false
                    val rawBytes = try {
                        val stream = app.contentResolver.openInputStream(uri)
                        if (stream == null) {
                            readError = tr("Unable to open selected file.")
                            null
                        } else {
                            stream.use { input ->
                                val maxBytes = MAX_IMPORT_BYTES
                                val buf = ByteArray(8192)
                                val out = java.io.ByteArrayOutputStream()
                                var total = 0
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    total += n
                                    if (total > maxBytes) {
                                        exceededLimit = true
                                        return@use null
                                    }
                                    out.write(buf, 0, n)
                                }
                                out.toByteArray()
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        readError = tr("Unable to read selected file (%s)", t.message ?: "access error")
                        null
                    }

                    if (exceededLimit) {
                        return@withContext tr("Selected file exceeds 40 MB import limit.")
                    }
                    if (rawBytes == null) {
                        return@withContext readError ?: tr("Unable to read selected file.")
                    }
                    if (PdfText.isPdf(rawBytes)) {
                        withContext(Dispatchers.Main) {
                            statementBytes = rawBytes
                            readStatement("")
                        }
                        return@withContext ""
                    }
                    if (BackupCrypto.isEncrypted(rawBytes)) {
                        openBackup(rawBytes, listOf(_vaultState.value.autoBackupPassphrase)) { restorePlain(it, null) }
                        return@withContext ""
                    }

                    // A plain transaction file is shown first: what it would add, to which account, and which way
                    // round, because nothing in such a file says whether positive numbers are spending.
                    val preview = repo.previewExternalImport(rawBytes, preferredAccId, baseCur)
                    if (preview != null) {
                        if (preview.error != null) return@withContext preview.error
                        pendingImportBytes = rawBytes
                        _importPrompt.value = ImportPrompt(preview, flipped = false, accountId = preview.accountId)
                        return@withContext ""
                    }
                    val outcome = repo.importExternalDataOffline(
                        rawBytes = rawBytes,
                        preferredAccountId = preferredAccId,
                        defaultCurrency = baseCur,
                    )
                    if (outcome.importedTransactions > 0 || outcome.importedAccounts > 0 || outcome.importedOtherItems > 0) {
                        runCatching { SyncWorker.enqueueWhenOnline(app) }
                    }
                    if (outcome.needsReplaceConfirmation) {
                        pendingRestore = rawBytes
                        _restorePrompt.value = outcome.message
                        return@withContext ""
                    }
                    outcome.message
                }
                if (outcomeMsg.isNotBlank()) _statusMessage.value = outcomeMsg
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _statusMessage.value = tr("Import failed: %s", t.message ?: tr("Unsupported file"))
            } finally {
                _importInProgress.value = false
            }
        }
    }

    fun exportAndShare(asCsv: Boolean, onUriReady: (Intent) -> Unit) {
        viewModelScope.launch {
            try {
                val intent = withContext(Dispatchers.IO) {
                    val exportDir = ExportCache.also { it.purge(app) }.directory(app)
                    // With a backup password set, the full backup leaves the app protected by it too.
                    val passphrase = vault.read().autoBackupPassphrase
                    val protectedBackup = !asCsv && passphrase.isNotEmpty()
                    val file = File(
                        exportDir,
                        when {
                            asCsv -> "ledgerflow_export.csv"
                            protectedBackup -> "ledgerflow_vault_backup.lfb"
                            else -> "ledgerflow_vault_backup.json"
                        },
                    )
                    if (asCsv) {
                        // A byte order mark makes Excel read names and merchants as UTF-8.
                        file.writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + repo.exportLedgerCsv().toByteArray(Charsets.UTF_8))
                    } else if (protectedBackup) {
                        file.writeBytes(BackupCrypto.encrypt(repo.exportVaultJson().toByteArray(Charsets.UTF_8), passphrase))
                    } else {
                        file.writeText(repo.exportVaultJson())
                    }
                    val uri: Uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                    Intent(Intent.ACTION_SEND).apply {
                        type = if (asCsv) "text/csv" else if (protectedBackup) "application/octet-stream" else "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                onUriReady(Intent.createChooser(intent, if (asCsv) tr("Export Ledger CSV") else tr("Export Vault Backup")))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _statusMessage.value = tr("Export failed: %s", t.message ?: tr("Unable to write file"))
            }
        }
    }

    fun resetAllData() {
        clearSelectedData(
            sections = ClearDataSection.entries.toSet(),
            zeroKeptAccountBalances = true,
        )
    }

    /**
     * When this vault is linked to a cloud account, cleared rows are removed there too. A full reset
     * may instead keep the cloud copy ([deleteFromCloud] = false), which signs the device out.
     */
    fun clearSelectedData(
        sections: Set<ClearDataSection>,
        zeroKeptAccountBalances: Boolean = false,
        deleteFromCloud: Boolean = true,
    ) {
        if (sections.isEmpty()) return
        viewModelScope.launch {
            val state = vault.read()
            val baseCur = state.baseCurrency
            val linked = !state.userId.isNullOrBlank() || !state.lastCloudUserId.isNullOrBlank()
            val everything = ClearDataSection.withRequired(sections).containsAll(ClearDataSection.entries)
            // A partial delete keeps a safety copy first (protected by the backup password when there is one);
            // it can be shared from Settings. A full reset is meant to leave nothing behind, so it keeps none.
            if (!everything && db.hasUserData()) {
                val saved = runCatching { repo.saveDeviceBackup("before-clear") }
                if (saved.isFailure) {
                    _statusMessage.value = tr("A safety copy could not be saved, so nothing was deleted.")
                    return@launch
                }
            }
            // After a full reset, new entries must not quietly overwrite the backup of the old ones.
            if (everything && state.autoBackupFolder.isNotBlank()) turnOffBackup()
            val reachCloud = linked && (deleteFromCloud || !everything)
            // Waits for a sync already in flight and keeps a new one out while rows are wiped, so a background
            // pull cannot bring rows back (or a push carry half a wipe) between the wipe and its tombstones.
            val result = repo.withSyncPaused {
                db.clearSelectedDataAtomic(
                    sections = sections,
                    zeroKeptAccountBalances = zeroKeptAccountBalances,
                    defaultCurrency = baseCur,
                    keepDeletionMarkers = reachCloud,
                )
            }
            val cloudOutcome = if (reachCloud) repo.syncNow() else null
            if (result.fullReset) {
                // No plaintext copy of the deleted ledger may stay on the phone: saved safety copies and any
                // export still waiting in the share cache.
                repo.deleteDeviceBackups()
                withContext(Dispatchers.IO) { ExportCache.purgeAll(app) }
                rememberLastImport(null)
                val cloudDone = !reachCloud || cloudOutcome is SyncOutcome.Success
                // Stay signed in while deletions are still waiting to upload, or they would be lost.
                if (cloudDone) _vaultState.value = vault.resetSyncAndCloudState() else _vaultState.value = vault.read()
                _vaultState.value = vault.update { it.copy(widgetListSelections = emptyMap()) }
                _searchQuery.value = ""
                _recordsFilter.value = "ALL"
                _statusMessage.value = when {
                    !cloudDone -> tr("Deleted on this device. The cloud copy will be deleted at the next sync.")
                    linked && !deleteFromCloud -> tr("Deleted on this device and signed out. Your cloud copy was kept.")
                    else -> tr("Deleted all data — started fresh (%s)", MoneyFormatter.formatMinor(0L, baseCur))
                }
            } else {
                if (ClearDataSection.SHOPPING_LISTS in sections) {
                    _vaultState.value = vault.update { it.copy(widgetListSelections = emptyMap()) }
                }
                if (ClearDataSection.CONFIRMED_TRANSACTIONS in sections || ClearDataSection.PENDING_REVIEW_PAYMENTS in sections) {
                    _searchQuery.value = ""
                    if (ClearDataSection.CONFIRMED_TRANSACTIONS in sections && ClearDataSection.PENDING_REVIEW_PAYMENTS in sections) {
                        _recordsFilter.value = "ALL"
                    }
                }
                _statusMessage.value = if (sections.size == 1) {
                    tr("Cleared %s", tr(sections.first().title))
                } else {
                    tr("Cleared %s data sections", sections.size)
                }
            }
            com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(app)
        }
    }

    fun syncNow() {
        if (_syncInProgress.value) return
        viewModelScope.launch {
            _syncInProgress.value = true
            when (val outcome = repo.syncNow()) {
                is SyncOutcome.Success -> {
                    _vaultState.value = vault.read()
                    _statusMessage.value = tr("Synced (%s up, %s down)", outcome.pushedCount, outcome.pulledCount)
                }
                is SyncOutcome.LocalOnly -> {
                    _vaultState.value = vault.read()
                    _statusMessage.value = outcome.reason
                }
                is SyncOutcome.Error -> {
                    _statusMessage.value = outcome.message
                }
                SyncOutcome.AccountSwitchRequired -> _accountSwitchPrompt.value = true
            }
            _syncInProgress.value = false
        }
    }

    /** The user agreed to replace this device's data with the newly signed-in account's. */
    fun confirmAccountSwitch() {
        _accountSwitchPrompt.value = false
        viewModelScope.launch {
            _syncInProgress.value = true
            _statusMessage.value = when (val outcome = repo.syncNow(confirmAccountSwitch = true)) {
                is SyncOutcome.Success -> tr("Switched account. A copy of the previous data was saved on this device.")
                is SyncOutcome.LocalOnly -> outcome.reason
                is SyncOutcome.Error -> outcome.message
                SyncOutcome.AccountSwitchRequired -> null
            }
            _vaultState.value = vault.read()
            _syncInProgress.value = false
        }
    }

    fun cancelAccountSwitch() {
        _accountSwitchPrompt.value = false
        signOutSupabase()
    }

    /** Shares the newest safety copy: the one taken before a restore, an account switch or a delete. */
    fun shareSavedBackup(onShareIntent: (Intent) -> Unit) {
        val file = repo.latestDeviceBackup()
        if (file == null) {
            _statusMessage.value = tr("No saved backup yet")
            return
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (file.name.endsWith(".lfb")) "application/octet-stream" else "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        onShareIntent(Intent.createChooser(intent, tr("Share saved backup")))
    }

    /**
     * Signs in to cloud sync. With [onResult] the outcome goes back to the caller (null on success, otherwise the
     * reason) so a sign-in form can stay open and show it; without, a failure is shown as a message.
     */
    fun signInSupabase(email: String, password: String, onResult: ((String?) -> Unit)? = null) {
        authenticate(email, password, signUp = false, onResult = onResult)
    }

    fun signUpSupabase(email: String, password: String, onResult: ((String?) -> Unit)? = null) {
        authenticate(email, password, signUp = true, onResult = onResult)
    }

    private fun authenticate(email: String, password: String, signUp: Boolean, onResult: ((String?) -> Unit)?) {
        fun fail(reason: String) {
            if (onResult != null) onResult(reason) else _statusMessage.value = reason
        }
        if (!isValidEmail(email)) {
            fail(tr("Enter a valid email address"))
            return
        }
        if (password.length < 6) {
            fail(tr("Password must be at least 6 characters"))
            return
        }
        viewModelScope.launch {
            if (!isOnline.value) {
                fail(
                    if (signUp) tr("Internet required to register cloud account")
                    else tr("Internet required for cloud sign-in (local mode still works offline)"),
                )
                return@launch
            }
            _syncInProgress.value = true
            val res = if (signUp) remote.signUp(email.trim(), password) else remote.signIn(email.trim(), password)
            _syncInProgress.value = false
            if (res.success && !res.accessToken.isNullOrBlank()) {
                _vaultState.value = vault.update {
                    it.copy(
                        userId = res.userId,
                        userEmail = res.email ?: email.trim(),
                        accessToken = res.accessToken,
                        refreshToken = res.refreshToken,
                    )
                }
                onResult?.invoke(null)
                syncNow()
            } else {
                fail(res.message ?: if (signUp) tr("Sign-up failed") else tr("Sign-in failed"))
            }
        }
    }

    fun signOutSupabase() {
        val token = vault.read().accessToken
        _vaultState.value = vault.clearAuth()
        // Also end the session on the server, so a copied refresh token stops working. Best effort.
        if (!token.isNullOrBlank()) viewModelScope.launch { repo.endServerSession(token) }
        _statusMessage.value = tr("Signed out of cloud sync. Your data stays on this phone.")
    }

    /** Deletes the cloud account and every cloud row; the data on this phone stays. */
    fun deleteCloudAccount() {
        viewModelScope.launch {
            if (!isOnline.value) {
                _statusMessage.value = tr("Internet required to delete your cloud account")
                return@launch
            }
            _syncInProgress.value = true
            val deleted = repo.deleteCloudAccount()
            _syncInProgress.value = false
            if (deleted) {
                _vaultState.value = vault.resetSyncAndCloudState()
                _statusMessage.value = tr("Cloud account deleted. The data on this phone is untouched.")
            } else {
                _statusMessage.value = tr("Couldn't delete the cloud account. Try again, or sign in again first.")
            }
        }
    }

    fun setPayAndTrackEnabled(enabled: Boolean) {
        _vaultState.value = vault.update { it.copy(payAndTrackEnabled = enabled) }
    }

    fun setNotificationDisclosureAccepted(accepted: Boolean) {
        _vaultState.value = vault.update { it.copy(notificationDisclosureAccepted = accepted) }
    }

    fun setBlurInSwitcher(enabled: Boolean) {
        _vaultState.value = vault.update { it.copy(blurInSwitcher = enabled) }
    }

    fun setBiometricUnlock(enabled: Boolean) {
        _vaultState.value = vault.update { it.copy(biometricUnlock = enabled) }
    }

    fun setAutoLockSeconds(seconds: Int) {
        _vaultState.value = vault.update { it.copy(autoLockSeconds = seconds.coerceAtLeast(0)) }
    }

    fun configurePinLock(pin: String) {
        when (lockController.configurePin(pin)) {
            LockChange.PIN_TOO_SHORT -> _statusMessage.value = tr("PIN must be at least 4 digits")
            LockChange.NEEDS_REAUTH -> _statusMessage.value = tr("Confirm your current PIN or screen lock first")
            LockChange.DONE -> {
                _vaultState.value = vault.read()
                _statusMessage.value = tr("Biometric & PIN lock enabled")
            }
        }
    }

    fun disablePinLock() {
        when (lockController.disable()) {
            LockChange.NEEDS_REAUTH -> _statusMessage.value = tr("Confirm your current PIN or screen lock first")
            else -> {
                _vaultState.value = vault.read()
                _isLocked.value = false
                _statusMessage.value = tr("App Lock disabled")
            }
        }
    }

    /** Checks the current PIN before the lock is switched off or the PIN replaced. */
    fun reauthenticateWithPin(pin: String): PinAttempt = lockController.reauthenticateWithPin(pin)

    /** The phone's own biometric or screen-lock prompt confirmed the owner. */
    fun markReauthenticated() = lockController.markReauthenticated()

    /** Called just before the app opens a system screen of its own accord (file picker, share sheet, settings). */
    fun onExternalActivityLaunched() = lockController.onExternalActivityLaunched()

    fun retryUnreadableVault() {
        val state = vault.read()
        _vaultState.value = state
        _vaultUnreadable.value = vault.isUnreadable()
        if (!_vaultUnreadable.value) _isLocked.value = state.appLockEnabled
    }

    /** The user's explicit choice to start with fresh settings; the unreadable file is kept as a .corrupt copy. */
    fun resetUnreadableVault() {
        val state = vault.resetUnreadableVault()
        _vaultState.value = state
        _vaultUnreadable.value = vault.isUnreadable()
        _isLocked.value = state.appLockEnabled
    }

    fun unlockViaBiometric() {
        _isLocked.value = false
    }

    /** [configChange]: the screen is only being recreated (language, rotation), not left, so the lock stays as it is. */
    fun onAppBackgrounded(configChange: Boolean = false) {
        lockController.onBackgrounded(configChange)
    }

    fun onAppForegrounded() {
        // Background work may have written settings, such as the time of the last backup.
        updater.expireStalePendingRelaunch()
        _vaultState.value = vault.read()
        _vaultUnreadable.value = vault.isUnreadable()
        clock.value = System.currentTimeMillis()
        val state = _vaultState.value
        if (lockController.shouldRelockOnReturn(state)) {
            _isLocked.value = true
        }
        viewModelScope.launch {
            runAutoPay()
        }
        resumePendingInstallIfPermitted()
        maybeCheckForUpdatesSilently()
    }

    fun installedVersionName(): String = AppUpdateManager.installedVersionName(app)

    fun installedVersionCode(): Long = AppUpdateManager.installedVersionCode(app)

    fun maybeCheckForUpdatesSilently() {
        if (!NetworkMonitor.isOnline(app)) return
        if (!updater.shouldCheckSilently(_vaultState.value.lastUpdateCheckEpochMs)) {
            return
        }
        checkForUpdates(manual = false)
    }

    fun checkForUpdates(manual: Boolean) {
        if (_updateCheckInProgress.value) return
        if (!NetworkMonitor.isOnline(app)) {
            if (manual) {
                _statusMessage.value = tr("Offline — will check automatically when online")
            }
            return
        }
        viewModelScope.launch {
            _updateCheckInProgress.value = true
            try {
            val outcome = updater.checkForUpdate(ignoreDismissed = manual)
            _vaultState.value = vault.read()
            when (outcome) {
                is UpdateCheckOutcome.UpdateAvailable -> {
                    _updateInstallState.value = null
                    _availableUpdate.value = outcome.manifest
                }
                is UpdateCheckOutcome.UpToDate -> {
                    _availableUpdate.value = null
                    if (manual) {
                        _statusMessage.value = tr("You are on the latest version (v%s)", outcome.versionName)
                    }
                }
                is UpdateCheckOutcome.Snoozed -> {
                    if (!manual) _availableUpdate.value = null
                }
                is UpdateCheckOutcome.Offline -> {
                    if (manual) _statusMessage.value = tr("Offline — will check automatically when online")
                }
                is UpdateCheckOutcome.Error -> {
                    if (manual) _statusMessage.value = outcome.message
                }
            }
            } finally {
                _updateCheckInProgress.value = false
            }
        }
    }

    fun startUpdateNow() {
        val manifest = _availableUpdate.value ?: return
        val currentState = _updateInstallState.value
        if (currentState is UpdateInstallProgress.CheckingPermission ||
            currentState is UpdateInstallProgress.Downloading ||
            currentState is UpdateInstallProgress.VerifyingSignature ||
            currentState is UpdateInstallProgress.Installing ||
            currentState is UpdateInstallProgress.AwaitingUserConfirmation
        ) {
            return
        }
        _updateInstallState.value = UpdateInstallProgress.CheckingPermission
        viewModelScope.launch {
            updater.downloadVerifyAndInstall(manifest) { progress ->
                _updateInstallState.value = progress
            }
        }
    }

    fun dismissUpdateForLater() {
        val current = _availableUpdate.value ?: return
        val s = _updateInstallState.value
        val busy = s is UpdateInstallProgress.CheckingPermission ||
            s is UpdateInstallProgress.Downloading ||
            s is UpdateInstallProgress.VerifyingSignature ||
            s is UpdateInstallProgress.AwaitingUserConfirmation
        when (
            AppUpdatePolicy.laterAction(
                busy = busy,
                installing = s is UpdateInstallProgress.Installing,
                required = AppUpdatePolicy.isRequired(current, installedVersionCode()),
            )
        ) {
            AppUpdatePolicy.LaterAction.IGNORE -> return
            AppUpdatePolicy.LaterAction.HIDE_ONLY -> {
                _availableUpdate.value = null
                _updateInstallState.value = null
                return
            }
            AppUpdatePolicy.LaterAction.SNOOZE -> Unit
        }
        _vaultState.value = vault.update {
            it.copy(
                dismissedUpdateVersionCode = maxOf(it.dismissedUpdateVersionCode, current.versionCode),
                pendingInstallResumeVersionCode = 0L,
            )
        }
        _availableUpdate.value = null
        _updateInstallState.value = null
    }

    fun markInstallPermissionLaunched() {
        val pendingCode = _availableUpdate.value?.versionCode ?: 0L
        if (pendingCode > 0L) {
            _vaultState.value = vault.update {
                it.copy(pendingInstallResumeVersionCode = pendingCode)
            }
        }
        _updateInstallState.value = null
    }

    fun onInstallPermissionLaunchFailed(message: String) {
        _vaultState.value = vault.update { it.copy(pendingInstallResumeVersionCode = 0L) }
        _updateInstallState.value = UpdateInstallProgress.Failed(message)
    }

    fun resumePendingInstallIfPermitted() {
        val pendingCode = _vaultState.value.pendingInstallResumeVersionCode
        if (pendingCode <= 0L || pendingCode <= installedVersionCode()) return
        if (!AppUpdateManager.canRequestPackageInstalls(app)) return
        _vaultState.value = vault.update { it.copy(pendingInstallResumeVersionCode = 0L) }
        if (_availableUpdate.value == null) {
            _availableUpdate.value = updater.loadCachedEligibleManifest(ignoreDismissed = true)
        }
        if (_availableUpdate.value != null) {
            startUpdateNow()
        }
    }

    fun onInstallPermissionResult(granted: Boolean) {
        if (granted) {
            _vaultState.value = vault.update { it.copy(pendingInstallResumeVersionCode = 0L) }
            startUpdateNow()
        } else {
            _vaultState.value = vault.update { it.copy(pendingInstallResumeVersionCode = 0L) }
            _updateInstallState.value = UpdateInstallProgress.Failed(
                tr("Enable 'Install unknown apps' for LedgerFlow in Android Settings, then tap Retry.")
            )
        }
    }

    fun consumeAwaitingConfirmationIntent() {
        if (_updateInstallState.value is UpdateInstallProgress.AwaitingUserConfirmation) {
            _updateInstallState.value = UpdateInstallProgress.Installing
        }
    }

    fun fallbackSystemInstallerIntent(): Intent? =
        _availableUpdate.value?.let { updater.buildVerifiedFallbackInstallIntent(it) }

    fun onInstallLaunchFailed(message: String) {
        _vaultState.value = vault.update {
            it.copy(pendingUpdateRelaunch = false, pendingUpdateVersionName = null)
        }
        _updateInstallState.value = UpdateInstallProgress.Failed(message)
    }
}
