package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.i18n.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.CategoryHierarchy
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.HomeChart
import com.ledgerflow.app.domain.HomeSection
import com.ledgerflow.app.ui.components.CategoryDonutChart
import com.ledgerflow.app.ui.components.PieChartSlice
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.PossibleDuplicates
import com.ledgerflow.app.domain.StatsScope
import com.ledgerflow.app.domain.PlannedSchedule
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.domain.Stories
import com.ledgerflow.app.notify.voice
import com.ledgerflow.app.ui.components.StoryCircles
import com.ledgerflow.app.ui.components.StoryViewer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.ui.theme.SurfaceCard
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.ads.OnlineOnlyAdBanner
import com.ledgerflow.app.ui.components.BarGroup
import com.ledgerflow.app.ui.components.CategoryIconBadge
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import com.ledgerflow.app.ui.components.FitText
import com.ledgerflow.app.ui.components.GroupedBarChart
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.ReviewTransactionBottomSheet
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.SectionCard
import com.ledgerflow.app.ui.components.SourceTagBadge
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.components.accountLabel
import com.ledgerflow.app.ui.components.parseSliceColor
import com.ledgerflow.app.ui.components.removedAccountsOf
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.AmberSoft
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.TabularStyle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private const val RECORDS_SHOWN = 5

