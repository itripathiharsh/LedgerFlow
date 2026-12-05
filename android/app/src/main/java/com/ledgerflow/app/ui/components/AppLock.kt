package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.tr
import android.app.ActivityManager
import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.withResumed
import androidx.fragment.app.FragmentActivity
import com.ledgerflow.app.security.PinAttempt
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.ui.theme.AlabasterBg
import com.ledgerflow.app.ui.theme.EmeraldPrimary
import com.ledgerflow.app.ui.theme.MutedSlate
import com.ledgerflow.app.ui.theme.OnEmerald
import com.ledgerflow.app.ui.theme.RoseOutflow
import com.ledgerflow.app.ui.theme.SlateInk
import com.ledgerflow.app.ui.theme.SurfaceCard

private const val AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

/** Shows the system unlock prompt. Returns false when the phone offers no biometric or screen lock. */
fun promptDeviceUnlock(activity: FragmentActivity, onUnlocked: () -> Unit): Boolean {
    if (BiometricManager.from(activity).canAuthenticate(AUTHENTICATORS) != BiometricManager.BIOMETRIC_SUCCESS) {
        return false
    }
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onUnlocked()
            }
        },
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle(tr("Unlock LedgerFlow"))
            .setSubtitle(tr("Confirm it's you to see your money"))
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
    )
    return true
}

/** Whether the phone has a fingerprint or face enrolled that this app may use. */
fun biometricAvailable(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

/**
 * Asks for the fingerprint (or face) only, with a "Use PIN" button so the PIN stays one tap away. Returns false when
 * none is enrolled. [onProblem] gets a short message when the sensor is locked out or fails for good.
 */
fun promptFingerprint(activity: FragmentActivity, onUnlocked: () -> Unit, onProblem: (String) -> Unit): Boolean {
    if (!biometricAvailable(activity)) return false
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onUnlocked()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED -> Unit
                    BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                        onProblem(errString.toString())
                    else -> onProblem(errString.toString())
                }
            }
        },
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle(tr("Unlock LedgerFlow"))
            .setSubtitle(tr("Touch the fingerprint sensor, or use your PIN"))
            .setNegativeButtonText(tr("Use PIN"))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setConfirmationRequired(false)
            .build(),
    )
    return true
}

/** Shows [content] only once the app lock, if one is set, has been passed. */
@Composable
fun LockGate(
    activity: FragmentActivity,
    vault: VaultStore,
    onCancel: () -> Unit,
    content: @Composable () -> Unit,
) {
    var unlocked by remember { mutableStateOf(!vault.read().appLockEnabled) }
    if (unlocked) content() else AppLockScreen(activity, vault, { unlocked = true }, onCancel)
}

/** The lock screen used by the app and by every home screen widget screen. */
@Composable
fun AppLockScreen(
    activity: FragmentActivity,
    vault: VaultStore,
    onUnlocked: () -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmErase by remember { mutableStateOf(false) }

    fun deviceUnlock(explainFailure: Boolean) {
        val shown = promptDeviceUnlock(activity, onUnlocked)
        if (!shown && explainFailure) {
            message = tr("Set up a screen lock or fingerprint in Android settings to use this.")
        }
    }

    val fingerprintOn = remember { vault.read().biometricUnlock && biometricAvailable(activity) }

    fun fingerprint() {
        val shown = promptFingerprint(activity, onUnlocked) { message = it }
        if (!shown) message = tr("Add a fingerprint in Android settings to use this")
    }

    // Ask once, after the screen is really in front: a prompt raised too early is dropped by Android.
    LaunchedEffect(Unit) {
        activity.lifecycle.withResumed { }
        kotlinx.coroutines.delay(200)
        if (fingerprintOn) fingerprint()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg)
            // Swallow touches so nothing underneath can be reached.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(44.dp))
            Text(tr("LedgerFlow is locked"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SlateInk)
            Text(
                tr("Enter your PIN, or use your fingerprint or screen lock"),
                fontSize = 13.sp,
                color = MutedSlate,
                textAlign = TextAlign.Center,
            )
            OutlinedTextField(
                value = pin,
                onValueChange = {
                    if (it.length <= 6 && it.all(Char::isDigit)) {
                        pin = it
                        message = null
                    }
                },
                label = { Text("PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = message != null,
                singleLine = true,
            )
            message?.let { Text(it, fontSize = 12.sp, color = RoseOutflow, textAlign = TextAlign.Center) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (fingerprintOn) {
                    OutlinedButton(onClick = { fingerprint() }) {
                        Text(tr("Use fingerprint"), color = SlateInk)
                    }
                } else if (vault.read().biometricUnlock) {
                    OutlinedButton(onClick = { deviceUnlock(explainFailure = true) }) {
                        Text(tr("Use screen lock"), color = SlateInk)
                    }
                }
                Button(
                    enabled = pin.length >= 4,
                    onClick = {
                        when (val result = vault.attemptPin(pin)) {
                            PinAttempt.Success -> onUnlocked()
                            is PinAttempt.Wrong -> message =
                                com.ledgerflow.app.domain.pinTriesLeftText(result.attemptsBeforeDelay)
                            is PinAttempt.LockedOut -> {
                                val seconds = ((result.untilEpochMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)
                                message = com.ledgerflow.app.domain.lockoutWaitText(seconds)
                            }
                        }
                        pin = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = OnEmerald),
                ) { Text(tr("Unlock")) }
            }
            if (onCancel != null) {
                TextButton(onClick = onCancel) { Text(tr("Cancel")) }
            } else {
                TextButton(onClick = { confirmErase = true }) { Text(tr("Forgot PIN?"), color = MutedSlate) }
            }
        }
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            containerColor = SurfaceCard,
            title = { Text(tr("Erase this app's data?"), color = SlateInk) },
            text = {
                Text(
                    tr("A forgotten PIN cannot be recovered. Erasing removes everything LedgerFlow stores on this phone and closes the app. Anything synced to your cloud account returns when you sign in again; debts, goals and shopping lists do not."),
                    color = MutedSlate,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        (activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).clearApplicationUserData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow),
                ) { Text(tr("Erase everything")) }
            },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text(tr("Cancel")) } },
        )
    }
}

