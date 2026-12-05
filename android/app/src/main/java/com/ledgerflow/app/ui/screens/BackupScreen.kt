package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.i18n.I18n
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.backup.TreeBackupFolder
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.LedgerViewModel
import com.ledgerflow.app.ui.components.ActionRow
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.components.PrimaryButton
import com.ledgerflow.app.ui.components.RowDivider
import com.ledgerflow.app.ui.components.ScreenHeader
import com.ledgerflow.app.ui.components.SettingsGroup
import com.ledgerflow.app.ui.components.Spacing
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MIN_PASSWORD = 8

@Composable
fun BackupScreen(vm: LedgerViewModel, onBack: () -> Unit) {
    val vault by vm.vaultState.collectAsState()
    val busy by vm.backupBusy.collectAsState()
    var askConsent by rememberSaveable { mutableStateOf(false) }
    var editPassword by rememberSaveable { mutableStateOf(false) }
    var confirmOff by rememberSaveable { mutableStateOf(false) }
    // Only held while the folder chooser is open. The password itself cannot be saved with the screen's
    // state, but the fact that one was wanted is, so a phone that closed this app while the chooser was
    // open can notice the password is gone instead of quietly starting readable backups.
    var chosenPassword by remember { mutableStateOf("") }
    var wantsPassword by rememberSaveable { mutableStateOf(false) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val password = chosenPassword.ifEmpty { if (wantsPassword) vault.autoBackupPassphrase else "" }
        if (uri != null) {
            if (wantsPassword && password.isEmpty()) {
                vm.showMessage(tr("The password was lost while you were choosing the folder. Choose the folder again and re-enter it."))
            } else {
                vm.chooseBackupFolder(uri, password)
            }
        }
        chosenPassword = ""
        wantsPassword = false
    }

    fun openChooser(password: String) {
        chosenPassword = password
        wantsPassword = password.isNotEmpty()
        runCatching { pickFolder.launch(null) }
            .onFailure { vm.showMessage(tr("This phone has no folder chooser")) }
    }

    val on = vault.autoBackupFolder.isNotBlank()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.screen)
            .padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.betweenGroups),
    ) {
        ScreenHeader(
            title = tr("Automatic backup"),
            onNavigate = onBack,
            navigationIcon = Icons.AutoMirrored.Outlined.ArrowBack,
            navigationLabel = tr("Back"),
        )

        if (!on) {
            CleanCard {
                Text(tr("Keep a copy that updates itself"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SlateInk)
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Choose a folder on this phone. LedgerFlow saves your data there and updates it after every change, so you can bring it back after reinstalling."),
                    fontSize = 13.sp,
                    color = MutedSlate,
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton(text = tr("Set up backup"), enabled = !busy, onClick = { askConsent = true })
            }
        } else {
            CleanCard {
                Text(
                    if (vault.autoBackupError.isBlank()) tr("Backup is on") else tr("Backup is not working"),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (vault.autoBackupError.isBlank()) EmeraldDark else RoseOutflow,
                )
                Text(
                    if (vault.autoBackupAtEpochMs > 0L) {
                        tr(
                            "Last saved %s",
                            SimpleDateFormat("d MMM, h:mm a", I18n.dateLocale()).format(Date(vault.autoBackupAtEpochMs)),
                        )
                    } else {
                        tr("Nothing saved yet")
                    },
                    fontSize = 13.sp,
                    color = MutedSlate,
                )
                if (vault.autoBackupError.isNotBlank()) {
                    Text(vault.autoBackupError, fontSize = 13.sp, color = RoseOutflow)
                }
            }
            SettingsGroup(title = tr("Backup")) {
                ActionRow(
                    icon = Icons.Outlined.Save,
                    title = if (busy) tr("Saving…") else tr("Back up now"),
                    enabled = !busy,
                    onClick = { vm.backupNow() },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Folder,
                    title = tr("Folder"),
                    subtitle = TreeBackupFolder.label(vault.autoBackupFolder),
                    value = tr("Change"),
                    enabled = !busy,
                    onClick = { openChooser(vault.autoBackupPassphrase) },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Lock,
                    title = tr("Password"),
                    value = if (vault.autoBackupPassphrase.isEmpty()) tr("Off") else tr("On"),
                    enabled = !busy,
                    onClick = { editPassword = true },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.Restore,
                    title = tr("Restore from this folder"),
                    enabled = !busy,
                    onClick = { vm.restoreFromBackupFolder() },
                )
                RowDivider()
                ActionRow(
                    icon = Icons.Outlined.PowerSettingsNew,
                    title = tr("Turn off"),
                    danger = true,
                    onClick = { confirmOff = true },
                )
            }
        }

        CleanCard {
            Text(tr("Good to know"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SlateInk)
            Spacer(Modifier.height(4.dp))
            Text(
                tr("The folder keeps the latest copy, an earlier copy that is at least an hour older (so one more edit cannot replace it at once), and the first copy made in each of the last 4 weeks. Your app lock and PIN are not part of a backup."),
                fontSize = 13.sp,
                color = MutedSlate,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                tr("The files live on this phone. If the phone is lost they are lost too, so copy the folder to a computer or cloud drive now and then."),
                fontSize = 13.sp,
                color = MutedSlate,
            )
        }
    }

    if (askConsent) {
        PasswordDialog(
            title = tr("Save backups to a folder?"),
            message = tr("Your accounts and records will be written to the folder you pick. Without a password, anyone or any app that can open that folder can read them."),
            confirmWithout = tr("Continue without password"),
            confirmWith = tr("Continue with password"),
            onDone = { password ->
                askConsent = false
                openChooser(password)
            },
            onDismiss = { askConsent = false },
        )
    }
    if (editPassword) {
        PasswordDialog(
            title = tr("Backup password"),
            message = tr("Write it down. A forgotten password cannot be recovered, and the backup cannot be opened without it."),
            confirmWithout = if (vault.autoBackupPassphrase.isNotEmpty()) tr("Remove password") else null,
            confirmWith = tr("Save password"),
            onDone = { password ->
                editPassword = false
                vm.setBackupPassphrase(password)
            },
            onDismiss = { editPassword = false },
        )
    }
    if (confirmOff) {
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            containerColor = SurfaceCard,
            title = { Text(tr("Turn off automatic backup?"), color = SlateInk) },
            text = { Text(tr("Files already saved stay in the folder."), color = MutedSlate, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmOff = false
                    vm.turnOffBackup()
                }) { Text(tr("Turn off"), color = RoseOutflow) }
            },
            dismissButton = { TextButton(onClick = { confirmOff = false }) { Text(tr("Cancel")) } },
        )
    }
}

