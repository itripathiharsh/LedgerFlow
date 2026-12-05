package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.ui.components.ScreenHeader
import androidx.compose.foundation.layout.heightIn
import com.ledgerflow.app.ui.components.PayWithUpiDialog
import com.ledgerflow.app.ui.components.AskToPayDialog
import com.ledgerflow.app.i18n.tr
import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.DatePickerModal
import androidx.compose.material3.minimumInteractiveComponentSize
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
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
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.DebtListRules
import androidx.compose.foundation.layout.imePadding
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.CategoryIconBadge
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.RoseSoft
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.TabularStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtsScreen(
    vm: LedgerViewModel,
    addTrigger: Int = 0,
    onAddHandled: () -> Unit = {},
    onOpenDrawer: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    var pendingDeleteConfirm by remember { mutableStateOf<PendingDelete?>(null) }
    val debts by vm.debts.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val vault by vm.vaultState.collectAsState()

    val baseCurrency = vault.baseCurrency
    val masked = vault.hideBalances
    val accMap = remember(accounts) { accounts.associateBy { it.id } }
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", I18n.dateLocale()) }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Active, 1 = Closed
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    var showEditorSheet by rememberSaveable { mutableStateOf(false) }
    var editingDebt by remember { mutableStateOf<DebtEntity?>(null) }
    var repaymentTarget by remember { mutableStateOf<DebtEntity?>(null) }
    var splitting by rememberSaveable { mutableStateOf(false) }
    var payTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var askTarget by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(addTrigger) {
        if (addTrigger > 0) {
            editingDebt = null
            showEditorSheet = true
            onAddHandled()
        }
    }

    val summary = remember(debts, baseCurrency) {
        AnalyticsCalculator.computeDebtSummary(debts, baseCurrency)
    }

    val allTransactions by vm.allTransactions.collectAsState()
    val nowMs = remember(debts) { System.currentTimeMillis() }
    val displayedDebts = remember(debts, selectedTab, searchQuery) {
        val wantClosed = selectedTab == 1
        val q = searchQuery.trim().lowercase(Locale.US)
        debts.filter { debt ->
            val isClosed = DebtListRules.isClosed(debt)
            val tabMatches = if (wantClosed) isClosed else !isClosed
            val searchMatches = q.isEmpty() ||
                debt.personName.lowercase(Locale.US).contains(q) ||
                debt.note.lowercase(Locale.US).contains(q)
            tabMatches && searchMatches
        }.let { if (wantClosed) it else DebtListRules.ordered(it) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item {
            ScreenHeader(title = tr("Debts"), onNavigate = onOpenDrawer) {
                IconButton(
                    onClick = {
                        searchVisible = !searchVisible
                        if (!searchVisible) searchQuery = ""
                    }
                ) {
                    Icon(
                        imageVector = if (searchVisible) Icons.Outlined.Close else Icons.Outlined.Search,
                        contentDescription = tr("Search debts"),
                        tint = SlateInk,
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = { splitting = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.45f)),
            ) {
                Text(tr("Split a bill with friends"), color = EmeraldDark, fontWeight = FontWeight.SemiBold)
            }
        }

        if (searchVisible) item {
            AnimatedVisibility(visible = true) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(tr("Search person or note...")) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = MutedSlate) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = tr("Clear search"))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            }
        }

        // Top Sub-Tabs: Active | Closed
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = SlateTint, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(4.dp)) {
                    val activeCount = summary.activeLentCount + summary.activeBorrowedCount
                    listOf(
                        tr("Active (%s)", activeCount),
                        tr("Closed (%s)", summary.closedCount),
                    ).forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Surface(
                            onClick = { selectedTab = idx },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) SurfaceCard else Color.Transparent,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(vertical = 8.dp),
                            ) {
                                Text(
                                    label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) SlateInk else MutedSlate,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compact 2-Pill Summary Strip: To Receive (emerald) & To Pay (rose)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = EmeraldSoft,
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(tr("TO RECEIVE"), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = EmeraldDark)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = MoneyFormatter.formatMinor(summary.toReceiveMinor, baseCurrency, masked = masked),
                            style = TabularStyle,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tr("%s active lent", summary.activeLentCount),
                            fontSize = 11.sp,
                            color = MutedSlate,
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = RoseSoft,
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(tr("TO PAY"), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = RoseOutflow)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = MoneyFormatter.formatMinor(summary.toPayMinor, baseCurrency, masked = masked),
                            style = TabularStyle,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tr("%s active borrowed", summary.activeBorrowedCount),
                            fontSize = 11.sp,
                            color = MutedSlate,
                        )
                    }
                }
            }
        }

        if (displayedDebts.isEmpty()) {
            item {
                CleanCard(padding = 22.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CategoryIconBadge(
                            iconKey = "debt",
                            tintHex = if (selectedTab == 0) "#059669" else "#64748B",
                            size = 54.dp,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (selectedTab == 0) tr("Track what you lent and borrowed") else tr("No settled debts yet"),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateInk,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (selectedTab == 0) {
                                tr("Log friends, family, or shared tabs with optional account linking and partial repayments.")
                            } else {
                                tr("Debts settled in full automatically move here for your archive.")
                            },
                            fontSize = 13.sp,
                            color = MutedSlate,
                        )
                        if (selectedTab == 0) {
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    editingDebt = null
                                    showEditorSheet = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(tr("Add Debt Record"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        } else {
            items(displayedDebts, key = { it.id }) { debt ->
                val isLent = debt.direction != "BORROWED"
                val isClosed = debt.status == "CLOSED" || debt.remainingAmountMinor <= 0L
                val paidMinor = (debt.totalAmountMinor - debt.remainingAmountMinor).coerceAtLeast(0L)
                val paidRatio = if (debt.totalAmountMinor > 0L) {
                    (paidMinor.toFloat() / debt.totalAmountMinor.toFloat()).coerceIn(0f, 1f)
                } else 0f
                val accName = debt.accountId?.let { accMap[it]?.name }
                val overdue = DebtListRules.isOverdue(debt, nowMs)

                CleanCard(
                    padding = 16.dp,
                    onClick = {
                        editingDebt = debt
                        showEditorSheet = true
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            CategoryIconBadge(
                                iconKey = "debt",
                                tintHex = if (isLent) "#059669" else "#E11D48",
                                size = 40.dp,
                            )
                            Column {
                                Text(
                                    text = debt.personName,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SlateInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subtitle = listOfNotNull(
                                    if (isLent) tr("Lent") else tr("Borrowed"),
                                    accName,
                                    debt.dueAtEpochMs?.let { tr("Due %s", dateFmt.format(Date(it))) },
                                ).joinToString(" • ")
                                Text(
                                    subtitle,
                                    fontSize = 11.sp,
                                    color = if (overdue) RoseOutflow else MutedSlate,
                                    fontWeight = if (overdue) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                if (debt.note.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = debt.note,
                                        fontSize = 12.sp,
                                        color = MutedSlate,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (isClosed) {
                                    MoneyFormatter.formatMinor(debt.totalAmountMinor, debt.currency, masked = masked)
                                } else {
                                    MoneyFormatter.formatMinor(debt.remainingAmountMinor, debt.currency, masked = masked)
                                },
                                style = TabularStyle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isClosed) MutedSlate else if (isLent) EmeraldDark else RoseOutflow,
                            )
                            if (!isClosed && paidMinor > 0L) {
                                Text(
                                    text = tr("of %s", MoneyFormatter.formatMinor(debt.totalAmountMinor, debt.currency, masked = masked)),
                                    style = TabularStyle,
                                    fontSize = 11.sp,
                                    color = MutedSlate,
                                )
                            }
                        }
                    }

                    if (!isClosed && paidMinor > 0L) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { paidRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = if (isLent) EmeraldPrimary else RoseOutflow,
                            trackColor = SlateTint,
                            drawStopIndicator = {},
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            text = when {
                                isClosed -> tr("Settled")
                                overdue -> tr("Overdue")
                                isLent -> tr("To Receive")
                                else -> tr("To Pay")
                            },
                            containerColor = when {
                                isClosed -> SlateTint
                                overdue -> RoseSoft
                                isLent -> EmeraldSoft
                                else -> RoseSoft
                            },
                            contentColor = when {
                                isClosed -> MutedSlate
                                overdue -> RoseOutflow
                                isLent -> EmeraldDark
                                else -> RoseOutflow
                            },
                        )

                        if (!isClosed) {
                            OutlinedButton(
                                onClick = { repaymentTarget = debt },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.45f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.minimumInteractiveComponentSize().height(32.dp),
                            ) {
                                Text(
                                    text = tr("Record Repayment"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldPrimary,
                                )
                            }
                        }
                    }
                    // UPI handles rupees only.
                    if (!isClosed && debt.currency == "INR") {
                        TextButton(
                            onClick = { if (isLent) askTarget = debt.id else payTarget = debt.id },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(
                                if (isLent) tr("Ask to pay with UPI") else tr("Pay with UPI"),
                                fontSize = 13.sp,
                                color = EmeraldDark,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditorSheet) {
        DebtEditorBottomSheet(
            existing = editingDebt,
            baseCurrency = editingDebt?.currency ?: baseCurrency,
            accounts = accounts,
            hasOpeningEntry = editingDebt?.let { d ->
                allTransactions.any { it.linkType == TransactionEntity.LINK_DEBT_OPEN && it.linkId == d.id }
            } ?: false,
            onDismiss = {
                showEditorSheet = false
                editingDebt = null
            },
            onSave = { personName, direction, amountMinor, accountId, dueAtEpochMs, note, createInitialTx ->
                val target = editingDebt
                if (target == null) {
                    vm.addDebt(
                        personName = personName,
                        direction = direction,
                        amountMinor = amountMinor,
                        currency = baseCurrency,
                        accountId = accountId,
                        dueAtEpochMs = dueAtEpochMs,
                        note = note,
                        createInitialTransaction = createInitialTx,
                    )
                } else {
                    vm.updateDebt(
                        debtId = target.id,
                        personName = personName,
                        direction = direction,
                        totalAmountMinor = amountMinor,
                        accountId = accountId,
                        dueAtEpochMs = dueAtEpochMs,
                        note = note,
                        createOpeningTransaction = createInitialTx,
                    )
                }
                showEditorSheet = false
                editingDebt = null
            },
            onDelete = { id ->
                pendingDeleteConfirm = PendingDelete(
                    title = tr("Delete this debt?"),
                    message = tr("The debt is removed. Money movements already recorded stay in your records."),
                ) {
                    vm.deleteDebt(id)
                    showEditorSheet = false
                    editingDebt = null
                }
            },
        )
    }

    if (splitting) SplitBillSheet(vm = vm, onDismiss = { splitting = false })
    debts.firstOrNull { it.id == payTarget }?.let { target ->
        PayWithUpiDialog(
            debt = target,
            accounts = accounts.filter { it.currency == "INR" },
            onSaveUpiId = { vm.saveDebtUpiId(target.id, it) },
            onPaid = { amount, accountId ->
                vm.recordDebtRepayment(target.id, amount, accountId, recordTransaction = accountId != null)
            },
            onNoApp = { vm.showMessage(tr("No UPI app was found on this phone")) },
            onDismiss = { payTarget = null },
            hideAmounts = masked,
        )
    }
    debts.firstOrNull { it.id == askTarget }?.let { target ->
        AskToPayDialog(
            debt = target,
            myUpiId = vault.myUpiId,
            myName = vault.userName,
            onSaveMyUpiId = { vm.saveMyUpiId(it) },
            onDismiss = { askTarget = null },
            hideAmounts = masked,
            onMessage = { vm.showMessage(it) },
        )
    }

    repaymentTarget?.let { target ->
        DebtRepaymentBottomSheet(
            debt = target,
            accounts = accounts,
            onDismiss = { repaymentTarget = null },
            onConfirm = { amountMinor, accountId, recordTx ->
                vm.recordDebtRepayment(
                    debtId = target.id,
                    amountMinor = amountMinor,
                    accountId = accountId,
                    recordTransaction = recordTx,
                )
                repaymentTarget = null
            },
        )
    }
    ConfirmDeleteDialog(pendingDeleteConfirm) { pendingDeleteConfirm = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebtEditorBottomSheet(
    existing: DebtEntity?,
    baseCurrency: String,
    accounts: List<com.ledgerflow.app.data.local.AccountEntity>,
    onDismiss: () -> Unit,
    onSave: (
        personName: String,
        direction: String,
        amountMinor: Long,
        accountId: String?,
        dueAtEpochMs: Long?,
        note: String,
        createInitialTx: Boolean,
    ) -> Unit,
    onDelete: (String) -> Unit,
    hasOpeningEntry: Boolean = false,
) {
    val isEdit = existing != null
    // Once something is repaid the debt cannot be turned around, nor shrunk below what is repaid.
    val repaidMinor = existing?.let { (it.totalAmountMinor - it.remainingAmountMinor).coerceAtLeast(0L) } ?: 0L
    var direction by remember(existing) { mutableStateOf(existing?.direction ?: "LENT") }
    var personName by remember(existing) { mutableStateOf(existing?.personName ?: "") }
    var amountText by remember(existing) {
        mutableStateOf(
            if (existing != null) {
                val div = if (existing.currency.equals("JPY", ignoreCase = true)) 1.0 else 100.0
                if (existing.currency.equals("JPY", ignoreCase = true)) existing.totalAmountMinor.toString()
                else String.format(Locale.US, "%.2f", existing.totalAmountMinor / div)
            } else ""
        )
    }
    // Keyed on the debt only: a balance refresh while the sheet is open must not reset the choice.
    // A new debt starts on "None": the user picks an account on purpose before any balance moves.
    var selectedAccountId by remember(existing) {
        mutableStateOf(existing?.accountId?.takeIf { id -> accounts.any { it.id == id } })
    }
    var createInitialTx by rememberSaveable(existing) { mutableStateOf(false) }
    var dueMode by remember(existing) {
        mutableStateOf(
            when {
                existing?.dueAtEpochMs == null -> "NONE"
                else -> "KEEP"
            }
        )
    }
    var customDue by rememberSaveable(existing) { mutableStateOf<Long?>(null) }
    var showDuePicker by rememberSaveable { mutableStateOf(false) }
    // The first tap saves and closes the sheet; a second tap before it closes must not save again.
    var saving by remember { mutableStateOf(false) }
    var note by remember(existing) { mutableStateOf(existing?.note ?: "") }
    val parsedAmount = MoneyFormatter.parseDecimalToMinor(amountText, baseCurrency) ?: 0L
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
            Text(
                text = if (isEdit) tr("Manage Debt") else tr("Add Debt"),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = SlateInk,
            )

            // Toggle: I Lent | I Borrowed
            Surface(shape = RoundedCornerShape(12.dp), color = SlateTint, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(4.dp)) {
                    listOf("LENT" to tr("I Lent"), "BORROWED" to tr("I Borrowed")).forEach { (key, label) ->
                        val active = direction == key
                        Surface(
                            onClick = { direction = key },
                            enabled = repaidMinor == 0L || key == existing?.direction,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) SurfaceCard else Color.Transparent,
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) {
                                    if (key == "LENT") EmeraldDark else RoseOutflow
                                } else MutedSlate,
                                modifier = Modifier
                                    .padding(vertical = 8.dp)
                                    .padding(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }

            if (repaidMinor > 0L) {
                Text(
                    tr("Part of this debt is repaid, so lent and borrowed cannot be swapped"),
                    fontSize = 11.sp,
                    color = MutedSlate,
                )
            }

            OutlinedTextField(
                value = personName,
                onValueChange = { personName = it },
                label = { Text(tr("Person / Entity Name")) },
                placeholder = { Text(tr("e.g. Rohan, Roommate, Alex")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = MoneyFormatter.sanitizeDecimalInput(it, baseCurrency, allowNegative = false) },
                label = { Text(tr("Amount (%s)", baseCurrency)) },
                placeholder = { Text(if (baseCurrency == "JPY") "0" else "0.00") },
                isError = isEdit && parsedAmount in 1 until repaidMinor,
                supportingText = if (isEdit && parsedAmount in 1 until repaidMinor) {
                    { Text(tr("The total cannot be less than what is already repaid")) }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

            Text(tr("Account"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedAccountId == null,
                    onClick = {
                        selectedAccountId = null
                        createInitialTx = false
                    },
                    label = { Text(tr("None / Don't affect balance"), fontSize = 11.sp) },
                )
                accounts.forEach { acc ->
                    FilterChip(
                        selected = selectedAccountId == acc.id,
                        onClick = {
                            selectedAccountId = acc.id
                            if (!isEdit) createInitialTx = true
                        },
                        label = { Text(acc.name, fontSize = 11.sp) },
                    )
                }
            }

            if (isEdit && selectedAccountId == null && hasOpeningEntry) {
                Text(
                    tr("The money entry for this debt will be removed and the account balance restored"),
                    fontSize = 11.sp,
                    color = MutedSlate,
                )
            }

            // A new debt, or an existing one with no money entry yet, can post the opening entry now.
            if ((!isEdit || !hasOpeningEntry) && selectedAccountId != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tr("Create initial ledger transaction"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = SlateInk)
                        Text(
                            text = if (direction == "LENT") {
                                tr("Deducts from selected account balance")
                            } else {
                                tr("Adds cash to selected account balance")
                            },
                            fontSize = 11.sp,
                            color = MutedSlate,
                        )
                    }
                    Switch(
                        checked = createInitialTx,
                        onCheckedChange = { createInitialTx = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = EmeraldPrimary),
                    )
                }
            }

            Text(tr("Due Date (Optional)"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = dueMode == "NONE",
                    onClick = { dueMode = "NONE" },
                    label = { Text(tr("No due date"), fontSize = 11.sp) },
                )
                if (existing?.dueAtEpochMs != null) {
                    FilterChip(
                        selected = dueMode == "KEEP",
                        onClick = { dueMode = "KEEP" },
                        label = { Text(dateFmt.format(Date(existing.dueAtEpochMs)), fontSize = 11.sp) },
                    )
                }
                FilterChip(
                    selected = dueMode == "PLUS_7",
                    onClick = { dueMode = "PLUS_7" },
                    label = { Text(tr("+7 Days"), fontSize = 11.sp) },
                )
                FilterChip(
                    selected = dueMode == "PLUS_30",
                    onClick = { dueMode = "PLUS_30" },
                    label = { Text(tr("+30 Days"), fontSize = 11.sp) },
                )
                FilterChip(
                    selected = dueMode == "CUSTOM",
                    onClick = { showDuePicker = true },
                    label = {
                        Text(customDue?.let { dateFmt.format(Date(it)) } ?: tr("Pick date"), fontSize = 11.sp)
                    },
                )
            }
            if (showDuePicker) {
                DatePickerModal(
                    initialEpochMs = customDue ?: existing?.dueAtEpochMs ?: System.currentTimeMillis(),
                    onPicked = {
                        customDue = it
                        dueMode = "CUSTOM"
                    },
                    onDismiss = { showDuePicker = false },
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(tr("Note (Optional)")) },
                placeholder = { Text(tr("Dinner split, trip tickets, short loan...")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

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
                    enabled = personName.isNotBlank() && parsedAmount > 0L && parsedAmount >= repaidMinor && !saving,
                    onClick = {
                        saving = true
                        val now = System.currentTimeMillis()
                        val dueMs = when (dueMode) {
                            "PLUS_7" -> now + 7L * 86_400_000L
                            "PLUS_30" -> now + 30L * 86_400_000L
                            "KEEP" -> existing?.dueAtEpochMs
                            "CUSTOM" -> customDue
                            else -> null
                        }
                        onSave(personName, direction, parsedAmount, selectedAccountId, dueMs, note, createInitialTx)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(if (isEdit) tr("Save Changes") else tr("Save Debt"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebtRepaymentBottomSheet(
    debt: DebtEntity,
    accounts: List<com.ledgerflow.app.data.local.AccountEntity>,
    onDismiss: () -> Unit,
    onConfirm: (amountMinor: Long, accountId: String?, recordTransaction: Boolean) -> Unit,
) {
    var amountText by remember(debt) {
        val div = if (debt.currency.equals("JPY", ignoreCase = true)) 1.0 else 100.0
        val preset = if (debt.currency.equals("JPY", ignoreCase = true)) {
            debt.remainingAmountMinor.toString()
        } else {
            String.format(Locale.US, "%.2f", debt.remainingAmountMinor / div)
        }
        mutableStateOf(preset)
    }
    // A debt created with "None / Don't affect balance" never moved an account, so its repayment does
    // not either unless the user picks one. Keyed on the debt only, so a balance refresh keeps the choice.
    var selectedAccountId by remember(debt.id) {
        mutableStateOf(debt.accountId?.takeIf { id -> accounts.any { it.id == id } })
    }
    var recordLedgerTx by remember(debt.id) { mutableStateOf(selectedAccountId != null) }
    var confirmed by rememberSaveable(debt.id) { mutableStateOf(false) }
    val parsedAmount = MoneyFormatter.parseDecimalToMinor(amountText, debt.currency) ?: 0L
    val tooMuch = parsedAmount > debt.remainingAmountMinor

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceCard,
        contentColor = SlateInk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = tr("Record Repayment • %s", debt.personName),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = SlateInk,
            )
            Text(
                text = tr("Remaining balance: %s", MoneyFormatter.formatMinor(debt.remainingAmountMinor, debt.currency)),
                style = TabularStyle,
                fontSize = 13.sp,
                color = MutedSlate,
            )

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = MoneyFormatter.sanitizeDecimalInput(it, debt.currency, allowNegative = false) },
                label = { Text(tr("Repayment Amount (%s)", debt.currency)) },
                isError = tooMuch,
                supportingText = if (tooMuch) {
                    { Text(tr("More than the remaining balance")) }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val div = if (debt.currency.equals("JPY", ignoreCase = true)) 1.0 else 100.0
                OutlinedButton(
                    onClick = {
                        val half = (debt.remainingAmountMinor / 2L).coerceAtLeast(1L)
                        amountText = if (debt.currency.equals("JPY", ignoreCase = true)) half.toString()
                        else String.format(Locale.US, "%.2f", half / div)
                    },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("50%", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        amountText = if (debt.currency.equals("JPY", ignoreCase = true)) debt.remainingAmountMinor.toString()
                        else String.format(Locale.US, "%.2f", debt.remainingAmountMinor / div)
                    },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(tr("Full Amount"), fontSize = 12.sp)
                }
            }

            Text(tr("Settlement Account"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedAccountId == null,
                    onClick = {
                        selectedAccountId = null
                        recordLedgerTx = false
                    },
                    label = { Text(tr("None (Vault only)"), fontSize = 11.sp) },
                )
                accounts.forEach { acc ->
                    FilterChip(
                        selected = selectedAccountId == acc.id,
                        onClick = {
                            selectedAccountId = acc.id
                            recordLedgerTx = true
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
                        Text(tr("Update account balance"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = SlateInk)
                        Text(
                            text = if (debt.direction == "LENT") {
                                tr("Records Income on selected account")
                            } else {
                                tr("Records Expense on selected account")
                            },
                            fontSize = 11.sp,
                            color = MutedSlate,
                        )
                    }
                    Switch(
                        checked = recordLedgerTx,
                        onCheckedChange = { recordLedgerTx = it },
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
                    enabled = parsedAmount > 0L && !tooMuch && !confirmed,
                    onClick = {
                        confirmed = true
                        onConfirm(parsedAmount, selectedAccountId, recordLedgerTx)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(tr("Confirm Repayment"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