/**
 * Asks the owner to prove who they are (current PIN, or the phone's own screen lock) before the app lock is
 * switched off or its PIN replaced, so a phone handed over while unlocked cannot be re-keyed.
 */
@Composable
fun ConfirmItsYouDialog(
    activity: FragmentActivity,
    verifyPin: (String) -> PinAttempt,
    onConfirmed: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(tr("Confirm it's you"), color = SlateInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr("Enter your current PIN, or use your screen lock, to change App Lock."),
                    color = MutedSlate,
                    fontSize = 13.sp,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        if (it.length <= 6 && it.all(Char::isDigit)) {
                            pin = it
                            message = null
                        }
                    },
                    label = { Text(tr("Current PIN")) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = message != null,
                    singleLine = true,
                )
                message?.let { Text(it, fontSize = 12.sp, color = RoseOutflow) }
                OutlinedButton(
                    onClick = {
                        if (!promptDeviceUnlock(activity, onConfirmed)) {
                            message = tr("Set up a screen lock or fingerprint in Android settings to use this.")
                        }
                    },
                ) { Text(tr("Use screen lock"), color = SlateInk) }
            }
        },
        confirmButton = {
            Button(
                enabled = pin.length >= 4,
                onClick = {
                    when (val result = verifyPin(pin)) {
                        PinAttempt.Success -> onConfirmed()
                        is PinAttempt.Wrong -> message =
                            com.ledgerflow.app.domain.pinTriesLeftText(result.attemptsBeforeDelay)
                        is PinAttempt.LockedOut -> {
                            val seconds = ((result.untilEpochMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)
                            message = com.ledgerflow.app.domain.lockoutWaitText(seconds)
                        }
                    }
                    pin = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = OnEmerald),
            ) { Text(tr("Confirm")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/**
 * Shown instead of the app when the saved settings cannot be read (for example after the phone's key store was
 * reset). Nothing is overwritten until the owner chooses to start over.
 */
@Composable
fun VaultRecoveryScreen(onRetry: () -> Unit, onReset: () -> Unit) {
    var confirmReset by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AlabasterBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(44.dp))
            Text(
                tr("LedgerFlow can't read its saved settings"),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = SlateInk,
                textAlign = TextAlign.Center,
            )
            Text(
                tr("Your records are untouched. The app lock, currency and sign-in details are kept in a file that could not be opened. Try again first; if it keeps failing, you can start with fresh settings."),
                fontSize = 13.sp,
                color = MutedSlate,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = OnEmerald),
            ) { Text(tr("Try again")) }
            TextButton(onClick = { confirmReset = true }) {
                Text(tr("Start with fresh settings"), color = MutedSlate)
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = SurfaceCard,
            title = { Text(tr("Start with fresh settings?"), color = SlateInk) },
            text = {
                Text(
                    tr("The app lock, PIN, currency choice and cloud sign-in are reset and you will go through setup again. Your records stay on this phone."),
                    color = MutedSlate,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmReset = false
                        onReset()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseOutflow),
                ) { Text(tr("Reset settings")) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(tr("Cancel")) } },
        )
    }
}
