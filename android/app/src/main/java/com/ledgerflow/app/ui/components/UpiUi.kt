package com.ledgerflow.app.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.UpiLink
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard
import com.ledgerflow.app.util.ExportCache
import com.ledgerflow.app.util.QrImage
import java.io.File

/**
 * Pays back money owed through whichever UPI app the user picks. The payment app does not reliably
 * say how it went, so nothing is recorded until the user confirms it did.
 */
@Composable
fun PayWithUpiDialog(
    debt: DebtEntity,
    accounts: List<AccountEntity>,
    onSaveUpiId: (String) -> Unit,
    onPaid: (amountMinor: Long, accountId: String?) -> Unit,
    onNoApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    var upiId by rememberSaveable(debt.id) { mutableStateOf(debt.upiId) }
    var amount by rememberSaveable(debt.id) {
        mutableStateOf(MoneyFormatter.formatEditableDecimal(debt.remainingAmountMinor, "INR"))
    }
    var accountId by rememberSaveable(debt.id) {
        mutableStateOf(debt.accountId?.takeIf { id -> accounts.any { it.id == id } } ?: accounts.firstOrNull()?.id)
    }
    var returned by rememberSaveable(debt.id) { mutableStateOf(false) }
    val minor = MoneyFormatter.parseDecimalToMinor(amount, "INR") ?: 0L
    val note = tr("Repayment from LedgerFlow")
    val link = UpiLink.build(upiId, debt.personName, minor, note)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        returned = true
    }

    if (returned) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = SurfaceCard,
            title = { Text(tr("Did the payment go through?"), color = SlateInk) },
            text = {
                Text(
                    tr(
                        "Check your payment app. Only then record %s to %s.",
                        MoneyFormatter.formatMinor(minor, "INR"), debt.personName,
                    ),
                    color = MutedSlate,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onPaid(minor, accountId)
                    onDismiss()
                }) { Text(tr("Yes, record it"), color = EmeraldDark) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(tr("No, don't record")) } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(tr("Pay %s with UPI", debt.personName), color = SlateInk) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = upiId,
                    onValueChange = { upiId = it.trim() },
                    label = { Text(tr("Their UPI ID")) },
                    placeholder = { Text(tr("name@bank")) },
                    isError = upiId.isNotEmpty() && !UpiLink.isValidId(upiId),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = MoneyFormatter.sanitizeDecimalInput(it, "INR", allowNegative = false) },
                    label = { Text(tr("Amount in %s", "INR")) },
                    isError = minor > debt.remainingAmountMinor,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(tr("Record it from"), fontSize = 12.sp, color = MutedSlate)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    accounts.forEach { account ->
                        FilterChip(
                            selected = accountId == account.id,
                            onClick = { accountId = account.id },
                            label = { Text(account.name, fontSize = 12.sp) },
                        )
                    }
                }
                Text(
                    tr("Check the name your payment app shows before you pay."),
                    fontSize = 12.sp,
                    color = MutedSlate,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = link != null && minor <= debt.remainingAmountMinor,
                onClick = {
                    onSaveUpiId(upiId)
                    val pay = Intent(Intent.ACTION_VIEW, Uri.parse(link))
                    runCatching { launcher.launch(Intent.createChooser(pay, tr("Pay with"))) }
                        .onFailure { onNoApp() }
                },
            ) { Text(tr("Open UPI app")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Shows a QR code and shares a message asking a friend to pay what they owe. */
@Composable
fun AskToPayDialog(debt: DebtEntity, myUpiId: String, myName: String, onSaveMyUpiId: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var upiId by rememberSaveable(debt.id) { mutableStateOf(myUpiId) }
    val amount = MoneyFormatter.formatMinor(debt.remainingAmountMinor, "INR")
    val link = UpiLink.build(upiId, myName, debt.remainingAmountMinor, tr("Paying you back"))
    val code = remember(link) { link?.let { QrImage.draw(it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(tr("Ask %s for %s", debt.personName, amount), color = SlateInk) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                OutlinedTextField(
                    value = upiId,
                    onValueChange = { upiId = it.trim() },
                    label = { Text(tr("Your UPI ID")) },
                    placeholder = { Text(tr("name@bank")) },
                    isError = upiId.isNotEmpty() && !UpiLink.isValidId(upiId),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (code != null) {
                    Image(code.asImageBitmap(), contentDescription = tr("UPI payment QR code"), modifier = Modifier.size(220.dp))
                    Text(tr("Let them scan this, or share it."), fontSize = 12.sp, color = MutedSlate)
                } else {
                    Text(tr("Enter your UPI ID to make the QR code."), fontSize = 12.sp, color = MutedSlate)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = code != null,
                onClick = {
                    onSaveMyUpiId(upiId)
                    val message = tr(
                        "Hi %s, %s is pending from our split 🙂 UPI ID: %s — or scan the QR. Sent with LedgerFlow.",
                        debt.personName, amount, upiId,
                    )
                    shareRequest(context, message, code!!)
                },
            ) { Text(tr("Share")) }
        },
        dismissButton = {
            TextButton(onClick = {
                if (UpiLink.isValidId(upiId)) onSaveMyUpiId(upiId)
                onDismiss()
            }) { Text(tr("Close")) }
        },
    )
}

private fun shareRequest(context: Context, message: String, code: Bitmap) {
    runCatching {
        ExportCache.purge(context)
        val file = File(ExportCache.directory(context), "ledgerflow-pay-me.png")
        file.outputStream().use { code.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_TEXT, message)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("payment request", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, tr("Ask to pay")))
    }
}
