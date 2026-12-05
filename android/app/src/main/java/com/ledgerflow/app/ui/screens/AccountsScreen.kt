package com.ledgerflow.app.ui.screens

import androidx.compose.runtime.saveable.rememberSaveable
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import androidx.compose.material.icons.outlined.Add
import com.ledgerflow.app.ui.components.FitText
import com.ledgerflow.app.domain.countOf
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.produceState
import androidx.compose.ui.semantics.Role
import com.ledgerflow.app.data.local.AccountDeletionImpact
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.ui.theme.OnRose
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.SupportedPaymentApps
import com.ledgerflow.app.domain.AnalyticsCalculator
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.service.PayAndTrackCapture
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.BalanceTrendLineChart
import com.ledgerflow.app.ui.components.CategoryIconBadge
import com.ledgerflow.app.ui.components.CheckRow
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.EmptyPlaceholder
import com.ledgerflow.app.ui.components.NotificationAccessPrivacyDialog
import com.ledgerflow.app.ui.components.StatusPill
import com.ledgerflow.app.ui.components.rememberDataImportPicker
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.AmberSoft
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.RoseSoft
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SlateTint
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.TabularStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.domain.AccountRules
import com.ledgerflow.app.domain.BalanceTrendReport
import com.ledgerflow.app.domain.FxNotice
import com.ledgerflow.app.domain.FxNoticeKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One line saying where the exchange rates behind every "≈" figure came from and how old they are, so
 * a total built from built-in or stale rates is never mistaken for a live one. [currencies] are the
 * account currencies in use; a rate the provider does not publish (AED) is called out separately.
 */
@Composable
fun FxRateNotice(
    status: LedgerSyncRepository.FxStatus,
    currencies: Set<String>,
    modifier: Modifier = Modifier,
) {
    val lines = remember(status, currencies) { fxNoticeLines(status, currencies) }
    Column(modifier = modifier) {
        lines.forEachIndexed { index, line ->
            // Only the headline turns amber (when the rates are not live); the extra line stays calm.
            Text(
                text = line,
                fontSize = 11.sp,
                color = if (index == 0 && lines.warn) AmberWarn else MutedSlate,
            )
        }
    }
}

/** The lines of [FxRateNotice] as plain text, for cards that draw them in their own colours. [warn] marks inexact rates. */
class FxNoticeLines(private val lines: List<String>, val warn: Boolean) : List<String> by lines

fun fxNoticeLines(
    status: LedgerSyncRepository.FxStatus,
    currencies: Set<String>,
    nowMs: Long = System.currentTimeMillis(),
): FxNoticeLines {
    val (kind, days) = FxNotice.classify(status.fetchedAtEpochMs, status.isFresh, nowMs)
    val headline = when (kind) {
        FxNoticeKind.BUILT_IN -> tr("Approximate: no live exchange rates yet, built-in rates are in use.")
        FxNoticeKind.STALE -> tr("Approximate: exchange rates are %s days old (%s).", days, status.source)
        FxNoticeKind.LIVE -> tr("Converted at %s exchange rates.", status.source)
    }
    val fixed = if (kind == FxNoticeKind.LIVE) {
        FxConverter.baselineOnlyCodes().intersect(currencies.map { it.uppercase(Locale.US) }.toSet()).sorted()
    } else {
        emptyList()
    }
    val extra = if (fixed.isNotEmpty()) listOf(tr("%s uses a fixed built-in rate.", fixed.joinToString(", "))) else emptyList()
    return FxNoticeLines(listOf(headline) + extra, warn = kind != FxNoticeKind.LIVE)
}

