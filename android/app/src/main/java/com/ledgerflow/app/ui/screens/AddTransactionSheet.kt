package com.ledgerflow.app.ui.screens
import com.ledgerflow.app.ui.components.DateTimeField
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.CalculatorEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.CategoryTree
import com.ledgerflow.app.domain.MagicRuleEngine
import com.ledgerflow.app.data.local.defaultEntryCategoryId
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.domain.MoneyFormatter
import kotlin.math.abs
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.CategoryEditorBottomSheet
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.HierarchicalCategoryPickerSheet
import com.ledgerflow.app.ui.components.HierarchicalCategorySelectorField
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.RoseSoft
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.TabularStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddTransactionScreen(
    vm: LedgerViewModel,
    initialType: String,
    onDismiss: () -> Unit,
) {
    val accounts by vm.accounts.collectAsState()
    val categories by vm.categories.collectAsState()
    val rules by vm.magicRules.collectAsState()
    val vault by vm.vaultState.collectAsState()

    var txType by rememberSaveable { mutableStateOf(initialType) }
    var expr by rememberSaveable { mutableStateOf("0") }
    var pickedAccountId by rememberSaveable { mutableStateOf("") }
    val selectedAccountId = pickedAccountId.takeIf { id -> accounts.any { it.id == id } }
        ?: accounts.firstOrNull { AccountTypeCatalog.normalize(it.accountType) != "LOAN" }?.id
        ?: accounts.firstOrNull()?.id
        ?: ""
    var pickedTargetId by rememberSaveable { mutableStateOf("") }
    val transferTargets = accounts.filter { it.id != selectedAccountId }
    val transferTargetId = pickedTargetId.takeIf { id -> transferTargets.any { it.id == id } }
        ?: transferTargets.firstOrNull()?.id
        ?: ""
    // An entry is made in the currency of the account it moves.
    val currency = accounts.firstOrNull { it.id == selectedAccountId }?.currency ?: vault.baseCurrency
    var occurredAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var multiSelectMode by rememberSaveable { mutableStateOf(false) }
    var selectedCategoryIds by rememberSaveable(stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it })) {
        mutableStateOf<List<String>>(emptyList())
    }
    var activeParentId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateCategoryDialog by rememberSaveable { mutableStateOf(false) }
    var showCategoryPicker by rememberSaveable { mutableStateOf(false) }
    var createInitialParentId by rememberSaveable { mutableStateOf<String?>(null) }
    var createInitialKind by remember { mutableStateOf(initialType) }
    var merchant by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var recurring by rememberSaveable { mutableStateOf(false) }
    var receivedText by rememberSaveable { mutableStateOf("") }

    val evaluatedMinor = remember(expr, currency) { CalculatorEngine.evaluateToMinor(expr, currency) ?: 0L }
    val autoMatch = remember(merchant, note, rules, categories, txType) {
        // The same check the save path makes: a rule never files under a removed or wrong-kind category.
        if (txType == "TRANSFER") MagicRuleEngine.MatchResult(null, null, false)
        else MagicRuleEngine.apply(merchant, note, rules, categories, txType)
    }
    val selectableCategories = remember(categories, txType) {
        // Only categories of this kind: income is never filed under an expense category.
        categories.filter { it.kind == txType }
    }
    val parentCategories = remember(selectableCategories) {
        selectableCategories.filter { it.parentCategoryId == null }
    }
    val childrenByParent = remember(selectableCategories) {
        selectableCategories.filter { it.parentCategoryId != null }.groupBy { it.parentCategoryId!! }
    }
    val catById = remember(categories) { categories.associateBy { it.id } }
    val defaultCategoryId = remember(categories, txType) { defaultEntryCategoryId(categories, txType) }
    // What the user chose last time for this payee; a saved rule still wins.
    val suggester by vm.categorySuggester.collectAsState()
    val suggestedId = remember(suggester, merchant, note, txType, selectableCategories) {
        suggester?.suggest(merchant, txType, note)?.categoryId
            ?.takeIf { id -> selectableCategories.any { it.id == id } }
    }
    val effectivePrimaryId = selectedCategoryIds.firstOrNull()
        ?: autoMatch.categoryId ?: suggestedId ?: defaultCategoryId
    val effectiveCatIds = if (selectedCategoryIds.isNotEmpty()) selectedCategoryIds.toSet() else setOfNotNull(effectivePrimaryId)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
    ) {
    // The built-in keypad needs a tall screen. Shorter ones scroll and use the system keyboard.
    val useKeypad = maxHeight >= 640.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = if (useKeypad) 12.dp else 6.dp),
    ) {
        // Top modal bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(SlateTint),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = tr("Close"), tint = SlateInk)
            }

            Surface(modifier = Modifier.weight(1f), shape = RoundedCornerShape(999.dp), color = SlateTint) {
                Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("EXPENSE" to tr("Expense"), "INCOME" to tr("Income"), "TRANSFER" to tr("Transfer")).forEach { (key, title) ->
                        val active = txType == key
                        Surface(
                            onClick = {
                                if (txType != key) {
                                    txType = key
                                    selectedCategoryIds = emptyList()
                                    activeParentId = null
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) EmeraldPrimary else Color.Transparent,
                        ) {
                            Text(
                                text = title,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) OnEmerald else MutedSlate,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))

            // Hero Amount Card
            CleanCard(padding = 16.dp) {
                Text(tr("Amount in %s", currency), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                Spacer(Modifier.height(6.dp))
                val signPrefix = when (txType) {
                    "EXPENSE" -> "-"
                    "INCOME" -> "+"
                    else -> ""
                }
                val amountColor = if (txType == "EXPENSE") RoseOutflow else if (txType == "INCOME") EmeraldDark else SlateInk
                if (useKeypad) {
                    Text(
                        text = "$signPrefix${MoneyFormatter.currencySymbol(currency)}$expr",
                        style = TabularStyle,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = amountColor,
                    )
                } else {
                    OutlinedTextField(
                        value = if (expr == "0") "" else expr,
                        onValueChange = {
                            expr = MoneyFormatter.sanitizeDecimalInput(it, currency, allowNegative = false).ifBlank { "0" }
                        },
                        prefix = { Text("$signPrefix${MoneyFormatter.currencySymbol(currency)}", color = amountColor) },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = TabularStyle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = amountColor),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(10.dp))
                val sym = MoneyFormatter.currencySymbol(currency)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val divisor = if (currency.equals("JPY", ignoreCase = true)) 1.0 else 100.0
                    listOf("10", "25", "50", "100").forEach { inc ->
                        Surface(
                            onClick = {
                                val next = (evaluatedMinor / divisor) + inc.toDouble()
                                expr = if (next % 1.0 == 0.0) next.toLong().toString() else String.format(Locale.US, "%.2f", next)
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = SlateTint,
                        ) {
                            Text("+$sym$inc", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = SlateInk, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                    Surface(
                        onClick = { expr = "0" },
                        shape = RoundedCornerShape(999.dp),
                        color = RoseSoft,
                    ) {
                        Text(tr("Clear"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = RoseOutflow, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                }
            }

            // Details Card
            CleanCard(padding = 14.dp) {
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text(tr("Merchant / Payee")) },
                    placeholder = { Text(tr("Merchant or payee name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))

                DateTimeField(epochMs = occurredAt, onChange = { occurredAt = it })
                Spacer(Modifier.height(10.dp))

                Text(tr("Account"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                Spacer(Modifier.height(4.dp))
                if (accounts.isEmpty()) {
                    Text(
                        text = tr("No accounts available — add one from the Accounts screen."),
                        fontSize = 12.sp,
                        color = RoseOutflow,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        accounts.forEach { acc ->
                            FilterChip(
                                selected = selectedAccountId == acc.id,
                                onClick = { pickedAccountId = acc.id },
                                label = { Text(acc.name, fontSize = 13.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = EmeraldSoft, selectedLabelColor = EmeraldDark),
                            )
                        }
                    }
                    // The balance is shown once, for the account in use.
                    accounts.firstOrNull { it.id == selectedAccountId }?.let { chosen ->
                        val owed = AccountTypeCatalog.showsAsOwed(chosen.accountType, chosen.balanceMinor)
                        Text(
                            text = (if (owed) tr("Owed ") else tr("Balance ")) + MoneyFormatter.formatMinor(
                                if (owed) abs(chosen.balanceMinor) else chosen.balanceMinor, chosen.currency,
                                masked = vault.hideBalances,
                            ),
                            fontSize = 12.sp,
                            color = MutedSlate,
                        )
                    }
                }

                if (txType == "TRANSFER") {
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Transfer To"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                    Spacer(Modifier.height(4.dp))
                    if (transferTargets.isEmpty()) {
                        Text(tr("Add a second account to transfer between."), fontSize = 12.sp, color = RoseOutflow)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        transferTargets.forEach { acc ->
                            FilterChip(
                                selected = transferTargetId == acc.id,
                                onClick = { pickedTargetId = acc.id },
                                label = { Text(acc.name, fontSize = 12.sp) },
                            )
                        }
                    }
                    // Between two currencies the bank's own rate and fees decide what arrives; let the user say.
                    val destination = transferTargets.firstOrNull { it.id == transferTargetId }
                    if (destination != null && !destination.currency.equals(currency, ignoreCase = true)) {
                        val estimated = FxConverter.convertMinor(evaluatedMinor, currency, destination.currency)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = receivedText,
                            onValueChange = { receivedText = MoneyFormatter.sanitizeDecimalInput(it, destination.currency, allowNegative = false) },
                            label = { Text(tr("Amount received in %s (optional)", destination.currency)) },
                            placeholder = { Text(MoneyFormatter.formatEditableDecimal(estimated, destination.currency).ifBlank { "0" }) },
                            supportingText = { Text(tr("Leave blank to use the app's exchange rate."), fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (selectedCategoryIds.size > 1) tr("Categories (%s)", selectedCategoryIds.size) else tr("Category"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MutedSlate,
                            )
                            if (selectedCategoryIds.isEmpty() && autoMatch.matched) {
                                StatusPill(tr("Auto-Rule"), EmeraldSoft, EmeraldDark)
                            } else if (selectedCategoryIds.isEmpty() && suggestedId != null) {
                                StatusPill(tr("Suggested"), EmeraldSoft, EmeraldDark)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                onClick = {
                                    multiSelectMode = !multiSelectMode
                                    if (!multiSelectMode && selectedCategoryIds.size > 1) {
                                        selectedCategoryIds = listOf(selectedCategoryIds.first())
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = if (multiSelectMode) EmeraldSoft else SlateTint,
                                border = BorderStroke(1.dp, if (multiSelectMode) EmeraldPrimary else BorderSubtle),
                            ) {
                                Text(
                                    text = if (multiSelectMode) tr("Multi: ON") else tr("Multi"),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (multiSelectMode) EmeraldDark else MutedSlate,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                            Surface(
                                onClick = {
                                    createInitialParentId = activeParentId
                                    createInitialKind = if (txType == "INCOME") "INCOME" else "EXPENSE"
                                    showCreateCategoryDialog = true
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = SlateTint,
                                border = BorderStroke(1.dp, BorderSubtle),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(13.dp))
                                    Text(tr("New"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = EmeraldPrimary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))

                    val displaySelectedId = effectiveCatIds.firstOrNull()
                    HierarchicalCategorySelectorField(
                        label = "",
                        selectedCategoryId = displaySelectedId,
                        allCategories = selectableCategories,
                        nullOptionLabel = tr("Tap to browse full category tree"),
                        onClick = { showCategoryPicker = true },
                    )
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        parentCategories.forEach { cat ->
                            val hasSelectedDescendant = effectiveCatIds.any { cid ->
                                CategoryTree.isDescendantOrSelf(cid, cat.id, catById)
                            }
                            val isSelected = cat.id in effectiveCatIds || (activeParentId == cat.id && hasSelectedDescendant)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    activeParentId = cat.id
                                    selectedCategoryIds = if (multiSelectMode) {
                                        if (cat.id in selectedCategoryIds) selectedCategoryIds - cat.id
                                        else selectedCategoryIds + cat.id
                                    } else {
                                        listOf(cat.id)
                                    }
                                },
                                label = { Text(cat.name, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = EmeraldSoft, selectedLabelColor = EmeraldDark),
                            )
                        }
                    }

                    val branchParentId = activeParentId
                        ?: selectedCategoryIds.firstOrNull()?.let { catById[it]?.parentCategoryId ?: it }
                        ?: effectivePrimaryId?.let { catById[it]?.parentCategoryId ?: it }
                    val branchSubs = branchParentId?.let { childrenByParent[it] }.orEmpty()
                    if (branchSubs.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        val parentTitle = branchParentId?.let { CategoryTree.breadcrumbPath(it, catById) }.orEmpty()
                        Text(
                            text = if (parentTitle.isNotBlank()) tr("Subcategories • %s", parentTitle) else tr("Subcategories"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MutedSlate,
                        )
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            branchSubs.forEach { sub ->
                                val subSelected = sub.id in effectiveCatIds || effectiveCatIds.any { cid ->
                                    CategoryTree.isDescendantOrSelf(cid, sub.id, catById)
                                }
                                FilterChip(
                                    selected = subSelected,
                                    onClick = {
                                        val hasGrandchildren = childrenByParent[sub.id].orEmpty().isNotEmpty()
                                        if (!multiSelectMode && hasGrandchildren) {
                                            activeParentId = sub.id
                                        }
                                        selectedCategoryIds = if (multiSelectMode) {
                                            if (sub.id in selectedCategoryIds) {
                                                selectedCategoryIds - sub.id
                                            } else {
                                                val trimmed = branchParentId?.let { selectedCategoryIds - it } ?: selectedCategoryIds
                                                trimmed + sub.id
                                            }
                                        } else {
                                            listOf(sub.id)
                                        }
                                    },
                                    label = { Text(sub.name, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = EmeraldSoft, selectedLabelColor = EmeraldDark),
                                )
                            }
                        }
                    }

                    if (multiSelectMode && selectedCategoryIds.size > 1) {
                        Spacer(Modifier.height(4.dp))
                        val names = selectedCategoryIds.mapNotNull { CategoryTree.breadcrumbPath(it, catById).ifBlank { catById[it]?.name } }.joinToString(", ")
                        Text(
                            text = tr("Split evenly: %s", names),
                            fontSize = 11.sp,
                            color = EmeraldDark,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text(tr("Note")) },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f),
                    )
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text(tr("#Label")) },
                        placeholder = { Text(tr("optional")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (txType != "TRANSFER") {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Recurring monthly payment"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = SlateInk)
                        Switch(
                            checked = recurring,
                            onCheckedChange = { recurring = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = EmeraldPrimary),
                        )
                    }
                }
            }
        }

        // Docked Calculator Keypad & Primary CTA
        Spacer(Modifier.height(8.dp))
        if (useKeypad) CalculatorPad(
            onKey = { key ->
                val ops = setOf("÷", "×", "-", "+")
                expr = when {
                    key == "DEL" -> if (expr.length <= 1) "0" else expr.dropLast(1)
                    key == "." -> {
                        val lastSegment = expr.split('÷', '×', '-', '+').lastOrNull().orEmpty()
                        when {
                            lastSegment.contains('.') -> expr
                            expr.lastOrNull()?.toString() in ops -> "${expr}0."
                            else -> "$expr."
                        }
                    }
                    key in ops -> {
                        when {
                            expr.lastOrNull()?.toString() in ops -> expr.dropLast(1) + key
                            else -> expr + key
                        }
                    }
                    expr == "0" -> key
                    else -> expr + key
                }
            },
        )
        if (useKeypad) Spacer(Modifier.height(10.dp))
        Button(
            enabled = evaluatedMinor > 0L && selectedAccountId.isNotBlank() &&
                (txType != "TRANSFER" || transferTargetId.isNotBlank()),
            onClick = {
                val ok = vm.addTransaction(
                    txType = txType,
                    amountExpr = expr,
                    currency = currency,
                    accountId = selectedAccountId,
                    transferAccountId = transferTargetId,
                    manualCategoryId = selectedCategoryIds.firstOrNull(),
                    merchant = merchant,
                    note = note,
                    labelsCsv = label,
                    recurringMonthly = recurring,
                    fallbackCategoryId = if (txType == "TRANSFER") null else suggestedId ?: defaultCategoryId,
                    selectedCategoryIds = if (txType == "TRANSFER") emptyList() else selectedCategoryIds,
                    occurredAtEpochMs = occurredAt,
                    receivedAmountExpr = if (txType == "TRANSFER") receivedText else "",
                )
                if (ok) onDismiss()
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
        ) {
            val transferTarget = accounts.firstOrNull { it.id == transferTargetId }
            val actionLabel = when {
                txType == "INCOME" -> tr("Save Income")
                txType == "TRANSFER" && transferTarget != null && AccountTypeCatalog.isLiability(transferTarget.accountType) ->
                    tr("Repay %s", AccountTypeCatalog.displayLabel(transferTarget.accountType))
                txType == "TRANSFER" -> tr("Save Transfer")
                else -> tr("Save Expense")
            }
            Text(
                text = "$actionLabel (${MoneyFormatter.formatMinor(evaluatedMinor, currency)})",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            )
        }
    }
    }

    if (showCategoryPicker && txType != "TRANSFER") {
        HierarchicalCategoryPickerSheet(
            title = if (multiSelectMode) tr("Select Categories") else tr("Select Category"),
            categories = categories,
            kindFilter = if (txType == "INCOME") "INCOME" else "EXPENSE",
            selectedIds = effectiveCatIds,
            multiSelect = multiSelectMode,
            onSelectSingle = { chosen ->
                selectedCategoryIds = listOf(chosen.id)
                activeParentId = chosen.parentCategoryId ?: chosen.id
            },
            onConfirmMulti = { ids ->
                selectedCategoryIds = ids
            },
            onQuickCreate = { parentCatId, kindResolved ->
                showCategoryPicker = false
                createInitialParentId = parentCatId
                createInitialKind = kindResolved
                showCreateCategoryDialog = true
            },
            onDismiss = { showCategoryPicker = false },
        )
    }

    if (showCreateCategoryDialog) {
        CategoryEditorBottomSheet(
            editingCategory = null,
            initialKind = createInitialKind.ifBlank { if (txType == "INCOME") "INCOME" else "EXPENSE" },
            initialParentId = createInitialParentId,
            allCategories = categories,
            onDismiss = { showCreateCategoryDialog = false },
            onSave = { name, kind, parentId, iconKey, colorHex, description, priority ->
                vm.addCategory(
                    spendingPriority = priority,
                    name = name,
                    kind = kind,
                    parentCategoryId = parentId,
                    iconKey = iconKey,
                    colorHex = colorHex,
                    description = description,
                    onResult = { ok, _ ->
                        if (ok) {
                            showCreateCategoryDialog = false
                        }
                    },
                    onCreated = { created ->
                        if (created.kind == txType) {
                            selectedCategoryIds = if (multiSelectMode) {
                                (selectedCategoryIds + created.id).distinct()
                            } else {
                                listOf(created.id)
                            }
                            activeParentId = created.parentCategoryId ?: created.id
                        }
                    },
                )
            },
        )
    }
}

@Composable
private fun CalculatorPad(onKey: (String) -> Unit) {
    val rows = listOf(
        listOf("1", "2", "3", "÷"),
        listOf("4", "5", "6", "×"),
        listOf("7", "8", "9", "-"),
        listOf(".", "0", "DEL", "+"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { key ->
                    val isOp = key in listOf("÷", "×", "-", "+")
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clickable { onKey(key) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isOp) LedgerThemeColors.calcOpContainer else SurfaceCard,
                        border = BorderStroke(1.dp, BorderSubtle),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (key == "DEL") {
                                Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = tr("Backspace"), tint = SlateInk, modifier = Modifier.size(18.dp))
                            } else {
                                Text(key, style = TabularStyle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
                            }
                        }
                    }
                }
            }
        }
    }
}
