package com.ledgerflow.app.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.i18n.I18n
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.StatementBalance
import com.ledgerflow.app.domain.StatementDuplicates
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.PrimaryButton
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.TabularStyle
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shows what was read from a statement; nothing is saved until the user presses Import. */
@Composable
fun StatementImportScreen(vm: LedgerViewModel) {
    val state by vm.statementImport.collectAsState()
    val current = state ?: return

    val password = current.password
    if (password != null) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.cancelStatement() },
            containerColor = SurfaceCard,
            title = { Text(tr("This PDF is locked"), color = SlateInk) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("Banks often use your date of birth, customer ID or part of your name. The password stays on this phone and is not saved."),
                        color = MutedSlate,
                        fontSize = 13.sp,
                    )
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        label = { Text(tr("Password")) },
                        isError = password.wrong,
                        supportingText = if (password.wrong) {
                            { Text(tr("That password does not open this file")) }
                        } else {
                            null
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.unlockStatement(typed) }, enabled = typed.isNotEmpty()) { Text(tr("Open")) }
            },
            dismissButton = { TextButton(onClick = { vm.cancelStatement() }) { Text(tr("Cancel")) } },
        )
        return
    }

    val parsed = current.parsed
    if (parsed == null) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = SurfaceCard,
            title = { Text(tr("Reading the statement…"), color = SlateInk) },
            text = { CircularProgressIndicator() },
            confirmButton = { TextButton(onClick = { vm.cancelStatement() }) { Text(tr("Cancel")) } },
        )
        return
    }

    val accounts by vm.accounts.collectAsState()
    val transactions by vm.allTransactions.collectAsState()
    var pickedAccount by rememberSaveable(parsed) { mutableStateOf<String?>(null) }
    val account = accounts.firstOrNull { it.id == pickedAccount }
    var flipped by remember(parsed) { mutableStateOf(setOf<Int>()) }
    // Judged on the direction as shown, so flipping a row refreshes the "already recorded" hint.
    val duplicates = remember(parsed, pickedAccount, transactions, flipped) {
        val shown = parsed.rows.mapIndexed { i, row -> if (i in flipped) row.copy(amountMinor = -row.amountMinor) else row }
        pickedAccount?.let { StatementDuplicates.find(shown, transactions, it) }.orEmpty()
    }
    // The user's own ticks win over the suggestion that duplicates start unticked.
    var ticks by remember(parsed, pickedAccount) { mutableStateOf(mapOf<Int, Boolean>()) }
    var balanceMode by remember(parsed) { mutableStateOf(StatementBalance.KEEP) }
    fun ticked(index: Int) = ticks[index] ?: (index !in duplicates)
    val chosen = parsed.rows.indices.filter { ticked(it) }
    val currency = account?.currency ?: "INR"
    val dates = remember { DateTimeFormatter.ofPattern("d MMM yy", I18n.dateLocale()) }
    val unsure = parsed.rows.indices.count { !parsed.rows[it].directionSure && it !in flipped }

    // A window of its own, so nothing behind it can be touched by accident.
    Dialog(
        onDismissRequest = { vm.cancelStatement() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false,
        ),
    ) { Column(
        modifier = Modifier.fillMaxSize().background(AlabasterBg).statusBarsPadding().navigationBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                ScreenHeader(
                    title = tr("Bank statement"),
                    subtitle = com.ledgerflow.app.domain.entriesFoundText(parsed.rows.size),
                    onNavigate = { vm.cancelStatement() },
                    navigationIcon = Icons.AutoMirrored.Outlined.ArrowBack,
                    navigationLabel = tr("Back"),
                )
            }
            item {
                CleanCard {
                    val mismatches = parsed.balanceMismatches
                    val (message, color) = when {
                        mismatches == null -> tr("No running balance was found, so check the entries yourself.") to AmberWarn
                        mismatches == 0 -> tr("Every running balance adds up.") to EmeraldDark
                        else -> tr("%d running balances do not add up. Compare with your statement.", mismatches) to RoseOutflow
                    }
                    Text(message, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
                    if (parsed.unreadable > 0) {
                        Text(tr("%d dated lines could not be read.", parsed.unreadable), fontSize = 13.sp, color = AmberWarn)
                    }
                    if (unsure > 0) {
                        Text(
                            tr("%d entries are marked “check”: tap the amount to switch between money in and money out.", unsure),
                            fontSize = 13.sp,
                            color = AmberWarn,
                        )
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Which account is this?"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        accounts.forEach {
                            FilterChip(
                                selected = pickedAccount == it.id,
                                onClick = { pickedAccount = it.id },
                                label = { Text(it.name, fontSize = 12.sp) },
                            )
                        }
                    }
                    if (duplicates.isNotEmpty()) {
                        Text(
                            tr("%d look already recorded and are unticked.", duplicates.size),
                            fontSize = 13.sp,
                            color = MutedSlate,
                        )
                    }
                }
            }
            if (account != null) {
                item {
                    CleanCard(padding = 8.dp) {
                        val closing = parsed.closingMinor
                        val options = listOfNotNull(
                            StatementBalance.KEEP to tr(
                                "Keep the balance at %s",
                                MoneyFormatter.formatMinor(account.balanceMinor, account.currency),
                            ),
                            closing?.let {
                                val shown = if (AccountTypeCatalog.isLiability(account.accountType)) -kotlin.math.abs(it) else it
                                StatementBalance.MATCH_STATEMENT to
                                    tr("Set it to the statement's closing %s", MoneyFormatter.formatMinor(shown, account.currency))
                            },
                            StatementBalance.APPLY to tr("Add these entries on top of the balance"),
                        )
                        options.forEach { (mode, label) ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .selectable(selected = balanceMode == mode, role = Role.RadioButton) { balanceMode = mode }
                                    .heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RadioButton(selected = balanceMode == mode, onClick = null)
                                Text(label, fontSize = 13.sp, color = SlateInk)
                            }
                        }
                    }
                }
            }
            itemsIndexed(parsed.rows) { index, row ->
                val signed = if (index in flipped) -row.amountMinor else row.amountMinor
                CleanCard(padding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = ticked(index), onCheckedChange = { ticks = ticks + (index to it) })
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                            Text(row.payee, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SlateInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(row.date.format(dates), fontSize = 12.sp, color = MutedSlate)
                            if (index in duplicates) Text(tr("Already recorded?"), fontSize = 12.sp, color = AmberWarn)
                            if (!row.directionSure && index !in flipped) Text(tr("check"), fontSize = 12.sp, color = AmberWarn)
                        }
                        Column(
                            modifier = Modifier
                                .clickable(onClickLabel = tr("Switch between money in and money out")) {
                                    flipped = if (index in flipped) flipped - index else flipped + index
                                }
                                .heightIn(min = 48.dp)
                                .padding(start = 8.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                MoneyFormatter.formatMinor(signed, currency, showPlus = signed > 0),
                                style = TabularStyle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (signed > 0) EmeraldDark else RoseOutflow,
                            )
                        }
                    }
                }
            }
        }
        PrimaryButton(
            text = if (account == null) tr("Choose an account") else com.ledgerflow.app.domain.importEntriesText(chosen.size),
            enabled = account != null && chosen.isNotEmpty() && !current.saving,
            onClick = {
                val rows = chosen.map { index ->
                    val row = parsed.rows[index]
                    if (index in flipped) row.copy(amountMinor = -row.amountMinor) else row
                }
                vm.importStatement(account!!.id, rows, balanceMode, parsed.closingMinor)
            },
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = 10.dp),
        )
    } }
}
