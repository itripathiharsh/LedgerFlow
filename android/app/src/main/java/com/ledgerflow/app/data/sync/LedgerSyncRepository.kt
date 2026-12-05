package com.ledgerflow.app.data.sync

import android.content.Context
import androidx.room.withTransaction
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.backup.AutoBackup
import com.ledgerflow.app.backup.BackupSnapshot
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.ShoppingItemEntity
import com.ledgerflow.app.data.local.ShoppingListEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.remote.IsoTime
import com.ledgerflow.app.data.remote.SupabaseAccountDto
import com.ledgerflow.app.data.remote.SupabaseBudgetDto
import com.ledgerflow.app.data.remote.SupabaseCategoryDto
import com.ledgerflow.app.data.remote.SupabaseHoldingDto
import com.ledgerflow.app.data.remote.SupabaseMagicRuleDto
import com.ledgerflow.app.data.remote.SupabasePlannedDto
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.remote.SupabaseTransactionDto
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.ImportParser
import com.ledgerflow.app.domain.MagicRuleEngine
import com.ledgerflow.app.domain.CsvSafety
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.NameMatch
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.domain.ParsedImportResult
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.util.NetworkMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

sealed class SyncOutcome {
    data class Success(val pushedCount: Int, val pulledCount: Int) : SyncOutcome()
    data class LocalOnly(val reason: String, val pendingCount: Int) : SyncOutcome()
    data class Error(val message: String) : SyncOutcome()

    /** Signing in to another account would replace this device's data; the user has to agree first. */
    data object AccountSwitchRequired : SyncOutcome()
}

data class DataImportOutcome(
    val importedTransactions: Int,
    val importedAccounts: Int = 0,
    val importedOtherItems: Int = 0,
    val formatLabel: String = "CSV",
    val message: String,
    /** Nothing was changed: restoring would replace data, and the user has not agreed yet. */
    val needsReplaceConfirmation: Boolean = false,
    /** The records a file import added, so the import can be undone. */
    val importedIds: List<String> = emptyList(),
    /** Accounts that import had to create. */
    val createdAccountIds: List<String> = emptyList(),
)

/** What a transaction file would do, shown before anything is written. */
data class ImportPreview(
    val formatLabel: String,
    val rows: Int,
    val incomeCount: Int,
    val expenseCount: Int,
    val transferCount: Int,
    val incomeByCurrency: Map<String, Long>,
    val expenseByCurrency: Map<String, Long>,
    /** The account rows without an account of their own are added to. */
    val accountId: String,
    val accountName: String,
    /** Accounts the file names that do not exist here and would be created. */
    val newAccounts: List<String>,
    /** No type column and no negative amount: every row reads as income, which is wrong for a spending list. */
    val everyRowReadAsIncome: Boolean,
    val undated: Int,
    val unreadableDates: Int,
    val error: String? = null,
)

/** Settings that travel with a backup. Secrets, the app lock and the backup folder never do. */
@Serializable
data class VaultSettingsBackup(
    val themeMode: String = "SYSTEM",
    val appLanguage: String = "",
    val nudgeDues: Boolean = true,
    val nudgeBudgets: Boolean = true,
    val nudgeCaptured: Boolean = true,
    val nudgeWeekly: Boolean = true,
    val nudgeIdle: Boolean = true,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 8,
    val nudgeVoice: String = "",
    val myUpiId: String = "",
    val hideBalances: Boolean = false,
)

@Serializable
data class VaultDebtDto(
    val id: String,
    val personName: String,
    val direction: String,
    val totalAmountMinor: Long,
    val remainingAmountMinor: Long,
    val currency: String,
    val accountId: String? = null,
    val dueAtEpochMs: Long? = null,
    val note: String = "",
    val status: String = "ACTIVE",
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val unlinkedPaidMinor: Long? = null,
    val upiId: String = "",
)

