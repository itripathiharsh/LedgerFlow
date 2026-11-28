package com.ledgerflow.app.ui.screens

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
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.StatsScope
import com.ledgerflow.app.domain.countOf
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

private const val ACCOUNTS_SHOWN = 4
private const val RECORDS_SHOWN = 5

@Composable
fun HomeScreen(
    vm: LedgerViewModel,
    onOpenDrawer: () -> Unit,
    onOpenRecords: () -> Unit,
    onOpenPendingRecords: () -> Unit = onOpenRecords,
    onOpenBudgets: () -> Unit,
    onOpenGoals: () -> Unit = onOpenBudgets,
    onOpenAccounts: () -> Unit,
    onOpenAddAccount: () -> Unit = onOpenAccounts,
    onOpenSettings: () -> Unit,
) {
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
    val today = remember(dayKey) { SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date()) }

    // Net worth counts every account; income and spending skip those excluded from statistics.
    val dashboard = remember(accounts, allAccounts, transactions, currency, monthStart) {
        AnalyticsCalculator.computeDashboard(
            accounts, StatsScope.transactions(transactions, allAccounts), currency, monthStart,
        )
    }
    val accountSummary = remember(accounts, currency) { AnalyticsCalculator.computeAccountSummary(accounts, currency) }
    val budgetProgress = remember(budgets, transactions, allCategoriesLookup, currency, monthStart, monthFraction) {
        AnalyticsCalculator.computeBudgets(budgets, transactions, currency, monthStart, monthFraction, allCategoriesLookup)
    }
    val categoryMap = remember(allCategoriesLookup) { allCategoriesLookup.associateBy { it.id } }
    var reviewingTx by remember { mutableStateOf<TransactionEntity?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item(key = "header") {
            ScreenHeader(
                title = firstName?.let { "Hi, $it" } ?: "Home",
                subtitle = today,
                onNavigate = onOpenDrawer,
            ) {
                IconButton(onClick = { vm.toggleHideBalances() }) {
                    Icon(
                        imageVector = if (masked) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (masked) "Show amounts" else "Hide amounts",
                        tint = SlateInk,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = SlateInk)
                }
            }
        }

        item(key = "net_worth") {
            NetWorthCard(
                netWorth = money(dashboard.netWorthMinor),
                assets = money(accountSummary.assetsMinor),
                debt = money(accountSummary.liabilitiesMinor),
                onClick = onOpenAccounts,
            )
        }

        if (pendingReview.isNotEmpty()) {
            item(key = "pending") {
                SectionCard(
                    title = "${countOf(pendingReview.size, "payment")} to review",
                    actionText = "Review all",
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
                                "refund".takeIf { tx.isRefundOrReversal },
                            ).joinToString(" • "),
                            masked = masked,
                            onClick = { reviewingTx = tx },
                        )
                    }
                }
            }
        }

        item(key = "month") {
            SectionCard(title = "This month") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Amount("Spent", money(dashboard.outflowMinor), SlateInk, Modifier.weight(1f))
                    Amount("Income", money(dashboard.inflowMinor), SlateInk, Modifier.weight(1f))
                    Amount(
                        if (dashboard.inflowMinor > 0L) "Saved ${dashboard.savingsRatePercent}%" else "Saved",
                        if (dashboard.inflowMinor > 0L) money(dashboard.netSavingsMinor) else "—",
                        if (dashboard.netSavingsMinor < 0L) RoseOutflow else EmeraldDark,
                        Modifier.weight(1f),
                    )
                }
                if (dashboard.inflowMinor > 0L || dashboard.outflowMinor > 0L) {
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
                        firstName = "In",
                        secondName = "Out",
                        formatValue = { money(it) },
                        chartHeight = 96.dp,
                    )
                }
            }
        }

        item(key = "accounts") {
            SectionCard(title = "Accounts", actionText = "See all", onAction = onOpenAccounts) {
                accounts.take(ACCOUNTS_SHOWN).forEachIndexed { index, account ->
                    if (index > 0) HorizontalDivider(color = BorderSubtle)
                    AccountRow(account, masked, onOpenAccounts)
                }
                TextButton(onClick = onOpenAddAccount, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (accounts.size > ACCOUNTS_SHOWN) {
                            "Add account • ${accounts.size - ACCOUNTS_SHOWN} more not shown"
                        } else {
                            "Add account"
                        },
                        fontSize = 13.sp,
                    )
                }
            }
        }

        item(key = "budgets") {
            SectionCard(
                title = "Budgets",
                actionText = if (budgetProgress.isEmpty()) "Set up" else "See all",
                onAction = onOpenBudgets,
            ) {
                if (budgetProgress.isEmpty()) {
                    Text("Set a monthly limit to see how you're tracking.", fontSize = 13.sp, color = MutedSlate)
                } else {
                    // Closest to their limit first.
                    budgetProgress.sortedByDescending { it.ratio }.take(3).forEach { progress ->
                        val over = progress.remainingMinor < 0L
                        ProgressRow(
                            name = progress.budget.name,
                            value = if (over) "${money(abs(progress.remainingMinor))} over" else "${money(progress.remainingMinor)} left",
                            detail = "${money(progress.spentMinor)} of " +
                                money(FxConverter.convertMinor(progress.budget.limitMinor, progress.budget.currency, currency)),
                            ratio = progress.ratio,
                            color = if (over) RoseOutflow else if (progress.onTrack) EmeraldPrimary else AmberWarn,
                            onClick = onOpenBudgets,
                        )
                    }
                }
            }
        }

        val activeGoals = savingsGoals.filter { it.status == "ACTIVE" }
        if (activeGoals.isNotEmpty()) {
            item(key = "goals") {
                SectionCard(title = "Savings goals", actionText = "See all", onAction = onOpenGoals) {
                    activeGoals.take(3).forEach { goal ->
                        val progress = AnalyticsCalculator.computeGoalProgress(goal, currency)
                        ProgressRow(
                            name = goal.name,
                            value = "${progress.percent}%",
                            detail = "${money(progress.savedBaseMinor)} of ${money(progress.targetBaseMinor)}",
                            ratio = progress.ratio,
                            color = parseSliceColor(goal.colorHex, EmeraldPrimary),
                            onClick = onOpenGoals,
                        )
                    }
                }
            }
        }

        item(key = "recent") {
            SectionCard(title = "Recent records", actionText = "See all", onAction = onOpenRecords) {
                val recent = transactions.take(RECORDS_SHOWN)
                if (recent.isEmpty()) {
                    Text("Nothing recorded yet. Tap + to add your first entry.", fontSize = 13.sp, color = MutedSlate)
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
                            "To review".takeIf { pending },
                            assigned.map { it.name }.distinct().joinToString(" + ").ifBlank { null },
                            allAccounts.accountLabel(tx.accountId),
                        ).joinToString(" • "),
                        masked = masked,
                        onClick = { reviewingTx = tx },
                    )
                }
            }
        }

        item(key = "ad") { OnlineOnlyAdBanner() }
    }

    reviewingTx?.let { target ->
        ReviewTransactionBottomSheet(
            tx = target,
            accounts = accounts + allAccounts.removedAccountsOf(target),
            categories = categories,
            baseCurrency = currency,
            onDismiss = { reviewingTx = null },
            onDelete = { removed ->
                reviewingTx = null
                pendingDeleteConfirm = PendingDelete(
                    title = "Delete this payment?",
                    message = "It is removed and any change to your account balance is undone.",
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

/** The one figure the screen leads with. */
@Composable
private fun NetWorthCard(netWorth: String, assets: String, debt: String, onClick: () -> Unit) {
    val palette = LedgerThemeColors
    val background = if (palette.isDark) {
        Brush.linearGradient(listOf(palette.emeraldSoft, palette.surface))
    } else {
        Brush.linearGradient(listOf(Color(0xFF064E3B), Color(0xFF047857)))
    }
    val ink = if (palette.isDark) palette.ink else Color.White
    val soft = ink.copy(alpha = 0.78f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(background)
            .clickable(onClickLabel = "Open accounts", onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Text("Net worth", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = soft)
        Spacer(Modifier.height(4.dp))
        FitText(netWorth, style = TabularStyle, fontSize = 34.sp, color = ink, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = ink.copy(alpha = 0.18f))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            listOf("Assets" to assets, "Debt" to debt).forEach { (label, value) ->
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, fontSize = 12.sp, color = soft)
                    FitText(value, style = TabularStyle, fontSize = 16.sp, color = ink, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Amount(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, fontSize = 12.sp, color = MutedSlate)
        FitText(value, style = TabularStyle, fontSize = 16.sp, color = color, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun AccountRow(account: AccountEntity, masked: Boolean, onClick: () -> Unit) {
    val type = AccountTypeCatalog.normalize(account.accountType)
    val negative = account.balanceMinor < 0L
    val owed = AccountTypeCatalog.showsAsOwed(type, account.balanceMinor)
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIconBadge(
            iconKey = AccountTypeCatalog.iconKey(account.accountType),
            tintHex = if (negative) "#E11D48" else "#059669",
            size = 36.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(account.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(AccountTypeCatalog.displayLabel(account.accountType), fontSize = 12.sp, color = MutedSlate)
        }
        val amount = MoneyFormatter.formatMinor(
            if (owed) abs(account.balanceMinor) else account.balanceMinor, account.currency, masked = masked,
        )
        Text(
            if (owed) "Owed $amount" else amount,
            style = TabularStyle,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (negative) RoseOutflow else SlateInk,
        )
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
                tx.merchant.ifBlank { category?.name ?: if (pending) "Unnamed payment" else "No description" },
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
