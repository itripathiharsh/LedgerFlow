package com.ledgerflow.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.sync.ImportPreview
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard

private fun totals(byCurrency: Map<String, Long>): String =
    byCurrency.entries.joinToString(" + ") { (currency, minor) -> MoneyFormatter.formatMinor(minor, currency) }.ifEmpty { "0" }

/**
 * What a CSV or JSON file would do, before it does it: how many rows each way and for how much, which account
 * rows without one are added to, and which way round the file is read.
 */
@Composable
fun ImportPreviewDialog(vm: LedgerViewModel) {
    val prompt by vm.importPrompt.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val current = prompt ?: return
    val preview: ImportPreview = current.preview
    AlertDialog(
        onDismissRequest = { vm.cancelImportPrompt() },
        containerColor = SurfaceCard,
        title = { Text(tr("Import this file?"), color = SlateInk) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    tr("%d rows from a %s file", preview.rows, preview.formatLabel),
                    color = SlateInk, fontSize = 14.sp,
                )
                Text(
                    tr("Money in: %d rows, %s", preview.incomeCount, totals(preview.incomeByCurrency)),
                    color = MutedSlate, fontSize = 13.sp,
                )
                Text(
                    tr("Money out: %d rows, %s", preview.expenseCount, totals(preview.expenseByCurrency)),
                    color = MutedSlate, fontSize = 13.sp,
                )
                if (preview.transferCount > 0) {
                    Text(tr("Transfers: %d rows", preview.transferCount), color = MutedSlate, fontSize = 13.sp)
                }
                if (preview.everyRowReadAsIncome) {
                    Text(
                        tr("Every amount is positive and the file has no type column, so all rows were read as money in. If this file lists your spending, tick the box below."),
                        color = AmberWarn, fontSize = 13.sp,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { vm.setImportFlipped(!current.flipped) },
                ) {
                    Checkbox(checked = current.flipped, onCheckedChange = { vm.setImportFlipped(it) })
                    Text(tr("Read it the other way round (money in becomes money out)"), color = SlateInk, fontSize = 13.sp)
                }
                Text(tr("Rows that name no account are added to:"), color = MutedSlate, fontSize = 13.sp)
                accounts.forEach { account ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { vm.setImportAccount(account.id) },
                    ) {
                        RadioButton(selected = account.id == current.accountId, onClick = { vm.setImportAccount(account.id) })
                        Text(account.name, color = SlateInk, fontSize = 13.sp)
                    }
                }
                if (preview.newAccounts.isNotEmpty()) {
                    Text(
                        tr("New accounts will be added: %s. They start from zero, so check their balances.", preview.newAccounts.joinToString()),
                        color = MutedSlate, fontSize = 13.sp,
                    )
                }
                if (preview.undated > 0) {
                    Text(tr("%d rows have no date and will be dated today.", preview.undated), color = MutedSlate, fontSize = 13.sp)
                }
                if (preview.unreadableDates > 0) {
                    Text(tr("%d rows have a date that cannot be read and will be skipped.", preview.unreadableDates), color = MutedSlate, fontSize = 13.sp)
                }
                Text(
                    tr("Account balances change by these rows. Rows already here are skipped, and you can undo the import afterwards from Settings."),
                    color = MutedSlate, fontSize = 13.sp,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { vm.confirmImportPrompt() },
                enabled = preview.rows > 0 && current.accountId.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
            ) { Text(tr("Import")) }
        },
        dismissButton = { TextButton(onClick = { vm.cancelImportPrompt() }) { Text(tr("Cancel")) } },
    )
}