@Serializable
data class VaultReminderDto(
    val id: String,
    val title: String,
    val kind: String = ReminderEntity.KIND_OTHER,
    val dueAtEpochMs: Long,
    val repeat: String = ReminderEntity.REPEAT_NONE,
    val anchorDay: Int = 0,
    val amountMinor: Long = 0L,
    val currency: String,
    val accountId: String? = null,
    val note: String = "",
    val remindDaysBefore: Int = 3,
    val completedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class VaultSavingsGoalDto(
    val id: String,
    val name: String,
    val targetAmountMinor: Long,
    val savedAmountMinor: Long = 0L,
    val currency: String,
    val targetDateEpochMs: Long? = null,
    val iconKey: String = "savings",
    val colorHex: String = "#059669",
    val linkedAccountId: String? = null,
    val status: String = "ACTIVE",
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val unlinkedSavedMinor: Long? = null,
)

@Serializable
data class VaultShoppingListDto(
    val id: String,
    val title: String,
    val defaultCategoryId: String? = null,
    val lastConvertedTxId: String? = null,
    val lastConvertedSignature: String = "",
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
)

@Serializable
data class VaultShoppingItemDto(
    val id: String,
    val listId: String,
    val name: String,
    val quantityLabel: String = "",
    val quantityValue: Double? = null,
    val quantityUnit: String = "",
    val estimatedPriceMinor: Long = 0L,
    val checked: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
)

@Serializable
data class VaultCategoryHierarchyDto(
    val id: String,
    val parentCategoryId: String? = null,
    val description: String = "",
)

/** Transaction fields that never leave the device through cloud sync but belong in a local backup. */
@Serializable
data class VaultTransactionDetailDto(
    val id: String,
    val reviewStatus: String = TransactionEntity.STATUS_CONFIRMED,
    val paymentAppName: String = "",
    val paymentAppPackage: String = "",
    val referenceId: String = "",
    val accountHint: String = "",
    val notificationKey: String = "",
    val notificationFingerprint: String = "",
    val originalParsedAmountMinor: Long? = null,
    val isRefundOrReversal: Boolean = false,
)

@Serializable
data class LedgerVaultBackup(
    val exportedAt: String,
    val baseCurrency: String,
    val accounts: List<SupabaseAccountDto>,
    val categories: List<SupabaseCategoryDto>,
    val transactions: List<SupabaseTransactionDto>,
    val budgets: List<SupabaseBudgetDto>,
    val plannedPayments: List<SupabasePlannedDto>,
    val holdings: List<SupabaseHoldingDto>,
    val magicRules: List<SupabaseMagicRuleDto>,
    val debts: List<VaultDebtDto> = emptyList(),
    val savingsGoals: List<VaultSavingsGoalDto> = emptyList(),
    val shoppingLists: List<VaultShoppingListDto> = emptyList(),
    val shoppingItems: List<VaultShoppingItemDto> = emptyList(),
    val categoryHierarchy: List<VaultCategoryHierarchyDto> = emptyList(),
    val transactionDetails: List<VaultTransactionDetailDto> = emptyList(),
    val reminders: List<VaultReminderDto> = emptyList(),
    val userName: String = "",
    /** Null in backups made before settings were included. */
    val settings: VaultSettingsBackup? = null,
)

class LedgerSyncRepository(
    private val context: Context,
    private val db: LedgerDatabase,
    private val vault: VaultStore,
    private val remote: SupabaseSyncClient = SupabaseSyncClient(),
) {
    private val syncMutex = Mutex()

    /**
     * Runs [block] while no sync is in flight and none can start, so a wipe or restore cannot overlap a
     * background pull or push. Do not call [syncNow] from inside [block] (the lock is not reentrant).
     */
    suspend fun <T> withSyncPaused(block: suspend () -> T): T = syncMutex.withLock { block() }

    private val exportJson = Json { prettyPrint = true; encodeDefaults = true }
    private val importJson = Json { ignoreUnknownKeys = true; isLenient = true }

    private companion object {
        /** Re-read a little before the last marker, to catch rows committed out of order. */
        const val CURSOR_OVERLAP_MS = 5 * 60_000L
        const val PUSH_BATCH = 500
        /** Most requests spent on one table's rows while hunting for the ones the cloud refuses. */
        const val MAX_ISOLATION_REQUESTS = 64
        /** ECB publishes once a day; asking more often than this only costs requests. */
        const val FX_REFRESH_INTERVAL_MS = 3 * 60 * 60_000L
        const val FX_RETRY_INTERVAL_MS = 15 * 60_000L
        const val FX_STALE_AFTER_MS = 3 * 24 * 60 * 60_000L
        const val DEVICE_BACKUP_DIR = "backups"
        const val MAX_DEVICE_BACKUPS = 5
        const val MAX_ACCOUNTS_FROM_IMPORT = 25
    }

    suspend fun countPendingChanges(): Int =
        db.accountDao().getDirty().size +
            db.categoryDao().getDirty().size +
            db.transactionDao().getDirty().count {
                it.reviewStatus != TransactionEntity.STATUS_PENDING_REVIEW && it.accountId.isNotBlank()
            } +
            db.budgetDao().getDirty().size +
            db.plannedPaymentDao().getDirty().size +
            db.holdingDao().getDirty().size +
            db.magicRuleDao().getDirty().size

    fun restoreCachedFxRates() {
        val state = vault.read()
        val raw = state.cachedFxRatesJson ?: return
        val map = runCatching {
            remote.json.decodeFromString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.serializer<String>(),
                    kotlinx.serialization.serializer<Double>(),
                ),
                raw,
            )
        }.getOrNull() ?: return
        val label = state.cachedFxDate?.takeIf { it.isNotBlank() }?.let { "ECB ($it)" } ?: "Cached ECB"
        FxConverter.updateRatesFromUsdBase(map, sourceLabel = label)
    }

    /** Where the rates in use came from and how old they are, for whatever screen wants to say so. */
    data class FxStatus(
        /** Label shown next to converted amounts, e.g. `ECB (2026-12-04)` or `Offline baseline`. */
        val source: String,
        /** Day the rates are for, when known. */
        val rateDate: String?,
        /** When this phone last fetched live rates; 0 when it never has (built-in baseline in use). */
        val fetchedAtEpochMs: Long,
        /** Live rates fetched within the last few days. False means the built-in or an old cached table. */
        val isFresh: Boolean,
    )

    fun fxStatus(nowMs: Long = System.currentTimeMillis()): FxStatus {
        val state = vault.read()
        val fetched = state.cachedFxFetchedEpochMs
        val hasCache = !state.cachedFxRatesJson.isNullOrBlank()
        return FxStatus(
            source = FxConverter.lastRatesSource,
            rateDate = state.cachedFxDate?.takeIf { it.isNotBlank() && hasCache },
            fetchedAtEpochMs = if (hasCache) fetched else 0L,
            isFresh = hasCache && fetched > 0L && nowMs - fetched <= FX_STALE_AFTER_MS,
        )
    }

    /**
     * Fetches live rates when the last good fetch is old. Rates the backend made up offline are refused
     * by the client, and a failed fetch never touches what is cached, so good rates are never replaced.
     * Called on every sync, so it is throttled instead of costing two HTTP calls per edit.
     */
    suspend fun refreshFxRatesIfOnline(force: Boolean = false): Boolean {
        restoreCachedFxRates()
        if (!NetworkMonitor.isOnline(context)) return false
        val nowMs = System.currentTimeMillis()
        if (!force) {
            val known = vault.read()
            if (known.cachedFxFetchedEpochMs > 0L && nowMs - known.cachedFxFetchedEpochMs in 0 until FX_REFRESH_INTERVAL_MS) return false
            if (nowMs - known.lastFxAttemptEpochMs in 0 until FX_RETRY_INTERVAL_MS) return false
        }
        vault.update { it.copy(lastFxAttemptEpochMs = nowMs) }
        val fx = remote.fetchLiveFxRatesOrNull("USD") ?: return false
        if (fx.rates.isEmpty() || fx.isOfflineFallback) return false
        val label = fx.rateDate.takeIf { it.isNotBlank() }?.let { "ECB ($it)" } ?: "Live ECB"
        FxConverter.updateRatesFromUsdBase(fx.rates, sourceLabel = label)
        val serialized = runCatching {
            remote.json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.serializer<String>(),
                    kotlinx.serialization.serializer<Double>(),
                ),
                fx.rates,
            )
        }.getOrNull()
        if (!serialized.isNullOrBlank()) {
            vault.update {
                it.copy(
                    cachedFxRatesJson = serialized,
                    cachedFxDate = fx.rateDate.ifBlank { it.cachedFxDate },
                    cachedFxFetchedEpochMs = nowMs,
                    cachedFxSource = fx.source,
                )
            }
        }
        return true
    }

    suspend fun syncNow(confirmAccountSwitch: Boolean = false): SyncOutcome = syncMutex.withLock {
        val pending = countPendingChanges()
        if (!NetworkMonitor.isOnline(context)) {
            return SyncOutcome.LocalOnly(tr("Offline — changes saved on this device"), pending)
        }

        // Refresh public ECB FX rates quietly in background if available.
        refreshFxRatesIfOnline()

        var state = vault.read()
        var token = state.accessToken
        val userId = state.userId
        if (token.isNullOrBlank() || userId.isNullOrBlank()) {
            return SyncOutcome.LocalOnly(tr("Not signed in — changes stay on this device"), pending)
        }

        try {
            // One device holds one account's data. Replacing it destroys anything that was never
            // uploaded, so it only happens with the user's agreement and after saving a copy.
            if (!state.lastCloudUserId.isNullOrBlank() && state.lastCloudUserId != userId) {
                if (db.hasUserData()) {
                    if (!confirmAccountSwitch) return SyncOutcome.AccountSwitchRequired
                    saveDeviceBackup("before-account-switch")
                }
                withContext(Dispatchers.IO) { db.clearAllTables() }
                SeedData.ensureMinimalSetup(db, defaultCurrency = state.baseCurrency)
                state = vault.update {
                    it.copy(
                        lastCloudUserId = userId,
                        lastSyncWatermarkIso = null,
                        lastServerCursorIso = null,
                        lastSyncEpochMs = 0L,
                        cloudDetailColumnsMissing = false,
                    )
                }
            }

            // Record whose books this device now holds before anything can fail: if this first sync does
            // not finish and someone else then signs in, that must still count as an account switch.
            if (state.lastCloudUserId.isNullOrBlank()) {
                state = vault.update { it.copy(lastCloudUserId = userId) }
            }

            val ids = CloudIdMapper(userId)
            val watermark = state.lastSyncWatermarkIso
            // Until a first pull has returned data, an untouched starter row gives way to the cloud copy.
            val firstSync = watermark.isNullOrBlank()
            val since = state.lastServerCursorIso?.let { IsoTime.format(IsoTime.parseOr(it, 0L) - CURSOR_OVERLAP_MS) }

            // Pull before push: anything newer in the cloud replaces the local copy first, so a stale
            // device cannot overwrite it, and balances are re-derived from the merged history.
            var pull = pullAll(since, token, ids, replaceUntouchedStarters = firstSync)
            if (pull.statusCode == 401) {
                token = when (val refreshed = refreshAccessToken(state.refreshToken)) {
                    is TokenRefresh.Fresh -> refreshed.token
                    is TokenRefresh.Failed -> return refreshed.outcome
                }
                pull = pullAll(since, token, ids, replaceUntouchedStarters = firstSync)
            }
            if (pull.statusCode !in 200..299) {
                return SyncOutcome.Error(tr("Cloud pull failed (HTTP %s)", pull.statusCode))
            }

            val columnsWereMissing = vault.read().cloudDetailColumnsMissing
            var push = pushAllDirty(userId, token, ids)
            if (push.code == 401) {
                token = when (val refreshed = refreshAccessToken(vault.read().refreshToken)) {
                    is TokenRefresh.Fresh -> refreshed.token
                    is TokenRefresh.Failed -> return refreshed.outcome
                }
                push = pushAllDirty(userId, token, ids)
            }
            if (push.code !in 200..299) {
                return SyncOutcome.Error(tr("Cloud push failed (HTTP %s)", push.code))
            }

            // The cloud schema has gained columns since an earlier upload had to leave them out.
            if (columnsWereMissing && push.sentAllColumns && !push.droppedColumns) {
                markRowsWithDetailDirty()
                vault.update { it.copy(cloudDetailColumnsMissing = false) }
                val backfill = pushAllDirty(userId, token, ids)
                if (backfill.code !in 200..299) {
                    vault.update { it.copy(cloudDetailColumnsMissing = true) }
                    return SyncOutcome.Error(tr("Cloud push failed (HTTP %s)", backfill.code))
                }
            }

            val nowMs = System.currentTimeMillis()
            fun laterOf(previous: String?, candidate: Long?): String? = candidate
                ?.let { IsoTime.format(maxOf(previous?.let { p -> IsoTime.parseOr(p, 0L) } ?: 0L, it)) }
                ?: previous

            val issue = syncIssueOf(push)
            vault.update {
                it.copy(
                    lastCloudUserId = userId,
                    lastSyncEpochMs = nowMs,
                    lastSyncWatermarkIso = laterOf(watermark, pull.maxUpdatedAtMs),
                    lastServerCursorIso = if (pull.tracksServerChanges && push.ignored == 0) {
                        laterOf(it.lastServerCursorIso, pull.maxServerCursorMs)
                    } else {
                        // Without a server marker, or after the server ignored edits as stale, read it all
                        // again next time so the newer cloud copy replaces what this phone still holds.
                        null
                    },
                    lastSyncIssue = issue,
                )
            }
            if (push.rejected > 0) {
                // The rest synced; the refused rows stay queued here, so say so and let the worker retry.
                return SyncOutcome.Error(issue ?: tr("Some changes could not be uploaded"))
            }
            SyncOutcome.Success(pushedCount = push.accepted, pulledCount = pull.pulledCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A timeout or a half-read page says nothing was lost; it has to be tried again, not shrugged off.
            SyncOutcome.Error(tr("Cloud sync didn't finish (%s). Changes are saved on this device and will be retried.", syncFailureReason(e)))
        }
    }

    private fun syncFailureReason(e: Exception): String = when (e) {
        is java.io.IOException -> tr("network problem")
        is kotlinx.serialization.SerializationException -> tr("unexpected reply from the cloud")
        else -> tr("unexpected error")
    }

    private fun syncIssueOf(push: PushReport): String? {
        val parts = buildList {
            if (push.rejected > 0) {
                add(tr("%s change(s) in %s were refused by the cloud (HTTP %s); they stay on this device", push.rejected, push.rejectedTables.joinToString(), push.rejectedCode))
            }
            if (push.ignored > 0) {
                add(tr("%s edit(s) were ignored because the cloud already holds a newer version", push.ignored))
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private sealed interface TokenRefresh {
        data class Fresh(val token: String) : TokenRefresh
        data class Failed(val outcome: SyncOutcome) : TokenRefresh
    }

    /** Ends the session on the server (global sign-out). Best effort; the local tokens are already gone. */
    suspend fun endServerSession(accessToken: String): Boolean = remote.signOut(accessToken)

    /** Deletes the signed-in cloud account and all its rows. The local database is left alone. */
    suspend fun deleteCloudAccount(): Boolean = syncMutex.withLock {
        val state = vault.read()
        var token = state.accessToken
        if (token.isNullOrBlank() || state.userId.isNullOrBlank()) return false
        var ok = remote.deleteMyAccount(token)
        if (!ok) {
            // The access token may simply have expired.
            val refreshed = refreshAccessToken(state.refreshToken)
            if (refreshed is TokenRefresh.Fresh) {
                token = refreshed.token
                ok = remote.deleteMyAccount(token)
            }
        }
        ok
    }

    private suspend fun refreshAccessToken(refreshToken: String?): TokenRefresh {
        if (refreshToken.isNullOrBlank()) return TokenRefresh.Failed(SyncOutcome.Error(tr("Session expired; sign in again")))
        val refreshed = remote.refreshSession(refreshToken)
        if (!refreshed.success || refreshed.accessToken.isNullOrBlank()) {
            // A dropped connection says nothing about the session; only the server's answer does.
            return TokenRefresh.Failed(
                if (refreshed.networkError || refreshed.rateLimited) {
                    SyncOutcome.Error(tr("Couldn't refresh your session right now; will retry."))
                } else {
                    SyncOutcome.Error(tr("Session expired; sign in again"))
                },
            )
        }
        vault.update {
            it.copy(
                accessToken = refreshed.accessToken,
                refreshToken = refreshed.refreshToken ?: it.refreshToken,
            )
        }
        return TokenRefresh.Fresh(refreshed.accessToken)
    }

    /** Writes a full backup into app storage before something destructive; keeps the newest few. */
    suspend fun saveDeviceBackup(label: String): File {
        val directory = File(context.filesDir, DEVICE_BACKUP_DIR).apply { mkdirs() }
        val passphrase = vault.read().autoBackupPassphrase
        val json = exportVaultJson()
        // With a backup password set, these copies are protected by it too, like the ones in the folder.
        val file = if (passphrase.isNotEmpty()) {
            File(directory, "$label-${System.currentTimeMillis()}.lfb").also {
                it.writeBytes(com.ledgerflow.app.backup.BackupCrypto.encrypt(json.toByteArray(Charsets.UTF_8), passphrase))
            }
        } else {
            File(directory, "$label-${System.currentTimeMillis()}.json").also { it.writeText(json, Charsets.UTF_8) }
        }
        directory.listFiles().orEmpty()
            .sortedByDescending { it.lastModified() }
            .drop(MAX_DEVICE_BACKUPS)
            .forEach { it.delete() }
        return file
    }

    /** Removes every copy kept in app storage, for example after "Delete everything". */
    fun deleteDeviceBackups() {
        File(context.filesDir, DEVICE_BACKUP_DIR).deleteRecursively()
    }

    fun latestDeviceBackup(): File? =
        File(context.filesDir, DEVICE_BACKUP_DIR).listFiles().orEmpty().maxByOrNull { it.lastModified() }

    private data class PullResult(
        val statusCode: Int,
        val pulledCount: Int = 0,
        val maxUpdatedAtMs: Long? = null,
        val maxServerCursorMs: Long? = null,
        val tracksServerChanges: Boolean = false,
    )

    /** One way of writing a table, from the newest cloud schema down to the original one. */
    private class SchemaLevel(val detailVersion: Int, val omitKeys: Set<String>)

    private class PushReport {
        var code = 200
        var sentAllColumns = false
        var droppedColumns = false

        /** Rows the cloud stored. */
        var accepted = 0

        /** Rows the cloud answered 2xx for but did not store, because it already held a newer edit. */
        var ignored = 0

        /** Rows the cloud refused outright (constraint, ownership); they stay queued on this phone. */
        var rejected = 0
        var rejectedCode = 0
        val rejectedTables = linkedSetOf<String>()
    }

    /** A refusal about the data itself, as opposed to the session (401) or a server that is struggling. */
    private fun isDataRefusal(code: Int) = code in setOf(400, 403, 404, 409, 413, 422)

    private fun schemaLevels(table: String): List<SchemaLevel> {
        val serverOnly = setOf("server_updated_at")
        val versioned = serverOnly + "client_updated_at" + VERSIONED_KEYS[table].orEmpty()
        val core = versioned + DETAIL_KEYS[table].orEmpty()
        return listOf(SchemaLevel(2, serverOnly), SchemaLevel(1, versioned), SchemaLevel(0, core))
            .distinctBy { it.omitKeys }
    }

    private suspend fun <E, D> pushDirtyTable(
        report: PushReport,
        table: String,
        dirty: List<E>,
        serializer: kotlinx.serialization.KSerializer<D>,
        token: String,
        ids: CloudIdMapper,
        idOf: (E) -> String,
        updatedAtOf: (E) -> Long,
        toDto: (E, Int) -> D,
        markSynced: suspend (String, Long) -> Unit,
    ) {
        val levels = schemaLevels(table)
        // The level that worked for one batch works for the next; do not climb down again per batch.
        var index = 0
        var requests = 0

        suspend fun send(rows: List<E>): SupabaseSyncClient.UpsertResult {
            var result: SupabaseSyncClient.UpsertResult
            while (true) {
                val level = levels[index]
                requests++
                result = remote.upsertTable(table, rows.map { toDto(it, level.detailVersion) }, serializer, token, level.omitKeys)
                if (result.missingColumn && index < levels.lastIndex) index++ else break
            }
            return result
        }

        // Returns false when the whole table has to stop (session, server trouble, or schema problem).
        suspend fun deliver(rows: List<E>): Boolean {
            val result = send(rows)
            if (result.code in 200..299) {
                if (index == 0) {
                    report.sentAllColumns = true
                } else {
                    report.droppedColumns = true
                    vault.update { it.copy(cloudDetailColumnsMissing = true) }
                }
                val stored = result.storedIds
                for (row in rows) {
                    val id = idOf(row)
                    // Only the version that was sent is marked as sent; an edit made meanwhile stays queued.
                    markSynced(id, updatedAtOf(row))
                    if (stored != null && ids.toCloud(id) !in stored) report.ignored++ else report.accepted++
                }
                return true
            }
            // One row the cloud refuses must not hold back the others: halve the batch until it is alone.
            if (isDataRefusal(result.code) && !result.missingColumn && requests < MAX_ISOLATION_REQUESTS) {
                if (rows.size > 1) {
                    val middle = rows.size / 2
                    return deliver(rows.subList(0, middle)) && deliver(rows.subList(middle, rows.size))
                }
                report.rejected++
                report.rejectedCode = result.code
                report.rejectedTables += table
                return true
            }
            if (report.code in 200..299) report.code = result.code
            return false
        }

        for (batch in dirty.chunked(PUSH_BATCH)) {
            if (!deliver(batch)) return
        }
    }

    private suspend fun pushAllDirty(userId: String, token: String, ids: CloudIdMapper): PushReport {
        // Only confirmed, account-assigned transactions may leave device; raw notification metadata stays local.
        val allDirtyTx = db.transactionDao().getDirty()
        val deletedUnreviewed = allDirtyTx.filter {
            it.deletedAtEpochMs != null && it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW
        }
        if (deletedUnreviewed.isNotEmpty()) {
            db.transactionDao().markSynced(deletedUnreviewed.map { it.id })
        }
        val syncableTx = allDirtyTx.filter {
            it.reviewStatus != TransactionEntity.STATUS_PENDING_REVIEW && it.accountId.isNotBlank()
        }
        db.ensureOpeningBalances()

        val report = PushReport()
        pushDirtyTable(
            report, "accounts", db.accountDao().getDirty(), SupabaseAccountDto.serializer(), token, ids, { it.id }, { it.updatedAtEpochMs },
            { e, v -> e.toRemoteDto(userId).copy(detailVersion = v).withIds(ids::toCloud) }, db.accountDao()::markSyncedAt,
        )
        pushDirtyTable(
            report, "categories", db.categoryDao().getDirty(), SupabaseCategoryDto.serializer(), token, ids, { it.id }, { it.updatedAtEpochMs },
            { e, v -> e.toDto(userId).copy(detailVersion = v).withIds(ids::toCloud) }, db.categoryDao()::markSyncedAt,
        )
        pushDirtyTable(
            report, "transactions", syncableTx, SupabaseTransactionDto.serializer(), token, ids, { it.id }, { it.updatedAtEpochMs },
            { e, v ->
                val dto = if (v == 0) e.toCoreRemoteDto(userId) else e.toRemoteDto(userId)
                dto.copy(detailVersion = v).withIds(ids)
            },
            db.transactionDao()::markSyncedAt,
        )
        pushDirtyTable(
            report, "budgets", db.budgetDao().getDirty(), SupabaseBudgetDto.serializer(), token, ids, { it.id }, { it.updatedAtEpochMs },
            { e, _ -> e.toDto(userId).withIds(ids::toCloud) }, db.budgetDao()::markSyncedAt,
        )
        pushDirtyTable(
            report, "planned_payments", db.plannedPaymentDao().getDirty(), SupabasePlannedDto.serializer(), token, ids, { it.id }, { it.updatedAtEpochMs },
            { e, _ -> e.toDto(userId).withIds(ids::toCloud) }, db.plannedPaymentDao()::markSyncedAt,
        )
        pushDirtyTable(
            report, "holdings", db.holdingDao().getDirty(), SupabaseHoldingDto.serializer(), token, ids, { it.id }, { it.updatedAtEpochMs },
            { e, _ -> e.toDto(userId).withIds(ids::toCloud) }, db.holdingDao()::markSyncedAt,
        )
        pushDirtyTable(
            report, "magic_rules", db.magicRuleDao().getDirty(), SupabaseMagicRuleDto.serializer(), token, ids, { it.id }, { it.updatedAtEpochMs },
            { e, _ -> e.toDto(userId).withIds(ids::toCloud) }, db.magicRuleDao()::markSyncedAt,
        )
        return report
    }

    /** What payments still awaiting review have moved on each account. They never leave this phone. */
    private suspend fun pendingAmountsByAccount(): Map<String, Long> {
        val totals = HashMap<String, Long>()
        db.transactionDao().getAllActive()
            .filter { it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW }
            .forEach { tx ->
                tx.appliedMinor?.let { totals.merge(tx.accountId, it, Long::plus) }
                val destination = tx.transferAccountId
                val received = tx.appliedTransferMinor
                if (destination != null && received != null) totals.merge(destination, received, Long::plus)
            }
        return totals
    }

    private suspend fun accountIdsWithTransactions(): Set<String> =
        db.transactionDao().getAllActive()
            .flatMap { listOfNotNull(it.accountId, it.transferAccountId) }
            .toSet()

    /**
     * Queues the rows that hold something in a newer column. Rows without any are left alone, so a
     * device that only ever saw the coarse cloud copy cannot overwrite fuller data from another one.
     */
    private suspend fun markRowsWithDetailDirty() {
        db.withTransaction {
            val accounts = db.accountDao().getAllIncludingDeleted()
            db.accountDao().upsertAll(accounts.map { it.copy(pendingSync = true) })
            val categories = db.categoryDao().getAllIncludingDeleted().filter {
                it.parentCategoryId != null || it.description.isNotBlank() || it.spendingPriority.isNotBlank()
            }
            db.categoryDao().upsertAll(categories.map { it.copy(pendingSync = true) })
            val transactions = db.transactionDao().getAllActive().filter {
                it.reviewStatus != TransactionEntity.STATUS_PENDING_REVIEW &&
                    (it.spendingPurpose.isNotBlank() || it.categoryIdsCsv.isNotBlank() ||
                        it.linkType.isNotBlank() || it.convertedMinor != null)
            }
            transactions.map { it.id }.chunked(400).forEach { db.transactionDao().markDirty(it) }
            val planned = db.plannedPaymentDao().getAllActive().filter { it.anchorDay > 0 }
            db.plannedPaymentDao().upsertAll(planned.map { it.copy(pendingSync = true) })
        }
    }

    private suspend fun pullAll(
        since: String?,
        token: String,
        ids: CloudIdMapper,
        replaceUntouchedStarters: Boolean,
    ): PullResult {
        val now = System.currentTimeMillis()
        val acc = remote.pullTable("accounts", since, SupabaseAccountDto.serializer(), token)
        if (acc.code !in 200..299) return PullResult(acc.code)
        val cat = remote.pullTable("categories", since, SupabaseCategoryDto.serializer(), token)
        if (cat.code !in 200..299) return PullResult(cat.code)
        val txs = remote.pullTable("transactions", since, SupabaseTransactionDto.serializer(), token)
        if (txs.code !in 200..299) return PullResult(txs.code)
        val bdg = remote.pullTable("budgets", since, SupabaseBudgetDto.serializer(), token)
        if (bdg.code !in 200..299) return PullResult(bdg.code)
        val pln = remote.pullTable("planned_payments", since, SupabasePlannedDto.serializer(), token)
        if (pln.code !in 200..299) return PullResult(pln.code)
        val hld = remote.pullTable("holdings", since, SupabaseHoldingDto.serializer(), token)
        if (hld.code !in 200..299) return PullResult(hld.code)
        val rle = remote.pullTable("magic_rules", since, SupabaseMagicRuleDto.serializer(), token)
        if (rle.code !in 200..299) return PullResult(rle.code)

        var total = 0
        var maxUpdatedAtMs: Long? = null
        var maxServerMs: Long? = null
        fun note(updatedAt: String, serverUpdatedAt: String?) {
            maxUpdatedAtMs = maxOf(maxUpdatedAtMs ?: 0L, IsoTime.parseOr(updatedAt, 0L))
            serverUpdatedAt?.let { maxServerMs = maxOf(maxServerMs ?: 0L, IsoTime.parseOr(it, 0L)) }
        }
        // When the user last edited a row. updated_at is only a stand-in on schemas without the column.
        fun editedAt(clientUpdatedAt: String?, updatedAt: String) = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now)

        db.withTransaction {
            // Both are read before any pulled row lands, so they reflect only what was done on this device.
            db.ensureOpeningBalances()
            db.ensureLinkedBases()
            val openingAmounts = db.debtOpeningAmounts()
            val usedAccountIds = if (replaceUntouchedStarters) accountIdsWithTransactions() else emptySet()
            val accountsWithoutOpening = mutableSetOf<String>()
            val awaitingReview = pendingAmountsByAccount()

            acc.rows.forEach { note(it.updatedAt, it.serverUpdatedAt) }
            total += mergePulledRows(
                remotes = acc.rows.map { it.withIds(ids::toLocal) },
                idOf = { it.id },
                remoteEditedAtOf = { editedAt(it.clientUpdatedAt, it.updatedAt) },
                fetchExistingChunk = { db.accountDao().getByIds(it) },
                localIdOf = { it.id },
                localUpdatedAtOf = { it.updatedAtEpochMs },
                localPendingOf = { it.pendingSync },
                toEntity = { dto, local ->
                    if (dto.openingBalanceMinor == null) accountsWithoutOpening += dto.id
                    val incoming = dto.toEntity(now, local)
                    val mine = local?.openingBalanceMinor
                    val unreviewed = awaitingReview[dto.id] ?: 0L
                    if (mine != null && unreviewed != 0L && incoming.openingBalanceMinor == mine + unreviewed) {
                        // Another phone worked its opening balance out from a total that included the
                        // payments still waiting for review here, which would count them twice.
                        incoming.copy(openingBalanceMinor = mine, updatedAtEpochMs = now, pendingSync = true)
                    } else {
                        incoming
                    }
                },
                upsertAll = { db.accountDao().upsertAll(it) },
                isReplaceable = { replaceUntouchedStarters && SeedData.isUntouchedStarterWallet(it, it.id in usedAccountIds) },
            )
            cat.rows.forEach { note(it.updatedAt, it.serverUpdatedAt) }
            total += mergePulledRows(
                remotes = cat.rows.map { it.withIds(ids::toLocal) },
                idOf = { it.id },
                remoteEditedAtOf = { editedAt(it.clientUpdatedAt, it.updatedAt) },
                fetchExistingChunk = { db.categoryDao().getByIds(it) },
                localIdOf = { it.id },
                localUpdatedAtOf = { it.updatedAtEpochMs },
                localPendingOf = { it.pendingSync },
                toEntity = { dto, local -> dto.toEntity(now, local) },
                upsertAll = { db.categoryDao().upsertAll(it) },
                isReplaceable = { replaceUntouchedStarters && SeedData.isUntouchedStarterCategory(it) },
            )
            txs.rows.forEach { note(it.updatedAt, it.serverUpdatedAt) }
            total += mergePulledRows(
                remotes = txs.rows.map { it.withIds(ids, toLocal = true) },
                idOf = { it.id },
                remoteEditedAtOf = { editedAt(it.clientUpdatedAt, it.updatedAt) },
                fetchExistingChunk = { db.transactionDao().getByIds(it) },
                localIdOf = { it.id },
                localUpdatedAtOf = { it.updatedAtEpochMs },
                localPendingOf = { it.pendingSync },
                toEntity = { dto, local -> dto.toEntity(now, local) },
                upsertAll = { db.transactionDao().upsertAll(it) },
            )
            bdg.rows.forEach { note(it.updatedAt, it.serverUpdatedAt) }
            total += mergePulledRows(
                remotes = bdg.rows.map { it.withIds(ids::toLocal) },
                idOf = { it.id },
                remoteEditedAtOf = { editedAt(it.clientUpdatedAt, it.updatedAt) },
                fetchExistingChunk = { db.budgetDao().getByIds(it) },
                localIdOf = { it.id },
                localUpdatedAtOf = { it.updatedAtEpochMs },
                localPendingOf = { it.pendingSync },
                toEntity = { dto, _ -> dto.toEntity(now) },
                upsertAll = { db.budgetDao().upsertAll(it) },
            )
            pln.rows.forEach { note(it.updatedAt, it.serverUpdatedAt) }
            total += mergePulledRows(
                remotes = pln.rows.map { it.withIds(ids::toLocal) },
                idOf = { it.id },
                remoteEditedAtOf = { editedAt(it.clientUpdatedAt, it.updatedAt) },
                fetchExistingChunk = { db.plannedPaymentDao().getByIds(it) },
                localIdOf = { it.id },
                localUpdatedAtOf = { it.updatedAtEpochMs },
                localPendingOf = { it.pendingSync },
                toEntity = { dto, local -> dto.toEntity(now, local) },
                upsertAll = { db.plannedPaymentDao().upsertAll(it) },
            )
            hld.rows.forEach { note(it.updatedAt, it.serverUpdatedAt) }
            total += mergePulledRows(
                remotes = hld.rows.map { it.withIds(ids::toLocal) },
                idOf = { it.id },
                remoteEditedAtOf = { editedAt(it.clientUpdatedAt, it.updatedAt) },
                fetchExistingChunk = { db.holdingDao().getByIds(it) },
                localIdOf = { it.id },
                localUpdatedAtOf = { it.updatedAtEpochMs },
                localPendingOf = { it.pendingSync },
                toEntity = { dto, _ -> dto.toEntity(now) },
                upsertAll = { db.holdingDao().upsertAll(it) },
            )
            rle.rows.forEach { note(it.updatedAt, it.serverUpdatedAt) }
            total += mergePulledRows(
                remotes = rle.rows.map { it.withIds(ids::toLocal) },
                idOf = { it.id },
                remoteEditedAtOf = { editedAt(it.clientUpdatedAt, it.updatedAt) },
                fetchExistingChunk = { db.magicRuleDao().getByIds(it) },
                localIdOf = { it.id },
                localUpdatedAtOf = { it.updatedAtEpochMs },
                localPendingOf = { it.pendingSync },
                toEntity = { dto, _ -> dto.toEntity(now) },
                upsertAll = { db.magicRuleDao().upsertAll(it) },
            )

            // A cloud row without an opening balance, for an account with no transactions, is defined
            // by its balance alone: derive the opening again from what arrived.
            val busy = accountIdsWithTransactions()
            val rebase = accountsWithoutOpening.filter { it !in busy }
            if (rebase.isNotEmpty()) {
                db.accountDao().upsertAll(db.accountDao().getByIds(rebase.toList()).map { it.copy(openingBalanceMinor = null) })
            }
            db.ensureOpeningBalances()
            db.recomputeBalances()
            db.applyDebtOpeningChanges(openingAmounts, now)
            db.refreshLinkedRecords()
        }
        return PullResult(
            statusCode = 200,
            pulledCount = total,
            maxUpdatedAtMs = maxUpdatedAtMs,
            // A table cut off at the paging limit must not let the cursor skip past its unread rows.
            maxServerCursorMs = if (listOf(acc, cat, txs, bdg, pln, hld, rle).any { it.truncated }) null else maxServerMs,
            tracksServerChanges = listOf(acc, cat, txs, bdg, pln, hld, rle).all { it.tracksServerChanges },
        )
    }

    private fun shouldApplyRemote(
        localPendingSync: Boolean,
        localUpdatedAtMs: Long,
        remoteUpdatedAtMs: Long,
    ): Boolean {
        // A row with nothing waiting to upload is only a copy of an older cloud version, so the cloud's
        // current one replaces it whatever the local edit time says (a phone clock that ran ahead must
        // not make stale data outlive newer edits from other phones). A queued edit wins only if newer.
        if (!localPendingSync) return true
        return remoteUpdatedAtMs > localUpdatedAtMs
    }

    private suspend inline fun <D, E> mergePulledRows(
        remotes: List<D>,
        idOf: (D) -> String,
        remoteEditedAtOf: (D) -> Long,
        fetchExistingChunk: suspend (List<String>) -> List<E>,
        localIdOf: (E) -> String,
        localUpdatedAtOf: (E) -> Long,
        localPendingOf: (E) -> Boolean,
        toEntity: (D, E?) -> E,
        upsertAll: suspend (List<E>) -> Unit,
        isReplaceable: (E) -> Boolean = { false },
    ): Int {
        if (remotes.isEmpty()) return 0
        // Two cloud rows can map to one local row; the one edited last is the one that counts.
        val latest = remotes.groupBy(idOf).values.map { rows -> rows.maxBy(remoteEditedAtOf) }
        val existing = latest.map(idOf).chunked(400)
            .flatMap { fetchExistingChunk(it) }
            .associateBy(localIdOf)
        val winners = latest.mapNotNull { dto ->
            val local = existing[idOf(dto)]
            val wins = local == null || isReplaceable(local) || shouldApplyRemote(
                localPendingSync = localPendingOf(local),
                localUpdatedAtMs = localUpdatedAtOf(local),
                remoteUpdatedAtMs = remoteEditedAtOf(dto),
            )
            if (wins) toEntity(dto, local) else null
        }
        if (winners.isNotEmpty()) upsertAll(winners)
        return winners.size
    }

    suspend fun importCsvOffline(csvText: String, targetAccountId: String, defaultCurrency: String = "USD"): Int =
        importExternalDataOffline(
            rawBytes = csvText.toByteArray(Charsets.UTF_8),
            preferredAccountId = targetAccountId,
            defaultCurrency = defaultCurrency,
        ).importedTransactions

    /**
     * Imports a JSON backup or a transaction file. A backup replaces what is on this device, so when
     * there is something to lose it only reports that and waits for [replaceExisting].
     */
    suspend fun importExternalDataOffline(
        rawBytes: ByteArray,
        preferredAccountId: String? = null,
        defaultCurrency: String = "USD",
        replaceExisting: Boolean = false,
        /** Read rows the other way round: what the file lists as income is spending, and the reverse. */
        flipDirection: Boolean = false,
    ): DataImportOutcome {
        ImportParser.detectBinaryFormatMessage(rawBytes)?.let { reason ->
            return DataImportOutcome(0, message = reason)
        }
        val text = ImportParser.decodeTextBytes(rawBytes)
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return DataImportOutcome(0, message = tr("Selected file is empty."))
        }

        val now = System.currentTimeMillis()
        if (trimmed.startsWith("{") && trimmed.contains("\"transactions\"") && trimmed.contains("\"accounts\"")) {
            val backup = runCatching { importJson.decodeFromString(LedgerVaultBackup.serializer(), trimmed) }.getOrNull()
            if (backup != null && (backup.accounts.isNotEmpty() || backup.transactions.isNotEmpty())) {
                val replacing = db.hasUserData()
                if (replacing && !replaceExisting) {
                    return DataImportOutcome(
                        importedTransactions = 0,
                        formatLabel = "JSON",
                        message = tr(
                            "This backup has %d transactions across %d accounts, saved %s.",
                            backup.transactions.size,
                            backup.accounts.size,
                            backup.exportedAt.take(10),
                        ),
                        needsReplaceConfirmation = true,
                    )
                }
                if (replacing) saveDeviceBackup("before-restore")
                val presentSections = runCatching {
                    importJson.parseToJsonElement(trimmed).jsonObject.keys
                }.getOrDefault(emptySet())
                return restoreVaultBackupOffline(backup, defaultCurrency, now, replacing, presentSections)
            }
        }

        return when (val parsed = ImportParser.parseTransactionsCsvOrJson(text, defaultCurrency, now)) {
            is ParsedImportResult.Error -> DataImportOutcome(0, message = parsed.message)
            is ParsedImportResult.Transactions -> {
                val drafts = if (flipDirection) ImportParser.flipDirections(parsed.drafts) else parsed.drafts
                SeedData.ensureMinimalSetup(db, defaultCurrency = defaultCurrency, nowMs = now)
                val activeAccounts = db.accountDao().getAllActive()
                val fallbackAccountId = preferredAccountId?.takeIf { id -> activeAccounts.any { it.id == id } }
                    ?: activeAccounts.firstOrNull()?.id
                    ?: return DataImportOutcome(0, formatLabel = parsed.formatLabel, message = tr("Create an account first before importing."))

                val categories = db.categoryDao().getAllActive()
                val rules = db.magicRuleDao().getAllActive()
                var imported = 0
                var duplicates = 0
                var unmatchedTransfers = 0
                val noRate = sortedMapOf<String, Int>()
                val created = LinkedHashMap<String, AccountEntity>()

                val importedIds = mutableListOf<String>()
                val unknownNames = drafts
                    .flatMap { listOfNotNull(it.accountHint, it.transferAccountHint) }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && NameMatch.find(it, activeAccounts, AccountEntity::name) == null }
                    .distinctBy { it.lowercase() }
                if (unknownNames.size > MAX_ACCOUNTS_FROM_IMPORT) {
                    return DataImportOutcome(
                        0,
                        formatLabel = parsed.formatLabel,
                        message = tr(
                            "Nothing imported: the file names %d accounts that are not here, such as \"%s\". Add those accounts first or remove that column.",
                            unknownNames.size,
                            unknownNames.first(),
                        ),
                    )
                }

                db.withTransaction {
                    // Rows already on the device. Each can absorb one identical row from the file, so
                    // importing a file twice adds nothing, while repeats within one file all arrive.
                    val alreadyHere = db.transactionDao().getAllActive()
                        .groupingBy { importKey(it.accountId, it.amountMinor, it.currency, it.merchant, it.occurredAtEpochMs) }
                        .eachCount()
                        .toMutableMap()
                    // A row with no date has no stable time, so it is matched without one, against earlier imports.
                    val undatedHere = db.transactionDao().getAllActive().filter { it.sourceTag == "IMPORT" }
                        .groupingBy { importKey(it.accountId, it.amountMinor, it.currency, it.merchant, 0L) }
                        .eachCount()
                        .toMutableMap()
                    for (draft in drafts) {
                        val ownId = draft.externalId
                        if (ownId != null && db.transactionDao().getById(ownId)?.let { it.deletedAtEpochMs == null } == true) {
                            duplicates++
                            continue
                        }
                        if (!FxConverter.hasRate(draft.currency)) {
                            noRate.merge(draft.currency, 1, Int::plus)
                            continue
                        }
                        val sourceName = draft.accountHint?.trim()?.takeIf { it.isNotEmpty() }
                        val targetName = draft.transferAccountHint?.trim()?.takeIf { it.isNotEmpty() }
                        val isPending = draft.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW
                        val known = NameMatch.find(sourceName, activeAccounts, AccountEntity::name)?.id
                            ?: sourceName?.let { created[it.lowercase()]?.id }
                            // A row that names no account goes where the user is importing to, except a
                            // payment still waiting for review, which stays unassigned.
                            ?: if (sourceName == null) (if (isPending) "" else fallbackAccountId) else null
                        // A transfer without its destination would only take money out.
                        if (draft.txType == "TRANSFER" &&
                            (targetName == null || targetName.equals(sourceName, ignoreCase = true))
                        ) {
                            unmatchedTransfers++
                            continue
                        }
                        if (ownId == null && known != null) {
                            val pool = if (draft.undated) undatedHere else alreadyHere
                            val key = importKey(
                                known, draft.amountMinor, draft.currency, draft.merchant,
                                if (draft.undated) 0L else draft.occurredAtEpochMs,
                            )
                            val left = pool[key] ?: 0
                            if (left > 0) {
                                pool[key] = left - 1
                                duplicates++
                                continue
                            }
                        }
                        // An account the file names and this phone lacks is added, never merged into another.
                        suspend fun accountFor(name: String): String =
                            NameMatch.find(name, activeAccounts, AccountEntity::name)?.id
                                ?: created.getOrPut(name.lowercase()) {
                                    importedAccount(name, draft.currency, now).also { db.accountDao().upsert(it) }
                                }.id
                        val accountId = known ?: accountFor(sourceName.orEmpty())
                        val destinationId = if (draft.txType == "TRANSFER") {
                            accountFor(targetName.orEmpty()).takeIf { it != accountId }
                        } else {
                            null
                        }
                        if (draft.txType == "TRANSFER" && destinationId == null) {
                            unmatchedTransfers++
                            continue
                        }
                        val ruleMatch = MagicRuleEngine.apply(draft.merchant, draft.note, rules, categories, draft.txType)
                        // The app's own export already names the category the user chose.
                        val categoryId = when {
                            draft.txType == "TRANSFER" -> null
                            ownId != null -> resolveCategoryId(draft.categoryHint, draft.txType, categories)
                            else -> ruleMatch.categoryId ?: resolveCategoryId(draft.categoryHint, draft.txType, categories)
                        }
                        val labels = listOfNotNull(
                            draft.labelsCsv.takeIf { it.isNotBlank() },
                            ruleMatch.label?.takeIf { it.isNotBlank() && ownId == null },
                        ).distinct().joinToString(",")

                        val newId = ownId ?: UUID.randomUUID().toString()
                        importedIds += newId
                        db.recordTransactionAtomic(
                            TransactionEntity(
                                id = newId,
                                accountId = accountId,
                                transferAccountId = destinationId,
                                categoryId = categoryId,
                                txType = draft.txType,
                                amountMinor = draft.amountMinor,
                                currency = draft.currency,
                                merchant = draft.merchant,
                                note = draft.note,
                                labelsCsv = labels,
                                sourceTag = "IMPORT",
                                reviewStatus = if (draft.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW) {
                                    TransactionEntity.STATUS_PENDING_REVIEW
                                } else {
                                    TransactionEntity.STATUS_CONFIRMED
                                },
                                autoRuleApplied = ruleMatch.matched && ownId == null,
                                occurredAtEpochMs = draft.occurredAtEpochMs,
                                createdAtEpochMs = now,
                                updatedAtEpochMs = now,
                                pendingSync = true,
                            )
                        )
                        imported++
                    }
                }
                val skipped = buildList {
                    if (duplicates > 0) add(tr("%d already here", duplicates))
                    if (unmatchedTransfers > 0) add(tr("%d transfers with no matching destination account", unmatchedTransfers))
                    noRate.forEach { (code, count) -> add(tr("%d in %s, which has no exchange rate here", count, code)) }
                    if (parsed.unreadableDates > 0) {
                        add(tr("%d with an unreadable date such as \"%s\"", parsed.unreadableDates, parsed.unreadableExample))
                    }
                }
                // Each sentence is translated whole; they are joined the way the English always read.
                val summary = buildList {
                    add(tr("Imported %d transactions (%s)", imported, parsed.formatLabel))
                    if (skipped.isNotEmpty()) add(tr("Skipped %s", skipped.joinToString(", ")))
                    if (created.isNotEmpty()) {
                        add(
                            tr(
                                "Added %s: %s. They start from zero, so check their balances",
                                countOf(created.size, "account"),
                                created.values.joinToString { it.name },
                            ),
                        )
                    }
                    if (parsed.undated > 0) {
                        add(tr("%d rows had no date and are dated today; importing the same file again skips them", parsed.undated))
                    }
                    if (imported > 0) add(tr("Account balances were adjusted by these rows"))
                }.joinToString(". ")
                DataImportOutcome(
                    importedTransactions = imported,
                    formatLabel = parsed.formatLabel,
                    message = summary,
                    importedIds = importedIds.toList(),
                    createdAccountIds = created.values.map { it.id },
                )
            }
        }
    }

    /**
     * Reads a transaction file and says what importing it would do, without writing anything. Null when the
     * file is not a plain transaction file (a backup, a PDF, ...), which the normal import path explains.
     */
    suspend fun previewExternalImport(
        rawBytes: ByteArray,
        preferredAccountId: String? = null,
        defaultCurrency: String = "USD",
        flipDirection: Boolean = false,
    ): ImportPreview? {
        if (ImportParser.detectBinaryFormatMessage(rawBytes) != null) return null
        val text = ImportParser.decodeTextBytes(rawBytes)
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{") && trimmed.contains("\"transactions\"") && trimmed.contains("\"accounts\"") &&
            readBackup(rawBytes) != null
        ) {
            return null
        }
        val parsed = ImportParser.parseTransactionsCsvOrJson(text, defaultCurrency)
        val active = db.accountDao().getAllActive()
        val target = active.firstOrNull { it.id == preferredAccountId } ?: active.firstOrNull()
        if (parsed is ParsedImportResult.Error) {
            return ImportPreview(
                "", 0, 0, 0, 0, emptyMap(), emptyMap(), target?.id.orEmpty(), target?.name.orEmpty(),
                emptyList(), false, 0, 0, error = parsed.message,
            )
        }
        parsed as ParsedImportResult.Transactions
        val drafts = if (flipDirection) ImportParser.flipDirections(parsed.drafts) else parsed.drafts
        val income = sortedMapOf<String, Long>()
        val expense = sortedMapOf<String, Long>()
        drafts.forEach {
            when (it.txType) {
                "INCOME" -> income.merge(it.currency, abs(it.amountMinor), Long::plus)
                "EXPENSE" -> expense.merge(it.currency, abs(it.amountMinor), Long::plus)
            }
        }
        val newAccounts = drafts
            .flatMap { listOfNotNull(it.accountHint, it.transferAccountHint) }
            .map { it.trim() }
            .filter { it.isNotEmpty() && NameMatch.find(it, active, AccountEntity::name) == null }
            .distinctBy { it.lowercase() }
        return ImportPreview(
            formatLabel = parsed.formatLabel,
            rows = drafts.size,
            incomeCount = drafts.count { it.txType == "INCOME" },
            expenseCount = drafts.count { it.txType == "EXPENSE" },
            transferCount = drafts.count { it.txType == "TRANSFER" },
            incomeByCurrency = income,
            expenseByCurrency = expense,
            accountId = target?.id.orEmpty(),
            accountName = target?.name.orEmpty(),
            newAccounts = newAccounts,
            everyRowReadAsIncome = parsed.everyRowReadAsIncome && !flipDirection,
            undated = parsed.undated,
            unreadableDates = parsed.unreadableDates,
        )
    }

    /**
     * Takes back a file import: its records are deleted (balances follow) and the accounts it created are
     * removed if nothing else uses them. Returns how many records were removed.
     */
    suspend fun undoImport(transactionIds: List<String>, createdAccountIds: List<String>): Int = withSyncPaused {
        db.withTransaction {
            var removed = 0
            val nowMs = System.currentTimeMillis()
            transactionIds.forEach { id ->
                val tx = db.transactionDao().getById(id)
                if (tx != null && tx.deletedAtEpochMs == null) {
                    db.softDeleteTransactionAtomic(id, nowMs)
                    removed++
                }
            }
            val used = accountIdsWithTransactions()
            createdAccountIds.forEach { id ->
                val account = db.accountDao().getById(id)
                if (account != null && account.deletedAtEpochMs == null && id !in used) {
                    db.accountDao().upsert(account.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true))
                }
            }
            removed
        }
    }

    private fun importKey(accountId: String, amountMinor: Long, currency: String, merchant: String, atMs: Long): String =
        "$accountId|$amountMinor|$currency|${merchant.trim().lowercase()}|${atMs / 1000L}"

    private suspend fun restoreVaultBackupOffline(
        backup: LedgerVaultBackup,
        defaultCurrency: String,
        nowMs: Long,
        replacing: Boolean,
        /** Top-level keys the file really contains; a section an older version never wrote is not "emptied". */
        presentSections: Set<String> = emptySet(),
    ): DataImportOutcome {
        // Older backups carry the hierarchy only in categoryHierarchy and have no transaction details.
        val catMeta = backup.categoryHierarchy.associateBy { it.id }
        val cats = backup.categories.map { dto ->
            val meta = catMeta[dto.id]
            dto.toEntity(nowMs, local = null).copy(
                parentCategoryId = meta?.parentCategoryId ?: dto.parentCategoryId,
                description = meta?.description ?: dto.description,
                pendingSync = true,
            )
        }
        val accs = backup.accounts.map { it.toEntity(nowMs, local = null).copy(pendingSync = true) }
        val txDetails = backup.transactionDetails.associateBy { it.id }
        val txs = backup.transactions.map { dto ->
            val restored = dto.toEntity(nowMs, local = null).copy(pendingSync = true)
            val detail = txDetails[dto.id]
            when {
                detail != null -> restored.copy(
                    reviewStatus = detail.reviewStatus,
                    paymentAppName = detail.paymentAppName,
                    paymentAppPackage = detail.paymentAppPackage,
                    referenceId = detail.referenceId,
                    accountHint = detail.accountHint,
                    notificationKey = detail.notificationKey,
                    notificationFingerprint = detail.notificationFingerprint,
                    originalParsedAmountMinor = detail.originalParsedAmountMinor,
                    isRefundOrReversal = detail.isRefundOrReversal,
                )
                // Only a payment still awaiting review can be without an account.
                restored.accountId.isBlank() -> restored.copy(reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW)
                else -> restored
            }
        }
        val budgets = backup.budgets.map { it.toEntity(nowMs).copy(pendingSync = true) }
        val planned = backup.plannedPayments.map { it.toEntity(nowMs).copy(pendingSync = true) }
        val holdings = backup.holdings.map { it.toEntity(nowMs).copy(pendingSync = true) }
        val rules = backup.magicRules.map { it.toEntity(nowMs).copy(pendingSync = true) }
        val debts = backup.debts.map { it.toEntity(nowMs) }
        val goals = backup.savingsGoals.map { it.toEntity(nowMs) }
        val lists = backup.shoppingLists.map { it.toEntity(nowMs) }
        val reminders = backup.reminders.map { it.toEntity() }
        // Shopping prices are in the backup's base currency, which becomes this phone's (applyBackupSettings),
        // so they are kept as they are. A backup that names no base currency is read in the phone's own.
        val items = backup.shoppingItems.map { it.toEntity(nowMs) }.map { item ->
            val from = backup.baseCurrency.ifBlank { defaultCurrency }
            val to = if (backup.baseCurrency.isBlank()) defaultCurrency else from
            item.copy(estimatedPriceMinor = FxConverter.convertMinor(item.estimatedPriceMinor, from, to))
        }

        db.withTransaction {
            if (replacing) {
                removeRowsMissingFrom(backup, nowMs, presentSections)
            } else if (backup.accounts.isNotEmpty()) {
                removeUnusedStarterWallet(backup)
            }
            // A replacement has to win over the cloud copy, so it counts as edited now.
            fun editedNow(original: Long) = if (replacing) nowMs else original
            val cats = cats.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val accs = accs.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val txs = txs.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val budgets = budgets.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val planned = planned.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val holdings = holdings.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val rules = rules.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val debts = debts.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val goals = goals.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val lists = lists.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            val items = items.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) }
            if (cats.isNotEmpty()) db.categoryDao().upsertAll(cats)
            if (accs.isNotEmpty()) db.accountDao().upsertAll(accs)
            if (budgets.isNotEmpty()) db.budgetDao().upsertAll(budgets)
            if (planned.isNotEmpty()) db.plannedPaymentDao().upsertAll(planned)
            if (holdings.isNotEmpty()) db.holdingDao().upsertAll(holdings)
            if (rules.isNotEmpty()) db.magicRuleDao().upsertAll(rules)
            if (debts.isNotEmpty()) db.debtDao().upsertAll(debts)
            if (goals.isNotEmpty()) db.savingsGoalDao().upsertAll(goals)
            if (lists.isNotEmpty()) db.shoppingListDao().upsertAll(lists)
            if (items.isNotEmpty()) db.shoppingItemDao().upsertAll(items)
            if (reminders.isNotEmpty()) {
                db.reminderDao().upsertAll(reminders.map { it.copy(updatedAtEpochMs = editedNow(it.updatedAtEpochMs)) })
            }
            if (txs.isNotEmpty()) db.transactionDao().upsertAll(txs)
            if (db.accountDao().getAllActive().isEmpty() || db.categoryDao().getAllActive().isEmpty()) {
                SeedData.ensureMinimalSetup(db, defaultCurrency = backup.baseCurrency.ifBlank { defaultCurrency }, nowMs = nowMs)
            }
            // Backups from older versions carry balances but no opening balances.
            db.ensureOpeningBalances()
            db.restoreMissingAccounts()
            db.refreshLinkedRecords()
        }

        applyBackupSettings(backup, replacing)

        val activeTxCount = txs.count { it.deletedAtEpochMs == null }
        val activeAccCount = accs.count { it.deletedAtEpochMs == null }
        val otherCount = budgets.count { it.deletedAtEpochMs == null } +
            planned.count { it.deletedAtEpochMs == null } +
            holdings.count { it.deletedAtEpochMs == null } +
            rules.count { it.deletedAtEpochMs == null } +
            debts.count { it.deletedAtEpochMs == null } +
            goals.count { it.deletedAtEpochMs == null } +
            lists.count { it.deletedAtEpochMs == null } +
            items.count { it.deletedAtEpochMs == null } +
            reminders.size

        return DataImportOutcome(
            importedTransactions = activeTxCount,
            importedAccounts = activeAccCount,
            importedOtherItems = otherCount,
            formatLabel = "JSON",
            message = tr("Imported %d transactions across %d accounts (JSON backup)", activeTxCount, activeAccCount),
        )
    }

    /**
     * Restoring onto a new phone must not bring back the empty starter wallet the user had removed.
     * It is only hidden here, never sent anywhere as a deletion.
     */
    private suspend fun removeUnusedStarterWallet(backup: LedgerVaultBackup) {
        val inBackup = backup.accounts.mapTo(HashSet()) { it.id }
        val used = accountIdsWithTransactions()
        db.accountDao().getAllActive()
            .filter { it.id !in inBackup && SeedData.isUntouchedStarterWallet(it, it.id in used) }
            .forEach {
                db.accountDao().upsert(it.copy(deletedAtEpochMs = it.createdAtEpochMs, pendingSync = false))
            }
    }

    /** Marks everything the backup does not contain as deleted, so the restore replaces the data. */
    private suspend fun applyBackupSettings(backup: LedgerVaultBackup, replacing: Boolean) {
        val settings = backup.settings
        vault.update { state ->
            var next = state
            if (backup.baseCurrency.isNotBlank()) next = next.copy(baseCurrency = backup.baseCurrency)
            if (backup.userName.isNotBlank() && (replacing || state.userName.isBlank())) {
                next = next.copy(userName = backup.userName)
            }
            if (settings != null) {
                next = next.copy(
                    themeMode = settings.themeMode, appLanguage = settings.appLanguage,
                    nudgeDues = settings.nudgeDues, nudgeBudgets = settings.nudgeBudgets,
                    nudgeCaptured = settings.nudgeCaptured, nudgeWeekly = settings.nudgeWeekly,
                    nudgeIdle = settings.nudgeIdle, quietStartHour = settings.quietStartHour,
                    quietEndHour = settings.quietEndHour, nudgeVoice = settings.nudgeVoice,
                    myUpiId = settings.myUpiId, hideBalances = settings.hideBalances,
                )
            }
            next
        }
    }

    /**
     * Marks everything the backup does not contain as deleted, so the restore replaces the data. A section
     * the file has no key for at all (written by a version before it existed) is left alone.
     */
    private suspend fun removeRowsMissingFrom(backup: LedgerVaultBackup, nowMs: Long, presentSections: Set<String>) {
        fun has(section: String) = presentSections.isEmpty() || section in presentSections
        fun Set<String>.lacks(id: String) = id !in this
        val txIds = backup.transactions.map { it.id }.toSet()
        db.transactionDao().upsertAll(
            db.transactionDao().getAllActive().filter { txIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) }
        )
        val accountIds = backup.accounts.map { it.id }.toSet()
        db.accountDao().upsertAll(
            db.accountDao().getAllActive().filter { accountIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) }
        )
        val categoryIds = backup.categories.map { it.id }.toSet()
        db.categoryDao().upsertAll(
            db.categoryDao().getAllActive().filter { categoryIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) }
        )
        val budgetIds = backup.budgets.map { it.id }.toSet()
        db.budgetDao().upsertAll(
            db.budgetDao().getAllActive().filter { budgetIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) }
        )
        val plannedIds = backup.plannedPayments.map { it.id }.toSet()
        db.plannedPaymentDao().upsertAll(
            db.plannedPaymentDao().getAllActive().filter { plannedIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) }
        )
        val holdingIds = backup.holdings.map { it.id }.toSet()
        db.holdingDao().upsertAll(
            db.holdingDao().getAllActive().filter { holdingIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) }
        )
        val ruleIds = backup.magicRules.map { it.id }.toSet()
        db.magicRuleDao().upsertAll(
            db.magicRuleDao().getAllActive().filter { ruleIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) }
        )
        val debtIds = backup.debts.map { it.id }.toSet()
        if (has("debts")) db.debtDao().upsertAll(
            db.debtDao().getAllActive().filter { debtIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs) }
        )
        val goalIds = backup.savingsGoals.map { it.id }.toSet()
        if (has("savingsGoals")) db.savingsGoalDao().upsertAll(
            db.savingsGoalDao().getAllActive().filter { goalIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs) }
        )
        val listIds = backup.shoppingLists.map { it.id }.toSet()
        if (has("shoppingLists")) db.shoppingListDao().upsertAll(
            db.shoppingListDao().getAllActive().filter { listIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs) }
        )
        val reminderIds = backup.reminders.map { it.id }.toSet()
        if (has("reminders")) db.reminderDao().upsertAll(
            db.reminderDao().getAllActive().filter { reminderIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs) }
        )
        val itemIds = backup.shoppingItems.map { it.id }.toSet()
        if (has("shoppingItems")) db.shoppingItemDao().upsertAll(
            db.shoppingItemDao().getAllActive().filter { itemIds.lacks(it.id) }
                .map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs) }
        )
    }

    private fun importedAccount(name: String, currency: String, nowMs: Long) = AccountEntity(
        id = UUID.randomUUID().toString(),
        name = name.take(60),
        accountType = if (name.equals("cash", ignoreCase = true)) "CASH" else "CHECKING",
        currency = currency,
        createdAtEpochMs = nowMs,
        updatedAtEpochMs = nowMs,
        pendingSync = true,
    )

    private fun resolveCategoryId(hint: String?, txType: String, categories: List<CategoryEntity>): String? {
        val sameKind = categories.filter { (it.kind == "INCOME") == (txType == "INCOME") }
        NameMatch.find(hint, sameKind, CategoryEntity::name)?.let { return it.id }
        return when (txType) {
            "INCOME" -> categories.firstOrNull { it.kind == "INCOME" }?.id
            else -> categories.firstOrNull { it.name.equals("General", ignoreCase = true) }?.id
        }
    }

    suspend fun exportVaultJson(): String =
        exportJson.encodeToString(LedgerVaultBackup.serializer(), buildVaultBackup())

    /** The export together with a fingerprint that stays the same while the data does. */
    suspend fun backupSnapshot(): BackupSnapshot {
        val backup = buildVaultBackup()
        return BackupSnapshot(
            json = exportJson.encodeToString(LedgerVaultBackup.serializer(), backup),
            digest = AutoBackup.digestOf(
                exportJson.encodeToString(LedgerVaultBackup.serializer(), backup.copy(exportedAt = ""))
            ),
        )
    }

    /** Reads the contents of a backup file without changing anything. */
    fun readBackup(bytes: ByteArray): LedgerVaultBackup? = runCatching {
        importJson.decodeFromString(LedgerVaultBackup.serializer(), ImportParser.decodeTextBytes(bytes).trim())
    }.getOrNull()?.takeIf { it.accounts.isNotEmpty() || it.transactions.isNotEmpty() }

    /**
     * One consistent picture of the data: the reads share a single transaction, so an edit made meanwhile
     * cannot leave an account balance that counts a record the file does not hold.
     */
    private suspend fun buildVaultBackup(): LedgerVaultBackup {
        db.ensureLinkedBases()
        return db.withTransaction { readVaultBackup() }
    }

    private suspend fun readVaultBackup(): LedgerVaultBackup {
        val state = vault.read()
        val uid = state.userId ?: "local-offline"
        val transactions = db.transactionDao().getAllActive()
        val budgets = db.budgetDao().getAllActive()
        val planned = db.plannedPaymentDao().getAllActive()
        val rules = db.magicRuleDao().getAllActive()
        val debts = db.debtDao().getAllActive()
        val goals = db.savingsGoalDao().getAllActive()
        val lists = db.shoppingListDao().getAllActive()

        // Removed accounts and categories travel too while something still refers to them.
        val usedAccountIds = HashSet<String>()
        transactions.forEach { usedAccountIds += listOfNotNull(it.accountId, it.transferAccountId) }
        usedAccountIds += planned.mapNotNull { it.accountId }
        usedAccountIds += debts.mapNotNull { it.accountId }
        usedAccountIds += goals.mapNotNull { it.linkedAccountId }
        val reminders = db.reminderDao().getAllActive()
        usedAccountIds += reminders.mapNotNull { it.accountId }
        val accounts = db.accountDao().getAllIncludingDeleted()
            .filter { it.deletedAtEpochMs == null || it.id in usedAccountIds }

        val everyCategory = db.categoryDao().getAllIncludingDeleted()
        val categoryById = everyCategory.associateBy { it.id }
        val usedCategoryIds = HashSet<String>()
        val referenced = transactions.flatMap { listOfNotNull(it.categoryId) + it.categoryIdsCsv.split(',') } +
            budgets.mapNotNull { it.categoryId } + planned.mapNotNull { it.categoryId } +
            rules.mapNotNull { it.targetCategoryId } + lists.mapNotNull { it.defaultCategoryId }
        referenced.forEach { start ->
            var id: String? = start.trim()
            while (id != null && usedCategoryIds.add(id)) id = categoryById[id]?.parentCategoryId
        }
        val categories = everyCategory.filter { it.deletedAtEpochMs == null || it.id in usedCategoryIds }

        return LedgerVaultBackup(
            userName = state.userName,
            exportedAt = IsoTime.format(System.currentTimeMillis()),
            baseCurrency = state.baseCurrency,
            accounts = accounts.map { it.toDto(uid) },
            categories = categories.map { it.toDto(uid) },
            transactions = transactions.map { it.toDto(uid) },
            budgets = budgets.map { it.toDto(uid) },
            plannedPayments = planned.map { it.toDto(uid) },
            holdings = db.holdingDao().getAllActive().map { it.toDto(uid) },
            magicRules = rules.map { it.toDto(uid) },
            debts = debts.map { it.toBackupDto() },
            savingsGoals = goals.map { it.toBackupDto() },
            shoppingLists = lists.map { it.toBackupDto() },
            shoppingItems = db.shoppingItemDao().getAllActive().map { it.toBackupDto() },
            categoryHierarchy = categories
                .filter { it.parentCategoryId != null || it.description.isNotBlank() }
                .map { VaultCategoryHierarchyDto(it.id, it.parentCategoryId, it.description) },
            transactionDetails = transactions.map { it.toBackupDetail() },
            reminders = reminders.map { it.toBackupDto() },
            settings = VaultSettingsBackup(
                themeMode = state.themeMode, appLanguage = state.appLanguage,
                nudgeDues = state.nudgeDues, nudgeBudgets = state.nudgeBudgets, nudgeCaptured = state.nudgeCaptured,
                nudgeWeekly = state.nudgeWeekly, nudgeIdle = state.nudgeIdle,
                quietStartHour = state.quietStartHour, quietEndHour = state.quietEndHour,
                nudgeVoice = state.nudgeVoice, myUpiId = state.myUpiId, hideBalances = state.hideBalances,
            ),
        )
    }

    suspend fun exportLedgerCsv(): String {
        val txs = db.transactionDao().getAllActive()
        val accounts = db.accountDao().getAllIncludingDeleted().associateBy { it.id }
        val cats = db.categoryDao().getAllIncludingDeleted().associateBy { it.id }
        val sb = StringBuilder(
            "Date,Merchant,Type,Amount,Currency,Category,Account,Source,Note,Labels,TransferAccount,Status,Id\n"
        )
        for (tx in txs) {
            val accName = accounts[tx.accountId]?.name.orEmpty()
            val transferName = tx.transferAccountId?.let { accounts[it]?.name }.orEmpty()
            val catName = cats[tx.categoryId]?.name ?: if (tx.txType == "TRANSFER") "" else "General"
            val amountStr = BigDecimal.valueOf(tx.amountMinor)
                .movePointLeft(MoneyFormatter.decimalPlaces(tx.currency))
                .toPlainString()
            sb.append(CsvSafety.cell(IsoTime.format(tx.occurredAtEpochMs))).append(',')
                .append(CsvSafety.cell(tx.merchant)).append(',')
                .append(CsvSafety.cell(tx.txType)).append(',')
                .append(amountStr).append(',')
                .append(CsvSafety.cell(tx.currency)).append(',')
                .append(CsvSafety.cell(catName)).append(',')
                .append(CsvSafety.cell(accName)).append(',')
                .append(CsvSafety.cell(tx.sourceTag)).append(',')
                .append(CsvSafety.cell(tx.note)).append(',')
                .append(CsvSafety.cell(tx.labelsCsv)).append(',')
                .append(CsvSafety.cell(transferName)).append(',')
                .append(CsvSafety.cell(tx.reviewStatus)).append(',')
                .append(CsvSafety.cell(tx.id)).append('\n')
        }
        return sb.toString()
    }
}

