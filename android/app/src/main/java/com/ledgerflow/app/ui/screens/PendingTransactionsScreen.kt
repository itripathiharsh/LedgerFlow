package com.ledgerflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.PossibleDuplicates
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.ReviewTransactionBottomSheet
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.components.accountLabel
import com.ledgerflow.app.ui.components.removedAccountsOf
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.AmberSoft
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.abs

/**
 * Everything that waits for the user's yes: detected payments, pasted alerts and typed entries.
 * Nothing listed here has touched a balance, a budget, the net worth or a forecast yet.
 */
@Composable
fun PendingTransactionsScreen(vm: LedgerViewModel, onBack: () -> Unit) {
    val pending by vm.pendingReviewTransactions.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val allAccounts by vm.accountsIncludingDeleted.collectAsState()
    val categories by vm.categories.collectAsState()
    val allCategories by vm.categoriesIncludingDeleted.collectAsState()
    val transactions by vm.allTransactions.collectAsState()
    val suggester by vm.categorySuggester.collectAsState()
    val vault by vm.vaultState.collectAsState()
    val masked = vault.hideBalances
    val currency = vault.baseCurrency

    var editing by remember { mutableStateOf<TransactionEntity?>(null) }
    var confirmReject by remember { mutableStateOf<PendingDelete?>(null) }
    // "Review later" moves a record to the end of the list for now; it stays pending and nothing is changed.
    var later by rememberSaveable { mutableStateOf(listOf<String>()) }
    val ordered = remember(pending, later) {
        pending.sortedWith(compareBy({ it.id in later }, { -it.occurredAtEpochMs }))
    }
    val categoryNames = remember(allCategories) { allCategories.associate { it.id to it.name } }
    val dateFmt = remember { SimpleDateFormat("d MMM, h:mm a", I18n.dateLocale()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item(key = "header") {
            ScreenHeader(
                title = tr("Pending review"),
                subtitle = if (pending.isEmpty()) tr("Nothing waiting") else tr("%d waiting for your approval", pending.size),
                onNavigate = onBack,
                navigationIcon = Icons.AutoMirrored.Outlined.ArrowBack,
                navigationLabel = tr("Back"),
            )
        }
        item(key = "explainer") {
            Text(
                tr("Nothing here has changed your balances, net worth, budgets or forecasts yet. Approve a record to post it to your ledger."),
                fontSize = 13.sp,
                color = MutedSlate,
            )
        }
        if (pending.isEmpty()) {
            item(key = "empty") {
                CleanCard {
                    Text(tr("You're all caught up"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Text(
                        tr("New payments, pasted alerts and the entries you add will wait here for your approval."),
                        fontSize = 13.sp,
                        color = MutedSlate,
                    )
                }
            }
        }
        items(ordered, key = { it.id }) { tx ->
            val incoming = tx.txType == "INCOME"
            val transfer = tx.txType == "TRANSFER"
            val categoryName = tx.categoryId?.let { categoryNames[it] }
            val duplicate = remember(tx.id, transactions) { PossibleDuplicates.find(tx, transactions) }
            CleanCard(borderColor = AmberWarn.copy(alpha = 0.5f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        text = when {
                            transfer -> tr("Transfer")
                            incoming -> tr("Income")
                            else -> tr("Expense")
                        },
                        containerColor = if (incoming) com.ledgerflow.app.ui.theme.EmeraldSoft else AmberSoft,
                        contentColor = if (incoming) EmeraldDark else AmberWarn,
                    )
                    StatusPill(
                        text = tr(tx.pendingOrigin()),
                        containerColor = com.ledgerflow.app.ui.theme.SkySoft,
                        contentColor = com.ledgerflow.app.ui.theme.SkySync,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        dateFmt.format(Date(tx.occurredAtEpochMs)),
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    MoneyFormatter.formatMinor(
                        abs(tx.amountMinor), tx.currency, showPlus = incoming, masked = masked,
                    ),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        incoming -> EmeraldDark
                        transfer -> SlateInk
                        else -> RoseOutflow
                    },
                )
                Spacer(Modifier.height(8.dp))
                DetailLine(
                    when {
                        transfer -> tr("Between")
                        incoming -> tr("Received from")
                        else -> tr("Paid to")
                    },
                    tx.merchant.ifBlank { tr("Unnamed payment") },
                )
                DetailLine(tr("Account"), allAccounts.accountLabel(tx.accountId))
                DetailLine(
                    tr("Category"),
                    categoryName ?: if (transfer) tr("Not needed") else tr("Needs category"),
                    warn = categoryName == null && !transfer,
                )
                tx.note.takeIf { it.isNotBlank() }?.let { DetailLine(tr("Description"), it) }
                    ?: tx.accountHint.takeIf { it.isNotBlank() }?.let { DetailLine(tr("Details"), it) }
                if (duplicate != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(tr("Looks like a record you already have. Check before approving."), fontSize = 12.sp, color = AmberWarn)
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = com.ledgerflow.app.ui.theme.BorderSubtle)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { vm.approvePending(tx) { editing = tx } },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldDark),
                    ) { Text(tr("Approve"), maxLines = 1) }
                    OutlinedButton(onClick = { editing = tx }, modifier = Modifier.weight(1f)) {
                        Text(tr("Edit"), maxLines = 1)
                    }
                }
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = {
                        confirmReject = PendingDelete(
                            title = tr("Reject this record?"),
                            message = tr("It is removed and your balances stay exactly as they are."),
                        ) { vm.deleteTransaction(tx.id) }
                    }) { Text(tr("Reject"), color = RoseOutflow) }
                    TextButton(onClick = { later = later + tx.id }) { Text(tr("Review later"), color = MutedSlate) }
                }
            }
        }
    }

    editing?.let { target ->
        ReviewTransactionBottomSheet(
            suggester = suggester,
            possibleDuplicate = remember(target.id, transactions) { PossibleDuplicates.find(target, transactions) },
            tx = target,
            accounts = accounts + allAccounts.removedAccountsOf(target),
            categories = categories,
            baseCurrency = currency,
            onDismiss = { editing = null },
            onDelete = { removed ->
                editing = null
                confirmReject = PendingDelete(
                    title = tr("Reject this record?"),
                    message = tr("It is removed and your balances stay exactly as they are."),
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
                editing = null
            },
        )
    }
    ConfirmDeleteDialog(confirmReject) { confirmReject = null }
}

@Composable
private fun DetailLine(label: String, value: String, warn: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        Text(label, fontSize = 12.sp, color = MutedSlate, modifier = Modifier.weight(0.38f))
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = if (warn) AmberWarn else SlateInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.62f),
        )
    }
}