/** Spells out what removing an account would affect and asks what should happen to it. */
@Composable
private fun DeleteAccountDialog(
    vm: LedgerViewModel,
    account: AccountEntity,
    others: List<AccountEntity>,
    masked: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (moveToAccountId: String?) -> Unit,
) {
    val impact by produceState<AccountDeletionImpact?>(initialValue = null, account.id) {
        value = vm.accountDeletionImpact(account.id)
    }
    val current = impact
    val hasSomething = current != null &&
        (current.transactionCount > 0 || current.plannedCount > 0 || current.account.balanceMinor != 0L)
    // Nothing is preselected: both choices change what the user sees.
    var move by rememberSaveable(account.id) { mutableStateOf<Boolean?>(null) }
    var targetId by remember(account.id, others) { mutableStateOf(others.firstOrNull()?.id) }
    val ready = current != null && (!hasSomething || move == false || (move == true && targetId != null))

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(tr("Remove \"%s\"?", account.name), color = SlateInk) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (current == null) {
                    Text(tr("Checking this account…"), fontSize = 13.sp, color = MutedSlate)
                } else if (!hasSomething) {
                    Text(tr("This account has no balance, records or bills."), fontSize = 13.sp, color = MutedSlate)
                } else {
                    val balance = MoneyFormatter.formatMinor(current.account.balanceMinor, current.account.currency, masked = masked)
                    val records = if (current.transactionCount == 1) tr("1 record") else tr("%s records", current.transactionCount)
                    val bills = if (current.plannedCount == 1) tr("1 planned bill") else tr("%s planned bills", current.plannedCount)
                    Text(tr("Balance %s, %s, %s.", balance, records, bills), fontSize = 13.sp, color = SlateInk)
                    if (others.isNotEmpty()) {
                        DeleteChoiceRow(
                            selected = move == true,
                            title = tr("Move everything to another account"),
                            detail = tr("The balance, records and bills carry over."),
                            onClick = { move = true },
                        )
                        if (move == true) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                others.forEach { other ->
                                    FilterChip(
                                        selected = targetId == other.id,
                                        onClick = { targetId = other.id },
                                        label = { Text(other.name, fontSize = 12.sp) },
                                    )
                                }
                            }
                            others.firstOrNull { it.id == targetId }?.let { target ->
                                val src = current.account
                                val after = target.balanceMinor +
                                    FxConverter.convertMinor(src.balanceMinor, src.currency, target.currency)
                                Text(
                                    tr("%s will become %s after merging.", target.name, MoneyFormatter.formatMinor(after, target.currency, masked = masked)),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SlateInk,
                                )
                                if (AccountTypeCatalog.isLiability(src.accountType) &&
                                    !AccountTypeCatalog.isLiability(target.accountType) && src.balanceMinor != 0L
                                ) {
                                    Text(
                                        tr("This is a debt. Merging it into %s lowers that account's balance by the amount owed.", target.name),
                                        fontSize = 12.sp,
                                        color = RoseOutflow,
                                    )
                                }
                                if (!src.currency.equals(target.currency, ignoreCase = true)) {
                                    Text(tr("Amounts are converted to %s at today's rate.", target.currency), fontSize = 12.sp, color = MutedSlate)
                                }
                                if (src.excludeFromStats != target.excludeFromStats) {
                                    Text(tr("The moved records follow %s's statistics setting.", target.name), fontSize = 12.sp, color = MutedSlate)
                                }
                            }
                        }
                    }
                    DeleteChoiceRow(
                        selected = move == false,
                        title = tr("Remove it and keep the history"),
                        detail = tr("The balance leaves your net worth. Records stay, marked as removed, and its bills stop auto-paying."),
                        onClick = { move = false },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = ready,
                onClick = { onConfirm(if (move == true) targetId else null) },
                colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow, contentColor = OnRose),
            ) { Text(tr("Remove")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

@Composable
private fun DeleteChoiceRow(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
            Text(detail, fontSize = 12.sp, color = MutedSlate)
        }
    }
}