// Account types the core cloud schema reports when it cannot express the exact local one.
private val COARSE_ACCOUNT_TYPES = setOf("CARD", "SHARED")

/** Columns added by migration 0010. */
private val DETAIL_KEYS = mapOf(
    "accounts" to setOf("credit_limit_minor", "account_subtype", "detail_version"),
    "categories" to setOf("parent_category_id", "description", "detail_version"),
    "transactions" to setOf("category_ids_csv", "spending_purpose", "detail_version"),
)

/** Columns added by migration 0011, besides client_updated_at which every synced table gains. */
private val VERSIONED_KEYS = mapOf(
    "accounts" to setOf("opening_balance_minor", "exclude_from_stats"),
    "categories" to setOf("spending_priority"),
    "transactions" to setOf("applied_minor", "applied_transfer_minor", "link_type", "link_id"),
    "planned_payments" to setOf("anchor_day"),
)

// detail_version says which of those columns a row was written with; a reader keeps its own values
// for anything newer than that.
private const val DETAIL_VERSION = 1
private const val VERSIONED_VERSION = 2

private fun AccountEntity.toDto(userId: String) = SupabaseAccountDto(
    id = id, userId = userId, name = name, institution = institution, accountType = accountType,
    currency = currency, balanceMinor = balanceMinor, creditLimitMinor = creditLimitMinor,
    accountSubtype = accountType, detailVersion = VERSIONED_VERSION, lastFour = lastFour, sourceType = sourceType,
    openingBalanceMinor = openingBalanceMinor, excludeFromStats = excludeFromStats,
    clientUpdatedAt = IsoTime.editStamp(updatedAtEpochMs),
    syncStatus = syncStatus, lastSyncedAt = lastSyncedAtEpochMs?.let(IsoTime::format),
    createdAt = IsoTime.format(createdAtEpochMs), updatedAt = IsoTime.format(updatedAtEpochMs),
    deletedAt = deletedAtEpochMs?.let(IsoTime::format),
)

