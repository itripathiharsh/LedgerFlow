package com.ledgerflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.ui.components.CheckRow
import com.ledgerflow.app.ui.components.PrimaryButton
import com.ledgerflow.app.ui.components.categoryIcon
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard

/** What the user filled in. [balanceMinor] is only meaningful for a new account. */
data class AccountForm(
    val name: String,
    val institution: String,
    val type: String,
    val currency: String,
    val balanceMinor: Long,
    val lastFour: String,
    val creditLimitMinor: Long,
    val excludeFromStats: Boolean,
)

private data class TypeCopy(
    val nameLabel: String,
    val nameExample: String,
    val institutionLabel: String?,
    val balanceLabel: String,
    val help: String,
)

private fun copyFor(type: String): TypeCopy = when (type) {
    "CASH" -> TypeCopy("Label (optional)", "Cash Wallet", null, "Cash amount", "Notes and coins you carry.")
    "DEBIT_CARD" -> TypeCopy("Card name", "HDFC Debit Card", "Bank (optional)", "Available balance", "Spending comes straight out of this balance.")
    "CREDIT_CARD" -> TypeCopy("Card name", "SBI Cashback Card", "Issuer (optional)", "Amount owed now", "Purchases add to what you owe; repayments reduce it.")
    "LOAN" -> TypeCopy("Loan name", "Home loan", "Lender (optional)", "Amount still owed", "Counted as debt. Repayments reduce it.")
    "SAVINGS" -> TypeCopy("Account name", "Emergency fund", "Bank (optional)", "Current balance", "Money put aside. Transfers into it count as saving.")
    "OVERDRAFT" -> TypeCopy("Account name", "Business current account", "Bank (optional)", "Current balance", "A bank account that can go below zero, up to the agreed limit.")
    "INVESTMENT" -> TypeCopy("Account name", "Mutual funds", "Broker or platform (optional)", "Current value", "Part of net worth, but not money you can spend today.")
    "INSURANCE" -> TypeCopy("Policy name", "LIC endowment policy", "Insurer (optional)", "Current policy value", "Part of net worth. Record premiums as a transfer into it, or as an expense.")
    else -> TypeCopy("Account name", "Main bank account", "Bank (optional)", "Current balance", "An everyday bank account.")
}