private val accountGroups = listOf(
    "Cash and bank" to setOf("CASH", "CHECKING", "DEBIT_CARD", "OVERDRAFT", "CARD", "SHARED"),
    "Savings, investments and insurance" to setOf("SAVINGS", "INVESTMENT", "INSURANCE"),
    "Cards and loans" to setOf("CREDIT_CARD", "LOAN"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    vm: LedgerViewModel,
    openAddOnStart: Boolean = false,
    onConsumeOpenAdd: () -> Unit = {},
    openDetailAccountId: String? = null,
    onConsumeOpenDetail: () -> Unit = {},
    onOpenDrawer: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val accounts by vm.accounts.collectAsState()
    val transactions by vm.allTransactions.collectAsState()
    val vault by vm.vaultState.collectAsState()
    val masked = vault.hideBalances
    val baseCurrency = vault.baseCurrency
    val lifecycleOwner = LocalLifecycleOwner.current

    val supportsOsListener = remember(context) { PayAndTrackCapture.isOsListenerAvailable(context) }
    var enabledListeners by remember { mutableStateOf(PayAndTrackCapture.isOsListenerEnabled(context)) }
    DisposableEffect(lifecycleOwner, vault.payAndTrackEnabled) {
        enabledListeners = PayAndTrackCapture.isOsListenerEnabled(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                enabledListeners = PayAndTrackCapture.isOsListenerEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val gpayCapturedCount = remember(transactions) {
        transactions.count { SupportedPaymentApps.isAutoDetected(it) }
    }

    var showAddAccount by rememberSaveable { mutableStateOf(false) }
    var selectedDetailAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var pendingRepayAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var pendingEditAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var pendingEditLimitAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var showSmartPaste by rememberSaveable { mutableStateOf(false) }
    var showNotificationDisclosure by rememberSaveable { mutableStateOf(false) }
    val importBusy by vm.importInProgress.collectAsState()

    LaunchedEffect(openDetailAccountId) {
        if (openDetailAccountId != null) {
            selectedDetailAccountId = openDetailAccountId
            onConsumeOpenDetail()
        }
    }

    LaunchedEffect(openAddOnStart) {
        if (openAddOnStart) {
            showAddAccount = true
            onConsumeOpenAdd()
        }
    }

    val accountSummary = remember(accounts, baseCurrency) {
        AnalyticsCalculator.computeAccountSummary(accounts, baseCurrency)
    }
    // What can pay a debt off: spendable accounts only, and never the debt itself.
    fun payersFor(debt: AccountEntity): List<AccountEntity> =
        accounts.filter { it.id != debt.id && AccountTypeCatalog.canPayDebtFrom(it.accountType) }
    var fxStatus by remember { mutableStateOf(vm.currentFxStatus()) }
    LaunchedEffect(accounts, baseCurrency) { fxStatus = vm.currentFxStatus() }
    val foreignCurrencies = remember(accounts, baseCurrency) {
        accounts.map { it.currency.uppercase(Locale.US) }.filter { !it.equals(baseCurrency, ignoreCase = true) }.toSet()
    }
    var pendingAdjustAccount by remember { mutableStateOf<AccountEntity?>(null) }
    val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", I18n.dateLocale()) }

    val launchImportPicker = rememberDataImportPicker(
        onUriSelected = { vm.importCsvUri(it) },
        onLaunchFailed = { vm.showMessage(it) },
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item {
            ScreenHeader(
                title = tr("Accounts"),
                subtitle = "${countOf(accounts.size, "account")} • $baseCurrency",
                onNavigate = onOpenDrawer,
            ) {
                TextButton(onClick = { showAddAccount = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Add account"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (accounts.isNotEmpty()) {
            item {
                CleanCard(padding = 16.dp) {
                    Text(tr("Net worth"), fontSize = 12.sp, color = MutedSlate)
                    FitText(
                        MoneyFormatter.formatMinor(accountSummary.netWorthMinor, baseCurrency, masked = masked),
                        style = TabularStyle,
                        fontSize = 28.sp,
                        color = if (accountSummary.netWorthMinor < 0L) RoseOutflow else SlateInk,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listOf(
                            tr("Assets") to accountSummary.assetsMinor,
                            tr("Debt") to accountSummary.liabilitiesMinor,
                        ).forEach { (label, minor) ->
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label, fontSize = 12.sp, color = MutedSlate)
                                FitText(
                                    MoneyFormatter.formatMinor(minor, baseCurrency, masked = masked),
                                    style = TabularStyle,
                                    fontSize = 16.sp,
                                    color = SlateInk,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    if (foreignCurrencies.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FxRateNotice(fxStatus, foreignCurrencies + baseCurrency.uppercase(Locale.US))
                    }
                }
            }
        }

        if (accounts.isEmpty()) {
            item {
                EmptyPlaceholder(tr("No active accounts"), tr("Tap Add account above to create a wallet, card, loan or bank account."))
            }
        } else {
            accountGroups.forEach { (groupTitle, types) ->
            val members = accounts.filter { AccountTypeCatalog.normalize(it.accountType) in types }
            if (members.isEmpty()) return@forEach
            item(key = "group_$groupTitle") {
                Text(
                    tr(groupTitle),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MutedSlate,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }
            items(members, key = { it.id }) { acc ->
                val normType = AccountTypeCatalog.normalize(acc.accountType)
                val isCreditCard = AccountTypeCatalog.hasCreditLimit(normType)
                val isDebtType = AccountTypeCatalog.isLiability(normType) || acc.balanceMinor < 0L
                val tintHex = when (normType) {
                    "CREDIT_CARD" -> "#E11D48"
                    "LOAN" -> "#D97706"
                    "DEBIT_CARD", "CARD" -> "#059669"
                    "CASH" -> "#475569"
                    else -> "#059669"
                }
                CleanCard(
                    padding = 14.dp,
                    onClick = { selectedDetailAccountId = acc.id },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            CategoryIconBadge(
                                iconKey = AccountTypeCatalog.iconKey(normType),
                                tintHex = tintHex,
                                size = 38.dp,
                            )
                            Column {
                                Text(acc.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                                val sub = listOfNotNull(
                                    acc.institution.takeIf { it.isNotBlank() },
                                    AccountTypeCatalog.displayLabel(normType),
                                    acc.lastFour.takeIf { it.isNotBlank() }?.let { "••$it" },
                                ).joinToString(" • ")
                                Text(sub, fontSize = 12.sp, color = MutedSlate)
                                if (acc.excludeFromStats) {
                                    StatusPill(tr("Not in statistics"), SlateTint, MutedSlate)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = when {
                                        AccountTypeCatalog.showsAsOwed(normType, acc.balanceMinor) ->
                                            tr("Owed %s", MoneyFormatter.formatMinor(abs(acc.balanceMinor), acc.currency, masked = masked))
                                        AccountTypeCatalog.isInCredit(normType, acc.balanceMinor) ->
                                            tr("In credit %s", MoneyFormatter.formatMinor(acc.balanceMinor, acc.currency, masked = masked))
                                        else -> MoneyFormatter.formatMinor(acc.balanceMinor, acc.currency, masked = masked)
                                    },
                                    style = TabularStyle,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (acc.balanceMinor < 0L) RoseOutflow else SlateInk,
                                )
                                if (isDebtType && acc.balanceMinor == 0L) {
                                    Text(tr("Settled"), fontSize = 11.sp, color = EmeraldDark)
                                } else if (acc.currency != baseCurrency) {
                                    val fx = FxConverter.convertMinor(acc.balanceMinor, acc.currency, baseCurrency)
                                    Text(
                                        text = "≈ ${MoneyFormatter.formatMinor(fx, baseCurrency, masked = masked)}",
                                        style = TabularStyle,
                                        fontSize = 11.sp,
                                        color = MutedSlate,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = tr("View details"),
                                tint = MutedSlate,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (isCreditCard && acc.creditLimitMinor > 0L) {
                        Spacer(Modifier.height(8.dp))
                        val usedMinor = if (acc.balanceMinor < 0L) abs(acc.balanceMinor) else 0L
                        // The real percentage, so 300% used does not read as 150%; only the bar stops at full.
                        val utilPct = ((usedMinor * 100L) / acc.creditLimitMinor).coerceAtMost(999L).toInt()
                        val utilRatio = (utilPct / 100f).coerceIn(0f, 1f)
                        val barColor = when {
                            utilPct >= 70 -> RoseOutflow
                            utilPct >= 30 -> AmberWarn
                            else -> EmeraldPrimary
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = (if (normType == "OVERDRAFT") tr("Overdraft Used: %s / %s", MoneyFormatter.formatMinor(usedMinor, acc.currency, masked = masked), MoneyFormatter.formatMinor(acc.creditLimitMinor, acc.currency, masked = masked))
                                else tr("Credit Used: %s / %s", MoneyFormatter.formatMinor(usedMinor, acc.currency, masked = masked), MoneyFormatter.formatMinor(acc.creditLimitMinor, acc.currency, masked = masked))),
                                style = TabularStyle,
                                fontSize = 11.sp,
                                color = MutedSlate,
                            )
                            Text(
                                text = tr("%s%% used", utilPct),
                                style = TabularStyle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = barColor,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { utilRatio.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = barColor,
                            trackColor = SlateTint,
                            drawStopIndicator = {},
                        )
                    }
                }
            }
            }
        }

        // Opt-in Privacy-First Payment Detection Card
        item {
            val detectionActive = enabledListeners && vault.payAndTrackEnabled && vault.notificationDisclosureAccepted
            val statusLabel = when {
                detectionActive -> tr("Notification Access Active (%s)", gpayCapturedCount)
                enabledListeners -> tr("Detection Paused")
                else -> tr("Notification Access Off")
            }
            val pillBg = when {
                detectionActive -> SurfaceCard
                enabledListeners -> AmberSoft
                else -> SlateTint
            }
            val pillFg = when {
                detectionActive -> EmeraldDark
                enabledListeners -> AmberWarn
                else -> MutedSlate
            }
            val dotCol = when {
                detectionActive -> EmeraldPrimary
                enabledListeners -> AmberWarn
                else -> MutedSlate
            }

            CleanCard(
                containerColor = EmeraldSoft,
                borderColor = EmeraldPrimary.copy(alpha = 0.30f),
                padding = 16.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        CategoryIconBadge("payments", "#059669", size = 38.dp)
                        Column {
                            Text(tr("Automatic Payment Detection"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                            Spacer(Modifier.height(2.dp))
                            StatusPill(
                                text = statusLabel,
                                containerColor = pillBg,
                                contentColor = pillFg,
                                dotColor = dotCol,
                            )
                        }
                    }
                    if (enabledListeners) {
                        Switch(
                            checked = vault.payAndTrackEnabled && vault.notificationDisclosureAccepted,
                            onCheckedChange = { on ->
                                // Turning detection on without having seen the privacy notice shows it first.
                                if (on && !vault.notificationDisclosureAccepted) showNotificationDisclosure = true else vm.setPayAndTrackEnabled(on)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = EmeraldPrimary),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (enabledListeners && !vault.notificationDisclosureAccepted) {
                        tr("Notification Access is on, but nothing is read until you review the privacy notice and turn on detection here.")
                    } else if (enabledListeners) {
                        tr("Detects supported payment & bank notifications on this phone into Pending Review. Nothing is filed until you confirm it; the one-tap Confirm buttons use the suggested category and leave the spending purpose empty.")
                    } else {
                        tr("Optionally enable Notification Access (GPay, PhonePe, Paytm, BHIM, Banks) or use Share-to-Track & Smart Paste privately.")
                    },
                    fontSize = 12.sp,
                    color = SlateInk,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (supportsOsListener) {
                        OutlinedButton(
                            onClick = {
                                if (enabledListeners) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                } else {
                                    showNotificationDisclosure = true
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.45f)),
                        ) {
                            Text(
                                text = if (enabledListeners) tr("Disable / Manage Access") else tr("Enable Access"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SlateInk,
                            )
                        }
                    }
                    Button(
                        onClick = { showSmartPaste = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                    ) {
                        Icon(Icons.Outlined.Contactless, contentDescription = null, tint = OnEmerald, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Smart Paste"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = OnEmerald)
                    }
                }
            }
        }

        // Import Data Card (CSV / JSON)
        item {
            CleanCard(
                padding = 14.dp,
                onClick = { if (!importBusy) launchImportPicker() },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = null, tint = EmeraldPrimary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tr("Import Data (CSV / JSON)"), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = SlateInk)
                        Text(tr("Import transactions from other apps or bank statements"), fontSize = 12.sp, color = MutedSlate)
                    }
                    StatusPill(if (importBusy) tr("Importing...") else tr("Browse"), SlateTint, SlateInk)
                }
            }
        }
    }

    // Tap-to-open Account Detail Sheet (Balance Trendline + Account Transactions + Edit/Repay/Delete)
    val detailAccount = selectedDetailAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
    if (detailAccount != null) {
        val normType = AccountTypeCatalog.normalize(detailAccount.accountType)
        val isCreditCard = AccountTypeCatalog.hasCreditLimit(normType)
        val isDebtType = AccountTypeCatalog.isLiability(normType) || detailAccount.balanceMinor < 0L
        // Walks every record of the account up to 8 times: off the main thread, so opening the sheet never stutters.
        val trendState by produceState<BalanceTrendReport?>(null, detailAccount, transactions) {
            value = withContext(Dispatchers.Default) {
                AnalyticsEngine.computeAccountBalanceTrend(detailAccount, transactions, days = 30)
            }
        }
        val trend = trendState ?: AnalyticsEngine.computeAccountBalanceTrend(detailAccount, emptyList(), days = 30)
        val allAccountTxs = remember(detailAccount.id, transactions) {
            transactions
                .filter { it.deletedAtEpochMs == null && (it.accountId == detailAccount.id || it.transferAccountId == detailAccount.id) }
        }
        val accountTxs = remember(allAccountTxs) { allAccountTxs.take(AccountRules.RECENT_ACTIVITY_LIMIT) }
        val positiveChange = trend.changeMinor >= 0L
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            onDismissRequest = { selectedDetailAccountId = null },
            sheetState = sheetState,
            containerColor = SurfaceCard,
            contentColor = SlateInk,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        CategoryIconBadge(AccountTypeCatalog.iconKey(normType), if (isDebtType && detailAccount.balanceMinor < 0L) "#E11D48" else "#059669", size = 42.dp)
                        Column {
                            Text(detailAccount.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                            val sub = listOfNotNull(
                                detailAccount.institution.takeIf { it.isNotBlank() },
                                AccountTypeCatalog.displayLabel(normType),
                                detailAccount.lastFour.takeIf { it.isNotBlank() }?.let { "••$it" },
                            ).joinToString(" • ")
                            Text(sub, fontSize = 12.sp, color = MutedSlate)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (AccountTypeCatalog.showsAsOwed(normType, detailAccount.balanceMinor)) {
                                tr("Owed %s", MoneyFormatter.formatMinor(abs(detailAccount.balanceMinor), detailAccount.currency, masked = masked))
                            } else {
                                MoneyFormatter.formatMinor(detailAccount.balanceMinor, detailAccount.currency, masked = masked)
                            },
                            style = TabularStyle,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (detailAccount.balanceMinor < 0L) RoseOutflow else EmeraldDark,
                        )
                        if (isCreditCard && detailAccount.creditLimitMinor > 0L) {
                            Text(
                                text = tr("Limit %s", MoneyFormatter.formatMinor(detailAccount.creditLimitMinor, detailAccount.currency, masked = masked)),
                                fontSize = 11.sp,
                                color = MutedSlate,
                            )
                        }
                    }
                }

                // Balance Trendline Card
                CleanCard(containerColor = SlateTint, padding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("30-Day Balance Trend"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                        StatusPill(
                            text = MoneyFormatter.formatMinor(trend.changeMinor, detailAccount.currency, showPlus = true, masked = masked),
                            containerColor = if (positiveChange) EmeraldSoft else RoseSoft,
                            contentColor = if (positiveChange) EmeraldDark else RoseOutflow,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    BalanceTrendLineChart(
                        points = trend.points,
                        lineColor = if (positiveChange) EmeraldPrimary else RoseOutflow,
                        chartHeight = 104.dp,
                    )
                }

                CheckRow(
                    checked = detailAccount.excludeFromStats,
                    onCheckedChange = { vm.setAccountExcludedFromStats(detailAccount.id, it) },
                    title = tr("Exclude from statistics and analytics"),
                    subtitle = tr("Leaves this account out of Analytics, reports and spending summaries."),
                )

                OutlinedButton(
                    onClick = { pendingAdjustAccount = detailAccount },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(tr("Adjust balance"), fontSize = 12.sp, color = SlateInk)
                }

                // Actions inside Detail Sheet: Edit / Repay / Limit / Delete
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { pendingEditAccount = detailAccount },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp), tint = EmeraldPrimary)
                        Spacer(Modifier.width(5.dp))
                        Text(tr("Edit"), fontSize = 12.sp, color = SlateInk)
                    }
                    if (isCreditCard) {
                        OutlinedButton(
                            onClick = { pendingEditLimitAccount = detailAccount },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(tr("Limit"), fontSize = 12.sp, color = EmeraldDark, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (AccountTypeCatalog.canRepay(normType, detailAccount.balanceMinor) && payersFor(detailAccount).isNotEmpty()) {
                        Button(
                            onClick = { pendingRepayAccount = detailAccount },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                        ) {
                            Text(tr("Repay"), fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = { pendingDeleteAccount = detailAccount },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, RoseOutflow.copy(alpha = 0.4f)),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = tr("Delete account"), tint = RoseOutflow, modifier = Modifier.size(16.dp))
                    }
                }

                // Account-specific transactions
                Text(
                    if (allAccountTxs.size > accountTxs.size) {
                        tr("Recent Activity (latest %s of %s)", accountTxs.size, allAccountTxs.size)
                    } else {
                        tr("Recent Activity (%s)", accountTxs.size)
                    },
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SlateInk,
                )
                if (accountTxs.isEmpty()) {
                    Text(tr("No transactions recorded on this account yet."), fontSize = 12.sp, color = MutedSlate)
                } else {
                    CleanCard(containerColor = SlateTint, padding = 4.dp) {
                        accountTxs.forEachIndexed { idx, tx ->
                            if (idx > 0) HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(horizontal = 10.dp))
                            // What this record did to the balance, as frozen when it was made.
                            val signedForAcc = AccountRules.signedAmountForAccount(tx, detailAccount.id, detailAccount.currency)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tx.merchant, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SlateInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(dateFmt.format(Date(tx.occurredAtEpochMs)), fontSize = 11.sp, color = MutedSlate)
                                }
                                Text(
                                    text = MoneyFormatter.formatMinor(signedForAcc, detailAccount.currency, showPlus = signedForAcc > 0L, masked = masked),
                                    style = TabularStyle,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (signedForAcc >= 0L) EmeraldDark else RoseOutflow,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingEditAccount?.let { editAcc ->
        // The currency can only be fixed while nothing is recorded on the account.
        val untouched = transactions.none {
            it.deletedAtEpochMs == null && (it.accountId == editAcc.id || it.transferAccountId == editAcc.id)
        }
        AccountEditorSheet(
            editing = editAcc,
            baseCurrency = baseCurrency,
            currencyEditable = untouched,
            onDismiss = { pendingEditAccount = null },
            onSave = { form ->
                vm.updateAccount(
                    accountId = editAcc.id,
                    name = form.name,
                    institution = form.institution,
                    lastFour = form.lastFour,
                    creditLimitMinor = form.creditLimitMinor,
                    excludeFromStats = form.excludeFromStats,
                    type = form.type,
                    currency = if (untouched) form.currency else null,
                )
                pendingEditAccount = null
            },
        )
    }

    pendingAdjustAccount?.let { acc ->
        val adjType = AccountTypeCatalog.normalize(acc.accountType)
        val isDebt = AccountTypeCatalog.isLiability(adjType)
        var adjText by remember(acc.id) { mutableStateOf(MoneyFormatter.formatEditableDecimal(abs(acc.balanceMinor), acc.currency)) }
        var belowZero by remember(acc.id) { mutableStateOf(acc.balanceMinor < 0L && !isDebt) }
        val enteredMinor = MoneyFormatter.parseDecimalToMinor(adjText.ifBlank { "0" }, acc.currency)
        val targetMinor = enteredMinor?.let { AccountTypeCatalog.targetBalanceMinor(adjType, it, belowZero) }
        AlertDialog(
            onDismissRequest = { pendingAdjustAccount = null },
            containerColor = SurfaceCard,
            title = { Text(tr("Adjust balance • %s", acc.name), color = SlateInk) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        tr("Enter the real balance. The difference is saved as a \"Balance adjustment\" record, so your history is not rewritten."),
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                    OutlinedTextField(
                        value = adjText,
                        onValueChange = { adjText = MoneyFormatter.sanitizeDecimalInput(it, acc.currency, allowNegative = false) },
                        label = { Text(if (isDebt) tr("Amount owed (%s)", acc.currency) else tr("Actual balance (%s)", acc.currency)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    if (!isDebt) {
                        CheckRow(
                            checked = belowZero,
                            onCheckedChange = { belowZero = it },
                            title = tr("The account is overdrawn"),
                            subtitle = tr("The balance above is money you owe the bank."),
                        )
                    }
                    if (targetMinor != null) {
                        Text(
                            tr("Change: %s", MoneyFormatter.formatMinor(targetMinor - acc.balanceMinor, acc.currency, showPlus = true, masked = masked)),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateInk,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = targetMinor != null && targetMinor != acc.balanceMinor,
                    onClick = {
                        vm.adjustAccountBalance(acc.id, enteredMinor ?: 0L, belowZero)
                        pendingAdjustAccount = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Save adjustment")) }
            },
            dismissButton = { TextButton(onClick = { pendingAdjustAccount = null }) { Text(tr("Cancel")) } },
        )
    }

    pendingDeleteAccount?.let { acc ->
        DeleteAccountDialog(
            vm = vm,
            account = acc,
            others = accounts.filter { it.id != acc.id },
            masked = masked,
            onDismiss = { pendingDeleteAccount = null },
            onConfirm = { moveToAccountId ->
                vm.deleteAccount(acc.id, moveToAccountId)
                if (selectedDetailAccountId == acc.id) selectedDetailAccountId = null
                pendingDeleteAccount = null
            },
        )
    }

    pendingRepayAccount?.let { debtAcc ->
        val assetAccounts = payersFor(debtAcc)
        var fromAccId by remember(debtAcc.id) {
            mutableStateOf(assetAccounts.firstOrNull()?.id ?: "")
        }
        val initialOwed = abs(debtAcc.balanceMinor)
        // The amount is entered in the currency of the account that pays.
        val payCurrency = assetAccounts.firstOrNull { it.id == fromAccId }?.currency ?: debtAcc.currency
        var repayAmountText by remember(debtAcc.id, payCurrency) {
            val decimals = if (payCurrency == "JPY") 0 else 2
            val div = if (decimals == 0) 1.0 else 100.0
            val defaultVal = FxConverter.convertMinor(initialOwed, debtAcc.currency, payCurrency)
            val txt = if (decimals == 0) defaultVal.toString() else String.format(Locale.US, "%.2f", defaultVal / div)
            mutableStateOf(txt)
        }
        val parsedRepay = MoneyFormatter.parseDecimalToMinor(repayAmountText, payCurrency) ?: 0L

        AlertDialog(
            onDismissRequest = { pendingRepayAccount = null },
            title = { Text(tr("Repay %s", debtAcc.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusPill(
                        text = tr("Owed: %s", MoneyFormatter.formatMinor(initialOwed, debtAcc.currency)),
                        containerColor = RoseSoft,
                        contentColor = RoseOutflow,
                    )
                    Text(tr("Pay From"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        assetAccounts.forEach { src ->
                            FilterChip(
                                selected = fromAccId == src.id,
                                onClick = { fromAccId = src.id },
                                label = {
                                    Text("${src.name} (${MoneyFormatter.formatMinor(src.balanceMinor, src.currency)})", fontSize = 11.sp)
                                },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = repayAmountText,
                        onValueChange = { repayAmountText = MoneyFormatter.sanitizeDecimalInput(it, payCurrency, allowNegative = false) },
                        label = { Text(tr("Repayment Amount (%s)", payCurrency)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = fromAccId.isNotBlank() && parsedRepay > 0L,
                    onClick = {
                        vm.repayDebtAccount(fromAccId, debtAcc.id, parsedRepay)
                        pendingRepayAccount = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Record Payment")) }
            },
            dismissButton = { TextButton(onClick = { pendingRepayAccount = null }) { Text(tr("Cancel")) } },
        )
    }

    if (pendingEditLimitAccount != null) {
        val cardAcc = pendingEditLimitAccount!!
        val isJpy = cardAcc.currency.equals("JPY", ignoreCase = true)
        val isOverdraftLimit = AccountTypeCatalog.normalize(cardAcc.accountType) == "OVERDRAFT"
        var limitText by remember(cardAcc.id) {
            mutableStateOf(
                if (cardAcc.creditLimitMinor > 0L) {
                    if (isJpy) cardAcc.creditLimitMinor.toString()
                    else String.format(Locale.US, "%.2f", cardAcc.creditLimitMinor / 100.0)
                } else ""
            )
        }
        val parsedLimit = if (limitText.isBlank()) 0L else MoneyFormatter.parseDecimalToMinor(limitText, cardAcc.currency)

        AlertDialog(
            onDismissRequest = { pendingEditLimitAccount = null },
            title = { Text(if (isOverdraftLimit) tr("Overdraft limit • %s", cardAcc.name) else tr("Credit Limit • %s", cardAcc.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isOverdraftLimit) {
                            tr("Enter the overdraft limit in %s (or leave blank to clear).", cardAcc.currency)
                        } else {
                            tr("Enter the card's total credit limit in %s (or leave blank to clear).", cardAcc.currency)
                        },
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                    OutlinedTextField(
                        value = limitText,
                        onValueChange = { limitText = MoneyFormatter.sanitizeDecimalInput(it, cardAcc.currency, allowNegative = false) },
                        label = { Text(if (isOverdraftLimit) tr("Overdraft limit (%s)", cardAcc.currency) else tr("Credit Limit (%s)", cardAcc.currency)) },
                        placeholder = { Text(if (isJpy) "100000" else "50000.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = parsedLimit != null,
                    onClick = {
                        vm.updateAccountCreditLimit(cardAcc.id, (parsedLimit ?: 0L).coerceAtLeast(0L))
                        pendingEditLimitAccount = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Save Limit")) }
            },
            dismissButton = { TextButton(onClick = { pendingEditLimitAccount = null }) { Text(tr("Cancel")) } },
        )
    }

    if (showAddAccount) {
        AccountEditorSheet(
            editing = null,
            baseCurrency = baseCurrency,
            onDismiss = { showAddAccount = false },
            onSave = { form ->
                vm.addAccount(
                    name = form.name,
                    institution = form.institution,
                    type = form.type,
                    currency = form.currency,
                    balanceMinor = form.balanceMinor,
                    lastFour = form.lastFour,
                    creditLimitMinor = form.creditLimitMinor,
                    excludeFromStats = form.excludeFromStats,
                )
                showAddAccount = false
            },
        )
    }

    if (showSmartPaste) {
        var pasteText by rememberSaveable { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showSmartPaste = false },
            title = { Text(tr("Smart Paste Payment Alert")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = tr("Paste a payment SMS or notification alert (or use Android Share → LedgerFlow directly from any app)."),
                        fontSize = 12.sp,
                        color = MutedSlate,
                    )
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text(tr("Payment notification or SMS")) },
                        placeholder = { Text(tr("Paste text containing amount & merchant")) },
                        minLines = 2,
                        maxLines = 4,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pasteText.isNotBlank(),
                    onClick = {
                        vm.capturePaymentAlertText(pasteText, originNote = "")
                        showSmartPaste = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                ) { Text(tr("Extract & Save")) }
            },
            dismissButton = { TextButton(onClick = { showSmartPaste = false }) { Text(tr("Cancel")) } },
        )
    }

    if (showNotificationDisclosure) {
        NotificationAccessPrivacyDialog(
            onDismiss = { showNotificationDisclosure = false },
            onContinueToSettings = {
                vm.setNotificationDisclosureAccepted(true)
                vm.setPayAndTrackEnabled(true)
                showNotificationDisclosure = false
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }.onFailure {
                    vm.showMessage(tr("Open Android Settings > Notification Access > LedgerFlow"))
                }
            },
        )
    }
}
