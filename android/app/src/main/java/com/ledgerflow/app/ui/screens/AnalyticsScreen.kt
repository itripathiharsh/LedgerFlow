package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.domain.StatsScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.TransactionEntity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.domain.AnalyticsDateRange
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.AnalyticsRangePreset
import com.ledgerflow.app.domain.CardUtilizationRow
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.ReportExporter
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.DatePickerModal
import com.ledgerflow.app.ui.screens.analytics.AnalyticsTab
import com.ledgerflow.app.ui.screens.analytics.Money
import com.ledgerflow.app.ui.screens.analytics.overviewSection
import com.ledgerflow.app.ui.screens.analytics.ReportCard
import com.ledgerflow.app.ui.screens.analytics.SpendingData
import com.ledgerflow.app.ui.screens.analytics.balanceSection
import com.ledgerflow.app.ui.screens.analytics.cashFlowSection
import com.ledgerflow.app.ui.screens.analytics.debtSection
import com.ledgerflow.app.ui.screens.analytics.spendingSection
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val sectionTitles = listOf("Overview", "Balance", "Cash flow", "Spending", "Debt", "Reports")

@Composable
fun AnalyticsScreen(
    vm: LedgerViewModel,
    initialSection: Int = 0,
    onOpenDrawer: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val everyAccount by vm.accounts.collectAsState()
    val allAccounts by vm.accountsIncludingDeleted.collectAsState()
    val allCategories by vm.categoriesIncludingDeleted.collectAsState()
    val everyTransaction by vm.allTransactions.collectAsState()
    val everyPlanned by vm.plannedPayments.collectAsState()
    val holdings by vm.holdings.collectAsState()
    val vault by vm.vaultState.collectAsState()

    val currency = vault.baseCurrency
    val money = Money(currency, vault.hideBalances)

    var section by rememberSaveable(initialSection) {
        mutableIntStateOf(initialSection.coerceIn(0, sectionTitles.lastIndex))
    }
    var preset by rememberSaveable { mutableStateOf(AnalyticsRangePreset.MONTH_1) }
    var customStartMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var customEndMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickingStart by rememberSaveable { mutableStateOf(false) }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }
    var editingLimitCard by remember { mutableStateOf<CardUtilizationRow?>(null) }
    var pendingCsvToSave by rememberSaveable { mutableStateOf<String?>(null) }

    val saveReportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val content = pendingCsvToSave
        pendingCsvToSave = null
        if (uri != null && content != null) vm.saveReportToUri(uri, content)
    }

    // "Today" moves when records change and again at midnight, so a screen left open overnight rolls over.
    var dayTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            delay(AnalyticsEngine.dayEnd(now) - now + 1_000L)
            dayTick++
        }
    }
    val nowMs = remember(everyTransaction, dayTick) { System.currentTimeMillis() }
    val range = remember(preset, customStartMs, customEndMs, nowMs) {
        AnalyticsEngine.buildDateRange(preset, nowMs, customStartMs, customEndMs)
    }
    // All the heavy work (scoping, the report, heatmaps) runs off the main thread. The previous result
    // stays on screen until the next one is ready.
    val computed by produceState<AnalyticsView?>(
        initialValue = null,
        everyAccount, allAccounts, allCategories, everyTransaction, everyPlanned, holdings, currency, range, nowMs,
    ) {
        value = withContext(Dispatchers.Default) {
            AnalyticsView.build(
                everyAccount, allAccounts, allCategories, everyTransaction, everyPlanned, holdings, currency, range, nowMs,
            )
        }
    }
    val scope = rememberCoroutineScope()

    // Each section starts at its top.
    val listState = rememberLazyListState()
    LaunchedEffect(section) { listState.scrollToItem(0) }

    val view = computed
    if (view == null) {
        Box(modifier = Modifier.fillMaxSize().background(AlabasterBg), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = EmeraldPrimary)
        }
        return
    }
    val bundle = view.bundle
    val transactions = view.transactions
    val excludedCount = view.excludedCount
    val withoutRate = view.withoutRate

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
    ) {
        ScreenHeader(
            title = tr("Analytics"),
            onNavigate = onOpenDrawer,
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 8.dp),
        ) {
            PeriodMenu(
                selected = preset,
                onSelect = { chosen ->
                    if (chosen == AnalyticsRangePreset.CUSTOM) pickingStart = true else preset = chosen
                },
            )
        }
        SectionTabs(selected = section, onSelect = { section = it })

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "period") {
                val left = if (excludedCount > 0) tr(" • %s left out of income and spending", countOf(excludedCount, "account")) else ""
                Text("${bundle.range.label} • $currency$left", fontSize = 12.sp, color = MutedSlate)
                if (withoutRate.isNotEmpty()) {
                    Text(
                        tr("No exchange rate for %s: those amounts are counted as US dollars. Connect to the internet to fetch rates, or change those entries.", withoutRate.joinToString()),
                        fontSize = 12.sp,
                        color = RoseOutflow,
                    )
                }
            }
            when (section) {
                AnalyticsTab.OVERVIEW -> overviewSection(bundle, money, transactions, nowMs, onOpen = { section = it })
                AnalyticsTab.BALANCE -> balanceSection(bundle, money)
                AnalyticsTab.CASH_FLOW -> cashFlowSection(bundle, money)
                AnalyticsTab.SPENDING -> spendingSection(
                    bundle,
                    SpendingData(transactions, allCategories, view.monthlyHeatmap, view.rollingHeatmap, vault.hideBalances, view.repeats) { charge ->
                        vm.addPlannedPayment(
                            title = charge.payee.replaceFirstChar { it.uppercase() }, amountMinor = charge.amountMinor,
                            currency = charge.currency, accountId = null, categoryId = null, cadence = charge.cadence.name,
                            nextDueAtEpochMs = charge.nextAtEpochMs,
                        )
                    },
                    money,
                )
                AnalyticsTab.DEBT -> debtSection(bundle, money, onEditLimit = { editingLimitCard = it })
                else -> item(key = "reports") {
                    val stamp = SimpleDateFormat("yyyyMMdd", I18n.dateLocale()).format(Date(nowMs))
                    // A file is built only when it is asked for, off the main thread.
                    fun save(name: String, build: () -> String) {
                        scope.launch {
                            val csv = withContext(Dispatchers.Default) { ReportExporter.withByteOrderMark(build()) }
                            pendingCsvToSave = csv
                            saveReportLauncher.launch("ledgerflow_${name}_$stamp.csv")
                        }
                    }
                    fun share(title: String, name: String, build: () -> String) {
                        scope.launch {
                            val csv = withContext(Dispatchers.Default) { ReportExporter.withByteOrderMark(build()) }
                            vm.shareTextReport(
                                title = title,
                                fileName = "ledgerflow_${name}_$stamp.csv",
                                contents = csv,
                            ) { intent ->
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                                    .onFailure { vm.showMessage(tr("No app available to share the report")) }
                            }
                        }
                    }
                    val cashFlowCsv = { ReportExporter.buildCashFlowReportCsv(bundle, currency) }
                    val statementCsv = {
                        ReportExporter.buildIncomeExpenseReportCsv(bundle, transactions, allCategories, allAccounts, currency, nowMs)
                    }
                    val assetsCsv = { ReportExporter.buildFinancialAssetsReportCsv(bundle, holdings, currency, nowMs) }
                    val recordCount = view.recordCount
                    val holdingCount = holdings.count { it.deletedAtEpochMs == null && it.quantity > 0.0 }
                    val health = bundle.financialHealth

                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ReportCard(
                            title = tr("Cash flow report"),
                            caption = bundle.range.label,
                            figures = listOf(
                                tr("Income") to money.of(bundle.periodInflowMinor),
                                tr("Spending") to money.of(bundle.periodOutflowMinor),
                                tr("Net") to money.signed(bundle.periodNetMinor),
                            ),
                            onDownload = { save("cash_flow", cashFlowCsv) },
                            onShare = { share(tr("Share cash flow report"), "cash_flow", cashFlowCsv) },
                        )
                        ReportCard(
                            title = tr("Income and expense statement"),
                            caption = "${bundle.range.label} • ${countOf(recordCount, "record")}",
                            figures = listOf(
                                tr("Income") to money.of(bundle.periodInflowMinor),
                                tr("Expenses") to money.of(bundle.periodOutflowMinor),
                                tr("Saved") to if (bundle.periodInflowMinor > 0L) "${bundle.periodSavingsRatePct}%" else "—",
                            ),
                            onDownload = { save("income_expense", statementCsv) },
                            onShare = { share(tr("Share income and expense statement"), "income_expense", statementCsv) },
                        )
                        ReportCard(
                            title = tr("Assets and net worth"),
                            caption = "${countOf(bundle.accountBalances.size, "account")} • ${countOf(holdingCount, "holding")}",
                            figures = listOf(
                                tr("Cash and bank") to money.of(health.liquidAssetsMinor),
                                tr("Investments and insurance") to money.of(health.investmentValueMinor),
                                tr("Owed") to money.of(health.totalLiabilitiesMinor),
                                tr("Net worth with investments") to money.of(health.netWorthWithInvestmentsMinor),
                            ),
                            onDownload = { save("financial_assets", assetsCsv) },
                            onShare = { share(tr("Share assets report"), "financial_assets", assetsCsv) },
                        )
                    }
                }
            }
        }
    }

    if (pickingStart) {
        DatePickerModal(
            initialEpochMs = customStartMs ?: (nowMs - 30L * 86_400_000L),
            onPicked = {
                customStartMs = it
                pickingEnd = true
            },
            onDismiss = { pickingStart = false },
            title = tr("Start date"),
        )
    } else if (pickingEnd) {
        DatePickerModal(
            initialEpochMs = customEndMs ?: nowMs,
            onPicked = {
                customEndMs = it
                preset = AnalyticsRangePreset.CUSTOM
            },
            onDismiss = { pickingEnd = false },
            title = tr("End date"),
        )
    }

    editingLimitCard?.let { card ->
        // A limit is stored in the card's own currency, which may differ from the base currency.
        val account = everyAccount.firstOrNull { it.id == card.accountId }
        val cardCurrency = account?.currency ?: currency
        var limitText by remember(card.accountId) {
            mutableStateOf(
                account?.creditLimitMinor?.takeIf { it > 0L }
                    ?.let { MoneyFormatter.formatEditableDecimal(it, cardCurrency) }
                    .orEmpty()
            )
        }
        val parsed = if (limitText.isBlank()) 0L else MoneyFormatter.parseDecimalToMinor(limitText, cardCurrency)
        AlertDialog(
            onDismissRequest = { editingLimitCard = null },
            containerColor = SurfaceCard,
            title = { Text(tr("Credit limit for %s", card.name)) },
            text = {
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = MoneyFormatter.sanitizeDecimalInput(it, cardCurrency, allowNegative = false) },
                    label = { Text(tr("Limit (%s)", cardCurrency)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    enabled = parsed != null,
                    onClick = {
                        vm.updateAccountCreditLimit(card.accountId, (parsed ?: 0L).coerceAtLeast(0L))
                        editingLimitCard = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = OnEmerald),
                ) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { editingLimitCard = null }) { Text(tr("Cancel")) } },
        )
    }
}

