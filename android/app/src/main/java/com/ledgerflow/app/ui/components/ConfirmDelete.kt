package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.tr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.OnRose
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard

/** A deletion waiting for the user to confirm it. */
data class PendingDelete(
    val title: String,
    val message: String,
    val confirmLabel: String = tr("Delete"),
    val action: () -> Unit,
)

@Composable
fun ConfirmDeleteDialog(pending: PendingDelete?, onDone: () -> Unit) {
    if (pending == null) return
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = SurfaceCard,
        title = { Text(pending.title, color = SlateInk) },
        text = { Text(pending.message, color = MutedSlate, fontSize = 13.sp) },
        confirmButton = {
            Button(
                onClick = {
                    onDone()
                    pending.action()
                },
                colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow, contentColor = OnRose),
            ) { Text(pending.confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(tr("Cancel")) } },
    )
}
