package com.ledgerflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.HomeChart
import com.ledgerflow.app.domain.HomeLayout
import com.ledgerflow.app.domain.HomeSection
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk

private fun sectionTitle(section: HomeSection): String = when (section) {
    HomeSection.STORIES -> tr("Story circles")
    HomeSection.ACCOUNTS -> tr("Account cards")
    HomeSection.NET_WORTH -> tr("Net worth")
    HomeSection.PENDING -> tr("Pending review")
    HomeSection.COMING_UP -> tr("Coming up and bills")
    HomeSection.MONTH -> tr("This month figures")
    HomeSection.CHARTS -> tr("Charts")
    HomeSection.BUDGETS -> tr("Budgets")
    HomeSection.GOALS -> tr("Savings goals")
    HomeSection.RECENT -> tr("Recent records")
}

private fun chartTitle(chart: HomeChart): String = when (chart) {
    HomeChart.WEEKLY_BARS -> tr("Weekly bars")
    HomeChart.CATEGORY_PIE -> tr("Category pie")
    HomeChart.MONTHLY_TREND -> tr("6-month bars")
    HomeChart.DAILY_SPEND -> tr("Daily spending line")
    HomeChart.SAVINGS_LINE -> tr("Savings line")
    HomeChart.ACCOUNT_SPLIT -> tr("Account split")
    HomeChart.TOP_MERCHANTS -> tr("Top places")
    HomeChart.WEEKDAY_SPEND -> tr("Weekday spending")
}

/** Lets the user decide what Home shows, in what order, which chart, and which account comes first. */
@Composable
fun CustomizeHomeScreen(vm: LedgerViewModel, onBack: () -> Unit) {
    val layout by vm.homeLayout.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val ordered = layout.orderAccounts(accounts)
    val all = layout.fullOrder()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item {
            ScreenHeader(
                title = tr("Customize Home"),
                onNavigate = onBack,
                navigationIcon = Icons.AutoMirrored.Outlined.ArrowBack,
                navigationLabel = tr("Back"),
            ) {
                TextButton(onClick = { vm.updateHomeLayout { HomeLayout() } }) { Text(tr("Reset")) }
            }
            Text(
                tr("Switch blocks on or off and move them up or down. Nothing is deleted; you can bring any block back."),
                fontSize = 13.sp, color = MutedSlate,
            )
        }

        item {
            CleanCard {
                Text(tr("Blocks on Home"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                all.forEachIndexed { index, section ->
                    if (index > 0) HorizontalDivider(color = BorderSubtle)
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Switch(
                            checked = layout.isVisible(section),
                            onCheckedChange = { vm.updateHomeLayout { it.toggle(section) } },
                        )
                        Text(
                            sectionTitle(section), fontSize = 14.sp, color = SlateInk,
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                        )
                        IconButton(onClick = { vm.updateHomeLayout { it.move(section, -1) } }, enabled = index > 0) {
                            Icon(Icons.Outlined.ExpandLess, contentDescription = tr("Move up"), tint = SlateInk)
                        }
                        IconButton(onClick = { vm.updateHomeLayout { it.move(section, 1) } }, enabled = index < all.lastIndex) {
                            Icon(Icons.Outlined.ExpandMore, contentDescription = tr("Move down"), tint = SlateInk)
                        }
                    }
                }
            }
        }

        item {
            CleanCard {
                Text(tr("Charts on Home"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                Text(tr("Pick as many as you like. They show together in the Charts block."), fontSize = 13.sp, color = MutedSlate)
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeChart.entries.forEach { chart ->
                        FilterChip(
                            selected = layout.isChartOn(chart),
                            onClick = { vm.updateHomeLayout { it.toggleChart(chart) } },
                            label = { Text(chartTitle(chart), fontSize = 12.sp) },
                        )
                    }
                }
                if (layout.charts.isEmpty()) {
                    Text(tr("No charts selected."), fontSize = 12.sp, color = MutedSlate)
                }
            }
        }

        item {
            CleanCard {
                Text(tr("Account order"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                Text(tr("The first accounts here appear first on Home, three to a view."), fontSize = 13.sp, color = MutedSlate)
                if (ordered.isEmpty()) Text(tr("No accounts yet."), fontSize = 13.sp, color = MutedSlate)
                ordered.forEachIndexed { index, account ->
                    if (index > 0) HorizontalDivider(color = BorderSubtle)
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${index + 1}", fontSize = 13.sp, color = MutedSlate,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                        Text(
                            account.name, fontSize = 14.sp, color = EmeraldDark.takeIf { index < 3 } ?: SlateInk,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { vm.updateHomeLayout { it.moveAccount(accounts, account.id, -1) } },
                            enabled = index > 0,
                        ) { Icon(Icons.Outlined.ExpandLess, contentDescription = tr("Move up"), tint = SlateInk) }
                        IconButton(
                            onClick = { vm.updateHomeLayout { it.moveAccount(accounts, account.id, 1) } },
                            enabled = index < ordered.lastIndex,
                        ) { Icon(Icons.Outlined.ExpandMore, contentDescription = tr("Move down"), tint = SlateInk) }
                    }
                }
            }
        }
    }
}