@Composable
fun HomeScreen(
    vm: LedgerViewModel,
    onOpenDrawer: () -> Unit,
    onOpenRecords: () -> Unit,
    onOpenPendingRecords: () -> Unit = onOpenRecords,
    onOpenBudgets: () -> Unit,
    onOpenGoals: () -> Unit = onOpenBudgets,
    onOpenPlanned: () -> Unit = onOpenBudgets,
    onOpenAccounts: () -> Unit,
    onOpenAccountDetail: (String) -> Unit = { onOpenAccounts() },
    onOpenAddAccount: () -> Unit = onOpenAccounts,
    onOpenSettings: () -> Unit,
    onOpenDates: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = onOpenSettings,
    onOpenCustomize: () -> Unit = {},
) {
    val dueItems by vm.dueItems.collectAsState()
    val suggester by vm.categorySuggester.collectAsState()
    var pendingDeleteConfirm by remember { mutableStateOf<PendingDelete?>(null) }
    val vault by vm.vaultState.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val allAccounts by vm.accountsIncludingDeleted.collectAsState()
    val categories by vm.categories.collectAsState()
    val allCategoriesLookup by vm.categoriesIncludingDeleted.collectAsState()
    val transactions by vm.allTransactions.collectAsState()
    val pendingReview by vm.pendingReviewTransactions.collectAsState()
    val budgets by vm.budgets.collectAsState()
    val savingsGoals by vm.savingsGoals.collectAsState()
    val planned by vm.plannedPayments.collectAsState()
    val waitingBills = planned.filter { PlannedSchedule.waiting(it, System.currentTimeMillis()).isNotEmpty() }
    val debts by vm.debts.collectAsState()

    val currency = vault.baseCurrency
    val masked = vault.hideBalances
    fun money(minor: Long, code: String = currency) = MoneyFormatter.formatMinor(minor, code, masked = masked)

    val firstName = remember(vault.userName) {
        val raw = vault.userName.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        MoneyFormatter.toTitleCaseName(raw).takeIf { it.isNotBlank() }
    }
    val dayKey = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
    val monthStart = remember(dayKey) { vm.currentMonthStartEpochMs() }
    val monthFraction = remember(dayKey) { vm.currentMonthFraction() }
    val today = remember(dayKey) { SimpleDateFormat("EEEE, d MMMM", I18n.dateLocale()).format(Date()) }

    // Net worth counts every account; income and spending skip those excluded from statistics.
    val dashboard = remember(accounts, allAccounts, transactions, currency, monthStart) {
        AnalyticsCalculator.computeDashboard(
            accounts, StatsScope.transactions(transactions, allAccounts), currency, monthStart,
        )
    }
    val accountSummary = remember(accounts, currency) { AnalyticsCalculator.computeAccountSummary(accounts, currency) }
    // Say where the exchange rates behind the net worth came from, but only when any account needs converting.
    var fxStatus by remember { mutableStateOf(vm.currentFxStatus()) }
    LaunchedEffect(accounts, currency) { fxStatus = vm.currentFxStatus() }
    val fxNote = remember(accounts, currency, fxStatus) {
        val foreign = accounts.map { it.currency.uppercase(Locale.US) }.filter { it != currency.uppercase(Locale.US) }.toSet()
        if (foreign.isEmpty()) null else fxNoticeLines(fxStatus, foreign + currency.uppercase(Locale.US)).joinToString(" ")
    }
    val budgetProgress = remember(budgets, transactions, allCategoriesLookup, currency, monthStart, monthFraction) {
        AnalyticsCalculator.computeBudgets(budgets, transactions, currency, monthStart, monthFraction, allCategoriesLookup)
    }
    val categoryMap = remember(allCategoriesLookup) { allCategoriesLookup.associateBy { it.id } }
    var reviewingTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var confirmAll by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    val ahead by vm.forecast.collectAsState()
    val stories = remember(ahead, vault.nudgeVoice, vault.appLanguage) {
        ahead?.let { Stories.build(it, vault.voice(), ::tr) }.orEmpty()
    }
    var openStory by rememberSaveable { mutableIntStateOf(-1) }
    val layout by vm.homeLayout.collectAsState()
    val orderedAccounts = remember(accounts, layout) { layout.orderAccounts(accounts) }
    // This month's spending by category, for the optional pie in the month block.
    val otherLabel = tr("Other")
    val pieFallback = EmeraldPrimary
    val categorySlices = remember(transactions, allCategoriesLookup, monthStart, layout.chart, otherLabel, pieFallback) {
        if (layout.chart != HomeChart.CATEGORY_PIE) emptyList() else {
            val byId = allCategoriesLookup.associateBy { it.id }
            val end = CashFlow.endOfDay()
            val totals = transactions
                .filter { it.txType == "EXPENSE" && it.occurredAtEpochMs >= monthStart && CashFlow.countsUntil(it, end) }
                .groupBy { byId[it.categoryId]?.let { c -> c.parentCategoryId ?: c.id } ?: it.categoryId.orEmpty() }
                .mapValues { (_, rows) -> rows.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, currency)) } }
                .filterValues { it > 0L }
            val total = totals.values.sum().coerceAtLeast(1L)
            totals.entries.sortedByDescending { it.value }.map { (id, value) ->
                val cat = byId[id]
                PieChartSlice(id, cat?.name ?: otherLabel, value, parseSliceColor(cat?.colorHex.orEmpty(), pieFallback), value.toFloat() / total)
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item(key = "header") {
            ScreenHeader(
                title = firstName?.let { tr("Hi, %s", it) } ?: tr("Home"),
                subtitle = today,
                onNavigate = onOpenDrawer,
            ) {
                IconButton(onClick = { vm.toggleHideBalances() }) {
                    Icon(
                        imageVector = if (masked) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (masked) tr("Show amounts") else tr("Hide amounts"),
                        tint = SlateInk,
                    )
                }
                IconButton(onClick = onOpenCustomize) {
                    Icon(Icons.Outlined.Tune, contentDescription = tr("Customize Home"), tint = SlateInk)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = tr("Settings"), tint = SlateInk)
                }
            }
        }

        if (!vault.nudgesEnabled && !vault.reminderOfferDismissed) {
            item(key = "reminder_offer") {
                CleanCard {
                    Text(tr("Never miss a last date"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Text(
                        tr("Get a friendly (and slightly cheeky) nudge before bills, card dues and budgets slip."),
                        fontSize = 13.sp,
                        color = MutedSlate,
                    )
                    Row {
                        TextButton(onClick = onOpenNotificationSettings) {
                            Text(tr("Set up reminders"), color = EmeraldDark)
                        }
                        TextButton(onClick = { vm.dismissReminderOffer() }) { Text(tr("Not now"), color = MutedSlate) }
                    }
                }
            }
        }

        // The blocks below follow the order and visibility the user chose in Customize.
        layout.visibleOrdered().forEach { section ->
            when (section) {
            HomeSection.STORIES -> {
            if (stories.isNotEmpty()) {
                item(key = "stories") {
                    StoryCircles(stories, vault.seenStories, ahead!!.today, vault.voice()) { openStory = it }
                }
            }
            }
            HomeSection.ACCOUNTS -> {
            // Each account on its own card first; the combined figure comes after, smaller.
            item(key = "account_carousel") {
                AccountCarousel(
                    accounts = orderedAccounts,
                    masked = masked,
                    onOpenAccount = { onOpenAccountDetail(it.id) },
                    onManageAccounts = onOpenAccounts,
                    onAddAccount = onOpenAddAccount,
                )
            }
            }
            HomeSection.NET_WORTH -> {
            item(key = "net_worth") {
                // Money lent, borrowed or put into goals is real but sits outside the accounts, so say so.
                val owed = AnalyticsCalculator.computeDebtSummary(debts, currency)
                val liveGoalIds = savingsGoals.map { it.id }.toSet()
                val inGoals = transactions
                    .filter { it.linkType == TransactionEntity.LINK_GOAL && it.deletedAtEpochMs == null && it.linkId in liveGoalIds }
                    .sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, currency)) }
                val outside = listOfNotNull(
                    tr("owed to you %s", money(owed.toReceiveMinor)).takeIf { owed.toReceiveMinor > 0L },
                    tr("you owe %s", money(owed.toPayMinor)).takeIf { owed.toPayMinor > 0L },
                    tr("moved into goals %s", money(inGoals)).takeIf { inGoals > 0L },
                )
                NetWorthOverview(
                    netWorth = money(dashboard.netWorthMinor),
                    assets = money(accountSummary.assetsMinor),
                    debt = money(accountSummary.liabilitiesMinor),
                    assetsMinor = accountSummary.assetsMinor,
                    debtMinor = accountSummary.liabilitiesMinor,
                    footnote = outside.takeIf { it.isNotEmpty() }
                        ?.let { tr("Not in this total: %s", it.joinToString(" • ")) },
                    fxNote = fxNote,
                    onClick = onOpenAccounts,
                )
            }
            }
            HomeSection.PENDING -> {
            if (pendingReview.isEmpty()) {
                item(key = "pending_empty") { PendingEmptyCard(onClick = onOpenPendingRecords) }
            }
            if (pendingReview.isNotEmpty()) {
                item(key = "pending") {
                    val categoryById = categories.associateBy { it.id }
                    // Records with an account and a suggestion can be confirmed with one tap.
                    val suggestions = pendingReview.mapNotNull { tx ->
                        if (tx.accountId.isBlank()) return@mapNotNull null
                        val found = suggester?.suggest(tx.merchant, tx.txType, tx.note) ?: return@mapNotNull null
                        val category = categoryById[found.categoryId] ?: return@mapNotNull null
                        Triple(tx, category, found.confident)
                    }
                    val suggestionByTx = suggestions.associateBy { it.first.id }
                    val sure = suggestions.filter { it.third && PossibleDuplicates.find(it.first, transactions) == null }
                    SectionCard(
                        title = tr("%s to review", countOf(pendingReview.size, "payment")),
                        actionText = tr("Review all"),
                        onAction = onOpenPendingRecords,
                        borderColor = AmberWarn.copy(alpha = 0.55f),
                    ) {
                        pendingReview.take(3).forEachIndexed { index, tx ->
                            if (index > 0) HorizontalDivider(color = BorderSubtle)
                            RecordRow(
                                tx = tx,
                                category = null,
                                detail = listOfNotNull(
                                    tx.paymentAppName.ifBlank { null },
                                    allAccounts.accountLabel(tx.accountId),
                                    tr("refund").takeIf { tx.isRefundOrReversal },
                                ).joinToString(" • "),
                                masked = masked,
                                onClick = { reviewingTx = tx },
                            )
                            suggestionByTx[tx.id]?.takeIf { PossibleDuplicates.find(tx, transactions) == null }?.let { (_, category, _) ->
                                TextButton(onClick = { vm.confirmSuggested(tx.id, category.id) }) {
                                    Text(tr("Confirm: %s", category.name), fontSize = 13.sp, color = EmeraldDark)
                                }
                            }
                        }
                        if (sure.size >= 2) {
                            TextButton(
                                onClick = { confirmAll = sure.map { it.first.id to it.second.id } },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(tr("Confirm all suggested (%d)", sure.size), fontSize = 13.sp) }
                        }
                    }
                }
            }
            }
            HomeSection.COMING_UP -> {
            val comingUp = dueItems.filter { it.daysLeft <= 7 }
            if (comingUp.isNotEmpty()) {
                item(key = "coming_up") {
                    SectionCard(title = tr("Coming up"), actionText = tr("All dates"), onAction = onOpenDates) {
                        comingUp.take(3).forEachIndexed { index, due ->
                            if (index > 0) HorizontalDivider(color = BorderSubtle)
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenDates)
                                    .heightIn(min = 52.dp).padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val (icon, tint) = dueKindIcon(due.kind)
                                CategoryIconBadge(icon, tint, size = 32.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        due.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        dueWhenLabel(due), fontSize = 12.sp,
                                        color = if (due.daysLeft <= 0) RoseOutflow else MutedSlate,
                                    )
                                }
                                if (due.amountMinor > 0L) {
                                    Text(
                                        money(due.amountMinor, due.currency),
                                        style = TabularStyle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                        color = if (due.isMoneyIn) EmeraldDark else SlateInk,
                                    )
                                }
                            }
                        }
                        if (comingUp.size > 3) {
                            Text(tr("%d more in the next 7 days or overdue", comingUp.size - 3), fontSize = 12.sp, color = MutedSlate)
                        }
                    }
                }
            }

            if (waitingBills.isNotEmpty()) {
                item(key = "waiting_bills") {
                    SectionCard(
                        title = tr("%s waiting for your OK", countOf(waitingBills.size, "bill")),
                        actionText = tr("Review"),
                        onAction = onOpenPlanned,
                        borderColor = AmberWarn.copy(alpha = 0.55f),
                    ) {
                        Text(
                            tr("Several due dates passed, so Auto-pay has not recorded them. ") +
                                waitingBills.take(3).joinToString(", ") { it.title },
                            fontSize = 13.sp,
                            color = MutedSlate,
                        )
                    }
                }
            }
            }
            HomeSection.MONTH -> {
            item(key = "month") {
                SectionCard(title = tr("This month")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Amount(tr("Spent"), money(dashboard.outflowMinor), SlateInk, Modifier.weight(1f))
                        Amount(tr("Income"), money(dashboard.inflowMinor), SlateInk, Modifier.weight(1f))
                        Amount(
                            if (dashboard.inflowMinor > 0L) tr("Saved %s%%", dashboard.savingsRatePercent) else tr("Saved"),
                            if (dashboard.inflowMinor > 0L) money(dashboard.netSavingsMinor) else "—",
                            if (dashboard.netSavingsMinor < 0L) RoseOutflow else EmeraldDark,
                            Modifier.weight(1f),
                        )
                    }
                    if (layout.chart == HomeChart.CATEGORY_PIE) {
                        Spacer(Modifier.height(16.dp))
                        CategoryDonutChart(
                            slices = categorySlices,
                            totalMinor = categorySlices.sumOf { it.valueMinor },
                            currency = currency,
                            masked = masked,
                            centerSubtitle = tr("Spent"),
                            emptyMessage = tr("No spending recorded this month."),
                        )
                    }
                    if (layout.chart == HomeChart.BARS && (dashboard.inflowMinor > 0L || dashboard.outflowMinor > 0L)) {
                        Spacer(Modifier.height(16.dp))
                        GroupedBarChart(
                            groups = listOf(
                                "1–7", "8–14", "15–21",
                                "22–${Calendar.getInstance().getActualMaximum(Calendar.DAY_OF_MONTH)}",
                            ).mapIndexed { week, label ->
                                BarGroup(
                                    label,
                                    dashboard.weeklyInflow.getOrElse(week) { 0L },
                                    dashboard.weeklyOutflow.getOrElse(week) { 0L },
                                )
                            },
                            firstName = tr("In"),
                            secondName = tr("Out"),
                            formatValue = { money(it) },
                            chartHeight = 96.dp,
                        )
                    }
                }
            }
            }
            HomeSection.BUDGETS -> {
            item(key = "budgets") {
                SectionCard(
                    title = tr("Budgets"),
                    actionText = if (budgetProgress.isEmpty()) tr("Set up") else tr("See all"),
                    onAction = onOpenBudgets,
                ) {
                    if (budgetProgress.isEmpty()) {
                        Text(tr("Set a monthly limit to see how you're tracking."), fontSize = 13.sp, color = MutedSlate)
                    } else {
                        // Closest to their limit first.
                        budgetProgress.sortedByDescending { it.ratio }.take(3).forEach { progress ->
                            val over = progress.remainingMinor < 0L
                            ProgressRow(
                                name = progress.budget.name,
                                value = if (over) {
                                    tr("%s over", money(abs(progress.remainingMinor)))
                                } else {
                                    tr("%s left", money(progress.remainingMinor))
                                },
                                detail = tr(
                                    "%s of %s", money(progress.spentMinor),
                                    money(FxConverter.convertMinor(progress.budget.limitMinor, progress.budget.currency, currency)),
                                ),
                                ratio = progress.ratio,
                                color = if (over) RoseOutflow else if (progress.onTrack) EmeraldPrimary else AmberWarn,
                                onClick = onOpenBudgets,
                            )
                        }
                    }
                }
            }
            }
            HomeSection.GOALS -> {
            val activeGoals = savingsGoals.filter { it.status == "ACTIVE" }
            if (activeGoals.isNotEmpty()) {
                item(key = "goals") {
                    SectionCard(title = tr("Savings goals"), actionText = tr("See all"), onAction = onOpenGoals) {
                        activeGoals.take(3).forEach { goal ->
                            val progress = AnalyticsCalculator.computeGoalProgress(goal, currency)
                            ProgressRow(
                                name = goal.name,
                                value = "${progress.percent}%",
                                detail = tr("%s of %s", money(progress.savedBaseMinor), money(progress.targetBaseMinor)),
                                ratio = progress.ratio,
                                color = parseSliceColor(goal.colorHex, EmeraldPrimary),
                                onClick = onOpenGoals,
                            )
                        }
                    }
                }
            }
            }
            HomeSection.RECENT -> {
            item(key = "recent") {
                SectionCard(title = tr("Recent records"), actionText = tr("See all"), onAction = onOpenRecords) {
                    val recent = transactions.take(RECORDS_SHOWN)
                    if (recent.isEmpty()) {
                        Text(tr("Nothing recorded yet. Tap + to add your first entry."), fontSize = 13.sp, color = MutedSlate)
                    }
                    recent.forEachIndexed { index, tx ->
                        if (index > 0) HorizontalDivider(color = BorderSubtle)
                        val assigned = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }.mapNotNull { categoryMap[it] }
                        val category = assigned.firstOrNull() ?: categoryMap[tx.categoryId]
                        val pending = tx.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW
                        RecordRow(
                            tx = tx,
                            category = category,
                            detail = listOfNotNull(
                                tr("To review").takeIf { pending },
                                assigned.map { it.name }.distinct().joinToString(" + ").ifBlank { null },
                                allAccounts.accountLabel(tx.accountId),
                            ).joinToString(" • "),
                            masked = masked,
                            onClick = { reviewingTx = tx },
                        )
                    }
                }
            }
            }
            }
        }

        if (layout.visibleOrdered().isEmpty()) {
            item(key = "empty_home") {
                CleanCard {
                    Text(tr("Your Home is empty"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Text(tr("You chose to show nothing here. Bring any block back whenever you like."), fontSize = 13.sp, color = MutedSlate)
                    TextButton(onClick = onOpenCustomize) { Text(tr("Customize Home"), color = EmeraldDark) }
                }
            }
        }


        item(key = "ad") { OnlineOnlyAdBanner() }
    }

    confirmAll?.let { choices ->
        val names = categories.associate { it.id to it.name }
        val rows = choices.mapNotNull { (txId, categoryId) ->
            val tx = pendingReview.firstOrNull { it.id == txId } ?: return@mapNotNull null
            "${tx.merchant.ifBlank { tr("Unnamed payment") }}  ${money(abs(tx.amountMinor), tx.currency)} → ${names[categoryId]}"
        }
        AlertDialog(
            onDismissRequest = { confirmAll = null },
            containerColor = SurfaceCard,
            title = { Text(tr("Confirm all suggested (%d)", choices.size), color = SlateInk) },
            text = {
                Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    rows.forEach { Text(it, fontSize = 13.sp, color = MutedSlate) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.confirmSuggestedAll(choices)
                    confirmAll = null
                }) { Text(tr("Confirm"), color = EmeraldDark) }
            },
            dismissButton = { TextButton(onClick = { confirmAll = null }) { Text(tr("Cancel")) } },
        )
    }

    val shownForecast = ahead
    if (openStory >= 0 && shownForecast != null && stories.isNotEmpty()) {
        StoryViewer(
            // The order is held while open, so a change in the records cannot jump to another card.
            stories = remember { stories },
            start = openStory,
            // Held with the cards, so the chart and amounts always agree with the card text.
            forecast = remember { shownForecast },
            masked = masked,
            onSeen = { vm.markStorySeen("${it.id}:${shownForecast.today}", shownForecast.today.toString()) },
            onDismiss = { openStory = -1 },
            voice = vault.voice(),
        )
    }

    reviewingTx?.let { target ->
        ReviewTransactionBottomSheet(
            suggester = suggester,
            possibleDuplicate = remember(target.id, transactions) { PossibleDuplicates.find(target, transactions) },
            tx = target,
            accounts = accounts + allAccounts.removedAccountsOf(target),
            categories = categories,
            baseCurrency = currency,
            onDismiss = { reviewingTx = null },
            onDelete = { removed ->
                reviewingTx = null
                pendingDeleteConfirm = PendingDelete(
                    title = tr("Delete this payment?"),
                    message = tr("It is removed and any change to your account balance is undone."),
                ) { vm.deleteTransaction(removed.id) }
            },
            onSave = { txType, magMinor, accountId, transferTargetId, categoryId, categoryIdsCsv, spendingPurpose, merchant, note, labelsCsv, occurredAt ->
                vm.confirmOrUpdateTransaction(
                    txId = target.id,
                    txType = txType,
                    magnitudeMinor = magMinor,
                    currency = target.currency,
                    accountId = accountId,
                    transferAccountId = transferTargetId,
                    categoryId = categoryId,
                    categoryIdsCsv = categoryIdsCsv,
                    spendingPurpose = spendingPurpose,
                    merchant = merchant,
                    note = note,
                    labelsCsv = labelsCsv,
                    markConfirmed = true,
                    occurredAtEpochMs = occurredAt,
                )
                reviewingTx = null
            },
        )
    }
    ConfirmDeleteDialog(pendingDeleteConfirm) { pendingDeleteConfirm = null }
}

