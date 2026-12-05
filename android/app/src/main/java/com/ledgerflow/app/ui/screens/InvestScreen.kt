package com.ledgerflow.app.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.HoldingMath
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.CategoryDonutChart
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.EmptyPlaceholder
import com.ledgerflow.app.ui.components.PieChartSlice
import com.ledgerflow.app.ui.components.SectionHeader
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.RoseSoft
import com.ledgerflow.app.ui.theme.SkySoft
import com.ledgerflow.app.ui.theme.SkySync
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.TabularStyle
import java.util.Locale

@Composable
fun InvestScreen(
    vm: LedgerViewModel,
    onOpenDrawer: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    var pendingDeleteConfirm by remember { mutableStateOf<PendingDelete?>(null) }
    val holdings by vm.holdings.collectAsState()
    val vault by vm.vaultState.collectAsState()
    val baseCurrency = vault.baseCurrency
    val masked = vault.hideBalances

    val summary = remember(holdings, baseCurrency) {
        AnalyticsCalculator.computePortfolio(holdings, baseCurrency)
    }

    val nowMs = remember(holdings) { System.currentTimeMillis() }
    var showAddHolding by rememberSaveable { mutableStateOf(false) }
    var selectedHolding by remember { mutableStateOf<HoldingEntity?>(null) }

    val total = summary.totalValueMinor
    val activeClasses = listOf(summary.stocksValueMinor, summary.cryptoValueMinor, summary.forexValueMinor).count { it > 0L }
    val stocksColor = EmeraldPrimary
    val cryptoColor = SkySync
    val forexColor = MutedSlate
    val otherColor = SlateInk
    val allocationSlices = remember(summary, stocksColor, cryptoColor, forexColor, otherColor) {
        if (summary.totalValueMinor <= 0L) {
            emptyList()
        } else {
            val sum = summary.totalValueMinor.toFloat()
            listOfNotNull(
                summary.stocksValueMinor.takeIf { it > 0L }?.let {
                    PieChartSlice("stocks", tr("Stocks"), it, stocksColor, it / sum)
                },
                summary.cryptoValueMinor.takeIf { it > 0L }?.let {
                    PieChartSlice("crypto", tr("Crypto"), it, cryptoColor, it / sum)
                },
                summary.forexValueMinor.takeIf { it > 0L }?.let {
                    PieChartSlice("forex", tr("Forex Cash"), it, forexColor, it / sum)
                },
                // A holding with a class this version does not know (from sync or a restore) is not hidden.
                (summary.totalValueMinor - summary.stocksValueMinor - summary.cryptoValueMinor - summary.forexValueMinor)
                    .takeIf { it > 0L }?.let { PieChartSlice("other", tr("Other"), it, otherColor, it / sum) },
            )
        }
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
                title = tr("Investments"),
                subtitle = "${countOf(holdings.size, "holding")} • $baseCurrency",
                onNavigate = onOpenDrawer,
            )
        }

        // Hero Portfolio Card (strictly real numbers from Room holdings)
        item {
            CleanCard(padding = 18.dp) {
                Text(tr("Total Portfolio Value"), fontSize = 12.sp, color = MutedSlate, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = MoneyFormatter.formatMinor(summary.totalValueMinor, baseCurrency, masked = masked),
                    style = TabularStyle,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateInk,
                )
                Spacer(Modifier.height(6.dp))
                val gainStr = MoneyFormatter.formatMinor(summary.gainMinor, baseCurrency, showPlus = true, masked = masked)
                val pctStr = String.format(Locale.US, "%s%.2f%%", if (summary.gainPercent >= 0) "+" else "", summary.gainPercent)
                StatusPill(
                    text = if (holdings.isEmpty()) tr("No holdings yet") else tr("%s (%s) vs Cost Basis", gainStr, pctStr),
                    containerColor = when {
                        holdings.isEmpty() -> SlateTint
                        summary.gainMinor >= 0 -> EmeraldSoft
                        else -> RoseSoft
                    },
                    contentColor = when {
                        holdings.isEmpty() -> MutedSlate
                        summary.gainMinor >= 0 -> EmeraldDark
                        else -> RoseOutflow
                    },
                )
                if (holdings.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(tr("Prices are the ones you entered, not live quotes."), fontSize = 11.sp, color = MutedSlate)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tr("Cost Basis: %s", MoneyFormatter.formatMinor(summary.totalCostMinor, baseCurrency, masked = masked)),
                        style = TabularStyle,
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                }
            }
        }

        // Asset Allocation Donut Chart Card
        item {
            CleanCard(padding = 16.dp) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(tr("Allocation"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Text(tr("%s Active Classes", activeClasses), fontSize = 12.sp, color = MutedSlate)
                }
                Spacer(Modifier.height(12.dp))
                CategoryDonutChart(
                    slices = allocationSlices,
                    totalMinor = total,
                    currency = baseCurrency,
                    masked = masked,
                    centerSubtitle = tr("Portfolio"),
                    emptyMessage = tr("No portfolio allocation yet."),
                )
            }
        }

        // Holdings List
        item {
            SectionHeader(
                title = tr("Holdings (%s)", holdings.size),
                actionText = tr("+ Add Holding"),
                onActionClick = { showAddHolding = true },
            )
        }

        if (holdings.isEmpty()) {
            item { EmptyPlaceholder(tr("No holdings tracked"), tr("Tap + Add Holding above to track stocks, crypto, or FX reserves.")) }
        } else {
            items(holdings, key = { it.id }) { h ->
                val valLocal = AnalyticsCalculator.safeMultiplyMinor(h.quantity, h.currentPriceMinor)
                val costLocal = AnalyticsCalculator.safeMultiplyMinor(h.quantity, h.avgCostMinor)
                val valBase = FxConverter.convertMinor(valLocal, h.currency, baseCurrency)
                val costBase = FxConverter.convertMinor(costLocal, h.currency, baseCurrency)
                val pnlBase = valBase - costBase
                val pnlPct = if (costBase > 0L) (pnlBase.toDouble() / costBase.toDouble()) * 100.0 else 0.0

                val badgeBg = when (h.assetClass) {
                    "CRYPTO" -> SkySoft
                    "FOREX" -> SlateTint
                    else -> EmeraldSoft
                }
                val badgeFg = when (h.assetClass) {
                    "CRYPTO" -> SkySync
                    "FOREX" -> MutedSlate
                    else -> EmeraldDark
                }
                CleanCard(
                    padding = 14.dp,
                    onClick = { selectedHolding = h },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(badgeBg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(h.symbol.take(4), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = badgeFg)
                            }
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = h.name,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SlateInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    StatusPill(h.exchange.ifBlank { h.assetClass }, badgeBg, badgeFg)
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tr("%s units • %s", HoldingMath.formatQty(h.quantity), MoneyFormatter.formatMinor(valBase, baseCurrency, masked = masked)),
                                    style = TabularStyle,
                                    fontSize = 12.sp,
                                    color = MutedSlate,
                                )
                                val priceAge = HoldingMath.daysSince(h.updatedAtEpochMs, nowMs)
                                val stale = HoldingMath.isStale(h.updatedAtEpochMs, nowMs)
                                Text(
                                    text = if (priceAge == 0) tr("Price updated today") else tr("Price updated %s days ago", priceAge),
                                    fontSize = 11.sp,
                                    color = if (stale) RoseOutflow else MutedSlate,
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = MoneyFormatter.formatMinor(pnlBase, baseCurrency, showPlus = true, masked = masked),
                                style = TabularStyle,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (pnlBase >= 0L) EmeraldDark else RoseOutflow,
                            )
                            Text(
                                text = String.format(Locale.US, "%s%.2f%%", if (pnlPct >= 0.0) "+" else "", pnlPct),
                                style = TabularStyle,
                                fontSize = 11.sp,
                                color = MutedSlate,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddHolding) {
        var symbol by rememberSaveable { mutableStateOf("") }
        var name by rememberSaveable { mutableStateOf("") }
        var exchange by rememberSaveable { mutableStateOf("") }
        var qty by rememberSaveable { mutableStateOf("") }
        var avgCost by rememberSaveable { mutableStateOf("") }
        var currentPrice by rememberSaveable { mutableStateOf("") }
        var assetClass by remember { mutableStateOf("STOCKS") }
        var currency by remember { mutableStateOf(baseCurrency) }

        val parsedQty = qty.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
        val parsedCost = MoneyFormatter.parseDecimalToMinor(avgCost, currency) ?: 0L
        val parsedCur = MoneyFormatter.parseDecimalToMinor(currentPrice, currency) ?: parsedCost
        val priceShown = currentPrice.ifBlank { avgCost }
        val problem = if (symbol.isBlank() && qty.isBlank() && priceShown.isBlank()) null else {
            HoldingMath.issue(symbol, parsedQty, priceShown, parsedCur)
        }
        val canSubmit = HoldingMath.issue(symbol, parsedQty, priceShown, parsedCur) == null

        AlertDialog(
            onDismissRequest = { showAddHolding = false },
            title = { Text(tr("Add Holding")) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    AssetClassChips(assetClass) { assetClass = it }
                    CurrencyChips(currency) { currency = it }
                    OutlinedTextField(
                        value = symbol,
                        onValueChange = { symbol = it },
                        label = { Text(tr("Symbol")) },
                        placeholder = { Text(tr("Ticker / asset code")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(tr("Name (optional)")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = exchange,
                        onValueChange = { exchange = it },
                        label = { Text(tr("Exchange / Wallet (optional)")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = qty,
                        onValueChange = { qty = MoneyFormatter.sanitizeDecimalInput(it, maxDecimalsOverride = HoldingMath.QUANTITY_DECIMALS) },
                        label = { Text(tr("Quantity")) },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = avgCost,
                        onValueChange = { avgCost = MoneyFormatter.sanitizeDecimalInput(it, currency) },
                        label = { Text(tr("Avg Buy Price (%s)", currency)) },
                        placeholder = { Text(if (currency == "JPY") "0" else "0.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = currentPrice,
                        onValueChange = { currentPrice = MoneyFormatter.sanitizeDecimalInput(it, currency) },
                        label = { Text(tr("Current Price (%s, optional)", currency)) },
                        placeholder = { Text(tr("Defaults to buy price")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    IssueHint(problem)
                }
            },
            confirmButton = {
                Button(
                    enabled = canSubmit,
                    onClick = {
                        val effectiveCost = if (parsedCost > 0L) parsedCost else parsedCur
                        vm.addHolding(
                            symbol = symbol,
                            name = name,
                            assetClass = assetClass,
                            exchange = exchange.ifBlank { assetClass },
                            quantity = parsedQty,
                            avgCostMinor = effectiveCost,
                            currentPriceMinor = parsedCur,
                            currency = currency,
                        )
                        showAddHolding = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Add")) }
            },
            dismissButton = { TextButton(onClick = { showAddHolding = false }) { Text(tr("Cancel")) } },
        )
    }

    selectedHolding?.let { holding ->
        var name by remember(holding.id) { mutableStateOf(holding.name) }
        var exchange by remember(holding.id) { mutableStateOf(holding.exchange) }
        var assetClass by remember(holding.id) { mutableStateOf(holding.assetClass) }
        var qtyText by remember(holding.id) { mutableStateOf(HoldingMath.formatQty(holding.quantity)) }
        var costText by remember(holding.id) { mutableStateOf(MoneyFormatter.formatEditableDecimal(holding.avgCostMinor, holding.currency)) }
        var priceText by remember(holding.id) { mutableStateOf(MoneyFormatter.formatEditableDecimal(holding.currentPriceMinor, holding.currency)) }
        val parsedQty = qtyText.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
        val parsedCost = MoneyFormatter.parseDecimalToMinor(costText, holding.currency) ?: 0L
        val parsedNew = MoneyFormatter.parseDecimalToMinor(priceText, holding.currency) ?: 0L
        val problem = HoldingMath.issue(holding.symbol, parsedQty, priceText, parsedNew)
            ?: if (parsedCost <= 0L) HoldingMath.Issue.PRICE else null

        AlertDialog(
            onDismissRequest = { selectedHolding = null },
            title = { Text(tr("Edit %s", holding.symbol)) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = tr(
                            "Avg Buy: %s",
                            MoneyFormatter.formatMinor(holding.avgCostMinor, holding.currency, masked = masked),
                        ),
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                    AssetClassChips(assetClass) { assetClass = it }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(tr("Name (optional)")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = exchange,
                        onValueChange = { exchange = it },
                        label = { Text(tr("Exchange / Wallet (optional)")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = MoneyFormatter.sanitizeDecimalInput(it, maxDecimalsOverride = HoldingMath.QUANTITY_DECIMALS) },
                        label = { Text(tr("Quantity")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = MoneyFormatter.sanitizeDecimalInput(it, holding.currency) },
                        label = { Text(tr("Avg Buy Price (%s)", holding.currency)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = MoneyFormatter.sanitizeDecimalInput(it, holding.currency) },
                        label = { Text(tr("Current Unit Price (%s)", holding.currency)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    IssueHint(problem)
                    OutlinedButton(
                        onClick = {
                            pendingDeleteConfirm = PendingDelete(
                                title = tr("Delete %s?", holding.symbol),
                                message = tr("The holding is removed from your portfolio."),
                            ) { vm.deleteHolding(holding.id) }
                            selectedHolding = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(tr("Delete Holding"), color = RoseOutflow, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = problem == null,
                    onClick = {
                        vm.updateHolding(holding.id, name, assetClass, exchange, parsedQty, parsedCost, parsedNew)
                        selectedHolding = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { selectedHolding = null }) { Text(tr("Cancel")) } },
        )
    }
    ConfirmDeleteDialog(pendingDeleteConfirm) { pendingDeleteConfirm = null }
}

@Composable
private fun AssetClassChips(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("STOCKS" to tr("Stocks"), "CRYPTO" to tr("Crypto"), "FOREX" to tr("Forex Cash")).forEach { (value, label) ->
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label, fontSize = 11.sp) })
        }
    }
}

@Composable
private fun CurrencyChips(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        FxConverter.supportedCurrencies().forEach { code ->
            FilterChip(selected = selected == code, onClick = { onSelect(code) }, label = { Text(code, fontSize = 11.sp) })
        }
    }
}

/** Says why the confirm button is disabled instead of leaving it silently grey. */
@Composable
private fun IssueHint(issue: HoldingMath.Issue?) {
    val text = when (issue) {
        null -> return
        HoldingMath.Issue.SYMBOL -> tr("Enter the symbol or asset code.")
        HoldingMath.Issue.QUANTITY -> tr("Enter a quantity above zero.")
        HoldingMath.Issue.PRICE -> tr("Enter a price above zero.")
        HoldingMath.Issue.PRICE_TOO_SMALL -> tr("Prices are stored to the nearest 0.01. For a very low price, enter the quantity and price for a bundle (for example 1,000 units).")
    }
    Text(text, fontSize = 12.sp, color = RoseOutflow)
}
