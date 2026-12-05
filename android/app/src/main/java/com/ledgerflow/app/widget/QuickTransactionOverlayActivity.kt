package com.ledgerflow.app.widget

import com.ledgerflow.app.domain.SpokenAmountParser
import com.ledgerflow.app.ui.components.LockGate
import androidx.fragment.app.FragmentActivity
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.TransactionEntry
import com.ledgerflow.app.data.local.recordEnteredTransaction
import com.ledgerflow.app.domain.CalculatorEngine
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.CategoryTree
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.WidgetMetricsCalculator
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.ui.components.HierarchicalCategoryPickerSheet
import com.ledgerflow.app.ui.theme.LedgerFlowTheme
import com.ledgerflow.app.ui.theme.LedgerPalette
import com.ledgerflow.app.ui.theme.TabularStyle
import com.ledgerflow.app.ui.theme.resolveLedgerPalette
import com.ledgerflow.app.work.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Floating transparent overlay activity launched from LedgerFlow widgets for
 * instant Expense/Income logging, optional Voice Expense parsing, and full hierarchical category selection.
 */
class QuickTransactionOverlayActivity : FragmentActivity() {
    private val saveInFlight = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        val initialType = normalizeTxType(intent?.getStringExtra(EXTRA_TX_TYPE))
        val prefillMinor = intent?.getLongExtra(EXTRA_PREFILL_AMOUNT_MINOR, 0L) ?: 0L
        val prefillCurrency = intent?.getStringExtra(EXTRA_PREFILL_CURRENCY)?.takeIf { it.length == 3 }
        val prefillMerchant = intent?.getStringExtra(EXTRA_PREFILL_MERCHANT).orEmpty()
        val prefillNote = intent?.getStringExtra(EXTRA_PREFILL_NOTE).orEmpty()
        val prefillSourceTag = intent?.getStringExtra(EXTRA_PREFILL_SOURCE_TAG)?.takeIf { it.isNotBlank() } ?: "MANUAL"
        val startVoice = intent?.getBooleanExtra(EXTRA_START_VOICE, false) ?: false

