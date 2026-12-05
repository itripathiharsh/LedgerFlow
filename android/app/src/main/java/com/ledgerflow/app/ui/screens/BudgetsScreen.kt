package com.ledgerflow.app.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.DatePickerModal
import androidx.compose.material3.minimumInteractiveComponentSize
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.PlannedSchedule
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.ui.components.CategoryIconBadge
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.SectionHeader
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.components.categoryIcon
import com.ledgerflow.app.ui.components.parseSliceColor
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.AmberSoft
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.RoseSoft
import com.ledgerflow.app.ui.theme.SkySoft
import com.ledgerflow.app.ui.theme.SkySync
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.TabularStyle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val goalColorChoices = listOf(
    "#059669",
    "#0284C7",
    "#D97706",
    "#14B8A6",
    "#E11D48",
    "#8B5CF6",
)

private val goalIconChoices = listOf(
    "savings" to "Goal",
    "home" to "Home",
    "flight" to "Travel",
    "school" to "Study",
    "shopping_bag" to "Gear",
    "directions_transit" to "Car",
    "medical_services" to "Health",
    "gift" to "Gift",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetsScreen(
    vm: LedgerViewModel,
    initialTab: Int = 0,
    addTrigger: Int = 0,
    onAddHandled: () -> Unit = {},
    onOpenDrawer: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    var pendingDeleteConfirm by remember { mutableStateOf<PendingDelete?>(null) }
    val budgets by vm.budgets.collectAsState()
    val planned by vm.plannedPayments.collectAsState()
    val savingsGoals by vm.savingsGoals.collectAsState()
    val transactions by vm.allTransactions.collectAsState()
    val categories by vm.categories.collectAsState()
    val allCategoriesLookup by vm.categoriesIncludingDeleted.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val vault by vm.vaultState.collectAsState()

    val baseCurrency = vault.baseCurrency
    val masked = vault.hideBalances
    val dayKey = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
    val monthStart = remember(dayKey) { vm.currentMonthStartEpochMs() }
    val monthEnd = remember(dayKey) { vm.currentMonthEndEpochMs() }
    val monthFraction = remember(dayKey) { vm.currentMonthFraction() }
    val daysLeft = remember(dayKey) { vm.daysLeftInMonthInclToday() }

    val progressList = remember(budgets, transactions, allCategoriesLookup, baseCurrency, monthStart, monthFraction) {
        AnalyticsCalculator.computeBudgets(budgets, transactions, baseCurrency, monthStart, monthFraction, allCategoriesLookup)
    }

    val totalLimit = remember(budgets, baseCurrency, allCategoriesLookup) {
        AnalyticsCalculator.computeTotalBudgetLimit(budgets, baseCurrency, allCategoriesLookup)
    }
    val categoryBudgetSum = remember(budgets, baseCurrency, allCategoriesLookup) {
        AnalyticsCalculator.computeCategoryBudgetSum(budgets, baseCurrency, allCategoriesLookup)
    }
    val totalSpent = remember(budgets, transactions, allCategoriesLookup, baseCurrency, monthStart) {
        AnalyticsCalculator.computeTotalBudgetedSpent(budgets, transactions, baseCurrency, monthStart, allCategoriesLookup)
    }
    val totalPlanned = remember(planned, baseCurrency, monthStart, monthEnd) {
        AnalyticsCalculator.computeMonthlyPlannedExpenseMinor(planned, baseCurrency, monthStart, monthEnd)
    }
    val safe = AnalyticsCalculator.computeSafeToSpend(totalLimit, totalSpent, totalPlanned, daysLeft)
    val netRemaining = safe.netRemainingMinor
    val leftInBudgets = netRemaining.coerceAtLeast(0L)
    val safeRemaining = safe.freeAfterBillsMinor
    val isOverTotalBudget = progressList.isNotEmpty() && netRemaining < 0L
    val dailySafe = safe.perDayMinor
    val overallCapBelowCategories = budgets.any { it.deletedAtEpochMs == null && it.categoryId == null } && categoryBudgetSum > totalLimit
    val allBudgetsOnTrack = progressList.isNotEmpty() && progressList.all { it.onTrack }

    val catMap = remember(allCategoriesLookup) { allCategoriesLookup.associateBy { it.id } }
    val accMap = remember(accounts) { accounts.associateBy { it.id } }
    val allAccounts by vm.accountsIncludingDeleted.collectAsState()
    var reassignBill by remember { mutableStateOf<PlannedPaymentEntity?>(null) }
    val dateFmt = remember { SimpleDateFormat("MMM d", I18n.dateLocale()) }
    val todayBounds = remember(dayKey) {
        val startCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = startCal.timeInMillis
        startCal.add(Calendar.DAY_OF_MONTH, 1)
        startMs to startCal.timeInMillis
    }

    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) } // 0=Budgets, 1=Goals, 2=Planned
    LaunchedEffect(initialTab) {
        selectedTab = initialTab.coerceIn(0, 2)
    }
    var showNewBudget by rememberSaveable { mutableStateOf(false) }
    var editingBudget by remember { mutableStateOf<BudgetEntity?>(null) }
    var showNewPlanned by rememberSaveable { mutableStateOf(false) }
    var showGoalEditor by rememberSaveable { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<SavingsGoalEntity?>(null) }
    var addFundsTarget by remember { mutableStateOf<SavingsGoalEntity?>(null) }
    var goalStatusFilter by remember { mutableStateOf("ACTIVE") }

    LaunchedEffect(addTrigger) {
        if (addTrigger > 0) {
            when (selectedTab) {
                1 -> {
                    editingGoal = null
                    showGoalEditor = true
                }
                2 -> showNewPlanned = true
                else -> showNewBudget = true
            }
            onAddHandled()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item {
            ScreenHeader(title = tr("Budgets & goals"), onNavigate = onOpenDrawer)
        }

        // Segmented switcher: Budgets | Goals | Planned
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = SlateTint, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(4.dp)) {
                    listOf(tr("Budgets"), tr("Goals"), tr("Planned")).forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Surface(
                            onClick = { selectedTab = idx },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) SurfaceCard else Color.Transparent,
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (active) SlateInk else MutedSlate)
                            }
                        }
                    }
                }
            }
        }

        when (selectedTab) {
            0 -> {
                if (progressList.isEmpty()) {
                    item {
                        CleanCard(padding = 18.dp) {
                            Text(
                                text = tr("Create your first monthly budget"),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = SlateInk,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tr("Set an overall spending cap or per-category limit to track daily safe spend."),
                                fontSize = 13.sp,
                                color = MutedSlate,
                            )
                            if (totalPlanned > 0L) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = tr("Upcoming planned bills: %s", MoneyFormatter.formatMinor(totalPlanned, baseCurrency, masked = masked)),
                                    style = TabularStyle,
                                    fontSize = 12.sp,
                                    color = SkySync,
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = { showNewBudget = true },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(tr("Create Budget"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                } else {
                    // Safe-to-Spend Hero Card (strictly shown when at least 1 budget exists)
                    item {
                        CleanCard(padding = 16.dp) {
                            Text(tr("Monthly Safe-to-Spend"), fontSize = 12.sp, color = MutedSlate, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            StatusPill(
                                text = when {
                                    isOverTotalBudget -> tr("Over monthly budget")
                                    allBudgetsOnTrack -> tr("Within monthly budget pace")
                                    else -> tr("Ahead of monthly budget pace")
                                },
                                containerColor = when {
                                    isOverTotalBudget -> RoseSoft
                                    allBudgetsOnTrack -> EmeraldSoft
                                    else -> AmberSoft
                                },
                                contentColor = when {
                                    isOverTotalBudget -> RoseOutflow
                                    allBudgetsOnTrack -> EmeraldDark
                                    else -> AmberWarn
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (isOverTotalBudget) {
                                    tr("%s over", MoneyFormatter.formatMinor(abs(netRemaining), baseCurrency, masked = masked))
                                } else {
                                    tr("%s left", MoneyFormatter.formatMinor(leftInBudgets, baseCurrency, masked = masked))
                                },
                                style = TabularStyle,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isOverTotalBudget) RoseOutflow else SlateInk,
                            )
                            Text(
                                text = if (isOverTotalBudget) {
                                    tr("Monthly spending exceeded budgeted limit by %s", MoneyFormatter.formatMinor(abs(netRemaining), baseCurrency, masked = masked))
                                } else {
                                    tr("%s / day for %s days (today included), after upcoming bills", MoneyFormatter.formatMinor(dailySafe, baseCurrency, masked = masked), daysLeft)
                                },
                                style = TabularStyle,
                                fontSize = 12.sp,
                                color = MutedSlate,
                            )
                            if (overallCapBelowCategories) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = tr("Your category budgets add up to more than the overall budget. The overall budget is the limit"),
                                    fontSize = 11.sp,
                                    color = AmberWarn,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            val sumAll = totalSpent + totalPlanned + safeRemaining
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(SlateTint),
                            ) {
                                if (sumAll > 0L) {
                                    if (totalSpent > 0L) Box(Modifier.weight(totalSpent.toFloat()).fillMaxHeight().background(LedgerThemeColors.chartSeries[1]))
                                    if (totalPlanned > 0L) Box(Modifier.weight(totalPlanned.toFloat()).fillMaxHeight().background(LedgerThemeColors.chartSeries[2]))
                                    if (safeRemaining > 0L) Box(Modifier.weight(safeRemaining.toFloat()).fillMaxHeight().background(EmeraldPrimary))
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(tr("Spent %s", MoneyFormatter.formatMinor(totalSpent, baseCurrency, masked = masked)), fontSize = 11.sp, color = SlateInk)
                                Text(tr("Bills %s", MoneyFormatter.formatMinor(totalPlanned, baseCurrency, masked = masked)), fontSize = 11.sp, color = SkySync)
                                Text(tr("Free after bills %s", MoneyFormatter.formatMinor(safeRemaining, baseCurrency, masked = masked)), fontSize = 11.sp, color = EmeraldDark)
                            }
                        }
                    }

                    item {
                        SectionHeader(title = tr("Active budgets (%s)", progressList.size))
                    }

                    items(progressList, key = { it.budget.id }) { bp ->
                        val cat = catMap[bp.budget.categoryId]
                        val limitBase = FxConverter.convertMinor(bp.budget.limitMinor, bp.budget.currency, baseCurrency)
                        val isOver = bp.remainingMinor < 0L
                        CleanCard(padding = 16.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CategoryIconBadge(cat?.iconKey ?: "category", cat?.colorHex ?: "#059669", size = 38.dp)
                                    Column {
                                        Text(bp.budget.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                                        Text(
                                            text = tr("%s of %s", MoneyFormatter.formatMinor(bp.spentMinor, baseCurrency, masked = masked), MoneyFormatter.formatMinor(limitBase, baseCurrency, masked = masked)),
                                            style = TabularStyle,
                                            fontSize = 12.sp,
                                            color = MutedSlate,
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (isOver) {
                                            tr("%s over", MoneyFormatter.formatMinor(abs(bp.remainingMinor), baseCurrency, masked = masked))
                                        } else {
                                            tr("%s left", MoneyFormatter.formatMinor(bp.remainingMinor, baseCurrency, masked = masked))
                                        },
                                        style = TabularStyle,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isOver) RoseOutflow else if (bp.onTrack) EmeraldDark else AmberWarn,
                                    )
                                    Text("${(bp.ratio * 100).toInt()}%", style = TabularStyle, fontSize = 11.sp, color = MutedSlate)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { bp.ratio.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = if (isOver) RoseOutflow else if (bp.onTrack) EmeraldPrimary else AmberWarn,
                                trackColor = SlateTint,
                                drawStopIndicator = {},
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusPill(
                                    text = if (isOver) tr("Over budget") else if (bp.onTrack) tr("On track") else tr("Ahead of pace"),
                                    containerColor = if (isOver) RoseSoft else if (bp.onTrack) EmeraldSoft else AmberSoft,
                                    contentColor = if (isOver) RoseOutflow else if (bp.onTrack) EmeraldDark else AmberWarn,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(tr("%s%% of month gone", (monthFraction * 100).toInt()), fontSize = 12.sp, color = MutedSlate)
                                    IconButton(onClick = { editingBudget = bp.budget }) {
                                        Icon(
                                            Icons.Outlined.Edit,
                                            contentDescription = tr("Edit %s", bp.budget.name),
                                            tint = MutedSlate,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            pendingDeleteConfirm = PendingDelete(
                                                title = tr("Remove \"%s\"?", bp.budget.name),
                                                message = tr("The budget is removed. Your transactions are not affected."),
                                                confirmLabel = tr("Remove"),
                                            ) { vm.deleteBudget(bp.budget.id) }
                                        },
                                    ) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = tr("Remove %s", bp.budget.name),
                                            tint = MutedSlate,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                val filteredGoals = savingsGoals.filter { it.status == goalStatusFilter }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val activeCount = savingsGoals.count { it.status == "ACTIVE" }
                        val pausedCount = savingsGoals.count { it.status == "PAUSED" }
                        val reachedCount = savingsGoals.count { it.status == "REACHED" }
                        listOf(
                            Triple("ACTIVE", tr("Active (%s)", activeCount), activeCount),
                            Triple("PAUSED", tr("Paused (%s)", pausedCount), pausedCount),
                            Triple("REACHED", tr("Reached (%s)", reachedCount), reachedCount),
                        ).forEach { (key, label, _) ->
                            FilterChip(
                                selected = goalStatusFilter == key,
                                onClick = { goalStatusFilter = key },
                                label = { Text(label, fontSize = 12.sp) },
                            )
                        }
                    }
                }

                item {
                    SectionHeader(title = tr("Savings goals (%s)", filteredGoals.size))
                }

                if (filteredGoals.isEmpty()) {
                    item {
                        CleanCard(padding = 22.dp) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                CategoryIconBadge("savings", "#059669", size = 54.dp)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = when (goalStatusFilter) {
                                        "PAUSED" -> tr("No paused goals")
                                        "REACHED" -> tr("No reached goals yet")
                                        else -> tr("Save for your goals")
                                    },
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateInk,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = when (goalStatusFilter) {
                                        "PAUSED" -> tr("Paused goals keep your progress saved until you are ready to resume.")
                                        "REACHED" -> tr("Keep contributing to active goals and they move here once target is met.")
                                        else -> tr("Set a target for your Emergency Fund, New Laptop, or trip and track contributions.")
                                    },
                                    fontSize = 13.sp,
                                    color = MutedSlate,
                                )
                                if (goalStatusFilter == "ACTIVE") {
                                    Spacer(Modifier.height(14.dp))
                                    Button(
                                        onClick = {
                                            editingGoal = null
                                            showGoalEditor = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text(tr("+ New Goal"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(filteredGoals, key = { it.id }) { goal ->
                        val gp = AnalyticsCalculator.computeGoalProgress(goal, baseCurrency)
                        val accentColor = parseSliceColor(goal.colorHex, EmeraldPrimary)
                        val linkedAcc = goal.linkedAccountId?.let { accMap[it] }
                        val metaLine = listOfNotNull(
                            linkedAcc?.name,
                            goal.targetDateEpochMs?.let { tr("Target %s", dateFmt.format(Date(it))) },
                        ).joinToString(" • ")

                        CleanCard(
                            padding = 16.dp,
                            onClick = {
                                editingGoal = goal
                                showGoalEditor = true
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    CategoryIconBadge(goal.iconKey, goal.colorHex, size = 40.dp)
                                    Column {
                                        Text(
                                            text = goal.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SlateInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (metaLine.isNotEmpty()) {
                                            Text(metaLine, fontSize = 11.sp, color = MutedSlate)
                                        }
                                    }
                                }
                                StatusPill(
                                    text = "${gp.percent}%",
                                    containerColor = if (goal.status == "REACHED") EmeraldSoft else SlateTint,
                                    contentColor = if (goal.status == "REACHED") EmeraldDark else SlateInk,
                                )
                            }

                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = { gp.ratio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = accentColor,
                                trackColor = SlateTint,
                                drawStopIndicator = {},
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${MoneyFormatter.formatMinor(gp.savedBaseMinor, baseCurrency, masked = masked)} / ${MoneyFormatter.formatMinor(gp.targetBaseMinor, baseCurrency, masked = masked)}",
                                    style = TabularStyle,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SlateInk,
                                )
                                Text(
                                    text = if (gp.remainingBaseMinor == 0L) tr("Target reached!") else tr("%s left", MoneyFormatter.formatMinor(gp.remainingBaseMinor, baseCurrency, masked = masked)),
                                    style = TabularStyle,
                                    fontSize = 12.sp,
                                    color = if (gp.remainingBaseMinor == 0L) EmeraldDark else MutedSlate,
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (goal.status != "REACHED") {
                                        TextButton(
                                            onClick = { vm.setGoalPaused(goal.id, goal.status != "PAUSED") },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = if (goal.status == "PAUSED") tr("Resume") else tr("Pause"),
                                                fontSize = 12.sp,
                                                color = MutedSlate,
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            pendingDeleteConfirm = PendingDelete(
                                                title = tr("Remove \"%s\"?", goal.name),
                                                message = tr("The goal and its progress are removed. Money already put in stays in your records as ordinary expenses."),
                                                confirmLabel = tr("Remove"),
                                            ) { vm.deleteSavingsGoal(goal.id) }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(tr("Remove"), fontSize = 12.sp, color = RoseOutflow)
                                    }
                                }
                                if (goal.status != "REACHED") {
                                    OutlinedButton(
                                        onClick = { addFundsTarget = goal },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.45f)),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                        modifier = Modifier.minimumInteractiveComponentSize().height(32.dp),
                                    ) {
                                        Text(tr("+ Add Funds"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = EmeraldPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                item {
                    SectionHeader(title = tr("Scheduled bills and income (%s)", planned.size))
                }
                // Planned Payments Timeline
                if (planned.isEmpty()) {
                    item {
                        CleanCard(padding = 18.dp) {
                            Text(tr("No planned bills"), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = SlateInk)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                tr("Schedule rent, utilities, EMI, or recurring income to track due dates."),
                                fontSize = 13.sp,
                                color = MutedSlate,
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = { showNewPlanned = true },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(tr("Add Planned Bill"), fontSize = 13.sp)
                            }
                        }
                    }
                } else {
                    val (todayStartMs, tomorrowStartMs) = todayBounds
                    items(planned, key = { it.id }) { p ->
                        val cat = catMap[p.categoryId]
                        val linkedAcc = accMap[p.accountId]
                        val removedAcc = allAccounts.firstOrNull { it.id == p.accountId && it.deletedAtEpochMs != null }
                        val isIncome = p.txType.equals("INCOME", ignoreCase = true)
                        val isOverdue = p.nextDueAtEpochMs < todayStartMs
                        val isDueToday = p.nextDueAtEpochMs in todayStartMs until tomorrowStartMs
                        val dueText = when {
                            isOverdue -> tr("Overdue • %s", dateFmt.format(Date(p.nextDueAtEpochMs)))
                            isDueToday -> tr("Due Today")
                            else -> tr("Due %s", dateFmt.format(Date(p.nextDueAtEpochMs)))
                        }
                        val dueBg = when {
                            isOverdue -> RoseSoft
                            isDueToday -> AmberSoft
                            else -> SkySoft
                        }
                        val dueFg = when {
                            isOverdue -> RoseOutflow
                            isDueToday -> AmberWarn
                            else -> SkySync
                        }
                        CleanCard(padding = 14.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    CategoryIconBadge(cat?.iconKey ?: if (isIncome) "payments" else "home", cat?.colorHex ?: if (isIncome) "#059669" else "#0284C7", size = 38.dp)
                                    Column {
                                        Text(p.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
                                        Text(
                                            text = listOfNotNull(
                                                linkedAcc?.name,
                                                p.cadence.lowercase().replaceFirstChar { it.uppercase() },
                                            ).joinToString(" • "),
                                            fontSize = 11.sp,
                                            color = MutedSlate,
                                        )
                                        if (removedAcc != null || p.accountId.isNullOrBlank()) {
                                            TextButton(
                                                onClick = { reassignBill = p },
                                                contentPadding = PaddingValues(horizontal = 0.dp),
                                            ) {
                                                Text(
                                                    removedAcc?.let { tr("\"%s\" was removed. Choose account", it.name) }
                                                        ?: tr("No account. Choose one"),
                                                    fontSize = 12.sp,
                                                    color = RoseOutflow,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        StatusPill(dueText, dueBg, dueFg)
                                        val waiting = PlannedSchedule.waiting(p, System.currentTimeMillis())
                                        if (waiting.isNotEmpty() && removedAcc == null && !p.accountId.isNullOrBlank()) {
                                            TextButton(
                                                onClick = { vm.askAboutDuePayments(p.id) },
                                                contentPadding = PaddingValues(horizontal = 0.dp),
                                            ) {
                                                Text(
                                                    tr("%s waiting for your OK", countOf(waiting.size, "payment")),
                                                    fontSize = 12.sp,
                                                    color = RoseOutflow,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = MoneyFormatter.formatMinor(
                                            if (isIncome) p.amountMinor else -p.amountMinor,
                                            p.currency,
                                            showPlus = isIncome,
                                            masked = masked,
                                        ),
                                        style = TabularStyle,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isIncome) EmeraldDark else SlateInk,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(onClick = { vm.payPlannedNow(p.id, p.nextDueAtEpochMs) }) {
                                    Text(tr("Record"), fontSize = 13.sp, color = EmeraldPrimary)
                                }
                                TextButton(onClick = { vm.skipPlannedPayment(p.id, p.nextDueAtEpochMs) }) {
                                    Text(tr("Skip"), fontSize = 13.sp, color = MutedSlate)
                                }
                                Spacer(Modifier.weight(1f))
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .toggleable(
                                            value = p.autoPay,
                                            role = Role.Switch,
                                            onValueChange = { vm.togglePlannedAutoPay(p.id, it) },
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(tr("Auto-pay"), fontSize = 12.sp, color = MutedSlate)
                                    Switch(checked = p.autoPay, onCheckedChange = null)
                                }
                                IconButton(
                                    onClick = {
                                        pendingDeleteConfirm = PendingDelete(
                                            title = tr("Delete \"%s\"?", p.title),
                                            message = tr("This scheduled item is removed. Payments already recorded stay."),
                                        ) { vm.deletePlannedPayment(p.id) }
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = tr("Delete planned bill"),
                                        tint = RoseOutflow,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val autoPayDecision by vm.autoPayDecision.collectAsState()
    autoPayDecision?.let { decision ->
        val each = MoneyFormatter.formatMinor(decision.amountMinor, decision.currency, masked = masked)
        AlertDialog(
            onDismissRequest = { vm.dismissAutoPayDecision() },
            title = { Text(tr("%s already due", countOf(decision.count, "payment"))) },
            text = {
                Text(
                    tr("\"%s\" has %s up to today, %s each. Record them only if the money really moved. Skipping records nothing and moves to the next due date.", decision.title, countOf(decision.count, "due date"), each),
                    color = MutedSlate,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = { vm.resolveAutoPayDecision(record = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Record %s", decision.count)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.dismissAutoPayDecision() }) { Text(tr("Cancel")) }
                    TextButton(onClick = { vm.resolveAutoPayDecision(record = false) }) { Text(tr("Skip")) }
                }
            },
        )
    }

    reassignBill?.let { bill ->
        AlertDialog(
            onDismissRequest = { reassignBill = null },
            title = { Text(tr("Account for %s", bill.title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (accounts.isEmpty()) Text(tr("Add an account first."), color = MutedSlate, fontSize = 13.sp)
                    accounts.forEach { acc ->
                        TextButton(
                            onClick = {
                                vm.assignPlannedAccount(bill.id, acc.id)
                                reassignBill = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(acc.name, color = SlateInk) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { reassignBill = null }) { Text(tr("Cancel")) } },
        )
    }

    editingBudget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.name) }
        var amount by remember(target.id) {
            mutableStateOf(MoneyFormatter.formatEditableDecimal(target.limitMinor, target.currency))
        }
        val parsedLimit = MoneyFormatter.parseDecimalToMinor(amount, target.currency) ?: 0L
        AlertDialog(
            onDismissRequest = { editingBudget = null },
            title = { Text(tr("Edit Budget")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(tr("Budget Name")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = MoneyFormatter.sanitizeDecimalInput(it, target.currency, allowNegative = false) },
                        label = { Text(tr("Limit (%s)", target.currency)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = parsedLimit > 0L && name.isNotBlank(),
                    onClick = {
                        vm.updateBudget(target.id, name, parsedLimit)
                        editingBudget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { editingBudget = null }) { Text(tr("Cancel")) } },
        )
    }

    if (showNewBudget) {
        var name by rememberSaveable { mutableStateOf("") }
        var amount by rememberSaveable { mutableStateOf("") }
        var selectedCatId by rememberSaveable { mutableStateOf<String?>(null) }
        var showBudgetCatPicker by rememberSaveable { mutableStateOf(false) }
        val parsedLimit = MoneyFormatter.parseDecimalToMinor(amount, baseCurrency) ?: 0L
        // The preview counts exactly as the budget will once it exists.
        val existingCatSpent = remember(transactions, selectedCatId, baseCurrency, monthStart, catMap) {
            val preview = BudgetEntity(
                id = "preview", categoryId = selectedCatId, name = "preview", limitMinor = 1L,
                currency = baseCurrency, createdAtEpochMs = 0L, updatedAtEpochMs = 0L,
            )
            AnalyticsCalculator.computeBudgets(
                listOf(preview), transactions, baseCurrency, monthStart, 0f, catMap.values.toList(),
            ).first().spentMinor
        }

        AlertDialog(
            onDismissRequest = { showNewBudget = false },
            title = { Text(tr("Create Monthly Budget")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(tr("Budget Name")) },
                        placeholder = { Text(selectedCatId?.let { catMap[it]?.name } ?: tr("Monthly Budget")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = MoneyFormatter.sanitizeDecimalInput(it, baseCurrency, allowNegative = false) },
                        label = { Text(tr("Limit (%s)", baseCurrency)) },
                        placeholder = { Text(if (baseCurrency == "JPY") "0" else "0.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    if (amount.isNotBlank() && parsedLimit <= 0L) {
                        Text(tr("Enter a positive budget limit greater than 0."), fontSize = 11.sp, color = RoseOutflow)
                    }
                    com.ledgerflow.app.ui.components.HierarchicalCategorySelectorField(
                        label = tr("Budget Scope (includes nested subcategories)"),
                        selectedCategoryId = selectedCatId,
                        allCategories = categories,
                        nullOptionLabel = tr("All Categories (Overall)"),
                        onClick = { showBudgetCatPicker = true },
                    )
                    if (existingCatSpent > 0L) {
                        val scopeLabel = selectedCatId?.let { catMap[it]?.name } ?: tr("all expenses")
                        Text(
                            text = if (parsedLimit in 1L until existingCatSpent) {
                                tr("Already spent %s on %s this month (%s over this limit).", MoneyFormatter.formatMinor(existingCatSpent, baseCurrency), scopeLabel, MoneyFormatter.formatMinor(existingCatSpent - parsedLimit, baseCurrency))
                            } else {
                                tr("Already spent %s on %s this month.", MoneyFormatter.formatMinor(existingCatSpent, baseCurrency), scopeLabel)
                            },
                            fontSize = 11.sp,
                            color = if (parsedLimit in 1L until existingCatSpent) AmberWarn else MutedSlate,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = parsedLimit > 0L,
                    onClick = {
                        vm.addBudget(
                            name = name.ifBlank { selectedCatId?.let { catMap[it]?.name } ?: "Monthly Budget" },
                            categoryId = selectedCatId,
                            limitMinor = parsedLimit,
                            currency = baseCurrency,
                        )
                        showNewBudget = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Create")) }
            },
            dismissButton = { TextButton(onClick = { showNewBudget = false }) { Text(tr("Cancel")) } },
        )

        if (showBudgetCatPicker) {
            com.ledgerflow.app.ui.components.HierarchicalCategoryPickerSheet(
                title = tr("Select Budget Scope"),
                categories = categories,
                kindFilter = "EXPENSE",
                selectedIds = listOfNotNull(selectedCatId).toSet(),
                multiSelect = false,
                nullOptionLabel = tr("All Categories (Overall)"),
                nullSelected = selectedCatId == null,
                onSelectNull = { selectedCatId = null },
                onSelectSingle = { selectedCatId = it.id },
                onDismiss = { showBudgetCatPicker = false },
            )
        }
    }

    if (showNewPlanned) {
        var title by rememberSaveable { mutableStateOf("") }
        var amount by rememberSaveable { mutableStateOf("") }
        var txType by remember { mutableStateOf("EXPENSE") }
        var cadence by remember { mutableStateOf("MONTHLY") }
        var startMode by remember { mutableStateOf("CYCLE") } // TODAY, PLUS_7D, CYCLE, CUSTOM
        var customStart by rememberSaveable { mutableStateOf<Long?>(null) }
        var showStartPicker by rememberSaveable { mutableStateOf(false) }
        var autoPay by rememberSaveable { mutableStateOf(false) }
        var showPlannedCatPicker by rememberSaveable { mutableStateOf(false) }
        var selectedAccountId by remember(accounts) {
            mutableStateOf(
                accounts.firstOrNull { !AccountTypeCatalog.isLiability(it.accountType) }?.id
                    ?: accounts.firstOrNull()?.id
            )
        }
        val filteredCats = remember(categories, txType) {
            categories.filter { it.kind == txType }
        }
        var selectedCatId by remember(txType, filteredCats) {
            mutableStateOf(
                filteredCats.firstOrNull { it.name.equals("Housing & Bills", ignoreCase = true) && txType == "EXPENSE" }?.id
                    ?: filteredCats.firstOrNull { it.kind == txType }?.id
                    ?: filteredCats.firstOrNull()?.id
            )
        }
        val parsedAmount = MoneyFormatter.parseDecimalToMinor(amount, baseCurrency) ?: 0L

        AlertDialog(
            onDismissRequest = { showNewPlanned = false },
            title = { Text(tr("New Scheduled Payment")) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = txType == "EXPENSE", onClick = { txType = "EXPENSE" }, label = { Text(tr("Bill / Expense"), fontSize = 11.sp) })
                        FilterChip(selected = txType == "INCOME", onClick = { txType = "INCOME" }, label = { Text(tr("Scheduled Income"), fontSize = 11.sp) })
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(if (txType == "INCOME") tr("Income Name") else tr("Bill Name")) },
                        placeholder = { Text(if (txType == "INCOME") tr("e.g. Monthly Salary") else tr("e.g. Rent, Wifi, Home EMI")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = MoneyFormatter.sanitizeDecimalInput(it, baseCurrency, allowNegative = false) },
                        label = { Text(tr("Amount (%s)", baseCurrency)) },
                        placeholder = { Text(if (baseCurrency == "JPY") "0" else "0.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    if (amount.isNotBlank() && parsedAmount <= 0L) {
                        Text(tr("Enter a positive amount greater than 0."), fontSize = 11.sp, color = RoseOutflow)
                    }
                    Text(tr("Account"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        accounts.forEach { acc ->
                            FilterChip(
                                selected = selectedAccountId == acc.id,
                                onClick = { selectedAccountId = acc.id },
                                label = { Text(acc.name, fontSize = 11.sp) },
                            )
                        }
                    }
                    com.ledgerflow.app.ui.components.HierarchicalCategorySelectorField(
                        label = tr("Category"),
                        selectedCategoryId = selectedCatId,
                        allCategories = categories,
                        nullOptionLabel = tr("Select category"),
                        onClick = { showPlannedCatPicker = true },
                    )
                    Text(tr("Repeat Cadence"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("WEEKLY", "MONTHLY", "YEARLY").forEach { c ->
                            FilterChip(selected = cadence == c, onClick = { cadence = c }, label = { Text(when (c) { "WEEKLY" -> tr("Weekly"); "YEARLY" -> tr("Yearly"); else -> tr("Monthly") }, fontSize = 11.sp) })
                        }
                    }
                    Text(tr("First Due Date"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val cycleLabel = when (cadence) {
                            "WEEKLY" -> tr("In 1 Week")
                            "YEARLY" -> tr("In 1 Year")
                            else -> tr("In 1 Month")
                        }
                        FilterChip(selected = startMode == "TODAY", onClick = { startMode = "TODAY" }, label = { Text(tr("Today"), fontSize = 11.sp) })
                        FilterChip(selected = startMode == "PLUS_7D", onClick = { startMode = "PLUS_7D" }, label = { Text(tr("+7 Days"), fontSize = 11.sp) })
                        FilterChip(selected = startMode == "CYCLE", onClick = { startMode = "CYCLE" }, label = { Text(cycleLabel, fontSize = 11.sp) })
                        FilterChip(
                            selected = startMode == "CUSTOM",
                            onClick = { showStartPicker = true },
                            label = {
                                val picked = customStart?.let {
                                    SimpleDateFormat("MMM d, yyyy", I18n.dateLocale()).format(Date(it))
                                }
                                Text(picked ?: tr("Pick date"), fontSize = 11.sp)
                            },
                        )
                    }
                    if (showStartPicker) {
                        DatePickerModal(
                            initialEpochMs = customStart ?: System.currentTimeMillis(),
                            onPicked = {
                                customStart = it
                                startMode = "CUSTOM"
                            },
                            onDismiss = { showStartPicker = false },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr("Auto-Pay when due"), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = SlateInk)
                            Text(tr("Posts on its due date, even if the app is closed (your phone may take a few hours to catch up)"), fontSize = 10.sp, color = MutedSlate)
                        }
                        Switch(
                            checked = autoPay,
                            onCheckedChange = { autoPay = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = EmeraldPrimary),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && parsedAmount > 0L,
                    onClick = {
                        val now = System.currentTimeMillis()
                        val firstDueMs = when (startMode) {
                            "TODAY" -> now
                            "PLUS_7D" -> now + 7L * 86_400_000L
                            "CUSTOM" -> customStart ?: now
                            else -> AnalyticsCalculator.advanceDueDate(now, cadence)
                        }
                        vm.addPlannedPayment(
                            title = title,
                            amountMinor = parsedAmount,
                            currency = baseCurrency,
                            accountId = selectedAccountId,
                            categoryId = selectedCatId,
                            cadence = cadence,
                            txType = txType,
                            nextDueAtEpochMs = firstDueMs,
                            autoPay = autoPay,
                        )
                        showNewPlanned = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { showNewPlanned = false }) { Text(tr("Cancel")) } },
        )

        if (showPlannedCatPicker) {
            com.ledgerflow.app.ui.components.HierarchicalCategoryPickerSheet(
                title = tr("Select Category"),
                categories = categories,
                kindFilter = txType,
                selectedIds = listOfNotNull(selectedCatId).toSet(),
                multiSelect = false,
                onSelectSingle = { selectedCatId = it.id },
                onDismiss = { showPlannedCatPicker = false },
            )
        }
    }

    if (showGoalEditor) {
        GoalEditorBottomSheet(
            existing = editingGoal,
            baseCurrency = editingGoal?.currency ?: baseCurrency,
            accounts = accounts,
            onDismiss = {
                showGoalEditor = false
                editingGoal = null
            },
            onSave = { name, targetMinor, savedMinor, targetDateMs, iconKey, colorHex, linkedAccId ->
                val cur = editingGoal
                if (cur == null) {
                    vm.addSavingsGoal(
                        name = name,
                        targetAmountMinor = targetMinor,
                        alreadySavedMinor = savedMinor,
                        currency = baseCurrency,
                        targetDateEpochMs = targetDateMs,
                        iconKey = iconKey,
                        colorHex = colorHex,
                        linkedAccountId = linkedAccId,
                    )
                } else {
                    vm.updateSavingsGoal(
                        goalId = cur.id,
                        name = name,
                        targetAmountMinor = targetMinor,
                        alreadySavedMinor = savedMinor,
                        targetDateEpochMs = targetDateMs,
                        iconKey = iconKey,
                        colorHex = colorHex,
                        linkedAccountId = linkedAccId,
                    )
                }
                showGoalEditor = false
                editingGoal = null
            },
            onDelete = { id ->
                pendingDeleteConfirm = PendingDelete(
                    title = tr("Remove this goal?"),
                    message = tr("The goal and its progress are removed. Money already put in stays in your records as ordinary expenses."),
                    confirmLabel = tr("Remove"),
                ) {
                    vm.deleteSavingsGoal(id)
                    showGoalEditor = false
                    editingGoal = null
                }
            },
        )
    }

    addFundsTarget?.let { target ->
        AddGoalFundsBottomSheet(
            goal = target,
            accounts = accounts,
            onDismiss = { addFundsTarget = null },
            onConfirm = { amountMinor, accountId, deduct ->
                vm.addGoalFunds(target.id, amountMinor, accountId, deduct)
                addFundsTarget = null
            },
        )
    }
    ConfirmDeleteDialog(pendingDeleteConfirm) { pendingDeleteConfirm = null }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun GoalEditorBottomSheet(
    existing: SavingsGoalEntity?,
    baseCurrency: String,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        targetMinor: Long,
        savedMinor: Long,
        targetDateMs: Long?,
        iconKey: String,
        colorHex: String,
        linkedAccountId: String?,
    ) -> Unit,
    onDelete: (String) -> Unit,
) {
    val isEdit = existing != null
    fun formatInitial(minor: Long): String {
        if (minor <= 0L) return ""
        val div = if (baseCurrency.equals("JPY", ignoreCase = true)) 1.0 else 100.0
        return if (baseCurrency.equals("JPY", ignoreCase = true)) minor.toString()
        else String.format(Locale.US, "%.2f", minor / div)
    }

    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var targetText by remember(existing) { mutableStateOf(formatInitial(existing?.targetAmountMinor ?: 0L)) }
    var savedText by remember(existing) { mutableStateOf(formatInitial(existing?.savedAmountMinor ?: 0L)) }
    var selectedIcon by remember(existing) { mutableStateOf(existing?.iconKey ?: "savings") }
    var selectedColor by remember(existing) { mutableStateOf(existing?.colorHex ?: "#059669") }
    var linkedAccountId by remember(existing, accounts) {
        mutableStateOf(existing?.linkedAccountId?.takeIf { id -> accounts.any { it.id == id } })
    }
    var deadlineMode by remember(existing) {
        mutableStateOf(if (existing?.targetDateEpochMs != null) "KEEP" else "NONE")
    }
    var customDeadline by rememberSaveable(existing) { mutableStateOf<Long?>(null) }
    var showDeadlinePicker by rememberSaveable { mutableStateOf(false) }
    val parsedTarget = MoneyFormatter.parseDecimalToMinor(targetText, baseCurrency) ?: 0L
    val parsedSaved = MoneyFormatter.parseDecimalToMinor(savedText, baseCurrency) ?: 0L
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", I18n.dateLocale()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceCard,
        contentColor = SlateInk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (isEdit) tr("Edit Savings Goal") else tr("New Savings Goal"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SlateInk)

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(tr("Goal Name")) },
                placeholder = { Text(tr("e.g. Emergency Fund, New Laptop")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
            OutlinedTextField(
                value = targetText,
                onValueChange = { targetText = MoneyFormatter.sanitizeDecimalInput(it, baseCurrency, allowNegative = false) },
                label = { Text(tr("Target Amount (%s)", baseCurrency)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
            OutlinedTextField(
                value = savedText,
                onValueChange = { savedText = MoneyFormatter.sanitizeDecimalInput(it, baseCurrency, allowNegative = false) },
                label = { Text(tr("Already Saved (%s)", baseCurrency)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

            Text(tr("Target Date (Optional)"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = deadlineMode == "NONE", onClick = { deadlineMode = "NONE" }, label = { Text(tr("No deadline"), fontSize = 11.sp) })
                if (existing?.targetDateEpochMs != null) {
                    FilterChip(
                        selected = deadlineMode == "KEEP",
                        onClick = { deadlineMode = "KEEP" },
                        label = { Text(dateFmt.format(Date(existing.targetDateEpochMs)), fontSize = 11.sp) },
                    )
                }
                FilterChip(selected = deadlineMode == "M3", onClick = { deadlineMode = "M3" }, label = { Text(tr("+3 Months"), fontSize = 11.sp) })
                FilterChip(selected = deadlineMode == "M6", onClick = { deadlineMode = "M6" }, label = { Text(tr("+6 Months"), fontSize = 11.sp) })
                FilterChip(selected = deadlineMode == "Y1", onClick = { deadlineMode = "Y1" }, label = { Text(tr("+1 Year"), fontSize = 11.sp) })
                FilterChip(
                    selected = deadlineMode == "CUSTOM",
                    onClick = { showDeadlinePicker = true },
                    label = { Text(customDeadline?.let { dateFmt.format(Date(it)) } ?: tr("Pick date"), fontSize = 11.sp) },
                )
            }
            if (showDeadlinePicker) {
                DatePickerModal(
                    initialEpochMs = customDeadline ?: existing?.targetDateEpochMs ?: System.currentTimeMillis(),
                    onPicked = {
                        customDeadline = it
                        deadlineMode = "CUSTOM"
                    },
                    onDismiss = { showDeadlinePicker = false },
                )
            }

            Text(tr("Icon & Accent"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                goalIconChoices.forEach { (key, english) ->
                    val label = tr(english)
                    val active = selectedIcon == key
                    Surface(
                        onClick = { selectedIcon = key },
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) EmeraldSoft else SlateTint,
                        border = if (active) BorderStroke(1.dp, EmeraldPrimary) else null,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = categoryIcon(key),
                                contentDescription = null,
                                tint = if (active) EmeraldDark else SlateInk,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(label, fontSize = 11.sp, color = if (active) EmeraldDark else SlateInk)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                goalColorChoices.forEach { hex ->
                    val selected = selectedColor.equals(hex, ignoreCase = true)
                    val col = runCatching { Color(hex.toColorInt()) }.getOrDefault(EmeraldPrimary)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(col)
                            .border(if (selected) 2.5.dp else 0.dp, if (selected) SlateInk else Color.Transparent, CircleShape)
                            .clickable { selectedColor = hex },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(Icons.Outlined.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Text(tr("Default source account (Optional)"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = linkedAccountId == null, onClick = { linkedAccountId = null }, label = { Text(tr("None"), fontSize = 11.sp) })
                accounts.forEach { acc ->
                    FilterChip(selected = linkedAccountId == acc.id, onClick = { linkedAccountId = acc.id }, label = { Text(acc.name, fontSize = 11.sp) })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (existing != null) {
                    TextButton(onClick = { onDelete(existing.id) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = RoseOutflow, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Delete"), color = RoseOutflow)
                    }
                } else {
                    TextButton(onClick = onDismiss) { Text(tr("Cancel")) }
                }

                Button(
                    enabled = name.isNotBlank() && parsedTarget > 0L,
                    onClick = {
                        val cal = Calendar.getInstance()
                        val targetMs = when (deadlineMode) {
                            "M3" -> cal.apply { add(Calendar.MONTH, 3) }.timeInMillis
                            "M6" -> cal.apply { add(Calendar.MONTH, 6) }.timeInMillis
                            "Y1" -> cal.apply { add(Calendar.YEAR, 1) }.timeInMillis
                            "KEEP" -> existing?.targetDateEpochMs
                            "CUSTOM" -> customDeadline
                            else -> null
                        }
                        onSave(name, parsedTarget, parsedSaved, targetMs, selectedIcon, selectedColor, linkedAccountId)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(if (isEdit) tr("Save Goal") else tr("Create Goal"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddGoalFundsBottomSheet(
    goal: SavingsGoalEntity,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onConfirm: (amountMinor: Long, accountId: String?, deductFromAccount: Boolean) -> Unit,
) {
    val remaining = (goal.targetAmountMinor - goal.savedAmountMinor).coerceAtLeast(0L)
    var amountText by rememberSaveable(goal) { mutableStateOf("") }
    var selectedAccountId by remember(goal, accounts) {
        mutableStateOf(goal.linkedAccountId?.takeIf { id -> accounts.any { it.id == id } })
    }
    var deductFromAccount by remember(selectedAccountId) { mutableStateOf(selectedAccountId != null) }
    val parsedAmount = MoneyFormatter.parseDecimalToMinor(amountText, goal.currency) ?: 0L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceCard,
        contentColor = SlateInk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Add Funds • %s", goal.name), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SlateInk)
            Text(
                text = if (remaining > 0L) {
                    tr("%s left to reach target", MoneyFormatter.formatMinor(remaining, goal.currency))
                } else {
                    tr("Goal target already reached!")
                },
                style = TabularStyle,
                fontSize = 13.sp,
                color = MutedSlate,
            )

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = MoneyFormatter.sanitizeDecimalInput(it, goal.currency, allowNegative = false) },
                label = { Text(tr("Contribution (%s)", goal.currency)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

            if (remaining > 0L) {
                val div = if (goal.currency.equals("JPY", ignoreCase = true)) 1.0 else 100.0
                OutlinedButton(
                    onClick = {
                        amountText = if (goal.currency.equals("JPY", ignoreCase = true)) remaining.toString()
                        else String.format(Locale.US, "%.2f", remaining / div)
                    },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(tr("Fill Remaining (%s)", MoneyFormatter.formatMinor(remaining, goal.currency)), fontSize = 12.sp)
                }
            }

            Text(tr("Source Account (Optional)"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedAccountId == null,
                    onClick = {
                        selectedAccountId = null
                        deductFromAccount = false
                    },
                    label = { Text(tr("None (Progress only)"), fontSize = 11.sp) },
                )
                accounts.forEach { acc ->
                    FilterChip(
                        selected = selectedAccountId == acc.id,
                        onClick = {
                            selectedAccountId = acc.id
                            deductFromAccount = true
                        },
                        label = { Text(acc.name, fontSize = 11.sp) },
                    )
                }
            }

            if (selectedAccountId != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tr("Deduct from selected account"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = SlateInk)
                        Text(tr("Records an Expense entry in your ledger"), fontSize = 11.sp, color = MutedSlate)
                    }
                    Switch(
                        checked = deductFromAccount,
                        onCheckedChange = { deductFromAccount = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = EmeraldPrimary),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text(tr("Cancel")) }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = parsedAmount > 0L,
                    onClick = { onConfirm(parsedAmount, selectedAccountId, deductFromAccount) },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(tr("Add Funds"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