private fun AccountEntity.toRemoteDto(userId: String) = toDto(userId).copy(
    accountType = AccountTypeCatalog.toSupabaseSafeType(accountType),
)

/** [local] supplies whatever the incoming row cannot express, so a pull never blanks it. */
private fun SupabaseAccountDto.toEntity(now: Long, local: AccountEntity?): AccountEntity {
    val detailed = detailVersion >= DETAIL_VERSION
    // Cloud rows carry the exact type in account_subtype and a coarse one in account_type; backups
    // carry the exact type in both.
    val exactType = accountSubtype.takeIf {
        detailed && it.isNotBlank() && it !in COARSE_ACCOUNT_TYPES &&
            (it == accountType || AccountTypeCatalog.toSupabaseSafeType(it) == accountType)
    }
    val localType = local?.accountType?.takeIf { AccountTypeCatalog.toSupabaseSafeType(it) == accountType }
    return AccountEntity(
        id = id, name = name, institution = institution, accountType = exactType ?: localType ?: accountType,
        currency = currency, balanceMinor = balanceMinor, lastFour = lastFour,
        creditLimitMinor = if (local == null || exactType != null) creditLimitMinor else local.creditLimitMinor,
        sourceType = sourceType, syncStatus = syncStatus,
        lastSyncedAtEpochMs = lastSyncedAt?.let { IsoTime.parseOr(it, now) },
        createdAtEpochMs = IsoTime.parseOr(createdAt, now),
        updatedAtEpochMs = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now),
        deletedAtEpochMs = deletedAt?.let { IsoTime.parseOr(it, now) }, pendingSync = false,
        openingBalanceMinor = if (detailVersion >= VERSIONED_VERSION && openingBalanceMinor != null) {
            openingBalanceMinor
        } else {
            local?.openingBalanceMinor
        },
        excludeFromStats = if (detailVersion >= VERSIONED_VERSION) excludeFromStats else local?.excludeFromStats ?: false,
    )
}

