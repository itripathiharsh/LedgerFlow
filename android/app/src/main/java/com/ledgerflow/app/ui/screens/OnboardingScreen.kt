package com.ledgerflow.app.ui.screens

import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.ui.theme.SurfaceCard
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.ui.components.CleanCard
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.BorderSubtle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.theme.EmeraldDark
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.EmeraldSoft
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.SlateInk

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    isOnline: Boolean,
    onComplete: (name: String, email: String, password: String, currency: String) -> Unit,
    onRestore: (android.net.Uri) -> Unit = {},
    onLanguage: (String) -> Unit = {},
) {
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onRestore(uri)
    }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    // Not rememberSaveable: that would write the password into the saved-instance-state bundle.
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var selectedCurrency by rememberSaveable { mutableStateOf<String?>(null) }

    val currencies = com.ledgerflow.app.domain.FxConverter.pickerCurrencies()
    val validEmail = com.ledgerflow.app.domain.isValidEmail(email)
    val emailError = !validEmail && (email.isNotBlank() || password.isNotEmpty())
    val passwordError = (password.isNotEmpty() && password.length < 6) || (email.isNotBlank() && password.isEmpty())
    // An account is optional: leave both fields empty, or fill both in properly.
    val skipsAccount = email.isBlank() && password.isEmpty()
    val canContinue = name.trim().isNotEmpty() && selectedCurrency != null &&
        (skipsAccount || (validEmail && password.length >= 6))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            // Edge-to-edge: without this the email and password fields can sit under the keyboard.
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            I18n.languages.filter { it.tag.isNotBlank() }.forEach { language ->
                androidx.compose.material3.FilterChip(
                    selected = I18n.current == language.tag,
                    onClick = { onLanguage(language.tag) },
                    label = { Text(language.label, fontSize = 13.sp) },
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(EmeraldPrimary, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccountBalanceWallet,
                    contentDescription = null,
                    tint = OnEmerald,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column {
                Text(
                    text = tr("Welcome to LedgerFlow"),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlateInk,
                )
                Text(
                    text = tr("Set up your profile and choose your currency"),
                    fontSize = 13.sp,
                    color = MutedSlate,
                )
            }
        }

        CleanCard(padding = 18.dp) {
            Text(tr("YOUR PROFILE"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MutedSlate)
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(tr("Full Name")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Text(tr("CLOUD SYNC (OPTIONAL)"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MutedSlate)
            Text(
                text = if (isOnline) {
                    tr("Add an email and password to sync across devices, or leave both empty.")
                } else {
                    tr("You're offline, so no account can be created now. Leave these empty and sign in from Settings later.")
                },
                fontSize = 12.sp,
                color = MutedSlate,
            )
            Spacer(Modifier.height(6.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text(tr("Email (optional)")) },
                singleLine = true,
                isError = emailError,
                supportingText = if (emailError) ({ Text(tr("Enter a valid email address")) }) else null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(tr("Password (min 6 characters)")) },
                singleLine = true,
                isError = passwordError,
                supportingText = if (passwordError) ({ Text(tr("Password must be at least 6 characters")) }) else null,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (showPassword) tr("Hide password") else tr("Show password"),
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        CleanCard(padding = 18.dp) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = EmeraldDark,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = tr("SELECT CURRENCY"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MutedSlate,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = tr("Totals, budgets and reports are shown in this currency. Each account can use its own, and you can change this later in Settings."),
                fontSize = 12.sp,
                color = MutedSlate,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(12.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                currencies.forEach { code ->
                    val active = selectedCurrency == code
                    FilterChip(
                        selected = active,
                        onClick = { selectedCurrency = code },
                        label = {
                            val sym = MoneyFormatter.currencySymbol(code).trim()
                            Text(
                                text = "$sym  $code",
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldSoft,
                            selectedLabelColor = EmeraldDark,
                        ),
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, BorderSubtle),
        ) {
            Text(
                text = tr("Everything works offline. Your records stay on this phone unless you sign in to cloud sync."),
                fontSize = 12.sp,
                color = MutedSlate,
                lineHeight = 17.sp,
                modifier = Modifier.padding(14.dp),
            )
        }

        Button(
            enabled = canContinue,
            onClick = {
                selectedCurrency?.let { cur ->
                    onComplete(name.trim(), email.trim(), password, cur)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
        ) {
            Text(
                text = if (selectedCurrency != null) tr("Continue with %s", selectedCurrency) else tr("Choose Currency to Continue"),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        androidx.compose.material3.TextButton(
            onClick = { runCatching { pickBackup.launch(arrayOf("*/*")) } },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(tr("Used LedgerFlow before? Restore a backup file"), fontSize = 13.sp, color = EmeraldDark)
        }
    }
}