/** Adds an account, or edits [editing]. The type, currency and balance are set only when adding. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditorSheet(
    editing: AccountEntity?,
    baseCurrency: String,
    onDismiss: () -> Unit,
    onSave: (AccountForm) -> Unit,
) {
    val key = editing?.id.orEmpty()
    var type by rememberSaveable(key) {
        mutableStateOf(editing?.let { AccountTypeCatalog.normalize(it.accountType) } ?: "CASH")
    }
    var name by rememberSaveable(key) { mutableStateOf(editing?.name.orEmpty()) }
    var institution by rememberSaveable(key) { mutableStateOf(editing?.institution.orEmpty()) }
    var currency by rememberSaveable(key) { mutableStateOf(editing?.currency ?: baseCurrency) }
    var balance by rememberSaveable(key) { mutableStateOf("") }
    var overdrawn by rememberSaveable(key) { mutableStateOf(false) }
    var lastFour by rememberSaveable(key) { mutableStateOf(editing?.lastFour.orEmpty()) }
    var limit by rememberSaveable(key) {
        mutableStateOf(
            editing?.takeIf { it.creditLimitMinor > 0L }
                ?.let { MoneyFormatter.formatEditableDecimal(it.creditLimitMinor, it.currency) }
                .orEmpty()
        )
    }
    var excluded by rememberSaveable(key) { mutableStateOf(editing?.excludeFromStats ?: false) }

    val copy = copyFor(type)
    val hasLimit = AccountTypeCatalog.hasCreditLimit(type)
    val parsedBalance = if (balance.isBlank()) 0L else MoneyFormatter.parseDecimalToMinor(balance, currency)
    val parsedLimit = if (limit.isBlank() || !hasLimit) 0L else MoneyFormatter.parseDecimalToMinor(limit, currency)
    val canSave = (type == "CASH" || name.isNotBlank()) && parsedBalance != null && parsedLimit != null

    fun amountText(raw: String) = MoneyFormatter.sanitizeDecimalInput(raw, currency, allowNegative = false)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceCard,
        contentColor = SlateInk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                if (editing == null) "Add account" else "Edit account",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )

            if (editing == null) {
                // Three to a row, so every type is visible without scrolling sideways.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountTypeCatalog.creatableTypes.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { option ->
                                TypeTile(
                                    type = option,
                                    selected = type == option,
                                    onClick = { type = option },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            Text(copy.help, fontSize = 13.sp, color = MutedSlate)

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(copy.nameLabel) },
                placeholder = { Text(copy.nameExample) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            copy.institutionLabel?.let { label ->
                OutlinedTextField(
                    value = institution,
                    onValueChange = { institution = it },
                    label = { Text(label) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (AccountTypeCatalog.supportsLastFour(type)) {
                OutlinedTextField(
                    value = lastFour,
                    onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) lastFour = it },
                    label = { Text("Last 4 digits (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (editing == null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Currency", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (listOf(baseCurrency) + FxConverter.supportedCurrencies()).distinct().forEach { code ->
                            FilterChip(
                                selected = currency == code,
                                onClick = {
                                    currency = code
                                    balance = MoneyFormatter.sanitizeDecimalInput(balance, code, allowNegative = false)
                                    limit = MoneyFormatter.sanitizeDecimalInput(limit, code, allowNegative = false)
                                },
                                label = { Text(code, fontSize = 12.sp) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = balance,
                    onValueChange = { balance = amountText(it) },
                    label = { Text("${copy.balanceLabel} ($currency)") },
                    placeholder = { Text("0") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (type == "OVERDRAFT") {
                    CheckRow(
                        checked = overdrawn,
                        onCheckedChange = { overdrawn = it },
                        title = "The account is overdrawn",
                        subtitle = "The balance above is money you owe the bank.",
                    )
                }
            }

            if (hasLimit) {
                OutlinedTextField(
                    value = limit,
                    onValueChange = { limit = amountText(it) },
                    label = {
                        Text(if (type == "OVERDRAFT") "Overdraft limit ($currency)" else "Credit limit, optional ($currency)")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            CheckRow(
                checked = excluded,
                onCheckedChange = { excluded = it },
                title = "Exclude from statistics and analytics",
                subtitle = "Its balance and records stay out of Analytics, reports and spending summaries. You can change this at any time.",
            )

            PrimaryButton(
                text = if (editing == null) "Add account" else "Save changes",
                enabled = canSave,
                onClick = {
                    val entered = parsedBalance ?: 0L
                    val signed = if (type == "OVERDRAFT" && overdrawn) -entered else entered
                    onSave(
                        AccountForm(
                            name = if (type == "CASH") name.ifBlank { "Cash Wallet" } else name,
                            institution = if (type == "CASH") "" else institution,
                            type = type,
                            currency = currency,
                            balanceMinor = AccountTypeCatalog.normalizeOpeningBalanceMinor(type, signed),
                            lastFour = if (AccountTypeCatalog.supportsLastFour(type)) lastFour else "",
                            creditLimitMinor = (parsedLimit ?: 0L).coerceAtLeast(0L),
                            excludeFromStats = excluded,
                        )
                    )
                },
            )
        }
    }
}

@Composable
private fun TypeTile(type: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .heightIn(min = 76.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) EmeraldSoft else SurfaceCard,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) EmeraldPrimary else BorderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                categoryIcon(AccountTypeCatalog.iconKey(type)),
                contentDescription = null,
                tint = if (selected) EmeraldDark else MutedSlate,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                AccountTypeCatalog.displayLabel(type),
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) EmeraldDark else SlateInk,
                textAlign = TextAlign.Center,
            )
        }
    }
}
