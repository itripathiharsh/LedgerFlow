package com.ledgerflow.app.ui.screens.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.AnalyticsBundle
import com.ledgerflow.app.domain.AnalyticsHighlights
import com.ledgerflow.app.domain.Highlight
import com.ledgerflow.app.domain.HighlightKind
import com.ledgerflow.app.domain.HighlightTarget
import com.ledgerflow.app.domain.HighlightTone
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.FitText
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.TabularStyle
import java.util.Locale

/** Tab positions in the Analytics screen. */
object AnalyticsTab {
    const val OVERVIEW = 0
    const val BALANCE = 1
    const val CASH_FLOW = 2
    const val SPENDING = 3
    const val DEBT = 4
    const val REPORTS = 5

    fun of(target: HighlightTarget): Int = when (target) {
        HighlightTarget.BALANCE -> BALANCE
        HighlightTarget.CASH_FLOW -> CASH_FLOW
        HighlightTarget.SPENDING -> SPENDING
        HighlightTarget.DEBT -> DEBT
    }
}

/** The first thing seen: the period at a glance, what stands out, and a way into each detail tab. */
fun LazyListScope.overviewSection(
    bundle: AnalyticsBundle,
    money: Money,
    transactions: List<com.ledgerflow.app.data.local.TransactionEntity>,
    nowMs: Long,
    onOpen: (Int) -> Unit,
) {
    item(key = "overview_hero") { HeroCard(bundle, money) }

    val highlights = AnalyticsHighlights.from(bundle)
    item(key = "overview_highlights") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel(tr("What stands out"))
            if (highlights.isEmpty()) {
                CleanCard { Text(tr("Add a few records and the useful findings will appear here."), fontSize = 13.sp, color = MutedSlate) }
            } else {
                highlights.forEach { HighlightCard(it, money) { onOpen(AnalyticsTab.of(it.target)) } }
            }
        }
    }

    item(key = "overview_challenges") { ChallengeCard(transactions, money, nowMs) }

    item(key = "overview_tiles") {
        val health = bundle.financialHealth
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel(tr("Your money"))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
                StatTile(
                    tr("Net worth"), money.of(health.netWorthMinor),
                    if (health.netWorthMinor < 0L) RoseOutflow else SlateInk,
                    Modifier.weight(1f).fillMaxHeight(),
                ) { onOpen(AnalyticsTab.BALANCE) }
                StatTile(
                    tr("Cash and bank"), money.of(health.liquidAssetsMinor), SlateInk,
                    Modifier.weight(1f).fillMaxHeight(),
                ) { onOpen(AnalyticsTab.BALANCE) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
                StatTile(
                    tr("Daily average"), money.of(health.avgDailySpendMinor), SlateInk,
                    Modifier.weight(1f).fillMaxHeight(),
                ) { onOpen(AnalyticsTab.SPENDING) }
                StatTile(
                    tr("Owed"), money.of(health.totalLiabilitiesMinor),
                    if (health.totalLiabilitiesMinor > 0L) RoseOutflow else SlateInk,
                    Modifier.weight(1f).fillMaxHeight(),
                ) { onOpen(AnalyticsTab.DEBT) }
            }
        }
    }

    val categories = bundle.spendingByParentCategory.take(3)
    if (categories.isNotEmpty()) {
        item(key = "overview_spend") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel(tr("Where it went"))
                CleanCard(padding = 18.dp) {
                    categories.forEachIndexed { index, item ->
                        BarRow(
                            label = item.name,
                            value = money.of(item.amountMinor),
                            ratio = item.ratio,
                            color = LedgerThemeColors.chartSeries[index % LedgerThemeColors.chartSeries.size],
                            detail = "${Math.round(item.ratio * 100f)}%",
                        )
                    }
                    TextButton(onClick = { onOpen(AnalyticsTab.SPENDING) }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("See all spending"), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SlateInk, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun HeroCard(bundle: AnalyticsBundle, money: Money) {
    val saved = bundle.periodSavingsRatePct.coerceIn(0, 100)
    CleanCard(padding = 20.dp) {
        Text(tr("Net cash flow"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
        Spacer(Modifier.height(4.dp))
        FitText(
            money.signed(bundle.periodNetMinor), style = TabularStyle, fontSize = 34.sp,
            color = gainOrLossColor(bundle.periodNetMinor), modifier = Modifier.fillMaxWidth(),
        )
        Text(bundle.range.label, fontSize = 12.sp, color = MutedSlate)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            HeroFigure(tr("Income"), money.of(bundle.periodInflowMinor), EmeraldDark, Modifier.weight(1f))
            HeroFigure(tr("Spending"), money.of(bundle.periodOutflowMinor), RoseOutflow, Modifier.weight(1f))
        }
        if (bundle.periodInflowMinor > 0L) {
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(tr("Saved"), fontSize = 12.sp, color = MutedSlate, modifier = Modifier.weight(1f))
                Text(
                    "${bundle.periodSavingsRatePct}%", style = TabularStyle, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, color = SlateInk,
                )
            }
            Spacer(Modifier.height(6.dp))
            Meter(saved / 100f, if (bundle.periodNetMinor >= 0L) EmeraldPrimary else RoseOutflow)
        }
    }
}

@Composable
private fun HeroFigure(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, fontSize = 11.sp, color = MutedSlate)
        Spacer(Modifier.height(2.dp))
        FitText(value, style = TabularStyle, fontSize = 18.sp, color = color, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    CleanCard(modifier = modifier, padding = 14.dp, onClick = onClick) {
        Text(label, fontSize = 12.sp, color = MutedSlate)
        Spacer(Modifier.height(4.dp))
        FitText(value, style = TabularStyle, fontSize = 18.sp, color = valueColor, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun HighlightCard(highlight: Highlight, money: Money, onClick: () -> Unit) {
    val accent = when (highlight.tone) {
        HighlightTone.WATCH -> AmberWarn
        HighlightTone.GOOD -> EmeraldPrimary
        HighlightTone.NEUTRAL -> MutedSlate
    }
    CleanCard(padding = 0.dp, onClick = onClick) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(accent))
            Row(
                modifier = Modifier.weight(1f).padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(highlightText(highlight, money), fontSize = 14.sp, color = SlateInk, modifier = Modifier.weight(1f))
                Text("›", fontSize = 20.sp, color = MutedSlate, modifier = Modifier.padding(start = 8.dp, end = 4.dp))
            }
        }
    }
}

private fun highlightText(h: Highlight, money: Money): String = when (h.kind) {
    HighlightKind.OVERSPENT -> tr("You spent %s more than you earned", money.of(h.amountMinor))
    HighlightKind.SAVING_WELL -> tr("You kept %s%% of your income. That is a healthy saving rate.", h.percent)
    HighlightKind.SAVING_LOW -> tr("You kept %s%% of your income. Aim for 20%% or more.", h.percent)
    HighlightKind.TOP_CATEGORY -> tr("%s is your biggest spend: %s (%s%% of spending)", h.label, money.of(h.amountMinor), h.percent)
    HighlightKind.SPENDING_UP -> tr("Spending is up %s%% on the period before", h.percent)
    HighlightKind.SPENDING_DOWN -> tr("Spending is down %s%% on the period before", h.percent)
    HighlightKind.BIGGEST_MOVER -> tr("%s grew the most: %s more than before", h.label, money.of(h.amountMinor))
    HighlightKind.OVERDUE_BILLS -> tr("%s scheduled bills are overdue", h.percent)
    HighlightKind.LOW_FORECAST -> tr("Scheduled bills could take your balance to %s", money.of(h.amountMinor))
    HighlightKind.CREDIT_HIGH -> tr("You are using %s%% of your credit limit", h.percent)
    HighlightKind.RUNWAY_SHORT -> tr("Your savings would last about %s months", h.percent)
    HighlightKind.RUNWAY_OK -> tr("Your savings would last about %s months. That is a good cushion.", h.percent)
}