/** Sets an optional password, typed twice. [onDone] gets an empty string when none is wanted. */
@Composable
private fun PasswordDialog(
    title: String,
    message: String,
    confirmWithout: String?,
    confirmWith: String,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var first by rememberSaveable { mutableStateOf("") }
    var second by rememberSaveable { mutableStateOf("") }
    val valid = first.length >= MIN_PASSWORD && first == second
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(title, color = SlateInk) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(message, color = MutedSlate, fontSize = 13.sp)
                OutlinedTextField(
                    value = first,
                    onValueChange = { first = it },
                    label = { Text(tr("Password (at least %d characters)", MIN_PASSWORD)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = second,
                    onValueChange = { second = it },
                    label = { Text(tr("Type it again")) },
                    isError = second.isNotEmpty() && first != second,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { onDone(first) }, enabled = valid, modifier = Modifier.fillMaxWidth()) {
                    Text(confirmWith, color = if (valid) EmeraldDark else MutedSlate)
                }
                if (confirmWithout != null) {
                    TextButton(onClick = { onDone("") }, modifier = Modifier.fillMaxWidth()) { Text(confirmWithout) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Asks for the password of a protected backup file. */
@Composable
fun UnlockBackupDialog(wrong: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(tr("Backup password"), color = SlateInk) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(tr("Password")) },
                isError = wrong,
                supportingText = if (wrong) {
                    { Text(tr("That password does not open this file")) }
                } else {
                    null
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text(tr("Open")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
