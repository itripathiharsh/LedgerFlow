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
import androidx.compose.runtime.produceState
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
import com.ledgerflow.app.util.UpiIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    hideAmounts: Boolean = false,
) {
    val context = LocalContext.current
    var upiId by rememberSaveable(debt.id) { mutableStateOf(debt.upiId) }
    var amount by rememberSaveable(debt.id) {
        mutableStateOf(MoneyFormatter.formatEditableDecimal(debt.remainingAmountMinor, "INR"))
    }
    // A debt that never touched an account (created with "None") is not recorded on one by default;
    // the user can still pick an account on purpose.
    var accountId by rememberSaveable(debt.id) {
        mutableStateOf(debt.accountId?.takeIf { id -> accounts.any { it.id == id } })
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
                        MoneyFormatter.formatMinor(minor, "INR", masked = hideAmounts), debt.personName,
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
                    FilterChip(
                        selected = accountId == null,
                        onClick = { accountId = null },
                        label = { Text(tr("None (Vault only)"), fontSize = 12.sp) },
                    )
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
                    val pay = UpiIntents.payIntent(link!!)
                    // The chooser itself never fails when nothing can pay, so look first.
                    if (!UpiIntents.hasHandler(context.packageManager, pay)) {
                        onNoApp()
                    } else {
                        runCatching { launcher.launch(Intent.createChooser(pay, tr("Pay with"))) }
                            .onFailure { onNoApp() }
                    }
                },
            ) { Text(tr("Open UPI app")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Shows a QR code and shares a message asking a friend to pay what they owe. */
@Composable
fun AskToPayDialog(
    debt: DebtEntity,
    myUpiId: String,
    myName: String,
    onSaveMyUpiId: (String) -> Unit,
    onDismiss: () -> Unit,
    hideAmounts: Boolean = false,
    onMessage: (String) -> Unit = {},
) {
    val context = LocalContext.current
    var upiId by rememberSaveable(debt.id) { mutableStateOf(myUpiId) }
    // The message that is shared always carries the real amount; only what is on screen is masked.
    val amount = MoneyFormatter.formatMinor(debt.remainingAmountMinor, "INR")
    val shownAmount = MoneyFormatter.formatMinor(debt.remainingAmountMinor, "INR", masked = hideAmounts)
    val link = UpiLink.build(upiId, myName, debt.remainingAmountMinor, tr("Paying you back"))
    // Encoding a QR fills hundreds of thousands of pixels; do it off the main thread, once per link.
    val code by produceState<Bitmap?>(initialValue = null, link) {
        value = link?.let { withContext(Dispatchers.Default) { QrImage.draw(it) } }
    }
    val saveAndDismiss = {
        if (UpiLink.isValidId(upiId)) onSaveMyUpiId(upiId)
        onDismiss()
    }
    AlertDialog(
        // Back or a tap outside keeps the ID just like Close does.
        onDismissRequest = saveAndDismiss,
        containerColor = SurfaceCard,
        title = { Text(tr("Ask %s for %s", debt.personName, shownAmount), color = SlateInk) },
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
                val qr = code
                if (qr != null) {
                    Image(qr.asImageBitmap(), contentDescription = tr("UPI payment QR code"), modifier = Modifier.size(220.dp))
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
                    if (!shareRequest(context, message, code!!)) {
                        onMessage(tr("Could not share the payment request"))
                    }
                },
            ) { Text(tr("Share")) }
        },
        dismissButton = { TextButton(onClick = saveAndDismiss) { Text(tr("Close")) } },
    )
}

/** True when the share sheet was opened; false when the file or the chooser failed. */
private fun shareRequest(context: Context, message: String, code: Bitmap): Boolean = runCatching {
    run {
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
}.isSuccess