private fun SupabaseAccountDto.withIds(map: (String) -> String) = copy(id = map(id))

private fun CategoryEntity.toDto(userId: String) = SupabaseCategoryDto(
    id = id, userId = userId, name = name, kind = kind, iconKey = iconKey, colorHex = colorHex,
    parentCategoryId = parentCategoryId, description = description, spendingPriority = spendingPriority,
    detailVersion = VERSIONED_VERSION,
    clientUpdatedAt = IsoTime.editStamp(updatedAtEpochMs),
    createdAt = IsoTime.format(createdAtEpochMs), updatedAt = IsoTime.format(updatedAtEpochMs),
    deletedAt = deletedAtEpochMs?.let(IsoTime::format),
)

private fun SupabaseCategoryDto.toEntity(now: Long, local: CategoryEntity?): CategoryEntity {
    val detailed = detailVersion >= DETAIL_VERSION
    return CategoryEntity(
        id = id, name = name, kind = kind, iconKey = iconKey, colorHex = colorHex,
        parentCategoryId = if (detailed || local == null) parentCategoryId else local.parentCategoryId,
        description = if (detailed || local == null) description else local.description,
        spendingPriority = if (detailVersion >= VERSIONED_VERSION) spendingPriority else local?.spendingPriority.orEmpty(),
        createdAtEpochMs = IsoTime.parseOr(createdAt, now),
        updatedAtEpochMs = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now),
        deletedAtEpochMs = deletedAt?.let { IsoTime.parseOr(it, now) }, pendingSync = false,
    )
}

