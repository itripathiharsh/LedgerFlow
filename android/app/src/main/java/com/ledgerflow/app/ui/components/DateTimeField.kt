package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.tr
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.PickerDates
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date


/** A calendar dialog. The result keeps the time of day of [initialEpochMs]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerModal(
    initialEpochMs: Long,
    onPicked: (Long) -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
) {
    // A month grid does not fit a short screen, so start with typed input there.
    val short = LocalConfiguration.current.screenHeightDp < 620
    val state = rememberDatePickerState(
        initialSelectedDateMillis = PickerDates.toPickerMillis(initialEpochMs),
        initialDisplayMode = if (short) DisplayMode.Input else DisplayMode.Picker,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = {
                    state.selectedDateMillis?.let { onPicked(PickerDates.applyDate(initialEpochMs, it)) }
                    onDismiss()
                },
            ) { Text(tr("OK")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (title == null) {
                DatePicker(state = state)
            } else {
                DatePicker(state = state, title = { Text(title, modifier = Modifier.padding(start = 24.dp, top = 16.dp)) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerModal(
    initialEpochMs: Long,
    onPicked: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val initial = Calendar.getInstance().apply { timeInMillis = initialEpochMs }
    val state = rememberTimePickerState(
        initialHour = initial.get(Calendar.HOUR_OF_DAY),
        initialMinute = initial.get(Calendar.MINUTE),
        is24Hour = DateFormat.is24HourFormat(context),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Time"), color = SlateInk) },
        text = { TimeInput(state = state) },
        confirmButton = {
            TextButton(onClick = {
                onPicked(PickerDates.applyTime(initialEpochMs, state.hour, state.minute))
                onDismiss()
            }) { Text(tr("OK")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Date and time buttons for a transaction. A null [epochMs] means "now". */
@Composable
fun DateTimeField(
    epochMs: Long?,
    onChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }
    val shown = epochMs ?: System.currentTimeMillis()
    val today = PickerDates.toPickerMillis(System.currentTimeMillis())
    val dateText = if (PickerDates.toPickerMillis(shown) == today) {
        tr("Today")
    } else {
        SimpleDateFormat("d MMM yyyy", LocalConfiguration.current.locales[0]).format(Date(shown))
    }
    val timeText = if (epochMs == null) tr("Now") else DateFormat.getTimeFormat(context).format(Date(shown))

    Column(modifier = modifier) {
        Text(tr("Date & time"), fontSize = 12.sp, color = MutedSlate)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showDate = true }, modifier = Modifier.weight(1.4f).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.CalendarMonth, contentDescription = tr("Change date"), tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                Text(dateText, color = SlateInk, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
            }
            OutlinedButton(onClick = { showTime = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.Schedule, contentDescription = tr("Change time"), tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                Text(timeText, color = SlateInk, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }

    if (showDate) DatePickerModal(shown, onChange, onDismiss = { showDate = false })
    if (showTime) TimePickerModal(shown, onChange) { showTime = false }
}