        setContent {
            val appCtx = applicationContext
            val vaultStore = remember { VaultStore(appCtx) }
            val vault = remember { vaultStore.read() }
            val entryCurrency = remember { (prefillCurrency ?: vault.baseCurrency).uppercase() }
            val palette = resolveLedgerPalette(
                themeMode = vault.themeMode,
                systemDark = LedgerWidgetCoordinator.isSystemDarkTheme(this),
            )

            LedgerFlowTheme(palette = palette) {
                LockGate(
                    activity = this@QuickTransactionOverlayActivity,
                    vault = remember { VaultStore(applicationContext) },
                    onCancel = { finishWithoutAnimation() },
                ) {
                    QuickTransactionOverlayCard(
                        palette = palette,
                        initialType = initialType,
                        baseCurrency = vault.baseCurrency,
                        entryCurrency = entryCurrency,
                        prefillMinor = prefillMinor,
                        prefillMerchant = prefillMerchant,
                        prefillNote = prefillNote,
                        startVoiceOnOpen = startVoice,
                        onDismiss = { finishWithoutAnimation() },
                        onSave = { selectedType, account, category, amountExpr, amountMinor, noteInput, onFailed ->
                            if (!saveInFlight.compareAndSet(false, true)) return@QuickTransactionOverlayCard
                            val cleanNote = noteInput.trim()
                            val merchantVal = prefillMerchant.trim().ifBlank { cleanNote }
                            val noteVal = if (prefillMerchant.isNotBlank()) cleanNote else ""
                            // Same validated write path as the in-app sheet: magic rules, fallback category,
                            // calculator expressions, sign and FX all happen inside recordEnteredTransaction.
                            val entry = TransactionEntry(
                                txType = selectedType,
                                amountExpr = amountExpr,
                                currency = account.currency,
                                accountId = account.id,
                                manualCategoryId = category?.id,
                                merchant = merchantVal,
                                note = noteVal,
                                sourceTag = prefillSourceTag,
                            )
                            val db = LedgerDatabase.getInstance(appCtx)
                            CoroutineScopeSaveHelper.launchSave(
                                appContext = appCtx,
                                saveInFlight = saveInFlight,
                                work = {
                                    val tx = db.recordEnteredTransaction(entry, vault.baseCurrency)
                                        ?: error("invalid entry")
                                    val categoryName = tx.categoryId?.let { id ->
                                        db.categoryDao().getAllActive().firstOrNull { it.id == id }?.name
                                    }
                                    buildSavedToast(amountMinor, account.currency, categoryName)
                                },
                                onComplete = { finishWithoutAnimation() },
                                onFailure = onFailed,
                            )
                        },
                    )
                }
            }
        }
    }

    private fun finishWithoutAnimation() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun buildSavedToast(amountMinor: Long, currency: String, categoryName: String?): String {
        val amountStr = MoneyFormatter.formatMinor(amountMinor, currency, masked = false)
        val suffix = categoryName?.takeIf { it.isNotBlank() }
        // The entry waits in Pending Review; saying "Saved" would suggest the balance already moved.
        return if (suffix != null) tr("%s • %s sent to Pending Review", amountStr, suffix) else tr("%s sent to Pending Review", amountStr)
    }

    companion object {
        const val EXTRA_TX_TYPE = "extra_tx_type"
        const val EXTRA_PREFILL_AMOUNT_MINOR = "extra_prefill_amount_minor"
        const val EXTRA_PREFILL_CURRENCY = "extra_prefill_currency"
        const val EXTRA_PREFILL_MERCHANT = "extra_prefill_merchant"
        const val EXTRA_PREFILL_NOTE = "extra_prefill_note"
        const val EXTRA_PREFILL_SOURCE_TAG = "extra_prefill_source_tag"
        const val EXTRA_START_VOICE = "extra_start_voice"

        fun normalizeTxType(raw: String?): String =
            if (raw.equals("INCOME", ignoreCase = true)) "INCOME" else "EXPENSE"

        fun newIntent(
            context: Context,
            txType: String = "EXPENSE",
            prefillAmountMinor: Long = 0L,
            prefillCurrency: String? = null,
            prefillMerchant: String? = null,
            prefillNote: String? = null,
            prefillSourceTag: String = "MANUAL",
            startVoice: Boolean = false,
        ): Intent = Intent(context, QuickTransactionOverlayActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            putExtra(EXTRA_TX_TYPE, normalizeTxType(txType))
            if (prefillAmountMinor > 0L) putExtra(EXTRA_PREFILL_AMOUNT_MINOR, prefillAmountMinor)
            if (!prefillCurrency.isNullOrBlank()) putExtra(EXTRA_PREFILL_CURRENCY, prefillCurrency)
            if (!prefillMerchant.isNullOrBlank()) putExtra(EXTRA_PREFILL_MERCHANT, prefillMerchant)
            if (!prefillNote.isNullOrBlank()) putExtra(EXTRA_PREFILL_NOTE, prefillNote)
            putExtra(EXTRA_PREFILL_SOURCE_TAG, prefillSourceTag)
            putExtra(EXTRA_START_VOICE, startVoice)
        }
    }
}

/**
 * Plain amounts get the usual per-currency sanitising; anything with an operator is kept as a calculator
 * expression ("250+30") and evaluated by [CalculatorEngine] when saved, exactly like the in-app sheet.
 */
internal fun sanitizeOverlayAmount(raw: String, currency: String): String =
    if (raw.any { it in "+-*/×÷" }) {
        raw.filter { it.isDigit() || it in ".+-*/×÷ " }.take(40)
    } else {
        MoneyFormatter.sanitizeDecimalInput(raw, currency, allowNegative = false)
    }

/**
 * Runs a widget-overlay save on a scope that outlives the activity (so it completes after finish()),
 * but never lets a failure crash the process or leave the Save button dead.
 */
