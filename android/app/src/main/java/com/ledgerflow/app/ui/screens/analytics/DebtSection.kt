package com.ledgerflow.app.ui.screens.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.domain.CardUtilizationRow
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.TabularStyle
import java.util.Locale

/** Share of a credit limit in use: under 30% is comfortable, 70% and up is high. */
@Composable
private fun utilisationColor(percent: Float): Color = when {
    percent >= 70f -> RoseOutflow
    percent >= 30f -> AmberWarn
    else -> EmeraldPrimary
}

private fun utilisationWord(percent: Float): String = when {
    percent >= 70f -> "high"
    percent >= 30f -> "moderate"
    else -> "low"
}

private fun percentText(value: Float): String = "${String.format(Locale.US, "%.1f", value)}%"

/** What is owed, how heavy it is, and how long savings would last. */
fun LazyListScope.debtSection(
    bundle: AnalyticsBundle,
    money: Money,
    onEditLimit: (CardUtilizationRow) -> Unit,
) {
    val report = bundle.creditAndDebt

    item(key = "debt_utilisation") {
        val overall = report.overallUtilizationPct
        ChartCard(
            title = "Credit in use",
            headline = overall?.let { percentText(it) } ?: money.of(report.totalCreditUsedMinor),
            caption = when {
                report.cards.isEmpty() -> "Add a credit card in Accounts to track this."
                overall == null -> "Set a card limit below to see this as a share of your credit."
                else -> "${money.of(report.totalCreditUsedMinor)} of ${money.of(report.totalCreditLimitMinor)} • ${utilisationWord(overall)}"
            },
            content = if (report.cards.isEmpty()) {
                null
            } else {
                {
                    report.cards.forEach { card ->
                        val percent = card.utilizationPercent
                        val name = if (card.lastFour.isNotBlank()) "${card.name} ••${card.lastFour}" else card.name
                        Column(modifier = Modifier.fillMaxWidth()) {
                            BarRow(
                                label = name,
                                value = percent?.let { percentText(it) } ?: money.of(card.usedBaseMinor),
                                ratio = (percent ?: 0f) / 100f,
                                color = utilisationColor(percent ?: 0f),
                                detail = if (card.limitBaseMinor > 0L) {
                                    "${money.of(card.usedBaseMinor)} of ${money.of(card.limitBaseMinor)}"
                                } else {
                                    "No limit set"
                                },
                            )
                            TextButton(onClick = { onEditLimit(card) }) {
                                Text(if (card.limitBaseMinor > 0L) "Edit limit" else "Set limit", fontSize = 13.sp)
                            }
                        }
                    }
                }
            },
        )
    }

    item(key = "debt_income") {
        val ratio = report.debtToIncomePct
        ChartCard(
            title = "Debt payments against income",
            headline = ratio?.let { percentText(it) } ?: "—",
            caption = when {
                ratio == null -> "Record income to calculate this."
                ratio <= 20f -> "Healthy: 20% or less"
                ratio <= 36f -> "Moderate: 21% to 36%"
                else -> "High: above 36%"
            },
        ) {
            FigureRow(
                Figure("Debt payments a month", money.of(report.monthlyDebtServiceMinor)),
                Figure("Income a month", money.of(report.avgMonthlyIncomeMinor)),
            )
        }
    }

    item(key = "debt_list") {
        ChartCard(title = "What you owe") {
            if (report.recurringDebtItems.isEmpty()) {
                EmptyNote("No card balances, loans or instalments.")
            } else {
                ShortList(report.recurringDebtItems, limit = 4, divided = true) { debt ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(debt.title, fontSize = 14.sp, color = SlateInk)
                            Text(debt.subtitle, fontSize = 11.sp, color = MutedSlate)
                        }
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                            Text(
                                money.of(debt.balanceOrAmountMinor),
                                style = TabularStyle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SlateInk,
                            )
                            if (debt.monthlyEquivalentMinor > 0L) {
                                Text(
                                    "${money.of(debt.monthlyEquivalentMinor)} a month",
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
    }

    item(key = "debt_resilience") {
        val health = bundle.financialHealth
        val runway = health.emergencyRunwayMonths
        ChartCard(
            title = "How long your savings would last",
            headline = runway?.let { "${String.format(Locale.US, "%.1f", it)} months" } ?: "—",
            caption = if (runway == null) "Record spending to calculate this." else "At your current spending",
        ) {
            FigureRow(
                Figure("Cash and bank", money.of(health.liquidAssetsMinor)),
                Figure("Net worth", money.of(health.netWorthMinor), if (health.netWorthMinor < 0L) RoseOutflow else null),
            )
        }
    }
}
