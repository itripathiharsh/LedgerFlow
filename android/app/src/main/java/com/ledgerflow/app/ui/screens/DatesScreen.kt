package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.i18n.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.domain.DueItem
import com.ledgerflow.app.domain.DueKind
import com.ledgerflow.app.domain.DueSource
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.CategoryIconBadge
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.ConfirmDeleteDialog
import com.ledgerflow.app.ui.components.DatePickerModal
import com.ledgerflow.app.ui.components.PendingDelete
import com.ledgerflow.app.ui.components.PrimaryButton
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.BorderSubtle
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.ui.theme.TabularStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Reminder kinds offered in the editor, each with the notice that usually suits it. */
private val reminderKinds: List<Triple<String, String, Int>> = listOf(
    Triple(ReminderEntity.KIND_CARD_DUE, "Card due", 3),
    Triple(ReminderEntity.KIND_EMI, "EMI", 3),
    Triple(ReminderEntity.KIND_BILL, "Bill", 3),
    Triple(ReminderEntity.KIND_INSURANCE, "Insurance", 7),
    Triple(ReminderEntity.KIND_TAX, "Tax", 7),
    Triple(ReminderEntity.KIND_SUBSCRIPTION, "Subscription", 1),
    Triple(ReminderEntity.KIND_DOCUMENT, "Renewal", 7),
    Triple(ReminderEntity.KIND_OTHER, "Other", 3),
)

private val repeats = listOf(
    ReminderEntity.REPEAT_NONE to "Once",
    ReminderEntity.REPEAT_MONTHLY to "Monthly",
    ReminderEntity.REPEAT_QUARTERLY to "Quarterly",
    ReminderEntity.REPEAT_YEARLY to "Yearly",
)

fun dueKindIcon(kind: DueKind): Pair<String, String> = when (kind) {
    DueKind.CARD_DUE -> "payments" to "#E11D48"
    DueKind.EMI -> "loan" to "#BE123C"
    DueKind.INSURANCE -> "medical_services" to "#0284C7"
    DueKind.TAX -> "bank" to "#7C3AED"
    DueKind.SUBSCRIPTION -> "auto_awesome" to "#6366F1"
    DueKind.DOCUMENT -> "work" to "#0D9488"
    DueKind.INCOME, DueKind.COLLECT_DEBT -> "payments" to "#059669"
    DueKind.PAY_DEBT -> "loan" to "#D97706"
    DueKind.GOAL -> "savings" to "#059669"
    DueKind.BILL, DueKind.AUTO_BILL -> "home" to "#0284C7"
    DueKind.OTHER -> "category" to "#475569"
}

fun dueKindLabel(item: DueItem): String = when (item.kind) {
    DueKind.BILL -> tr("Scheduled bill")
    DueKind.AUTO_BILL -> tr("Auto-pay")
    DueKind.INCOME -> tr("Expected income")
    DueKind.CARD_DUE -> tr("Card due")
    DueKind.EMI -> tr("EMI")
    DueKind.INSURANCE -> tr("Insurance")
    DueKind.TAX -> tr("Tax")
    DueKind.SUBSCRIPTION -> tr("Subscription")
    DueKind.DOCUMENT -> tr("Renewal")
    DueKind.OTHER -> tr("Reminder")
    DueKind.PAY_DEBT -> tr("You owe")
    DueKind.COLLECT_DEBT -> tr("Owed to you")
    DueKind.GOAL -> tr("Goal date")
}

fun dueWhenLabel(item: DueItem): String {
    val date = SimpleDateFormat("d MMM", I18n.dateLocale()).format(Date(item.dueAtEpochMs))
    return when {
        item.daysLeft == 0 -> tr("Today")
        item.daysLeft == 1 -> tr("Tomorrow • %s", date)
        item.daysLeft > 1 -> tr("In %d days • %s", item.daysLeft, date)
        item.daysLeft == -1 -> tr("Yesterday • %s", date)
        else -> tr("%d days ago • %s", -item.daysLeft, date)
    }
}

