package com.ledgerflow.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.BillSplit
import com.ledgerflow.app.domain.FriendShare
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.PrimaryButton
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard

private val nameListSaver = listSaver<List<String>, String>(save = { it }, restore = { it })

/** Records a bill the user paid for a group: their share as spending, the rest as money lent. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SplitBillSheet(vm: LedgerViewModel, onDismiss: () -> Unit) {
    val accounts by vm.accounts.collectAsState()
    val categories by vm.categories.collectAsState()
    val debts by vm.debts.collectAsState()
    val suggester by vm.categorySuggester.collectAsState()

    var title by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var pickedAccount by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var friends by rememberSaveable(stateSaver = nameListSaver) { mutableStateOf(emptyList<String>()) }
    var newName by rememberSaveable { mutableStateOf("") }
    var includeMe by rememberSaveable { mutableStateOf(true) }
    var uneven by rememberSaveable { mutableStateOf(false) }
    // Typed shares, by friend, used only for an uneven split.
    var typed by remember { mutableStateOf(mapOf<String, String>()) }

    val account = accounts.firstOrNull { it.id == pickedAccount } ?: accounts.firstOrNull()
    val currency = account?.currency ?: "INR"
    val total = MoneyFormatter.parseDecimalToMinor(amount, currency) ?: 0L
    val expenseCategories = categories.filter { it.kind == "EXPENSE" && it.parentCategoryId == null }
    val suggested = remember(suggester, title) { suggester?.suggest(title, "EXPENSE")?.categoryId }
    val categoryId = pickedCategory ?: suggested
        ?: expenseCategories.firstOrNull { it.name.equals("General", ignoreCase = true) }?.id
        ?: expenseCategories.firstOrNull()?.id

    val equal = BillSplit.equalShares(total, friends.size + if (includeMe) 1 else 0)
    val shares = friends.mapIndexed { index, name ->
        val share = if (uneven) {
            MoneyFormatter.parseDecimalToMinor(typed[name].orEmpty(), currency) ?: 0L
        } else {
            // The user takes the first share, so spare paise land on them first.
            equal.getOrElse(index + if (includeMe) 1 else 0) { 0L }
        }
        FriendShare(name, share)
    }
    val mine = when {
        !includeMe -> 0L
        uneven -> total - shares.sumOf { it.amountMinor }
        else -> equal.firstOrNull() ?: 0L
    }
    val problem = BillSplit.problem(total, mine, shares)
    val known = debts.map { MoneyFormatter.toTitleCaseName(it.personName) }.distinctBy { it.lowercase() }
        .filter { name -> friends.none { it.equals(name, ignoreCase = true) } }.take(8)

    fun addFriend(raw: String) {
        val name = MoneyFormatter.toTitleCaseName(raw)
        if (name.isNotBlank() && friends.size < BillSplit.MAX_FRIENDS &&
            friends.none { it.equals(name, ignoreCase = true) }
        ) {
            friends = friends + name
        }
        newName = ""
    }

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("Split a bill"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                tr("For a bill you paid. Your share is spending; what friends owe shows under Debts."),
                fontSize = 13.sp,
                color = MutedSlate,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(tr("What was it for?")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = MoneyFormatter.sanitizeDecimalInput(it, currency, allowNegative = false) },
                label = { Text(tr("Amount in %s", currency)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(tr("Paid from"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                accounts.forEach {
                    FilterChip(
                        selected = account?.id == it.id,
                        onClick = { pickedAccount = it.id },
                        label = { Text(it.name, fontSize = 12.sp) },
                    )
                }
            }
            Text(tr("Category"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chosenFirst = expenseCategories.sortedByDescending { it.id == categoryId }
                chosenFirst.forEach {
                    FilterChip(
                        selected = categoryId == it.id,
                        onClick = { pickedCategory = it.id },
                        label = { Text(it.name, fontSize = 12.sp) },
                    )
                }
            }
            Text(tr("Friends"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(tr("Friend's name")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { addFriend(newName) }),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { addFriend(newName) }, enabled = newName.isNotBlank()) { Text(tr("Add")) }
            }
            if (known.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    known.forEach { name ->
                        FilterChip(selected = false, onClick = { addFriend(name) }, label = { Text("+ $name", fontSize = 12.sp) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("I am one of the people sharing"), fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = includeMe, onCheckedChange = { includeMe = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Different amounts"), fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = uneven,
                    onCheckedChange = { on ->
                        // Start from the even split, so only the differences need typing.
                        if (on) typed = shares.associate { it.name to MoneyFormatter.formatEditableDecimal(it.amountMinor, currency) }
                        uneven = on
                    },
                )
            }
            if (includeMe && friends.isNotEmpty()) {
                Text(
                    tr("Your share: %s", MoneyFormatter.formatMinor(mine, currency)),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (mine < 0L) RoseOutflow else SlateInk,
                )
            }
            shares.forEach { share ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(share.name, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (uneven) {
                        OutlinedTextField(
                            value = typed[share.name].orEmpty(),
                            onValueChange = {
                                typed = typed + (share.name to
                                    MoneyFormatter.sanitizeDecimalInput(it, currency, allowNegative = false))
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.width(130.dp),
                        )
                    } else {
                        Text(MoneyFormatter.formatMinor(share.amountMinor, currency), fontSize = 14.sp)
                    }
                    IconButton(onClick = { friends = friends - share.name }) {
                        Icon(Icons.Outlined.Close, contentDescription = tr("Remove %s", share.name), tint = MutedSlate)
                    }
                }
            }
            if (problem != null && total > 0L && friends.isNotEmpty()) {
                Text(tr(problem), fontSize = 13.sp, color = RoseOutflow)
            }
            PrimaryButton(
                text = tr("Save split"),
                enabled = problem == null && account != null,
                onClick = {
                    vm.splitBill(title, account!!.id, categoryId, total, mine, shares)
                    onDismiss()
                },
            )
        }
    }
}
