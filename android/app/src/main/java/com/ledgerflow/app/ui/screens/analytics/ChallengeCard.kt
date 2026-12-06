package com.ledgerflow.app.ui.screens.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.CapState
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.SpendingChallenges
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.ChallengeStore
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.theme.AmberWarn
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard

/** Two small goals that bring people back: days with no spending, and a cap for the week. */
@Composable
fun ChallengeCard(transactions: List<TransactionEntity>, money: Money, nowMs: Long) {
    val context = LocalContext.current
    val store = remember { ChallengeStore(context) }
    var capMinor by remember { mutableLongStateOf(store.weeklyCapMinor()) }
    var editing by remember { mutableStateOf(false) }

    val streak = SpendingChallenges.noSpendStreak(transactions, nowMs)
    val lastWeek = SpendingChallenges.noSpendDays(transactions, nowMs, 7)
    val week = SpendingChallenges.weekCap(transactions, capMinor, money.currency, nowMs)

    CleanCard(padding = 18.dp) {
        Text(tr("Challenges"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SlateInk)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(tr("No-spend streak"), fontSize = 11.sp, color = MutedSlate)
                Text(
                    if (streak == 0) tr("Spent today") else tr("%s days", streak),
                    fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (streak > 0) EmeraldPrimary else SlateInk,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(tr("Last 7 days"), fontSize = 11.sp, color = MutedSlate)
                Text(tr("%s of 7 no-spend days", lastWeek), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (week == null) {
            Text(tr("Set a limit for the week and watch it fill up."), fontSize = 13.sp, color = MutedSlate)
            TextButton(onClick = { editing = true }) { Text(tr("Set weekly limit"), fontSize = 13.sp) }
        } else {
            val color = when (week.state) {
                CapState.UNDER -> EmeraldPrimary
                CapState.NEAR -> AmberWarn
                CapState.OVER -> RoseOutflow
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Weekly limit"), fontSize = 12.sp, color = MutedSlate, modifier = Modifier.weight(1f))
                Text(
                    "${money.of(week.spentMinor)} / ${money.of(week.capMinor)}",
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SlateInk,
                )
            }
            Spacer(Modifier.height(6.dp))
            Meter(week.usedPercent / 100f, color)
            Spacer(Modifier.height(6.dp))
            Text(
                when (week.state) {
                    CapState.OVER -> tr("Over the limit by %s", money.of(-week.remainingMinor))
                    else -> tr("%s left, %s days to go", money.of(week.remainingMinor), week.daysLeft + 1)
                },
                fontSize = 12.sp, color = color,
            )
            TextButton(onClick = { editing = true }) { Text(tr("Change limit"), fontSize = 13.sp) }
        }
    }

    if (editing) {
        var text by remember {
            mutableStateOf(capMinor.takeIf { it > 0L }?.let { MoneyFormatter.formatEditableDecimal(it, money.currency) }.orEmpty())
        }
        val parsed = if (text.isBlank()) 0L else MoneyFormatter.parseDecimalToMinor(text, money.currency)
        AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = SurfaceCard,
            title = { Text(tr("Weekly spending limit")) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = MoneyFormatter.sanitizeDecimalInput(it, money.currency, allowNegative = false) },
                    label = { Text(tr("Limit (%s)", money.currency)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    enabled = parsed != null,
                    onClick = {
                        val value = (parsed ?: 0L).coerceAtLeast(0L)
                        store.setWeeklyCapMinor(value)
                        capMinor = value
                        editing = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = OnEmerald),
                ) { Text(tr("Save")) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(tr("Cancel")) } },
        )
    }
}