private fun SupabaseCategoryDto.withIds(map: (String) -> String) =
    copy(id = map(id), parentCategoryId = parentCategoryId?.let(map))

private fun TransactionEntity.toDto(userId: String) = SupabaseTransactionDto(
    id = id, userId = userId, accountId = accountId, transferAccountId = transferAccountId, categoryId = categoryId,
    categoryIdsCsv = categoryIdsCsv, spendingPurpose = spendingPurpose, detailVersion = VERSIONED_VERSION,
    appliedMinor = appliedMinor, appliedTransferMinor = appliedTransferMinor, linkType = linkType, linkId = linkId,
    clientUpdatedAt = IsoTime.editStamp(updatedAtEpochMs),
    txType = txType, amountMinor = amountMinor, currency = currency, convertedMinor = convertedMinor,
    convertedCurrency = convertedCurrency, merchant = merchant, note = note, labelsCsv = labelsCsv,
    sourceTag = sourceTag, autoRuleApplied = autoRuleApplied, occurredAt = IsoTime.format(occurredAtEpochMs),
    createdAt = IsoTime.format(createdAtEpochMs), updatedAt = IsoTime.format(updatedAtEpochMs),
    deletedAt = deletedAtEpochMs?.let(IsoTime::format),
)

private fun cloudSourceTag(sourceTag: String): String = when (sourceTag) {
    "GPAY_AUTO", "BANK_SYNC", "PLANNED", "IMPORT" -> sourceTag
    else -> "MANUAL"
}