internal object CoroutineScopeSaveHelper {
    fun launchSave(
        appContext: Context,
        saveInFlight: AtomicBoolean,
        work: suspend () -> String,
        onComplete: () -> Unit,
        onFailure: () -> Unit,
    ) {
        kotlinx.coroutines.MainScope().launch {
            val toastMessage = try {
                withContext(Dispatchers.IO) {
                    val message = work()
                    runCatching { SyncWorker.enqueueWhenOnline(appContext) }
                    message
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                saveInFlight.set(false)
                Toast.makeText(appContext, tr("Couldn't save. Please try again."), Toast.LENGTH_SHORT).show()
                onFailure()
                return@launch
            }
            Toast.makeText(appContext, toastMessage, Toast.LENGTH_SHORT).show()
            onComplete()
            // The transaction is committed; a widget refresh problem must not look like a failed save.
            withContext(Dispatchers.IO) { runCatching { LedgerWidgetCoordinator.refreshAllWidgetsNow(appContext) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickTransactionOverlayCard(
    palette: LedgerPalette,
    initialType: String,
    baseCurrency: String,
    entryCurrency: String,
    prefillMinor: Long,
    prefillMerchant: String,
    prefillNote: String,
    startVoiceOnOpen: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        txType: String,
        account: AccountEntity,
        category: CategoryEntity?,
        amountExpr: String,
        amountMinor: Long,
        note: String,
        onFailed: () -> Unit,
    ) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var isLoadingData by remember { mutableStateOf(true) }
    var accounts by remember { mutableStateOf<List<AccountEntity>>(emptyList()) }
    var allCategories by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
    var allTransactions by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }

    var txType by remember { mutableStateOf(initialType) }
    var amountInput by remember {
        mutableStateOf(
            if (prefillMinor > 0L) MoneyFormatter.formatEditableDecimal(prefillMinor, entryCurrency) else ""
        )
    }
    // Until the user types or speaks an amount, the prefill follows the chosen account's currency.
    var amountTouched by remember { mutableStateOf(false) }
    var selectedAccountId by remember { mutableStateOf<String?>(null) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var noteInput by remember {
        mutableStateOf(
            listOf(prefillMerchant.trim(), prefillNote.trim()).filter { it.isNotBlank() }.joinToString(" • ")
        )
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var showCategoryTreePicker by remember { mutableStateOf(false) }

    var isListeningVoice by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    val recognizerHolder = remember { arrayOfNulls<SpeechRecognizer>(1) }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val startVoiceCapture: () -> Unit = {
        val sr = recognizerHolder[0]
        val avail = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
        if (sr != null && avail && hasAudioPermission) {
            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            }
            runCatching {
                sr.cancel()
                sr.startListening(speechIntent)
                isListeningVoice = true
                voiceStatus = tr("Listening... Say e.g. \"250 Swiggy dinner\"")
            }.onFailure {
                isListeningVoice = false
                voiceStatus = tr("Voice unavailable right now — enter amount below")
            }
        } else if (!avail) {
            voiceStatus = tr("Voice service unavailable — type amount below")
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        if (granted) startVoiceCapture() else voiceStatus = tr("Mic permission denied — enter amount below")
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val db = LedgerDatabase.getInstance(context.applicationContext)
            SeedData.ensureMinimalSetup(db, defaultCurrency = baseCurrency)
            val loadedAccounts = db.accountDao().getAllActive()
                .filter { it.deletedAtEpochMs == null }
                .sortedWith(
                    compareBy<AccountEntity> { AccountTypeCatalog.isLiability(it.accountType) }
                        .thenBy { it.createdAtEpochMs }
                )
            val loadedCategories = db.categoryDao().getAllActive()
            val loadedTxs = db.transactionDao().getAllActive()
            withContext(Dispatchers.Main) {
                accounts = loadedAccounts
                allCategories = loadedCategories
                allTransactions = loadedTxs
                selectedAccountId = loadedAccounts.firstOrNull {
                    it.currency.equals(entryCurrency, ignoreCase = true)
                }?.id ?: loadedAccounts.firstOrNull()?.id
                isLoadingData = false
            }
        }

        if (runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)) {
            val sr = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListeningVoice = true
                    voiceStatus = tr("Listening... Say amount & note")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { isListeningVoice = false }
                override fun onError(error: Int) {
                    isListeningVoice = false
                    voiceStatus = tr("Didn't catch that — tap Mic to retry")
                }
                override fun onResults(results: Bundle?) {
                    isListeningVoice = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    val (amt, note) = SpokenAmountParser.parse(spoken)
                    if (amt.isNotBlank()) {
                        amountInput = amt
                        amountTouched = true
                    }
                    if (note.isNotBlank()) noteInput = note
                    voiceStatus = if (spoken.isNotBlank()) tr("Heard: \"%s\"", spoken) else null
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) voiceStatus = "\"" + partial + "\""
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            recognizerHolder[0] = sr
            if (startVoiceOnOpen) {
                if (hasAudioPermission) startVoiceCapture() else audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else if (startVoiceOnOpen) {
            voiceStatus = tr("Voice service unavailable — enter amount below")
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recognizerHolder[0]?.destroy() }
            recognizerHolder[0] = null
        }
    }

    LaunchedEffect(isLoadingData) {
        if (!isLoadingData && !startVoiceOnOpen) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val selectedAccount = accounts.firstOrNull { it.id == selectedAccountId } ?: accounts.firstOrNull()
    val effectiveCurrency = selectedAccount?.currency ?: entryCurrency
    val prefillConverted = prefillMinor > 0L && !effectiveCurrency.equals(entryCurrency, ignoreCase = true)
    LaunchedEffect(isLoadingData, effectiveCurrency) {
        if (!isLoadingData && prefillMinor > 0L && !amountTouched) {
            val inAccount = FxConverter.convertMinor(prefillMinor, entryCurrency, effectiveCurrency)
            amountInput = MoneyFormatter.formatEditableDecimal(inAccount, effectiveCurrency)
        }
    }
    val topCategories = remember(allCategories, allTransactions, txType) {
        WidgetMetricsCalculator.rankTopCategories(
            categories = allCategories,
            transactions = allTransactions,
            txType = txType,
            limit = 6,
        )
    }
    val catMap = remember(allCategories) { allCategories.associateBy { it.id } }
    val selectedCategory = selectedCategoryId?.let { catMap[it] }
    val selectedBreadcrumb = remember(selectedCategoryId, catMap) {
        selectedCategoryId?.let { CategoryTree.breadcrumbPath(it, catMap) }.orEmpty()
    }

    val trySave: () -> Unit = {
        if (!saving && selectedAccount != null) {
            val minor = CalculatorEngine.evaluateToMinor(amountInput, effectiveCurrency)
            if (minor == null || minor <= 0L) {
                errorMsg = tr("Enter a valid amount above zero")
            } else {
                saving = true
                errorMsg = null
                scope.launch {
                    onSave(txType, selectedAccount, selectedCategory, amountInput, minor, noteInput) {
                        saving = false
                        errorMsg = tr("Couldn't save. Please try again.")
                    }
                }
            }
        } else if (!isLoadingData && selectedAccount == null) {
            errorMsg = tr("Create an account in LedgerFlow first")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.44f))
            .imePadding()
            .navigationBarsPadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(24.dp),
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("EXPENSE" to tr("Expense"), "INCOME" to tr("Income")).forEach { (key, label) ->
                            val active = txType == key
                            FilterChip(
                                selected = active,
                                onClick = {
                                    txType = key
                                    selectedCategoryId = null
                                },
                                label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = palette.emeraldSoft,
                                    selectedLabelColor = palette.emeraldPrimary,
                                    labelColor = palette.muted,
                                ),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            onClick = {
                                if (!hasAudioPermission) {
                                    audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else if (isListeningVoice) {
                                    runCatching { recognizerHolder[0]?.stopListening() }
                                    isListeningVoice = false
                                } else {
                                    startVoiceCapture()
                                }
                            },
                            shape = CircleShape,
                            color = if (isListeningVoice) palette.emeraldPrimary else palette.tint,
                            border = BorderStroke(1.dp, if (isListeningVoice) palette.emeraldPrimary else palette.border),
                            modifier = Modifier.size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Mic,
                                    contentDescription = tr("Voice Expense"),
                                    tint = if (isListeningVoice) palette.onEmerald else palette.emeraldPrimary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = tr("Cancel"), tint = palette.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                voiceStatus?.let { vMsg ->
                    Text(
                        text = vMsg,
                        fontSize = 11.sp,
                        color = if (isListeningVoice) palette.emeraldPrimary else palette.muted,
                        fontWeight = FontWeight.Medium,
                    )
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { raw ->
                        amountInput = sanitizeOverlayAmount(raw, effectiveCurrency)
                        amountTouched = true
                        errorMsg = null
                    },
                    supportingText = if (prefillConverted && !amountTouched) {
                        { Text(tr("Converted from %s", MoneyFormatter.formatMinor(prefillMinor, entryCurrency))) }
                    } else {
                        null
                    },
                    label = { Text(tr("Amount (%s)", MoneyFormatter.currencySymbol(effectiveCurrency))) },
                    placeholder = { Text("0.00") },
                    singleLine = true,
                    textStyle = TabularStyle.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.ink,
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { trySave() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    shape = RoundedCornerShape(14.dp),
                )

                if (accounts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(tr("ACCOUNT"), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, color = palette.muted)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            accounts.forEach { acc ->
                                val selected = acc.id == selectedAccount?.id
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedAccountId = acc.id },
                                    label = { Text(acc.name, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = palette.emeraldSoft,
                                        selectedLabelColor = palette.emeraldPrimary,
                                        labelColor = palette.ink,
                                    ),
                                )
                            }
                        }
                    }
                }

                if (allCategories.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tr("CATEGORY (OPTIONAL)"), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, color = palette.muted)
                            Surface(
                                onClick = { showCategoryTreePicker = true },
                                shape = RoundedCornerShape(999.dp),
                                color = palette.tint,
                                border = BorderStroke(1.dp, palette.border),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = palette.emeraldPrimary, modifier = Modifier.size(12.dp))
                                    Text(tr("Browse Tree"), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.emeraldPrimary)
                                }
                            }
                        }
                        if (selectedBreadcrumb.isNotBlank() && selectedBreadcrumb.contains("›")) {
                            Text(
                                text = tr("Selected: %s", selectedBreadcrumb),
                                fontSize = 11.sp,
                                color = palette.emeraldPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val activeSameKind = remember(allCategories, txType) {
                            allCategories.filter { it.kind == txType && it.deletedAtEpochMs == null }
                        }
                        val duplicateNames = remember(activeSameKind) {
                            activeSameKind.groupingBy { it.name.trim().lowercase() }.eachCount()
                        }
                        fun chipLabel(cat: CategoryEntity): String {
                            val hasDupName = (duplicateNames[cat.name.trim().lowercase()] ?: 0) > 1
                            if (!hasDupName) return cat.name
                            val parentName = cat.parentCategoryId?.let { catMap[it]?.name }?.takeIf { it.isNotBlank() }
                            return if (parentName != null) "${cat.name} ($parentName)" else cat.name
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            topCategories.forEach { cat ->
                                val selected = cat.id == selectedCategoryId
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedCategoryId = if (selected) null else cat.id },
                                    label = { Text(chipLabel(cat), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = palette.emeraldSoft,
                                        selectedLabelColor = palette.emeraldPrimary,
                                        labelColor = palette.ink,
                                    ),
                                )
                            }
                            if (selectedCategory != null && topCategories.none { it.id == selectedCategory.id }) {
                                FilterChip(
                                    selected = true,
                                    onClick = { selectedCategoryId = null },
                                    label = { Text(chipLabel(selectedCategory), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = palette.emeraldSoft,
                                        selectedLabelColor = palette.emeraldPrimary,
                                    ),
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text(tr("Merchant or Note (optional)"), fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { trySave() }),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )

                errorMsg?.let { msg ->
                    Text(text = msg, fontSize = 12.sp, color = palette.roseOutflow)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text(tr("Cancel"), color = palette.muted) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = trySave,
                        enabled = !saving && !isLoadingData,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.emeraldPrimary),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(text = if (saving) tr("Saving...") else tr("Save"), fontWeight = FontWeight.SemiBold, color = palette.onEmerald)
                    }
                }
            }
        }
    }

    if (showCategoryTreePicker) {
        HierarchicalCategoryPickerSheet(
            title = tr("Select Category"),
            categories = allCategories,
            kindFilter = txType,
            selectedIds = listOfNotNull(selectedCategoryId).toSet(),
            multiSelect = false,
            nullOptionLabel = tr("Automatic (rules or General)"),
            nullSelected = selectedCategoryId == null,
            onSelectNull = { selectedCategoryId = null },
            onSelectSingle = { selectedCategoryId = it.id },
            onDismiss = { showCategoryTreePicker = false },
        )
    }
}
