package com.ledgerflow.app.ui.screens.analytics

import com.ledgerflow.app.i18n.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.ui.components.BarGroup
import com.ledgerflow.app.ui.components.GroupedBarChart
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.TabularStyle
import java.util.Locale
import kotlin.math.abs

/** What came in, what went out, and how that compares with before. */
fun LazyListScope.cashFlowSection(bundle: AnalyticsBundle, money: Money) {
    item(key = "flow_summary") {
        ChartCard(
            title = tr("Net cash flow"),
            headline = money.signed(bundle.periodNetMinor),
            headlineColor = gainOrLossColor(bundle.periodNetMinor),
            caption = if (bundle.periodInflowMinor > 0L) {
                tr("%s%% of income saved • %s", bundle.periodSavingsRatePct, bundle.range.label)
            } else {
                tr("No income recorded • %s", bundle.range.label)
            },
        ) {
            FigureRow(
                Figure(tr("Income"), money.of(bundle.periodInflowMinor)),
                Figure(tr("Spending"), money.of(bundle.periodOutflowMinor)),
            )
        }
    }

    item(key = "flow_chart") {
        ChartCard(title = tr("Income and spending over time"), caption = tr("Tap a period to read it")) {
            val buckets = bundle.cashFlowBuckets
            if (buckets.all { it.inflowMinor == 0L && it.outflowMinor == 0L }) {
                EmptyNote(tr("No income or spending in this period."))
            } else {
                GroupedBarChart(
                    groups = buckets.map { BarGroup(it.label, it.inflowMinor, it.outflowMinor) },
                    firstName = tr("In"),
                    secondName = tr("Out"),
                    formatValue = money::of,
                )
            }
        }
    }

    item(key = "flow_compare") {
        val comparison = bundle.periodComparison
        ChartCard(
            title = tr("Compared with the period before"),
            caption = tr("%s vs %s", comparison.currentLabel, comparison.previousLabel) +
                if (comparison.previousIsSameDays) " • " + tr("same days of the earlier period") else "",
        ) {
            ComparisonRow(
                tr("Income"), money.of(comparison.currentInflowMinor), money.of(comparison.previousInflowMinor),
                comparison.inflowDeltaPct, higherIsGood = true,
            )
            HorizontalDivider(color = BorderSubtle)
            ComparisonRow(
                tr("Spending"), money.of(comparison.currentOutflowMinor), money.of(comparison.previousOutflowMinor),
                comparison.outflowDeltaPct, higherIsGood = false,
            )
            HorizontalDivider(color = BorderSubtle)
            ComparisonRow(
                tr("Net"), money.signed(comparison.currentNetMinor), money.signed(comparison.previousNetMinor),
                deltaPct = null, higherIsGood = true,
            )
        }
    }

    val movers = bundle.periodComparison.topExpenseMovers
    if (movers.isNotEmpty()) {
        item(key = "flow_movers") {
            ChartCard(title = tr("Biggest changes in spending"), caption = tr("Against the period before")) {
                val largest = movers.maxOf { abs(it.deltaMinor) }.coerceAtLeast(1L)
                ShortList(movers, limit = 4) { mover ->
                    val more = mover.deltaMinor > 0L
                    BarRow(
                        label = mover.name,
                        value = money.signed(mover.deltaMinor),
                        ratio = abs(mover.deltaMinor).toFloat() / largest,
                        color = if (more) LedgerThemeColors.chartSeries[1] else LedgerThemeColors.chartSeries[0],
                        detail = if (more) tr("Spent more") else tr("Spent less"),
                    )
                }
            }
        }
    }
}

@Composable
private fun ComparisonRow(
    label: String,
    current: String,
    previous: String,
    deltaPct: Float?,
    higherIsGood: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp, color = SlateInk)
            Text(tr("Before: %s", previous), style = TabularStyle, fontSize = 11.sp, color = MutedSlate)
        }
        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
            Text(current, style = TabularStyle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
            if (deltaPct != null) {
                val up = deltaPct >= 0f
                Text(
                    "${if (up) "▲" else "▼"} ${String.format(Locale.US, "%.1f", abs(deltaPct))}%",
                    style = TabularStyle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (up == higherIsGood) EmeraldDark else RoseOutflow,
                )
            }
        }
    }
}