@Composable
private fun Amount(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, fontSize = 12.sp, color = MutedSlate)
        FitText(value, style = TabularStyle, fontSize = 16.sp, color = color, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun RecordRow(
    tx: TransactionEntity,
    category: CategoryEntity?,
    detail: String,
    masked: Boolean,
    onClick: () -> Unit,
) {
    val pending = tx.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIconBadge(
            iconKey = category?.iconKey ?: "category",
            tintHex = category?.colorHex ?: if (pending) "#D97706" else "#059669",
            size = 36.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                tx.merchant.ifBlank { category?.name ?: if (pending) tr("Unnamed payment") else tr("No description") },
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = SlateInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(detail, fontSize = 12.sp, color = MutedSlate, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tx.paymentAppName.isBlank()) SourceTagBadge(tx.sourceTag)
        }
        Text(
            MoneyFormatter.formatMinor(tx.amountMinor, tx.currency, showPlus = tx.txType == "INCOME", masked = masked),
            style = TabularStyle,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = when (tx.txType) {
                "INCOME" -> EmeraldDark
                "EXPENSE" -> RoseOutflow
                else -> SlateInk
            },
        )
    }
}

@Composable
private fun ProgressRow(
    name: String,
    value: String,
    detail: String,
    ratio: Float,
    color: Color,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(value, style = TabularStyle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { ratio.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
            color = color,
            trackColor = SlateTint,
            drawStopIndicator = {},
        )
        Spacer(Modifier.height(4.dp))
        Text(detail, style = TabularStyle, fontSize = 12.sp, color = MutedSlate)
    }
}
