package com.ledgerflow.app.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.PossibleDuplicates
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.ledgerflow.app.domain.MagicRuleEngine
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
    val everyTransaction by vm.allTransactions.collectAsState()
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
    var showRulesDialog by rememberSaveable { mutableStateOf(false) }

    val inflow = remember(transactions, baseCurrency) {
        transactions.filter { it.txType == "INCOME" && CashFlow.counts(it) }.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, baseCurrency)) }
    }
    val outflow = remember(transactions, baseCurrency) {
        transactions.filter { it.txType == "EXPENSE" && CashFlow.counts(it) }.sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, baseCurrency)) }
    }

    val dayFormat = remember { SimpleDateFormat("EEE, MMM d", I18n.dateLocale()) }
    val timeFormat = remember { SimpleDateFormat("h:mm a", I18n.dateLocale()) }
    // Grouped by the calendar date (not by its label), so two years never merge; the year is shown for past years.
    val dayKeyFormat = remember { SimpleDateFormat("yyyyMMdd", Locale.US) }
    val dayYearFormat = remember { SimpleDateFormat("EEE, MMM d, yyyy", I18n.dateLocale()) }
    val thisYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    val grouped = remember(transactions) {
        transactions.groupBy { dayKeyFormat.format(Date(it.occurredAtEpochMs)) }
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
                title = tr("Records"),
                subtitle = countOf(transactions.size, "record"),
                onNavigate = onOpenDrawer,
            ) {
                IconButton(onClick = { showRulesDialog = true }) {
                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = tr("Auto-category rules"), tint = SlateInk)
                }
            }
        }

        // Search
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.setSearchQuery(it) },
                placeholder = { Text(tr("Search merchants, notes, labels"), fontSize = 14.sp, color = MutedSlate) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MutedSlate) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.setSearchQuery("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = tr("Clear search"))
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
            val pendingLabel = if (pendingReview.isNotEmpty()) tr("Pending (%s)", pendingReview.size) else tr("Pending")
            val filters = listOf(
                "ALL" to tr("All"),
                "PENDING_REVIEW" to pendingLabel,
                "AUTO" to tr("Auto-Detected"),
                "MANUAL" to tr("Manual"),
                "PLANNED" to tr("Planned"),
                "IMPORT" to tr("Imported"),
                "MULTIFX" to tr("Other currency"),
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
                    KpiCol(tr("Income"), MoneyFormatter.formatMinor(inflow, baseCurrency, showPlus = true, masked = masked), EmeraldDark)
                    KpiCol(tr("Spending"), MoneyFormatter.formatMinor(-outflow, baseCurrency, masked = masked), RoseOutflow)
                    KpiCol(tr("Net"), MoneyFormatter.formatMinor(inflow - outflow, baseCurrency, showPlus = true, masked = masked), SlateInk)
                }
            }
        }

        if (grouped.isEmpty()) {
            item {
                EmptyPlaceholder(tr("No matching records"), tr("Try clearing filters or add a new transaction."))
            }
        } else {
            grouped.forEach { (dayKey, itemsInDay) ->
                val dayLabel = (if (dayKey.take(4).toIntOrNull() == thisYear) dayFormat else dayYearFormat)
                    .format(Date(itemsInDay.first().occurredAtEpochMs))
                item(key = "hdr_$dayKey") {
                    // Counted the same way as the totals above.
                    val dayNet = itemsInDay.filter { CashFlow.counts(it) }.sumOf {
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
                            text = tr("Net %s", MoneyFormatter.formatMinor(dayNet, baseCurrency, showPlus = true, masked = masked)),
                            style = TabularStyle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MutedSlate,
                        )
                    }
                }
                // A busy day (a statement import) is composed in slices as the list scrolls, not all at once.
                itemsInDay.chunked(25).forEachIndexed { chunkIdx, chunk ->
                item(key = "grp_${dayKey}_$chunkIdx") {
                    CleanCard(padding = 4.dp) {
                        chunk.forEachIndexed { idx, tx ->
                            if (idx > 0) HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(horizontal = 12.dp))
                            val isPending = tx.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW
                            val assignedCats = remember(tx.categoryId, tx.categoryIdsCsv, catMap) {
                                with(CategoryHierarchy) { tx.allAssignedCategoryIds() }.mapNotNull { catMap[it] }
                            }
                            val cat = assignedCats.firstOrNull() ?: catMap[tx.categoryId]
                            val accLabel = allAccounts.accountLabel(tx.accountId)
                            val catLabel = if (isPending) {
                                tr("Needs category")
                            } else {
                                assignedCats.map { it.name }.distinct().joinToString(" + ").ifBlank {
                                    cat?.name ?: when (tx.txType) {
                                        "INCOME" -> tr("Income")
                                        "TRANSFER" -> tr("Transfer")
                                        else -> tr("Expense")
                                    }
                                }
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
                                            text = tx.merchant.ifBlank { cat?.name ?: tr("No description") },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SlateInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (tx.autoRuleApplied) {
                                            StatusPill(tr("Auto-Rule"), EmeraldSoft, EmeraldDark)
                                        }
                                    }
                                    if (tx.spendingPurpose.isNotBlank()) {
                                        Spacer(Modifier.height(1.dp))
                                        Text(tx.spendingPurpose, fontSize = 12.sp, color = EmeraldDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = if (tx.txType == "TRANSFER") "${accLabel} → ${allAccounts.accountLabel(tx.transferAccountId.orEmpty())}" else "$catLabel • $accLabel",
                                        fontSize = 12.sp,
                                        color = MutedSlate,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        SourceTagBadge(tx.sourceTag, tx.paymentAppName)
                                        if (isPending) {
                                            StatusPill(tr("Pending Review"), AmberSoft, AmberWarn)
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
                                    if (tx.txType == "TRANSFER") {
                                        // What arrived, when the two accounts hold different currencies.
                                        val dest = allAccounts.firstOrNull { it.id == tx.transferAccountId }
                                        val received = tx.appliedTransferMinor
                                        if (dest != null && received != null && !dest.currency.equals(tx.currency, ignoreCase = true)) {
                                            Text(
                                                text = "→ " + MoneyFormatter.formatMinor(abs(received), dest.currency, masked = masked),
                                                style = TabularStyle,
                                                fontSize = 11.sp,
                                                color = SkySync,
                                            )
                                        }
                                    }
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
    }

    val suggester by vm.categorySuggester.collectAsState()
    editingTx?.let { target ->
        ReviewTransactionBottomSheet(
            suggester = suggester,
            possibleDuplicate = remember(target.id, everyTransaction) { PossibleDuplicates.find(target, everyTransaction) },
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
            title = { Text(if (tx.merchant.isBlank()) tr("Delete this record?") else tr("Delete \"%s\"?", tx.merchant)) },
            text = { Text(tr("The record is removed and the account balance is adjusted.")) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteTransaction(tx.id)
                    pendingDelete = null
                }) {
                    Text(tr("Delete"), color = RoseOutflow, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(tr("Cancel")) }
            },
        )
    }

    if (showRulesDialog) {
        var newPattern by rememberSaveable { mutableStateOf("") }
        var newLabel by rememberSaveable { mutableStateOf("") }
        var selectedCatId by rememberSaveable { mutableStateOf<String?>(null) }
        var showRuleCatPicker by rememberSaveable { mutableStateOf(false) }
        val patternProblem = MagicRuleEngine.patternProblem(newPattern)

        AlertDialog(
            onDismissRequest = { showRulesDialog = false },
            title = { Text(tr("Auto-Category Rules")) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Automatically assign categories when merchant or note text matches keywords."), fontSize = 12.sp, color = MutedSlate)
                    if (magicRules.isEmpty()) {
                        Text(tr("No rules saved yet."), fontSize = 12.sp, color = MutedSlate)
                    } else {
                        magicRules.forEach { r ->
                            Surface(shape = RoundedCornerShape(10.dp), color = SlateTint, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val catTrail = r.targetCategoryId?.let {
                                        if (catMap[it]?.deletedAtEpochMs != null) tr("(category removed)")
                                        else com.ledgerflow.app.domain.CategoryTree.breadcrumbPath(it, catMap).ifBlank { catMap[it]?.name }
                                    } ?: tr("Rule")
                                    val tag = if (r.targetLabel.isNotBlank()) " #${r.targetLabel}" else ""
                                    Text(
                                        text = "\"${r.matchPattern}\" → $catTrail$tag",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = SlateInk,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Switch(
                                        checked = r.enabled,
                                        onCheckedChange = { vm.setMagicRuleEnabled(r.id, it) },
                                        modifier = Modifier.semantics { contentDescription = tr("Rule on or off") },
                                    )
                                    IconButton(onClick = {
                                        pendingDeleteConfirm = PendingDelete(
                                            title = tr("Delete this rule?"),
                                            message = tr("New entries matching \"%s\" are no longer categorised automatically.", r.matchPattern),
                                        ) { vm.deleteMagicRule(r.id) }
                                    }) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = tr("Delete rule"),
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
                        label = { Text(tr("Keywords (separate with | or a comma)")) },
                        singleLine = true,
                        isError = patternProblem != null && newPattern.isNotBlank(),
                        supportingText = {
                            if (patternProblem != null && newPattern.isNotBlank()) Text(tr(patternProblem))
                            else Text(tr("Whole words only: \"car\" matches Car Wash, not Carrefour"))
                        },
                    )
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        label = { Text(tr("Optional tag")) },
                        singleLine = true,
                    )
                    com.ledgerflow.app.ui.components.HierarchicalCategorySelectorField(
                        label = tr("Target Category"),
                        selectedCategoryId = selectedCatId,
                        allCategories = categories,
                        nullOptionLabel = tr("Select target category"),
                        onClick = { showRuleCatPicker = true },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = patternProblem == null && (selectedCatId != null || newLabel.isNotBlank()),
                    onClick = {
                        if (vm.addMagicRule(newPattern, selectedCatId, newLabel)) showRulesDialog = false
                    },
                ) { Text(tr("Save Rule"), color = EmeraldPrimary, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showRulesDialog = false }) { Text(tr("Close")) }
            },
        )

        if (showRuleCatPicker) {
            com.ledgerflow.app.ui.components.HierarchicalCategoryPickerSheet(
                title = tr("Rule Target Category"),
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