/** The single note a cloud row holds when it has no separate spending purpose column. */
private fun combinedNote(spendingPurpose: String, note: String): String = listOfNotNull(
    spendingPurpose.trim().takeIf { it.isNotEmpty() },
    note.trim().takeIf { it.isNotEmpty() },
).distinct().joinToString(" • ")

private fun TransactionEntity.toRemoteDto(userId: String) =
    toDto(userId).copy(sourceTag = cloudSourceTag(sourceTag))

private fun TransactionEntity.toCoreRemoteDto(userId: String) =
    toRemoteDto(userId).copy(note = combinedNote(spendingPurpose, note))

private fun SupabaseTransactionDto.toEntity(now: Long, local: TransactionEntity?): TransactionEntity {
    val detailed = detailVersion >= DETAIL_VERSION
    // Without detail columns, an unchanged combined note means the local split is still accurate.
    val localSplit = local?.takeIf { !detailed && combinedNote(it.spendingPurpose, it.note) == note }
    val versioned = detailVersion >= VERSIONED_VERSION
    // Locally applied amounts stay valid only while the row still moves the same money.
    val sameMoney = local?.takeIf {
        it.amountMinor == amountMinor && it.currency == currency && it.accountId == accountId &&
            it.transferAccountId == transferAccountId && it.txType == txType
    }
    return TransactionEntity(
        id = id, accountId = accountId, transferAccountId = transferAccountId, categoryId = categoryId,
        categoryIdsCsv = if (!detailed && local != null && local.categoryId == categoryId) {
            local.categoryIdsCsv
        } else {
            categoryIdsCsv
        },
        txType = txType, amountMinor = amountMinor, currency = currency, convertedMinor = convertedMinor,
        convertedCurrency = convertedCurrency, merchant = merchant,
        note = localSplit?.note ?: note,
        spendingPurpose = if (detailed) spendingPurpose else localSplit?.spendingPurpose.orEmpty(),
        labelsCsv = labelsCsv,
        sourceTag = local?.sourceTag?.takeIf { cloudSourceTag(it) == sourceTag } ?: sourceTag,
        autoRuleApplied = autoRuleApplied, occurredAtEpochMs = IsoTime.parseOr(occurredAt, now),
        createdAtEpochMs = IsoTime.parseOr(createdAt, now),
        updatedAtEpochMs = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now),
        deletedAtEpochMs = deletedAt?.let { IsoTime.parseOr(it, now) }, pendingSync = false,
        reviewStatus = TransactionEntity.STATUS_CONFIRMED,
        appliedMinor = if (versioned && appliedMinor != null) appliedMinor else sameMoney?.appliedMinor,
        appliedTransferMinor = if (versioned && appliedMinor != null) appliedTransferMinor else sameMoney?.appliedTransferMinor,
        linkType = if (versioned) linkType else local?.linkType.orEmpty(),
        linkId = if (versioned) linkId else local?.linkId.orEmpty(),
        // Payment capture metadata is never uploaded, so it can only come from this device.
        paymentAppName = local?.paymentAppName.orEmpty(),
        paymentAppPackage = local?.paymentAppPackage.orEmpty(),
        referenceId = local?.referenceId.orEmpty(),
        accountHint = local?.accountHint.orEmpty(),
        notificationKey = local?.notificationKey.orEmpty(),
        notificationFingerprint = local?.notificationFingerprint.orEmpty(),
        originalParsedAmountMinor = local?.originalParsedAmountMinor,
        isRefundOrReversal = local?.isRefundOrReversal ?: false,
    )
}

