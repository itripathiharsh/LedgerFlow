package com.ledgerflow.app.ui.screens.analytics

import com.ledgerflow.app.i18n.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.ui.components.BalanceTrendLineChart
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.TabularStyle
import kotlin.math.abs
import java.util.Locale

/** Where the money is, how that has moved, and where it is heading. */
fun LazyListScope.balanceSection(bundle: AnalyticsBundle, money: Money) {
    item(key = "balance_trend") {
        val trend = bundle.balanceTrend
        val change = trend.changeMinor
        val percent = if (trend.startBalanceMinor != 0L) {
            " (${if (change > 0L) "+" else ""}${String.format(Locale.US, "%.1f", trend.changePercent)}%)"
        } else {
            ""
        }
        ChartCard(
            title = tr("Balance"),
            headline = money.of(trend.endBalanceMinor),
            headlineColor = if (trend.endBalanceMinor < 0L) RoseOutflow else SlateInk,
            caption = tr("%s%s in this period", money.signed(change), percent),
        ) {
            BalanceTrendLineChart(
                points = trend.points,
                lineColor = LedgerThemeColors.chartSeries[0],
                formatValue = money::of,
            )
            Spacer(Modifier.height(16.dp))
            FigureRow(
                Figure(tr("Started at"), money.of(trend.startBalanceMinor)),
                Figure(tr("Lowest"), money.of(trend.minMinor)),
                Figure(tr("Highest"), money.of(trend.maxMinor)),
            )
        }
    }

    item(key = "balance_accounts") {
        val rows = bundle.accountBalances
        ChartCard(
            title = tr("By account"),
            caption = if (rows.isEmpty()) null else countOf(rows.size, "account"),
        ) {
            if (rows.isEmpty()) {
                EmptyNote(tr("Add an account to see where your money is."))
            } else {
                val largest = rows.maxOf { abs(it.baseBalanceMinor) }.coerceAtLeast(1L)
                ShortList(rows, limit = 5) { row ->
                    val owed = AccountTypeCatalog.showsAsOwed(row.accountType, row.baseBalanceMinor)
                    BarRow(
                        label = row.name,
                        value = if (owed) tr("Owed %s", money.of(abs(row.baseBalanceMinor))) else money.of(row.baseBalanceMinor),
                        ratio = abs(row.baseBalanceMinor).toFloat() / largest,
                        color = if (row.baseBalanceMinor < 0L) RoseOutflow else LedgerThemeColors.chartSeries[0],
                        detail = if (row.currency != money.currency) "${row.typeLabel} • ${row.currency}" else row.typeLabel,
                        valueColor = if (row.baseBalanceMinor < 0L) RoseOutflow else SlateInk,
                    )
                }
            }
        }
    }

    item(key = "balance_categories") {
        val rows = bundle.categoryNetBalances
        ChartCard(title = tr("Money in and out by category"), caption = bundle.range.label) {
            if (rows.isEmpty()) {
                EmptyNote(tr("No categorised activity in this period."))
            } else {
                val largest = rows.maxOf { abs(it.netMinor) }.coerceAtLeast(1L)
                ShortList(rows, limit = 5) { row ->
                    BarRow(
                        label = row.name,
                        value = money.signed(row.netMinor),
                        ratio = abs(row.netMinor).toFloat() / largest,
                        color = if (row.netMinor >= 0L) LedgerThemeColors.chartSeries[0] else LedgerThemeColors.chartSeries[1],
                        detail = countOf(row.txCount, "record"),
                    )
                }
            }
        }
    }

    item(key = "balance_forecast") {
        val forecast = bundle.balanceForecast
        ChartCard(
            title = tr("Forecast from scheduled bills"),
            headline = money.of(forecast.projectedEndBalanceMinor),
            // Coloured by the sign of the figure shown, so a negative projection never looks healthy.
            headlineColor = if (forecast.projectedEndBalanceMinor < 0L) RoseOutflow else SlateInk,
            caption = tr("Expected in %s days, %s from scheduled items", forecast.horizonDays, money.signed(forecast.netProjectedDeltaMinor)),
        ) {
            if (forecast.curvePoints.size >= 2) {
                BalanceTrendLineChart(
                    points = forecast.curvePoints,
                    lineColor = LedgerThemeColors.chartSeries[2],
                    formatValue = money::of,
                )
                Spacer(Modifier.height(16.dp))
            }
            FigureRow(
                Figure(tr("Scheduled in"), money.of(forecast.scheduledInflowMinor)),
                Figure(tr("Scheduled out"), money.of(forecast.scheduledOutflowMinor)),
            )
        }
    }

    item(key = "balance_upcoming") {
        val upcoming = bundle.balanceForecast.timeline
        ChartCard(title = tr("Coming up")) {
            if (upcoming.isEmpty()) {
                EmptyNote(tr("Nothing scheduled in the next %s days.", bundle.balanceForecast.horizonDays))
            } else {
                ShortList(upcoming, limit = 4, divided = true) { entry ->
                    val income = entry.txType == "INCOME"
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.title, fontSize = 14.sp, color = SlateInk)
                            val state = when {
                                entry.isOverdue -> tr("Overdue")
                                entry.autoPay -> tr("Auto-pay")
                                else -> null
                            }
                            Text(
                                listOfNotNull(entry.dueDateLabel, entry.accountName, state).joinToString(" • "),
                                fontSize = 11.sp,
                                color = if (entry.isOverdue) RoseOutflow else MutedSlate,
                            )
                        }
                        Text(
                            money.signed(if (income) entry.amountBaseMinor else -entry.amountBaseMinor),
                            style = TabularStyle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = gainOrLossColor(if (income) 1L else -1L),
                        )
                    }
                }
            }
        }
    }
}
