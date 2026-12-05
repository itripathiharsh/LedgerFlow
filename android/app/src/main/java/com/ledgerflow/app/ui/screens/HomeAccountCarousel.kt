package com.ledgerflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.components.CategoryIconBadge
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.FitText
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.LedgerThemeColors
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.TabularStyle
import kotlin.math.abs

/** Which side of the books an account is on, for its colour and wording. Pure, so it can be tested. */
internal fun isDebtAccount(account: AccountEntity): Boolean =
    AccountTypeCatalog.showsAsOwed(account.accountType, account.balanceMinor) ||
        (AccountTypeCatalog.isLiability(account.accountType) && account.balanceMinor <= 0L)

/** The dots shown under the carousel: at most [MAX_DOTS], sliding with the current page when there are more accounts. */
internal fun dotWindow(pageCount: Int, current: Int): IntRange {
    if (pageCount <= MAX_DOTS) return 0 until pageCount
    val start = (current - MAX_DOTS / 2).coerceIn(0, pageCount - MAX_DOTS)
    return start until start + MAX_DOTS
}

private const val MAX_DOTS = 7

/**
 * One account at a time, swipe sideways for the next. Every active account has its own page,
 * with a peek of the next card so the swipe is discoverable.
 */
@Composable
internal fun AccountCarousel(
    accounts: List<AccountEntity>,
    masked: Boolean,
    onOpenAccount: (AccountEntity) -> Unit,
    onManageAccounts: () -> Unit,
    onAddAccount: () -> Unit,
) {
    if (accounts.isEmpty()) {
        CleanCard(onClick = onAddAccount) {
            Text(tr("Add your first account"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SlateInk)
            Spacer(Modifier.height(4.dp))
            Text(
                tr("Each account gets its own card here, with its own balance."),
                fontSize = 13.sp,
                color = MutedSlate,
            )
        }
        return
    }
    val pagerState = rememberPagerState(pageCount = { accounts.size })
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(end = if (accounts.size > 1) 36.dp else 0.dp),
            pageSpacing = 12.dp,
            key = { accounts[it].id },
        ) { page ->
            val account = accounts[page]
            AccountCard(
                account = account,
                masked = masked,
                position = page + 1,
                total = accounts.size,
                onClick = { onOpenAccount(account) },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (accounts.size > 1) {
                val window = dotWindow(accounts.size, pagerState.currentPage)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    window.forEach { index ->
                        val active = index == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .size(if (active) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(if (active) EmeraldPrimary else MutedSlate.copy(alpha = 0.35f)),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    tr("%d of %d", pagerState.currentPage + 1, accounts.size),
                    fontSize = 12.sp,
                    color = MutedSlate,
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onAddAccount) { Text(tr("Add"), fontSize = 13.sp) }
            TextButton(onClick = onManageAccounts) { Text(tr("Manage accounts"), fontSize = 13.sp) }
        }
    }
}

@Composable
private fun AccountCard(
    account: AccountEntity,
    masked: Boolean,
    position: Int,
    total: Int,
    onClick: () -> Unit,
) {
    val debt = isDebtAccount(account)
    // Assets are emerald, debts rose, so the two read differently before any text is read.
    val gradient = if (debt) {
        Brush.linearGradient(listOf(Color(0xFF881337), Color(0xFFBE123C)))
    } else {
        Brush.linearGradient(listOf(Color(0xFF064E3B), Color(0xFF047857)))
    }
    val ink = Color.White
    val soft = ink.copy(alpha = 0.82f)
    val type = AccountTypeCatalog.normalize(account.accountType)
    val owed = AccountTypeCatalog.showsAsOwed(type, account.balanceMinor)
    val shown = MoneyFormatter.formatMinor(
        if (owed) abs(account.balanceMinor) else account.balanceMinor, account.currency, masked = masked,
    )
    val typeLabel = AccountTypeCatalog.displayLabel(account.accountType)
    val description = buildString {
        append(account.name).append(", ").append(typeLabel).append(", ")
        append(if (owed) tr("Owed %s", shown) else shown)
        append(". ").append(tr("%d of %d", position, total))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(gradient)
            .border(1.dp, ink.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
            .clickable(onClickLabel = tr("Open account details"), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryIconBadge(
                    iconKey = AccountTypeCatalog.iconKey(account.accountType),
                    tintHex = "#FFFFFF",
                    size = 38.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        account.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(
                            typeLabel,
                            account.institution.takeIf { it.isNotBlank() },
                            account.lastFour.takeIf { it.isNotBlank() }?.let { "••$it" },
                        ).joinToString(" • "),
                        fontSize = 12.sp, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    account.currency.uppercase(),
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ink,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(ink.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Column {
                Text(
                    if (owed) tr("Amount owed") else tr("Balance"),
                    fontSize = 12.sp, color = soft,
                )
                FitText(shown, style = TabularStyle, fontSize = 32.sp, color = ink, modifier = Modifier.fillMaxWidth())
                val limit = account.creditLimitMinor
                if (type == "CREDIT_CARD" && limit > 0L) {
                    val available = (limit - (if (owed) abs(account.balanceMinor) else 0L)).coerceAtLeast(0L)
                    Text(
                        tr(
                            "Available %s of %s",
                            MoneyFormatter.formatMinor(available, account.currency, masked = masked),
                            MoneyFormatter.formatMinor(limit, account.currency, masked = masked),
                        ),
                        fontSize = 12.sp, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Net worth, compact: the totals the accounts above add up to. It carries no trend because none is recorded. */
@Composable
internal fun NetWorthOverview(
    netWorth: String,
    assets: String,
    debt: String,
    assetsMinor: Long,
    debtMinor: Long,
    footnote: String?,
    fxNote: String?,
    onClick: () -> Unit,
) {
    val palette = LedgerThemeColors
    CleanCard(onClick = onClick, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Net worth"), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MutedSlate)
                FitText(netWorth, style = TabularStyle, fontSize = 26.sp, color = SlateInk, modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.height(12.dp))
        // How much of what you hold is owed: drawn from the two real totals, nothing estimated.
        val total = (assetsMinor + debtMinor).coerceAtLeast(1L)
        val assetShare = (assetsMinor.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (debtMinor > 0L) RoseOutflow.copy(alpha = 0.55f) else palette.border),
        ) {
            if (assetShare > 0f) {
                Box(
                    modifier = Modifier
                        .weight(assetShare.coerceAtLeast(0.001f))
                        .height(6.dp)
                        .background(EmeraldPrimary),
                )
            }
            if (assetShare < 1f && debtMinor > 0L) Spacer(Modifier.weight((1f - assetShare).coerceAtLeast(0.001f)))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(EmeraldPrimary))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Total assets"), fontSize = 12.sp, color = MutedSlate)
                }
                FitText(assets, style = TabularStyle, fontSize = 15.sp, color = SlateInk, modifier = Modifier.fillMaxWidth())
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(RoseOutflow))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Total liabilities"), fontSize = 12.sp, color = MutedSlate)
                }
                FitText(debt, style = TabularStyle, fontSize = 15.sp, color = SlateInk, modifier = Modifier.fillMaxWidth())
            }
        }
        footnote?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, fontSize = 12.sp, color = MutedSlate)
        }
        fxNote?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, fontSize = 11.sp, color = MutedSlate)
        }
    }
}

/** The subtle card shown when nothing waits for approval; it still opens the Pending screen. */
@Composable
internal fun PendingEmptyCard(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .clickable(onClickLabel = tr("Open pending review"), onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Pending review"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
        Spacer(Modifier.weight(1f))
        Text(tr("Nothing waiting"), fontSize = 12.sp, color = MutedSlate)
    }
}
