package com.ledgerflow.app.ui.screens.analytics

import com.ledgerflow.app.i18n.tr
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
            title = tr("Credit in use"),
            headline = overall?.let { percentText(it) } ?: money.of(report.totalCreditUsedMinor),
            caption = when {
                report.cards.isEmpty() -> tr("Add a credit card in Accounts to track this.")
                overall == null -> tr("Set a card limit below to see this as a share of your credit.")
                else -> tr("%s of %s • %s", money.of(report.totalCreditUsedMinor), money.of(report.totalCreditLimitMinor), utilisationWord(overall))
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
                                    tr("%s of %s", money.of(card.usedBaseMinor), money.of(card.limitBaseMinor))
                                } else {
                                    tr("No limit set")
                                },
                            )
                            TextButton(onClick = { onEditLimit(card) }) {
                                Text(if (card.limitBaseMinor > 0L) tr("Edit limit") else tr("Set limit"), fontSize = 13.sp)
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
            title = tr("Debt payments against income"),
            headline = ratio?.let { percentText(it) } ?: "—",
            caption = when {
                !report.averagesAvailable -> tr("Needs 30 days of records.")
                ratio == null -> tr("Record income to calculate this.")
                ratio <= 20f -> tr("Healthy: 20% or less")
                ratio <= 36f -> tr("Moderate: 21% to 36%")
                else -> tr("High: above 36%")
            },
        ) {
            FigureRow(
                Figure(tr("Debt payments a month"), money.of(report.monthlyDebtServiceMinor)),
                Figure(tr("Income a month"), if (report.averagesAvailable) money.of(report.avgMonthlyIncomeMinor) else "—"),
            )
        }
    }

    item(key = "debt_list") {
        ChartCard(title = tr("What you owe")) {
            if (report.recurringDebtItems.isEmpty()) {
                EmptyNote(tr("No card balances, loans or instalments."))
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
                                    tr("%s a month", money.of(debt.monthlyEquivalentMinor)),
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
            title = tr("How long your savings would last"),
            headline = runway?.let { tr("%s months", String.format(Locale.US, "%.1f", it)) } ?: "—",
            caption = when {
                !health.averagesAvailable -> tr("Needs 30 days of records.")
                runway == null -> tr("Record spending to calculate this.")
                else -> tr("At your average spending")
            },
        ) {
            FigureRow(
                Figure(tr("Cash and bank"), money.of(health.liquidAssetsMinor)),
                Figure(tr("Net worth"), money.of(health.netWorthMinor), if (health.netWorthMinor < 0L) RoseOutflow else null),
            )
            if (health.netWorthWithInvestmentsMinor != health.netWorthMinor) {
                FigureRow(Figure(tr("Net worth with investments"), money.of(health.netWorthWithInvestmentsMinor)))
            }
        }
    }
}
