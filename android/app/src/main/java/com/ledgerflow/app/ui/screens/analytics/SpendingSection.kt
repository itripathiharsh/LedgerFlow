package com.ledgerflow.app.ui.screens.analytics

import com.ledgerflow.app.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.BreakdownItem
import com.ledgerflow.app.domain.CashFlow
import com.ledgerflow.app.domain.CategoryHierarchy
import com.ledgerflow.app.domain.CategoryTree
import kotlin.math.roundToInt
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.ui.components.CategoryDonutChart
import com.ledgerflow.app.ui.components.PieChartSlice
import com.ledgerflow.app.ui.components.SpendHeatmapCard
import com.ledgerflow.app.ui.components.parseSliceColor
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import kotlin.math.abs

/** Everything the spending cards need besides the computed report. */
class SpendingData(
    val transactions: List<TransactionEntity>,
    val categories: List<CategoryEntity>,
    val monthly: AnalyticsCalculator.MonthlyHeatmapData,
    val rolling: AnalyticsCalculator.RollingHeatmapData,
    val masked: Boolean,
    val repeats: List<com.ledgerflow.app.domain.RepeatingCharge> = emptyList(),
    val onRemind: (com.ledgerflow.app.domain.RepeatingCharge) -> Unit = {},
)

/** What the money was spent on, when, and with whom. */
fun LazyListScope.spendingSection(bundle: AnalyticsBundle, data: SpendingData, money: Money) {
    item(key = "spend_breakdown") { BreakdownCard(bundle, data, money) }

    item(key = "spend_nature") {
        val nature = bundle.spendingNature
        ChartCard(title = tr("Must, need, want and debt"), caption = bundle.range.label) {
            if (nature.totalClassifiedMinor <= 0L) {
                EmptyNote(tr("Record spending or repayments to see this mix."))
            } else {
                val colors = LedgerThemeColors.chartSeries
                val parts = listOf(
                    Triple(tr("Must"), nature.mustMinor, nature.mustRatio) to colors[0],
                    Triple(tr("Need"), nature.needsMinor, nature.needsRatio) to colors[2],
                    Triple(tr("Want"), nature.wantsMinor, nature.wantsRatio) to colors[3],
                    Triple(tr("Savings and debt"), nature.savingsAndDebtMinor, nature.savingsRatio) to colors[4],
                )
                Row(
                    modifier = Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    parts.filter { it.first.third > 0f }.forEach { (part, color) ->
                        Box(Modifier.weight(part.third.coerceAtLeast(0.01f)).fillMaxHeight().background(color))
                    }
                }
                Spacer(Modifier.height(10.dp))
                val percents = com.ledgerflow.app.domain.Percentages.wholePercents(parts.map { it.first.second })
                parts.forEachIndexed { index, (part, color) ->
                    LegendRow(color, part.first, money.of(part.second), "${percents[index]}%")
                }
                Spacer(Modifier.height(6.dp))
                Text(tr("Set Must, Need or Want on each category in Categories."), fontSize = 11.sp, color = MutedSlate)
                Text(
                    tr("Money moved into savings, loans or investments counts as savings and debt. A card payment counts once it is more than the card spending in the same period."),
                    fontSize = 11.sp,
                    color = MutedSlate,
                )
            }
        }
    }

    item(key = "spend_days") {
        SpendHeatmapCard(
            monthlyData = data.monthly,
            rollingData = data.rolling,
            currency = money.currency,
            masked = data.masked,
            allowModeSwitch = true,
        )
    }

    item(key = "spend_week") {
        val nature = bundle.spendingNature
        val health = bundle.financialHealth
        ChartCard(
            title = tr("Daily average"),
            headline = money.of(health.avgDailySpendMinor),
            caption = bundle.range.label,
        ) {
            val largest = maxOf(nature.weekdaySpendMinor, nature.weekendSpendMinor).coerceAtLeast(1L)
            BarRow(
                tr("Weekdays"), money.of(nature.weekdaySpendMinor),
                nature.weekdaySpendMinor.toFloat() / largest, LedgerThemeColors.chartSeries[2],
            )
            BarRow(
                tr("Weekends"), money.of(nature.weekendSpendMinor),
                nature.weekendSpendMinor.toFloat() / largest, LedgerThemeColors.chartSeries[2],
            )
            Spacer(Modifier.height(8.dp))
            FigureRow(Figure(tr("Scheduled bills per year"), money.of(health.annualizedSubscriptionsMinor)))
        }
    }

    if (data.repeats.isNotEmpty()) {
        item(key = "spend_repeats") { RepeatingCard(data.repeats, money, data.onRemind) }
    }

    val merchants = bundle.spendingNature.topMerchants
    if (merchants.isNotEmpty()) {
        item(key = "spend_merchants") {
            ChartCard(title = tr("Top places"), caption = bundle.range.label) {
                val largest = merchants.maxOf { it.amountMinor }.coerceAtLeast(1L)
                ShortList(merchants, limit = 5) { merchant ->
                    BarRow(
                        label = merchant.name,
                        value = money.of(merchant.amountMinor),
                        ratio = merchant.amountMinor.toFloat() / largest,
                        color = LedgerThemeColors.chartSeries[1],
                        detail = countOf(merchant.txCount, "payment"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BreakdownCard(bundle: AnalyticsBundle, data: SpendingData, money: Money) {
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 categories, 1 subcategories, 2 labels
    var drillParentId by rememberSaveable { mutableStateOf<String?>(null) }
    val categoryById = remember(data.categories) { data.categories.associateBy { it.id } }
    val range = bundle.range

    val items = remember(mode, drillParentId, bundle, data.transactions, categoryById, money.currency) {
        val parent = drillParentId
        when {
            mode == 1 -> bundle.spendingBySubcategory
            mode == 2 -> bundle.spendingByLabels
            parent == null -> bundle.spendingByParentCategory
            else -> breakdownWithin(
                parent,
                data.transactions.filter {
                    CashFlow.counts(it) && it.txType == "EXPENSE" &&
                        it.occurredAtEpochMs in range.startEpochMs..range.endEpochMs
                },
                categoryById,
                money.currency,
            )
        }
    }
    val total = items.sumOf { it.amountMinor }
    val fallbackColor = EmeraldPrimary
    val slices = remember(items, fallbackColor) {
        items.map {
            PieChartSlice(it.id, it.name, it.amountMinor, parseSliceColor(it.colorHex, fallbackColor), it.ratio)
        }
    }

    ChartCard(title = tr("Spending by category"), caption = range.label) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(tr("Categories"), tr("Subcategories"), tr("Labels")).forEachIndexed { index, label ->
                FilterChip(
                    selected = mode == index,
                    onClick = {
                        mode = index
                        drillParentId = null
                    },
                    label = { Text(label, fontSize = 12.sp) },
                )
            }
        }

        val parent = drillParentId
        if (mode == 0 && parent != null) {
            val trail = remember(parent, categoryById) { CategoryTree.ancestorsOf(parent, categoryById) }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AssistChip(onClick = { drillParentId = null }, label = { Text(tr("‹ All categories"), fontSize = 12.sp) })
                trail.forEach { crumb ->
                    FilterChip(
                        selected = crumb.id == parent,
                        onClick = { drillParentId = crumb.id },
                        label = { Text(crumb.name, fontSize = 12.sp) },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        CategoryDonutChart(
            slices = slices,
            totalMinor = total,
            currency = money.currency,
            masked = data.masked,
            centerSubtitle = tr("Spent"),
            emptyMessage = tr("No spending recorded in this period."),
        )

        if (mode == 0) {
            val drillable = remember(items, data.categories, drillParentId) {
                items.filter { item ->
                    item.id != drillParentId && data.categories.any {
                        it.deletedAtEpochMs == null && it.parentCategoryId == item.id
                    }
                }
            }
            if (drillable.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(tr("Look inside"), fontSize = 12.sp, color = MutedSlate)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    drillable.forEach { item ->
                        AssistChip(onClick = { drillParentId = item.id }, label = { Text("${item.name} ›", fontSize = 12.sp) })
                    }
                }
            }
        }
    }
}

/** Spending under [parentId], grouped by its direct subcategories. */
private fun breakdownWithin(
    parentId: String,
    expenses: List<TransactionEntity>,
    categoryById: Map<String, CategoryEntity>,
    currency: String,
): List<BreakdownItem> {
    val children = categoryById.values.filter { it.deletedAtEpochMs == null && it.parentCategoryId == parentId }
    val amounts = HashMap<String, Long>()
    val counts = HashMap<String, Int>()
    var total = 0L
    for (tx in expenses) {
        val assigned = tx.categoryIdsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOfNotNull(tx.categoryId) }
        val inside = assigned.filter { CategoryTree.isDescendantOrSelf(it, parentId, categoryById) }
        if (inside.isEmpty()) continue
        val magnitude = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, currency))
        if (magnitude <= 0L) continue
        total += magnitude
        // Minor units are conserved across the categories of one record, so the items add up to the total.
        CategoryHierarchy.allocateAcrossIds(magnitude, inside).forEach { (id, share) ->
            val child = children.firstOrNull { CategoryTree.isDescendantOrSelf(id ?: parentId, it.id, categoryById) }
            val bucket = child?.id ?: parentId
            amounts[bucket] = (amounts[bucket] ?: 0L) + share
            counts[bucket] = (counts[bucket] ?: 0) + 1
        }
    }
    if (total <= 0L) return emptyList()
    return amounts.entries.sortedByDescending { it.value }.map { (id, amount) ->
        val category = categoryById[id]
        BreakdownItem(
            id = id,
            name = if (id == parentId) tr("%s (not in a subcategory)", category?.name ?: "Other") else category?.name ?: tr("Other"),
            colorHex = category?.colorHex ?: "#059669",
            amountMinor = amount,
            txCount = counts[id] ?: 0,
            ratio = (amount.toFloat() / total.toFloat()).coerceIn(0f, 1f),
        )
    }
}