/** The period filter: every figure and chart follows it except the two spending-calendar cards, which keep their own month and 12-week views. */
@Composable
private fun PeriodMenu(selected: AnalyticsRangePreset, onSelect: (AnalyticsRangePreset) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(start = 12.dp, end = 6.dp)) {
            Text(tr(selected.label), fontSize = 13.sp, color = SlateInk)
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = tr("Change period"), tint = SlateInk)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            AnalyticsRangePreset.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            tr(option.label),
                            fontWeight = if (option == selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun SectionTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        sectionTitles.forEachIndexed { index, title ->
            val active = selected == index
            Column(
                modifier = Modifier
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    tr(title),
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) SlateInk else MutedSlate,
                    modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
                )
                Spacer(
                    Modifier
                        .width(24.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (active) EmeraldPrimary else Color.Transparent)
                )
            }
        }
    }
}

/** Everything the screen shows, computed together off the main thread. */
private class AnalyticsView(
    val transactions: List<TransactionEntity>,
    val bundle: AnalyticsBundle,
    val excludedCount: Int,
    val withoutRate: List<String>,
    val recordCount: Int,
    val monthlyHeatmap: AnalyticsCalculator.MonthlyHeatmapData,
    val rollingHeatmap: AnalyticsCalculator.RollingHeatmapData,
    val repeats: List<com.ledgerflow.app.domain.RepeatingCharge>,
) {
    companion object {
        fun build(
            everyAccount: List<AccountEntity>,
            allAccounts: List<AccountEntity>,
            categories: List<CategoryEntity>,
            everyTransaction: List<TransactionEntity>,
            everyPlanned: List<PlannedPaymentEntity>,
            holdings: List<HoldingEntity>,
            currency: String,
            range: AnalyticsDateRange,
            nowMs: Long,
        ): AnalyticsView {
            // Accounts left out of statistics drop out of income, spending, categories, bills and cards.
            // Net worth and the balance history still count them (see NetWorth).
            val accounts = StatsScope.accounts(everyAccount)
            val transactions = StatsScope.transactions(everyTransaction, allAccounts)
            val planned = StatsScope.planned(everyPlanned, allAccounts)
            val bundle = AnalyticsEngine.computeFullAnalytics(
                accounts = accounts,
                categories = categories,
                transactions = transactions,
                planned = planned,
                holdings = holdings,
                baseCurrency = currency,
                range = range,
                nowMs = nowMs,
                ledgerAccounts = everyAccount,
                ledgerTransactions = everyTransaction,
            )
            val withoutRate = (everyAccount.map { it.currency } + transactions.map { it.currency } + holdings.map { it.currency })
                .distinct()
                .filterNot { FxConverter.hasRate(it) }
            return AnalyticsView(
                transactions = transactions,
                bundle = bundle,
                excludedCount = everyAccount.size - accounts.size,
                withoutRate = withoutRate,
                recordCount = ReportExporter.statementRows(transactions, range, nowMs).size,
                monthlyHeatmap = AnalyticsCalculator.computeMonthlySpendHeatmap(transactions, currency),
                rollingHeatmap = AnalyticsCalculator.computeRollingSpendHeatmap(transactions, currency, weeks = 12),
                repeats = com.ledgerflow.app.domain.RepeatingCharges.find(transactions, planned, nowMs),
            )
        }
    }
}
