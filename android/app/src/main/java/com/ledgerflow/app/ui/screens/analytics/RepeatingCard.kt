package com.ledgerflow.app.ui.screens.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.RepeatCadence
import com.ledgerflow.app.domain.RepeatingCharge
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk
import java.text.SimpleDateFormat
import java.util.Date

/** Charges that come back on their own, with what they cost each month and when the next one is due. */
@Composable
fun RepeatingCard(repeats: List<RepeatingCharge>, money: Money, onRemind: (RepeatingCharge) -> Unit) {
    val monthly = repeats.sumOf { FxConverter.convertMinor(it.monthlyMinor, it.currency, money.currency) }
    ChartCard(
        title = tr("Repeating charges"),
        headline = tr("%s a month", money.of(monthly)),
        caption = tr("Found from your past spending"),
    ) {
        val day = SimpleDateFormat("d MMM", I18n.dateLocale())
        repeats.forEach { charge ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(charge.payee.replaceFirstChar { it.uppercase() }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SlateInk)
                    Text(
                        tr("%s, next around %s", cadenceName(charge.cadence), day.format(Date(charge.nextAtEpochMs))) +
                            if (charge.scheduled) "" else " • " + tr("Not in your reminders"),
                        fontSize = 11.sp, color = MutedSlate,
                    )
                }
                Text(money.of(FxConverter.convertMinor(charge.amountMinor, charge.currency, money.currency)), fontSize = 14.sp, color = SlateInk)
            }
            // Reminders only come weekly, monthly or yearly, so a 3-monthly charge is not offered one.
            if (!charge.scheduled && charge.cadence != RepeatCadence.QUARTERLY) {
                androidx.compose.material3.TextButton(onClick = { onRemind(charge) }) { Text(tr("Remind me before it"), fontSize = 12.sp) }
            }
        }
    }
}

private fun cadenceName(cadence: RepeatCadence): String = when (cadence) {
    RepeatCadence.WEEKLY -> tr("Every week")
    RepeatCadence.MONTHLY -> tr("Every month")
    RepeatCadence.QUARTERLY -> tr("Every 3 months")
    RepeatCadence.YEARLY -> tr("Every year")
}
