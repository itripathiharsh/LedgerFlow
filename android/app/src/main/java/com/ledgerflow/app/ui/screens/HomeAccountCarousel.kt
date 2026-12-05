package com.ledgerflow.app.ui.screens

import kotlin.math.roundToInt
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
 * Three accounts in view at a time, each its own small card; swipe sideways for the rest. The last tile adds
 * an account. The user's order decides which accounts come first. With more than three tiles a sliver of the
 * next one shows, so the swipe is discoverable.
 */
@Composable
internal fun AccountCarousel(
    accounts: List<AccountEntity>,
    masked: Boolean,
    onOpenAccount: (AccountEntity) -> Unit,
    onManageAccounts: () -> Unit,
    onAddAccount: () -> Unit,
    onSwapAccounts: (String, String) -> Unit = { _, _ -> },
) {
    val listState = rememberLazyListState()
    val gap = 8.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Press and hold a card, then drag it onto another to swap their places.
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragDx by remember { mutableFloatStateOf(0f) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val tiles = accounts.size + 1
            val visible = if (tiles > ACCOUNTS_PER_VIEW) ACCOUNTS_PER_VIEW + 0.2f else ACCOUNTS_PER_VIEW.toFloat()
            val cardWidth = (maxWidth - gap * (ACCOUNTS_PER_VIEW - 1)) / visible
            val stepPx = with(density) { (cardWidth + gap).toPx() }
            val fromIndex = accounts.indexOfFirst { it.id == draggingId }
            val targetIndex = if (fromIndex < 0) -1 else (fromIndex + (dragDx / stepPx).roundToInt()).coerceIn(0, accounts.lastIndex)
            LazyRow(
                state = listState,
                flingBehavior = rememberSnapFlingBehavior(listState),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                itemsIndexed(accounts, key = { _, account -> account.id }) { index, account ->
                    AccountCard(
                        account = account,
                        masked = masked,
                        position = index + 1,
                        total = accounts.size,
                        width = cardWidth,
                        onClick = { onOpenAccount(account) },
                        lifted = draggingId == account.id,
                        liftOffsetX = if (draggingId == account.id) dragDx else 0f,
                        dropTarget = fromIndex >= 0 && index == targetIndex && index != fromIndex,
                        onDragStart = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            draggingId = account.id
                            dragDx = 0f
                        },
                        onDrag = { dragDx += it },
                        onDragEnd = {
                            val from = accounts.indexOfFirst { it.id == draggingId }
                            val to = targetIndex
                            if (from >= 0 && to >= 0 && to != from) onSwapAccounts(accounts[from].id, accounts[to].id)
                            draggingId = null
                            dragDx = 0f
                        },
                    )
                }
                item(key = "add_account") { AddAccountTile(cardWidth, onAddAccount) }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (accounts.size > ACCOUNTS_PER_VIEW) {
                val first = listState.firstVisibleItemIndex.coerceIn(0, accounts.lastIndex)
                val groups = (accounts.size + ACCOUNTS_PER_VIEW - 1) / ACCOUNTS_PER_VIEW
                val current = (first / ACCOUNTS_PER_VIEW).coerceIn(0, groups - 1)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    dotWindow(groups, current).forEach { index ->
                        val active = index == current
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
                    tr("%d–%d of %d", first + 1, (first + ACCOUNTS_PER_VIEW).coerceAtMost(accounts.size), accounts.size),
                    fontSize = 12.sp,
                    color = MutedSlate,
                )
            } else {
                Text(tr("%d accounts", accounts.size), fontSize = 12.sp, color = MutedSlate)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onManageAccounts) { Text(tr("Manage accounts"), fontSize = 13.sp) }
        }
    }
}

private const val ACCOUNTS_PER_VIEW = 3

@Composable
private fun AddAccountTile(width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(width)
            .height(CARD_HEIGHT)
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
            .clickable(onClickLabel = tr("Add account"), onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("+", fontSize = 26.sp, color = EmeraldPrimary, fontWeight = FontWeight.Bold)
        Text(tr("Add account"), fontSize = 12.sp, color = MutedSlate, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private val CARD_HEIGHT = 124.dp

@Composable
private fun AccountCard(
    account: AccountEntity,
    masked: Boolean,
    position: Int,
    total: Int,
    width: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    lifted: Boolean = false,
    liftOffsetX: Float = 0f,
    dropTarget: Boolean = false,
    onDragStart: () -> Unit = {},
    onDrag: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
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
            .width(width)
            .height(CARD_HEIGHT)
            .zIndex(if (lifted) 1f else 0f)
            .graphicsLayer {
                translationX = liftOffsetX
                val scale = if (lifted) 1.06f else 1f
                scaleX = scale
                scaleY = scale
                alpha = if (lifted) 0.92f else 1f
            }
            .clip(RoundedCornerShape(18.dp))
            .background(gradient)
            .border(if (dropTarget) 3.dp else 1.dp, if (dropTarget) Color.White else ink.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .clickable(onClickLabel = tr("Open account details"), onClick = onClick)
            .pointerInput(account.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { onDragStart() },
                    onDrag = { change, amount ->
                        change.consume()
                        onDrag(amount.x)
                    },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                )
            }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(10.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryIconBadge(
                    iconKey = AccountTypeCatalog.iconKey(account.accountType),
                    tintHex = "#FFFFFF",
                    size = 26.dp,
                )
                Spacer(Modifier.weight(1f))
                Text(account.currency.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = soft)
            }
            Column {
                Text(
                    account.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (owed) tr("%s • owed", typeLabel) else typeLabel,
                    fontSize = 10.sp, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                FitText(shown, style = TabularStyle, fontSize = 16.sp, color = ink, modifier = Modifier.fillMaxWidth(), minFontSize = 9.sp)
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
