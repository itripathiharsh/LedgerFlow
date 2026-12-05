package com.ledgerflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.HomeChart
import com.ledgerflow.app.domain.HomeChartData
import com.ledgerflow.app.domain.TrendPoint
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.components.BalanceTrendLineChart
import com.ledgerflow.app.ui.components.BarGroup
import com.ledgerflow.app.ui.components.CategoryDonutChart
import com.ledgerflow.app.ui.components.GroupedBarChart
import com.ledgerflow.app.ui.components.PieChartSlice
import com.ledgerflow.app.ui.components.SectionCard
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.components.parseSliceColor
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.TabularStyle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/** The charts the user switched on in Customize Home, each in its own card, in a fixed order. */
@Composable
internal fun HomeChartCards(
    charts: List<HomeChart>,
    transactions: List<TransactionEntity>,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    currency: String,
    masked: Boolean,
    monthStart: Long,
    weeklyGroups: List<BarGroup>,
    money: (Long) -> String,
) {
    val now = remember(transactions) { System.currentTimeMillis() }
    val fallback = EmeraldPrimary
    val rose = RoseOutflow
    val palette = LedgerThemeColors.chartSeries
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards)) {
        charts.forEach { chart ->
            when (chart) {
                HomeChart.WEEKLY_BARS -> SectionCard(title = tr("Weekly money in and out")) {
                    if (weeklyGroups.any { it.first != 0L || it.second != 0L }) {
                        GroupedBarChart(weeklyGroups, tr("In"), tr("Out"), money, chartHeight = 110.dp)
                    } else EmptyChart()
                }
                HomeChart.CATEGORY_PIE -> SectionCard(title = tr("Spending by category")) {
                    val slices = remember(transactions, categories, monthStart, fallback) {
                        val byId = categories.associateBy { it.id }
                        val rows = HomeChartData.spendByCategory(transactions, categories, currency, now, monthStart)
                        val total = rows.sumOf { it.second }.coerceAtLeast(1L)
                        rows.map { (id, value) ->
                            val cat = byId[id]
                            PieChartSlice(id, cat?.name ?: "", value, parseSliceColor(cat?.colorHex.orEmpty(), fallback), value.toFloat() / total)
                        }
                    }
                    CategoryDonutChart(
                        slices = slices.map { if (it.label.isBlank()) it.copy(label = tr("Other")) else it },
                        totalMinor = slices.sumOf { it.valueMinor },
                        currency = currency,
                        masked = masked,
                        centerSubtitle = tr("Spent"),
                        emptyMessage = tr("No spending recorded this month."),
                    )
                }
                HomeChart.MONTHLY_TREND -> SectionCard(title = tr("Last 6 months")) {
                    val months = remember(transactions) { HomeChartData.monthly(transactions, currency, now) }
                    if (months.any { it.inflowMinor != 0L || it.outflowMinor != 0L }) {
                        GroupedBarChart(
                            months.map { BarGroup(monthName(it.startMs), it.inflowMinor, it.outflowMinor) },
                            tr("In"), tr("Out"), money, chartHeight = 110.dp,
                        )
                    } else EmptyChart()
                }
                HomeChart.DAILY_SPEND -> SectionCard(title = tr("Daily spending, last 30 days")) {
                    val points = remember(transactions) { HomeChartData.dailySpend(transactions, currency, now) }
                    if (points.any { it.valueMinor > 0L }) {
                        BalanceTrendLineChart(points.map { it.withDayLabel() }, rose, formatValue = money)
                    } else EmptyChart()
                }
                HomeChart.SAVINGS_LINE -> SectionCard(title = tr("Saved each month")) {
                    val months = remember(transactions) { HomeChartData.monthly(transactions, currency, now) }
                    if (months.any { it.inflowMinor != 0L || it.outflowMinor != 0L }) {
                        BalanceTrendLineChart(
                            months.map { TrendPoint(monthName(it.startMs), it.startMs, it.netMinor) },
                            fallback, formatValue = money,
                        )
                    } else EmptyChart()
                }
                HomeChart.ACCOUNT_SPLIT -> SectionCard(title = tr("Where your money sits")) {
                    val slices = remember(accounts, palette) {
                        val split = HomeChartData.accountSplit(accounts, currency)
                        val total = split.sumOf { it.second }.coerceAtLeast(1L)
                        split.mapIndexed { i, (acc, value) ->
                            PieChartSlice(acc.id, acc.name, value, palette[i % palette.size], value.toFloat() / total)
                        }
                    }
                    CategoryDonutChart(
                        slices = slices,
                        totalMinor = slices.sumOf { it.valueMinor },
                        currency = currency,
                        masked = masked,
                        centerSubtitle = tr("Total"),
                        emptyMessage = tr("No account holds money yet."),
                    )
                }
                HomeChart.TOP_MERCHANTS -> SectionCard(title = tr("Top places this month")) {
                    val rows = remember(transactions) { HomeChartData.topMerchants(transactions, currency, now, monthStart) }
                    RankedBars(rows, money, fallback)
                }
                HomeChart.WEEKDAY_SPEND -> SectionCard(title = tr("Spending by weekday, last 90 days")) {
                    val rows = remember(transactions) {
                        HomeChartData.weekday(transactions, currency, now).map { (dow, value) -> dayName(dow) to value }
                    }
                    RankedBars(rows.takeIf { r -> r.any { it.second > 0L } }.orEmpty(), money, fallback)
                }
            }
        }
    }
}

private fun TrendPoint.withDayLabel() =
    copy(label = SimpleDateFormat("d MMM", I18n.dateLocale()).format(Date(epochMs)))

private fun monthName(startMs: Long): String = SimpleDateFormat("MMM", I18n.dateLocale()).format(Date(startMs))

private fun dayName(dayOfWeek: Int): String {
    val cal = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, dayOfWeek) }
    return SimpleDateFormat("EEE", I18n.dateLocale()).format(cal.time)
}

@Composable
private fun EmptyChart() {
    Text(tr("Nothing to draw yet. It fills in as you add records."), fontSize = 13.sp, color = MutedSlate)
}

/** A short list of names with a bar each, scaled to the biggest. Touch one to focus it and read its share. */
@Composable
private fun RankedBars(rows: List<Pair<String, Long>>, money: (Long) -> String, color: Color) {
    if (rows.isEmpty()) {
        EmptyChart()
        return
    }
    val top = rows.maxOf { it.second }.coerceAtLeast(1L)
    val total = rows.sumOf { it.second }.coerceAtLeast(1L)
    var picked by remember(rows) { mutableIntStateOf(-1) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEachIndexed { index, (name, value) ->
            val on = picked == index
            val dimmed = picked >= 0 && !on
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) SlateTint else Color.Transparent)
                    .clickable { picked = if (on) -1 else index }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        name, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, color = SlateInk,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Text(money(value), style = TabularStyle, fontSize = 13.sp, color = SlateInk)
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { value.toFloat() / top },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
                    color = if (dimmed) color.copy(alpha = 0.3f) else color,
                    trackColor = SlateTint,
                    drawStopIndicator = {},
                )
                if (on) {
                    Text(
                        tr("%d%% of this list", (value * 100L / total).toInt()),
                        fontSize = 11.sp, color = MutedSlate,
                    )
                }
            }
        }
    }
}
