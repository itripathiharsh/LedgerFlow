package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import com.ledgerflow.app.domain.CashFlow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.CategoryHierarchy
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.accountLabel
import com.ledgerflow.app.ui.components.removedAccountsOf
import com.ledgerflow.app.ui.components.CategoryIconBadge
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.EmptyPlaceholder
import com.ledgerflow.app.ui.components.ReviewTransactionBottomSheet
import com.ledgerflow.app.ui.components.SourceTagBadge
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.AmberSoft
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SkySync
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.TabularStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun RecordsScreen(
    vm: LedgerViewModel,
    onOpenDrawer: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    var pendingDeleteConfirm by remember { mutableStateOf<PendingDelete?>(null) }
    val context = LocalContext.current
    val transactions by vm.filteredTransactions.collectAsState()
    val pendingReview by vm.pendingReviewTransactions.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val categories by vm.categories.collectAsState()
    val allCategoriesLookup by vm.categoriesIncludingDeleted.collectAsState()
    val magicRules by vm.magicRules.collectAsState()
    val vault by vm.vaultState.collectAsState()
    val query by vm.searchQuery.collectAsState()
    val filter by vm.recordsFilter.collectAsState()

    val baseCurrency = vault.baseCurrency
    val masked = vault.hideBalances
    val accMap = remember(accounts) { accounts.associateBy { it.id } }
    val allAccounts by vm.accountsIncludingDeleted.collectAsState()
    val catMap = remember(allCategoriesLookup) { allCategoriesLookup.associateBy { it.id } }

    var editingTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var pendingDelete by remember { mutableStateOf<TransactionEntity?>(null) }
    var showRulesDialog by remember { mutableStateOf(false) }

    val inflow = remember(transactions, baseCurrency) {
        transactions.filter { it.txType == "INCOME" && CashFlow.counts(it) }.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, baseCurrency)) }
    }
    val outflow = remember(transactions, baseCurrency) {
        transactions.filter { it.txType == "EXPENSE" && CashFlow.counts(it) }.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, baseCurrency)) }
    }

    val dayFormat = remember { SimpleDateFormat("EEE, MMM d", Locale.US) }
    val timeFormat = remember { SimpleDateFormat("h:mm a", Locale.US) }
    val grouped = remember(transactions) {
        transactions.groupBy { dayFormat.format(Date(it.occurredAtEpochMs)) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item {
            ScreenHeader(
                title = "Records",
                subtitle = countOf(transactions.size, "record"),
                onNavigate = onOpenDrawer,
            ) {
                IconButton(onClick = { showRulesDialog = true }) {
                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = "Auto-category rules", tint = SlateInk)
                }
            }
        }

        // Search
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.setSearchQuery(it) },
                placeholder = { Text("Search merchants, notes, labels", fontSize = 14.sp, color = MutedSlate) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MutedSlate) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.setSearchQuery("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Filter Chips
        item {
            val pendingLabel = if (pendingReview.isNotEmpty()) "Pending (${pendingReview.size})" else "Pending"
            val filters = listOf(
                "ALL" to "All",
                "PENDING_REVIEW" to pendingLabel,
                "AUTO" to "Auto-Detected",
                "MANUAL" to "Manual",
                "PLANNED" to "Planned",
                "IMPORT" to "Imported",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEach { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { vm.setRecordsFilter(key) },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldPrimary,
                            selectedLabelColor = OnEmerald,
                        ),
                    )
                }
            }
        }

        // KPI Cashflow Strip
        item {
            CleanCard(padding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    KpiCol("Income", MoneyFormatter.formatMinor(inflow, baseCurrency, showPlus = true, masked = masked), EmeraldDark)
                    KpiCol("Spending", MoneyFormatter.formatMinor(-outflow, baseCurrency, masked = masked), RoseOutflow)
                    KpiCol("Net", MoneyFormatter.formatMinor(inflow - outflow, baseCurrency, showPlus = true, masked = masked), SlateInk)
                }
            }
        }

        if (grouped.isEmpty()) {
            item {
                EmptyPlaceholder("No matching records", "Try clearing filters or add a new transaction.")
            }
        } else {
            grouped.forEach { (dayLabel, itemsInDay) ->
                item(key = "hdr_$dayLabel") {
                    val dayNet = itemsInDay.sumOf {
                        val signed = when (it.txType) {
                            "INCOME" -> abs(it.amountMinor)
                            "EXPENSE" -> -abs(it.amountMinor)
                            else -> 0L
                        }
                        FxConverter.convertMinor(signed, it.currency, baseCurrency)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(dayLabel.uppercase(Locale.US), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MutedSlate)
                        Text(
                            text = "Net ${MoneyFormatter.formatMinor(dayNet, baseCurrency, showPlus = true, masked = masked)}",
                            style = TabularStyle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MutedSlate,
                        )
                    }
                }
                item(key = "grp_$dayLabel") {
                    CleanCard(padding = 4.dp) {
                        itemsInDay.forEachIndexed { idx, tx ->
                            if (idx > 0) HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(horizontal = 12.dp))
                            val isPending = tx.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW
                            val assignedCats = remember(tx.categoryId, tx.categoryIdsCsv, catMap) {
                                with(CategoryHierarchy) { tx.allAssignedCategoryIds() }.mapNotNull { catMap[it] }
                            }
                            val cat = assignedCats.firstOrNull() ?: catMap[tx.categoryId]
                            val accLabel = allAccounts.accountLabel(tx.accountId)
                            val catLabel = if (isPending) {
                                "Needs category"
                            } else {
                                assignedCats.map { it.name }.distinct().joinToString(" + ").ifBlank { cat?.name ?: tx.txType }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingTx = tx }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CategoryIconBadge(
                                    iconKey = cat?.iconKey ?: "category",
                                    tintHex = cat?.colorHex ?: if (isPending) "#D97706" else "#059669",
                                    size = 38.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = tx.merchant.ifBlank { cat?.name ?: "No description" },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SlateInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (tx.autoRuleApplied) {
                                            StatusPill("Auto-Rule", EmeraldSoft, EmeraldDark)
                                        }
                                    }
                                    if (tx.spendingPurpose.isNotBlank()) {
                                        Spacer(Modifier.height(1.dp))
                                        Text(tx.spendingPurpose, fontSize = 12.sp, color = EmeraldDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "$catLabel • $accLabel",
                                        fontSize = 12.sp,
                                        color = MutedSlate,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        SourceTagBadge(tx.sourceTag, tx.paymentAppName)
                                        if (isPending) {
                                            StatusPill("Pending Review", AmberSoft, AmberWarn)
                                        }
                                        if (tx.labelsCsv.isNotBlank()) {
                                            StatusPill("#${tx.labelsCsv.split(',').first()}", SlateTint, MutedSlate)
                                        }
                                        Text(timeFormat.format(Date(tx.occurredAtEpochMs)), fontSize = 11.sp, color = MutedSlate)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = MoneyFormatter.formatMinor(tx.amountMinor, tx.currency, showPlus = tx.txType == "INCOME", masked = masked),
                                        style = TabularStyle,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (tx.txType == "INCOME") EmeraldDark else if (tx.txType == "EXPENSE") RoseOutflow else SlateInk,
                                    )
                                    if (tx.currency != baseCurrency) {
                                        val fx = FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency)
                                        Text(
                                            text = "≈ ${MoneyFormatter.formatMinor(fx, baseCurrency, masked = masked)}",
                                            style = TabularStyle,
                                            fontSize = 11.sp,
                                            color = SkySync,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingTx?.let { target ->
        ReviewTransactionBottomSheet(
            tx = target,
            accounts = accounts + allAccounts.removedAccountsOf(target),
            categories = categories,
            baseCurrency = baseCurrency,
            onDismiss = { editingTx = null },
            onDelete = { del ->
                editingTx = null
                pendingDelete = del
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
                editingTx = null
            },
        )
    }

    pendingDelete?.let { tx ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = RoseOutflow) },
            title = { Text("Delete \"${tx.merchant}\"?") },
            text = { Text("The record is removed and the account balance is adjusted.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteTransaction(tx.id)
                    pendingDelete = null
                }) {
                    Text("Delete", color = RoseOutflow, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }

    if (showRulesDialog) {
        var newPattern by remember { mutableStateOf("") }
        var newLabel by remember { mutableStateOf("") }
        var selectedCatId by remember { mutableStateOf<String?>(null) }
        var showRuleCatPicker by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showRulesDialog = false },
            title = { Text("Auto-Category Rules") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Automatically assign categories when merchant or note text matches keywords.", fontSize = 12.sp, color = MutedSlate)
                    if (magicRules.isEmpty()) {
                        Text("No rules saved yet.", fontSize = 12.sp, color = MutedSlate)
                    } else {
                        magicRules.take(5).forEach { r ->
                            Surface(shape = RoundedCornerShape(10.dp), color = SlateTint, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val catTrail = r.targetCategoryId?.let {
                                        com.ledgerflow.app.domain.CategoryTree.breadcrumbPath(it, catMap).ifBlank { catMap[it]?.name }
                                    } ?: "Rule"
                                    Text(
                                        text = "\"${r.matchPattern}\" → $catTrail",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = SlateInk,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(onClick = {
                                        pendingDeleteConfirm = PendingDelete(
                                            title = "Delete this rule?",
                                            message = "New entries matching \"${r.matchPattern}\" are no longer categorised automatically.",
                                        ) { vm.deleteMagicRule(r.id) }
                                    }) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete rule",
                                            tint = RoseOutflow,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newPattern,
                        onValueChange = { newPattern = it },
                        label = { Text("Keyword match (pipe-separated)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        label = { Text("Optional tag") },
                        singleLine = true,
                    )
                    com.ledgerflow.app.ui.components.HierarchicalCategorySelectorField(
                        label = "Target Category",
                        selectedCategoryId = selectedCatId,
                        allCategories = categories,
                        nullOptionLabel = "Select target category",
                        onClick = { showRuleCatPicker = true },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newPattern.isNotBlank() && (selectedCatId != null || newLabel.isNotBlank()),
                    onClick = {
                        vm.addMagicRule(newPattern, selectedCatId, newLabel)
                        showRulesDialog = false
                    },
                ) { Text("Save Rule", color = EmeraldPrimary, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showRulesDialog = false }) { Text("Close") }
            },
        )

        if (showRuleCatPicker) {
            com.ledgerflow.app.ui.components.HierarchicalCategoryPickerSheet(
                title = "Rule Target Category",
                categories = categories,
                kindFilter = null,
                selectedIds = listOfNotNull(selectedCatId).toSet(),
                multiSelect = false,
                onSelectSingle = { selectedCatId = it.id },
                onDismiss = { showRuleCatPicker = false },
            )
        }
    }
    ConfirmDeleteDialog(pendingDeleteConfirm) { pendingDeleteConfirm = null }
}

@Composable
private fun KpiCol(title: String, amount: String, color: Color) {
    Column {
        Text(title, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MutedSlate)
        Spacer(Modifier.height(2.dp))
        Text(amount, style = TabularStyle, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = color)
    }
}