private fun SupabaseTransactionDto.withIds(ids: CloudIdMapper, toLocal: Boolean = false): SupabaseTransactionDto {
    val map: (String) -> String = if (toLocal) ids::toLocal else ids::toCloud
    return copy(
        id = map(id),
        accountId = map(accountId),
        transferAccountId = transferAccountId?.let(map),
        categoryId = categoryId?.let(map),
        categoryIdsCsv = if (toLocal) ids.csvToLocal(categoryIdsCsv) else ids.csvToCloud(categoryIdsCsv),
    )
}

private fun TransactionEntity.toBackupDetail() = VaultTransactionDetailDto(
    id = id, reviewStatus = reviewStatus, paymentAppName = paymentAppName,
    paymentAppPackage = paymentAppPackage, referenceId = referenceId, accountHint = accountHint,
    notificationKey = notificationKey, notificationFingerprint = notificationFingerprint,
    originalParsedAmountMinor = originalParsedAmountMinor, isRefundOrReversal = isRefundOrReversal,
)

private fun SupabaseBudgetDto.withIds(map: (String) -> String) =
    copy(id = map(id), categoryId = categoryId?.let(map))

private fun SupabasePlannedDto.withIds(map: (String) -> String) =
    copy(id = map(id), accountId = accountId?.let(map), categoryId = categoryId?.let(map))

private fun SupabaseHoldingDto.withIds(map: (String) -> String) = copy(id = map(id))

private fun SupabaseMagicRuleDto.withIds(map: (String) -> String) =
    copy(id = map(id), targetCategoryId = targetCategoryId?.let(map))

private fun BudgetEntity.toDto(userId: String) = SupabaseBudgetDto(
    id = id, userId = userId, categoryId = categoryId, name = name, limitMinor = limitMinor,
    currency = currency, period = period, createdAt = IsoTime.format(createdAtEpochMs),
    clientUpdatedAt = IsoTime.editStamp(updatedAtEpochMs),
    updatedAt = IsoTime.format(updatedAtEpochMs), deletedAt = deletedAtEpochMs?.let(IsoTime::format),
)

private fun SupabaseBudgetDto.toEntity(now: Long) = BudgetEntity(
    id = id, categoryId = categoryId, name = name, limitMinor = limitMinor, currency = currency,
    period = period, createdAtEpochMs = IsoTime.parseOr(createdAt, now),
    updatedAtEpochMs = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now),
    deletedAtEpochMs = deletedAt?.let { IsoTime.parseOr(it, now) }, pendingSync = false,
)

private fun PlannedPaymentEntity.toDto(userId: String) = SupabasePlannedDto(
    id = id, userId = userId, accountId = accountId, categoryId = categoryId, title = title,
    amountMinor = amountMinor, currency = currency, txType = txType, cadence = cadence,
    nextDueAt = IsoTime.format(nextDueAtEpochMs), autoPay = autoPay, anchorDay = anchorDay,
    clientUpdatedAt = IsoTime.editStamp(updatedAtEpochMs),
    createdAt = IsoTime.format(createdAtEpochMs), updatedAt = IsoTime.format(updatedAtEpochMs),
    deletedAt = deletedAtEpochMs?.let(IsoTime::format),
)

private fun SupabasePlannedDto.toEntity(now: Long, local: PlannedPaymentEntity? = null) = PlannedPaymentEntity(
    id = id, accountId = accountId, categoryId = categoryId, title = title,
    amountMinor = amountMinor, currency = currency, txType = txType, cadence = cadence,
    nextDueAtEpochMs = IsoTime.parseOr(nextDueAt, now), autoPay = autoPay,
    anchorDay = if (anchorDay > 0) anchorDay else local?.anchorDay ?: 0,
    createdAtEpochMs = IsoTime.parseOr(createdAt, now),
    updatedAtEpochMs = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now),
    deletedAtEpochMs = deletedAt?.let { IsoTime.parseOr(it, now) }, pendingSync = false,
)

private fun HoldingEntity.toDto(userId: String) = SupabaseHoldingDto(
    id = id, userId = userId, symbol = symbol, name = name, assetClass = assetClass,
    exchange = exchange, quantity = quantity, avgCostMinor = avgCostMinor, currentPriceMinor = currentPriceMinor,
    currency = currency, dayChangeBps = dayChangeBps, clientUpdatedAt = IsoTime.editStamp(updatedAtEpochMs),
    createdAt = IsoTime.format(createdAtEpochMs), updatedAt = IsoTime.format(updatedAtEpochMs),
    deletedAt = deletedAtEpochMs?.let(IsoTime::format),
)

private fun SupabaseHoldingDto.toEntity(now: Long) = HoldingEntity(
    id = id, symbol = symbol, name = name, assetClass = assetClass, exchange = exchange,
    quantity = quantity, avgCostMinor = avgCostMinor, currentPriceMinor = currentPriceMinor,
    currency = currency, dayChangeBps = dayChangeBps,
    createdAtEpochMs = IsoTime.parseOr(createdAt, now),
    updatedAtEpochMs = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now),
    deletedAtEpochMs = deletedAt?.let { IsoTime.parseOr(it, now) }, pendingSync = false,
)

private fun MagicRuleEntity.toDto(userId: String) = SupabaseMagicRuleDto(
    id = id, userId = userId, matchPattern = matchPattern, targetCategoryId = targetCategoryId,
    targetLabel = targetLabel, enabled = enabled, clientUpdatedAt = IsoTime.editStamp(updatedAtEpochMs),
    createdAt = IsoTime.format(createdAtEpochMs), updatedAt = IsoTime.format(updatedAtEpochMs),
    deletedAt = deletedAtEpochMs?.let(IsoTime::format),
)

private fun SupabaseMagicRuleDto.toEntity(now: Long) = MagicRuleEntity(
    id = id, matchPattern = matchPattern, targetCategoryId = targetCategoryId,
    targetLabel = targetLabel, enabled = enabled,
    createdAtEpochMs = IsoTime.parseOr(createdAt, now),
    updatedAtEpochMs = IsoTime.parseOr(clientUpdatedAt ?: updatedAt, now),
    deletedAtEpochMs = deletedAt?.let { IsoTime.parseOr(it, now) }, pendingSync = false,
)

private fun DebtEntity.toBackupDto() = VaultDebtDto(
    id = id, personName = personName, direction = direction, totalAmountMinor = totalAmountMinor,
    remainingAmountMinor = remainingAmountMinor, currency = currency, accountId = accountId,
    dueAtEpochMs = dueAtEpochMs, note = note, status = status,
    createdAtEpochMs = createdAtEpochMs, updatedAtEpochMs = updatedAtEpochMs, deletedAtEpochMs = deletedAtEpochMs,
    unlinkedPaidMinor = unlinkedPaidMinor, upiId = upiId,
)

private fun ReminderEntity.toBackupDto() = VaultReminderDto(
    id = id, title = title, kind = kind, dueAtEpochMs = dueAtEpochMs, repeat = repeat, anchorDay = anchorDay,
    amountMinor = amountMinor, currency = currency, accountId = accountId, note = note,
    remindDaysBefore = remindDaysBefore, completedAtEpochMs = completedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs, updatedAtEpochMs = updatedAtEpochMs,
)

private fun VaultReminderDto.toEntity() = ReminderEntity(
    id = id, title = title, kind = kind, dueAtEpochMs = dueAtEpochMs, repeat = repeat, anchorDay = anchorDay,
    amountMinor = amountMinor, currency = currency, accountId = accountId, note = note,
    remindDaysBefore = remindDaysBefore, completedAtEpochMs = completedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs, updatedAtEpochMs = updatedAtEpochMs,
)

private fun VaultDebtDto.toEntity(now: Long) = DebtEntity(
    id = id, personName = personName, direction = direction, totalAmountMinor = totalAmountMinor,
    remainingAmountMinor = remainingAmountMinor, currency = currency, accountId = accountId,
    dueAtEpochMs = dueAtEpochMs, note = note, status = status,
    createdAtEpochMs = createdAtEpochMs.takeIf { it > 0L } ?: now,
    updatedAtEpochMs = updatedAtEpochMs.takeIf { it > 0L } ?: now,
    deletedAtEpochMs = deletedAtEpochMs,
    pendingSync = true,
    unlinkedPaidMinor = unlinkedPaidMinor,
    upiId = upiId,
)

private fun SavingsGoalEntity.toBackupDto() = VaultSavingsGoalDto(
    id = id, name = name, targetAmountMinor = targetAmountMinor, savedAmountMinor = savedAmountMinor,
    currency = currency, targetDateEpochMs = targetDateEpochMs, iconKey = iconKey, colorHex = colorHex,
    linkedAccountId = linkedAccountId, status = status,
    createdAtEpochMs = createdAtEpochMs, updatedAtEpochMs = updatedAtEpochMs, deletedAtEpochMs = deletedAtEpochMs,
    unlinkedSavedMinor = unlinkedSavedMinor,
)

private fun VaultSavingsGoalDto.toEntity(now: Long) = SavingsGoalEntity(
    id = id, name = name, targetAmountMinor = targetAmountMinor, savedAmountMinor = savedAmountMinor,
    currency = currency, targetDateEpochMs = targetDateEpochMs, iconKey = iconKey, colorHex = colorHex,
    linkedAccountId = linkedAccountId, status = status,
    createdAtEpochMs = createdAtEpochMs.takeIf { it > 0L } ?: now,
    updatedAtEpochMs = updatedAtEpochMs.takeIf { it > 0L } ?: now,
    deletedAtEpochMs = deletedAtEpochMs,
    pendingSync = true,
    unlinkedSavedMinor = unlinkedSavedMinor,
)

private fun ShoppingListEntity.toBackupDto() = VaultShoppingListDto(
    id = id, title = title, defaultCategoryId = defaultCategoryId,
    lastConvertedTxId = lastConvertedTxId, lastConvertedSignature = lastConvertedSignature,
    createdAtEpochMs = createdAtEpochMs, updatedAtEpochMs = updatedAtEpochMs, deletedAtEpochMs = deletedAtEpochMs,
)

private fun VaultShoppingListDto.toEntity(now: Long) = ShoppingListEntity(
    id = id, title = title, defaultCategoryId = defaultCategoryId,
    createdAtEpochMs = createdAtEpochMs.takeIf { it > 0L } ?: now,
    updatedAtEpochMs = updatedAtEpochMs.takeIf { it > 0L } ?: now,
    deletedAtEpochMs = deletedAtEpochMs,
    pendingSync = true,
    lastConvertedTxId = lastConvertedTxId,
    lastConvertedSignature = lastConvertedSignature,
)

private fun ShoppingItemEntity.toBackupDto() = VaultShoppingItemDto(
    id = id, listId = listId, name = name, quantityLabel = quantityLabel,
    quantityValue = quantityValue, quantityUnit = quantityUnit,
    estimatedPriceMinor = estimatedPriceMinor, checked = checked,
    createdAtEpochMs = createdAtEpochMs, updatedAtEpochMs = updatedAtEpochMs, deletedAtEpochMs = deletedAtEpochMs,
)

private fun VaultShoppingItemDto.toEntity(now: Long): ShoppingItemEntity {
    val parsed = if (quantityValue == null && quantityUnit.isBlank() && quantityLabel.isNotBlank()) {
        com.ledgerflow.app.domain.ShoppingUnitCatalog.parseLegacyLabel(quantityLabel)
    } else {
        null
    }
    val resolvedQty = quantityValue ?: parsed?.quantityValue
    val resolvedUnit = quantityUnit.ifBlank { parsed?.quantityUnit.orEmpty() }
    val resolvedLabel = com.ledgerflow.app.domain.ShoppingUnitCatalog.formatQuantityLabel(
        resolvedQty,
        resolvedUnit,
        quantityLabel,
    )
    return ShoppingItemEntity(
        id = id, listId = listId, name = name, quantityLabel = resolvedLabel,
        quantityValue = resolvedQty, quantityUnit = resolvedUnit,
        estimatedPriceMinor = estimatedPriceMinor, checked = checked,
        createdAtEpochMs = createdAtEpochMs.takeIf { it > 0L } ?: now,
        updatedAtEpochMs = updatedAtEpochMs.takeIf { it > 0L } ?: now,
        deletedAtEpochMs = deletedAtEpochMs,
        pendingSync = true,
    )
}