@Composable
fun DatesScreen(
    vm: LedgerViewModel,
    onOpenDrawer: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenPlanned: () -> Unit,
    onOpenDebts: () -> Unit,
    onOpenGoals: () -> Unit,
    addTrigger: Int = 0,
    onAddHandled: () -> Unit = {},
) {
    val items by vm.dueItems.collectAsState()
    val reminders by vm.reminders.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val vault by vm.vaultState.collectAsState()
    var editing by remember { mutableStateOf<ReminderEntity?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var finishing by remember { mutableStateOf<DueItem?>(null) }

    finishing?.let { item ->
        AlertDialog(
            onDismissRequest = { finishing = null },
            title = { Text(tr("Mark %s as done?", item.title)) },
            text = { Text(tr("It will leave your list of dates for good.")) },
            confirmButton = {
                TextButton(onClick = {
                    vm.completeReminder(item.sourceId)
                    finishing = null
                }) { Text(tr("Mark done"), color = EmeraldDark) }
            },
            dismissButton = { TextButton(onClick = { finishing = null }) { Text(tr("Cancel")) } },
        )
    }

    LaunchedEffect(addTrigger) {
        if (addTrigger > 0) {
            adding = true
            onAddHandled()
        }
    }

    val groups = listOf(
        tr("Overdue") to items.filter { it.daysLeft < 0 },
        tr("Next 7 days") to items.filter { it.daysLeft in 0..6 },
        tr("Next 30 days") to items.filter { it.daysLeft in 7..30 },
        tr("Later") to items.filter { it.daysLeft > 30 },
    ).filter { it.second.isNotEmpty() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AlabasterBg),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenCards),
    ) {
        item {
            ScreenHeader(
                title = tr("Important dates"),
                subtitle = tr("Bills, last dates, renewals and debts"),
                onNavigate = onOpenDrawer,
            ) {
                IconButton(onClick = onOpenNotificationSettings) {
                    Icon(Icons.Outlined.Notifications, contentDescription = tr("Reminder settings"), tint = SlateInk)
                }
            }
        }
        if (!vault.nudgesEnabled) {
            item {
                CleanCard {
                    Text(tr("Get reminded before dates pass"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Text(
                        tr("Notifications are off. Turn them on to hear about due dates in time."),
                        fontSize = 13.sp,
                        color = MutedSlate,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenNotificationSettings) { Text(tr("Set up reminders"), color = EmeraldDark) }
                }
            }
        }
        if (groups.isEmpty()) {
            item {
                CleanCard {
                    Text(tr("Nothing coming up"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                    Text(
                        tr("Add a card due date, insurance premium, tax deadline or any last date with the + button."),
                        fontSize = 13.sp,
                        color = MutedSlate,
                    )
                }
            }
        }
        groups.forEach { (label, rows) ->
            item(key = "group_$label") {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MutedSlate,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }
            items(rows, key = { it.key }) { item ->
                DueCard(
                    item = item,
                    masked = vault.hideBalances,
                    onClick = {
                        when (item.source) {
                            DueSource.REMINDER -> editing = reminders.firstOrNull { it.id == item.sourceId }
                            DueSource.PLANNED -> onOpenPlanned()
                            DueSource.DEBT -> onOpenDebts()
                            DueSource.GOAL -> onOpenGoals()
                        }
                    },
                    onDone = if (item.source == DueSource.REMINDER) {
                        {
                            // A repeating reminder just moves on; a one-off leaves the list for good, so ask first.
                            val oneOff = reminders.firstOrNull { it.id == item.sourceId }?.repeat == ReminderEntity.REPEAT_NONE
                            if (oneOff) finishing = item else vm.completeReminder(item.sourceId)
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }

    if (adding || editing != null) {
        ReminderEditorSheet(
            existing = editing,
            accounts = accounts,
            baseCurrency = vault.baseCurrency,
            onDismiss = {
                adding = false
                editing = null
            },
            onSave = {
                vm.saveReminder(it)
                adding = false
                editing = null
            },
            onDelete = {
                vm.deleteReminder(it)
                editing = null
            },
        )
    }
}

@Composable
private fun DueCard(item: DueItem, masked: Boolean, onClick: () -> Unit, onDone: (() -> Unit)?) {
    val (icon, tint) = dueKindIcon(item.kind)
    CleanCard(padding = 14.dp, borderColor = if (item.daysLeft < 0) RoseOutflow.copy(alpha = 0.5f) else BorderSubtle) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CategoryIconBadge(icon, tint, size = 38.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
                Text(dueKindLabel(item), fontSize = 12.sp, color = MutedSlate)
                Text(
                    dueWhenLabel(item),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (item.daysLeft <= 0) RoseOutflow else MutedSlate,
                )
            }
            if (item.amountMinor > 0L) {
                Text(
                    MoneyFormatter.formatMinor(item.amountMinor, item.currency, masked = masked),
                    style = TabularStyle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (item.isMoneyIn) EmeraldDark else SlateInk,
                )
            }
        }
        if (onDone != null) {
            TextButton(onClick = onDone, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(tr("Mark done"), fontSize = 13.sp, color = EmeraldPrimary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReminderEditorSheet(
    existing: ReminderEntity?,
    accounts: List<AccountEntity>,
    baseCurrency: String,
    onDismiss: () -> Unit,
    onSave: (ReminderEntity) -> Unit,
    onDelete: (String) -> Unit,
) {
    val key = existing?.id.orEmpty()
    var kind by rememberSaveable(key) { mutableStateOf(existing?.kind ?: ReminderEntity.KIND_BILL) }
    var title by rememberSaveable(key) { mutableStateOf(existing?.title.orEmpty()) }
    var dueAt by rememberSaveable(key) {
        mutableStateOf(existing?.dueAtEpochMs ?: (System.currentTimeMillis() + 7L * 86_400_000L))
    }
    var repeat by rememberSaveable(key) { mutableStateOf(existing?.repeat ?: ReminderEntity.REPEAT_MONTHLY) }
    var accountId by rememberSaveable(key) { mutableStateOf(existing?.accountId) }
    var remind by rememberSaveable(key) { mutableStateOf(existing?.remindDaysBefore ?: 3) }
    var note by rememberSaveable(key) { mutableStateOf(existing?.note.orEmpty()) }
    val currency = accounts.firstOrNull { it.id == accountId }?.currency ?: existing?.currency ?: baseCurrency
    var amount by rememberSaveable(key) {
        mutableStateOf(
            existing?.takeIf { it.amountMinor > 0L }
                ?.let { MoneyFormatter.formatEditableDecimal(it.amountMinor, it.currency) }
                .orEmpty()
        )
    }
    var picking by rememberSaveable(key) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<PendingDelete?>(null) }
    val parsed = if (amount.isBlank()) 0L else MoneyFormatter.parseDecimalToMinor(amount, currency)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceCard,
        contentColor = SlateInk,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (existing == null) tr("New reminder") else tr("Edit reminder"),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                reminderKinds.forEach { (value, label, days) ->
                    FilterChip(
                        selected = kind == value,
                        onClick = {
                            kind = value
                            if (existing == null) remind = days
                        },
                        label = { Text(tr(label), fontSize = 12.sp) },
                    )
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(tr("What is it?")) },
                placeholder = { Text(tr("e.g. Car insurance premium")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(
                    tr("Last date: %s", SimpleDateFormat("d MMM yyyy", I18n.dateLocale()).format(Date(dueAt))),
                    color = SlateInk,
                )
            }
            Text(tr("Repeats"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeats.forEach { (value, label) ->
                    FilterChip(selected = repeat == value, onClick = { repeat = value }, label = { Text(tr(label), fontSize = 12.sp) })
                }
            }
            Text(tr("Remind me"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(0, 1, 3, 7, 15).forEach { days ->
                    FilterChip(
                        selected = remind == days,
                        onClick = { remind = days },
                        label = {
                            Text(
                                when (days) {
                                    0 -> tr("On the day")
                                    1 -> tr("1 day before")
                                    else -> tr("%d days before", days)
                                },
                                fontSize = 12.sp,
                            )
                        },
                    )
                }
            }
            Text(tr("Account (optional)"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MutedSlate)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = accountId == null, onClick = { accountId = null }, label = { Text(tr("None"), fontSize = 12.sp) })
                accounts.forEach { account ->
                    FilterChip(
                        selected = accountId == account.id,
                        onClick = { accountId = account.id },
                        label = { Text(account.name, fontSize = 12.sp) },
                    )
                }
            }
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = MoneyFormatter.sanitizeDecimalInput(it, currency, allowNegative = false) },
                label = { Text(tr("Amount in %s (optional)", currency)) },
                supportingText = if (kind == ReminderEntity.KIND_CARD_DUE && accountId != null) {
                    { Text(tr("Leave empty to show what the card owes")) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(tr("Note (optional)")) },
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider(color = BorderSubtle)
            PrimaryButton(
                text = tr("Save reminder"),
                enabled = title.isNotBlank() && parsed != null,
                onClick = {
                    val now = System.currentTimeMillis()
                    onSave(
                        ReminderEntity(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            title = title,
                            kind = kind,
                            dueAtEpochMs = dueAt,
                            repeat = repeat,
                            amountMinor = parsed ?: 0L,
                            currency = currency,
                            accountId = accountId,
                            note = note,
                            remindDaysBefore = remind,
                            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
                            updatedAtEpochMs = now,
                        )
                    )
                },
            )
            if (existing != null) {
                TextButton(
                    onClick = {
                        confirmDelete = PendingDelete(
                            title = tr("Delete this reminder?"),
                            message = tr("You will no longer be reminded."),
                        ) { onDelete(existing.id) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("Delete reminder"), color = RoseOutflow) }
            }
        }
    }
    if (picking) {
        DatePickerModal(initialEpochMs = dueAt, onPicked = { dueAt = it }, onDismiss = { picking = false })
    }
    ConfirmDeleteDialog(confirmDelete) { confirmDelete = null }
}
