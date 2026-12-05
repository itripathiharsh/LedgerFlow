package com.ledgerflow.app.security

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

@Serializable
data class VaultSessionState(
    val userId: String? = null,
    val lastCloudUserId: String? = null,
    val userEmail: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val lastSyncEpochMs: Long = 0L,
    val lastSyncWatermarkIso: String? = null,
    // Server-assigned change marker; null until the cloud schema provides one.
    val lastServerCursorIso: String? = null,
    // Set when an upload had to drop detail columns because the cloud schema predates them.
    val cloudDetailColumnsMissing: Boolean = false,
    val baseCurrency: String = "USD",
    val appLockEnabled: Boolean = false,
    val autoLockSeconds: Int = 10,
    /** Lets an enrolled fingerprint (or face) open the lock screen as well as the PIN. On unless the user turns it off. */
    val biometricUnlock: Boolean = true,
    val blurInSwitcher: Boolean = true,
    val payAndTrackEnabled: Boolean = true,
    val notificationDisclosureAccepted: Boolean = false,
    val hideBalances: Boolean = false,
    val showWidgetsOnLockScreen: Boolean = false,
    val widgetListSelections: Map<String, String> = emptyMap(),
    val pinHashBase64: String? = null,
    val pinSaltBase64: String? = null,
    // PBKDF2 rounds the stored hash was made with; 10,000 is what versions before 2.3 always used.
    val pinIterations: Int = LEGACY_PIN_ITERATIONS,
    val pinFailedAttempts: Int = 0,
    val pinLockedUntilEpochMs: Long = 0L,
    // The wait is timed on the phone's running clock, which changing the date does not move.
    val pinLockStartedElapsedMs: Long = 0L,
    val pinLockDurationMs: Long = 0L,
    val dismissedUpdateVersionCode: Long = 0L,
    val lastUpdateCheckEpochMs: Long = 0L,
    val cachedUpdateJson: String? = null,
    val pendingUpdateRelaunch: Boolean = false,
    val pendingUpdateVersionName: String? = null,
    // When pendingUpdateRelaunch was set; the mark expires if the installer never reports back.
    val pendingUpdateSinceEpochMs: Long = 0L,
    val justUpdatedVersionName: String? = null,
    val pendingInstallResumeVersionCode: Long = 0L,
    val cachedFxRatesJson: String? = null,
    val cachedFxDate: String? = null,
    // When the cached rates were fetched and where from; lets the app say how old they are.
    val cachedFxFetchedEpochMs: Long = 0L,
    val cachedFxSource: String? = null,
    val lastFxAttemptEpochMs: Long = 0L,
    // Why the last sync did not finish cleanly (rows the cloud refused, edits it ignored); null when clean.
    val lastSyncIssue: String? = null,
    val onboardingCompleted: Boolean = false,
    val userName: String = "",
    val themeMode: String = "SYSTEM", // SYSTEM, LIGHT, FLOW_DARK, PREMIUM_DARK (see ThemeModes)
    // Notifications are off until the user asks for them.
    val nudgesEnabled: Boolean = false,
    val nudgeDues: Boolean = true,
    val nudgeBudgets: Boolean = true,
    val nudgeCaptured: Boolean = true,
    val nudgeWeekly: Boolean = true,
    val nudgeIdle: Boolean = true,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 8,
    /** A NudgeVoice name; blank picks one from the language and currency. */
    val nudgeVoice: String = "",
    val reminderOfferDismissed: Boolean = false,
    /** Language tag chosen in the app; blank follows the phone. */
    val appLanguage: String = "",
    /** The user's own UPI id, for asking friends to pay. */
    val myUpiId: String = "",
    val autoBackupFolder: String = "",
    val autoBackupPassphrase: String = "",
    val autoBackupAtEpochMs: Long = 0L,
    val autoBackupError: String = "",
    val autoBackupDigest: String = "",
    /** Forecast stories already opened, as "story:yyyy-mm-dd". */
    val seenStories: Set<String> = emptySet(),
)

const val LEGACY_PIN_ITERATIONS = 10_000

sealed interface PinAttempt {
    data object Success : PinAttempt
    data class Wrong(val attemptsBeforeDelay: Int) : PinAttempt
    data class LockedOut(val untilEpochMs: Long) : PinAttempt
}

object PinPolicy {
    const val FREE_ATTEMPTS = 5
    private const val FIRST_DELAY_MS = 30_000L
    private const val MAX_DELAY_MS = 15 * 60_000L

    /** Wait imposed after the given number of consecutive wrong PINs. */
    fun lockoutMs(failures: Int): Long =
        if (failures < FREE_ATTEMPTS) 0L
        else (FIRST_DELAY_MS shl (failures - FREE_ATTEMPTS).coerceAtMost(10)).coerceAtMost(MAX_DELAY_MS)
}

interface VaultKeyProvider {
    fun getOrCreateSecretKey(): SecretKey
}

class AndroidKeyStoreProvider(
    private val alias: String = "ledgerflow_vault_aes256_gcm",
) : VaultKeyProvider {
    override fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}

class VaultCryptoEngine(
    private val keyProvider: VaultKeyProvider,
) {
    fun encryptBytes(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return byteArrayOf(iv.size.toByte()) + iv + ciphertext
    }

    fun decryptBytes(payload: ByteArray): ByteArray {
        require(payload.size > 13) { "Corrupted encrypted vault blob" }
        val ivLen = payload[0].toInt() and 0xFF
        require(ivLen in 12..16 && payload.size > 1 + ivLen) { "Invalid GCM IV length" }
        val iv = payload.copyOfRange(1, 1 + ivLen)
        val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    companion object {
        private val random = SecureRandom()

        fun generateSalt(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

        /** Rounds used for newly set PINs. Older hashes keep the count saved beside them. */
        const val PIN_ITERATIONS = 120_000

        fun hashPin(pin: String, salt: ByteArray, iterations: Int = PIN_ITERATIONS): ByteArray {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
            return factory.generateSecret(spec).encoded
        }

        fun verifyPin(
            pin: String,
            saltBase64: String,
            expectedHashBase64: String,
            iterations: Int = PIN_ITERATIONS,
        ): Boolean {
            val salt = Base64.getDecoder().decode(saltBase64)
            val expected = Base64.getDecoder().decode(expectedHashBase64)
            val actual = hashPin(pin, salt, iterations)
            return MessageDigest.isEqual(actual, expected)
        }
    }
}

class VaultStore(context: Context) {
    private val appContext = context.applicationContext
    private val vaultFile = File(appContext.filesDir, "ledgerflow_vault.enc")
    private val engine = VaultCryptoEngine(AndroidKeyStoreProvider())
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * The settings, or, when the vault file cannot be read, a locked and read-only stand-in.
     * An unreadable vault is never replaced: [update] leaves the file alone until the user
     * asks for [resetUnreadableVault], and reading is tried again each time in case the
     * failure was passing (a key store that was busy after an update, for instance).
     */
    fun read(): VaultSessionState = synchronized(processLock) {
        val fileKey = vaultFile.absolutePath
        cachedStates[fileKey]?.let { return it }
        if (!vaultFile.exists()) {
            unreadableFiles.remove(fileKey)
            return VaultSessionState().also { cachedStates[fileKey] = it }
        }
        return try {
            val raw = vaultFile.readBytes()
            val plain = engine.decryptBytes(raw).decodeToString()
            json.decodeFromString(VaultSessionState.serializer(), plain).also {
                unreadableFiles.remove(fileKey)
                cachedStates[fileKey] = it
            }
        } catch (_: Exception) {
            unreadableFiles.add(fileKey)
            keepCorruptCopy()
            UNREADABLE_STAND_IN
        }
    }

    /** Keeps the first unreadable copy for recovery; never overwrites it. */
    private fun keepCorruptCopy() {
        val corruptCopy = File(vaultFile.parentFile, CORRUPT_NAME)
        if (!corruptCopy.exists()) runCatching { vaultFile.copyTo(corruptCopy, overwrite = false) }
    }

    /** True while the vault file exists but cannot be decrypted or parsed. */
    fun isUnreadable(): Boolean = synchronized(processLock) {
        read()
        vaultFile.absolutePath in unreadableFiles
    }

    /** The user's explicit choice to start over. The unreadable file stays beside it as a .corrupt copy. */
    fun resetUnreadableVault(): VaultSessionState = synchronized(processLock) {
        val fileKey = vaultFile.absolutePath
        if (vaultFile.exists() && fileKey in unreadableFiles) {
            keepCorruptCopy()
            vaultFile.delete()
        }
        unreadableFiles.remove(fileKey)
        cachedStates.remove(fileKey)
        read()
    }

    fun update(transform: (VaultSessionState) -> VaultSessionState): VaultSessionState = synchronized(processLock) {
        val prev = read()
        // Writing over an unreadable vault would destroy the PIN, the base currency and the cloud session.
        if (vaultFile.absolutePath in unreadableFiles) return prev
        val next = transform(prev)
        val written = runCatching {
            val bytes = json.encodeToString(VaultSessionState.serializer(), next).encodeToByteArray()
            val encrypted = engine.encryptBytes(bytes)
            val tmp = File(vaultFile.parentFile, "ledgerflow_vault.enc.tmp")
            tmp.writeBytes(encrypted)
            try {
                Files.move(
                    tmp.toPath(), vaultFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                Files.move(tmp.toPath(), vaultFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.isSuccess
        // A full disk or a busy key store must not crash a receiver or worker: the old settings stay.
        if (!written) return prev
        cachedStates[vaultFile.absolutePath] = next
        if (
            prev.themeMode != next.themeMode ||
            prev.hideBalances != next.hideBalances ||
            prev.showWidgetsOnLockScreen != next.showWidgetsOnLockScreen ||
            prev.baseCurrency != next.baseCurrency ||
            prev.widgetListSelections != next.widgetListSelections
        ) {
            runCatching { com.ledgerflow.app.widget.LedgerWidgetCoordinator.requestRefresh(appContext) }
        }
        return next
    }

    fun setPin(pin: String): VaultSessionState {
        val salt = VaultCryptoEngine.generateSalt()
        val hash = VaultCryptoEngine.hashPin(pin, salt)
        return update {
            it.copy(
                pinFailedAttempts = 0,
                pinLockedUntilEpochMs = 0L,
                pinLockDurationMs = 0L,
                appLockEnabled = true,
                pinSaltBase64 = Base64.getEncoder().encodeToString(salt),
                pinHashBase64 = Base64.getEncoder().encodeToString(hash),
                pinIterations = VaultCryptoEngine.PIN_ITERATIONS,
            )
        }
    }

    fun checkPin(pin: String): Boolean {
        val s = read()
        val salt = s.pinSaltBase64 ?: return false
        val hash = s.pinHashBase64 ?: return false
        return VaultCryptoEngine.verifyPin(pin, salt, hash, s.pinIterations)
    }

    /** Checks a PIN, slowing down guessing: after several misses each further one waits longer. */
    fun attemptPin(
        pin: String,
        nowMs: Long = System.currentTimeMillis(),
        elapsedMs: Long = SystemClock.elapsedRealtime(),
    ): PinAttempt {
        val state = read()
        val remaining = pinWaitRemainingMs(state, nowMs, elapsedMs)
        if (remaining > 0L) return PinAttempt.LockedOut(nowMs + remaining)
        if (checkPin(pin)) {
            update { it.copy(pinFailedAttempts = 0, pinLockedUntilEpochMs = 0L, pinLockDurationMs = 0L) }
            return PinAttempt.Success
        }
        val failures = state.pinFailedAttempts + 1
        val duration = PinPolicy.lockoutMs(failures)
        val lockedUntil = if (duration > 0L) nowMs + duration else 0L
        update {
            it.copy(
                pinFailedAttempts = failures,
                pinLockedUntilEpochMs = lockedUntil,
                pinLockStartedElapsedMs = elapsedMs,
                pinLockDurationMs = duration,
            )
        }
        return if (lockedUntil > 0L) {
            PinAttempt.LockedOut(lockedUntil)
        } else {
            PinAttempt.Wrong(PinPolicy.FREE_ATTEMPTS - failures)
        }
    }

    private fun pinWaitRemainingMs(state: VaultSessionState, nowMs: Long, elapsedMs: Long): Long {
        // A wait saved by an earlier version only recorded when it ends.
        if (state.pinLockDurationMs <= 0L) return (state.pinLockedUntilEpochMs - nowMs).coerceAtLeast(0L)
        val waited = elapsedMs - state.pinLockStartedElapsedMs
        if (waited >= 0L) return (state.pinLockDurationMs - waited).coerceAtLeast(0L)
        // The running clock restarted with the phone, so the wait starts over.
        update { it.copy(pinLockStartedElapsedMs = elapsedMs) }
        return state.pinLockDurationMs
    }

    fun clearAuth(): VaultSessionState = update {
        it.copy(userId = null, userEmail = null, accessToken = null, refreshToken = null)
    }

    fun resetSyncAndCloudState(): VaultSessionState = update {
        it.copy(
            userId = null,
            lastCloudUserId = null,
            accessToken = null,
            refreshToken = null,
            lastSyncEpochMs = 0L,
            lastSyncWatermarkIso = null,
            cloudDetailColumnsMissing = false,
            lastServerCursorIso = null,
            lastSyncIssue = null,
            hideBalances = false,
        )
    }

    companion object {
        private val processLock = Any()
        private val cachedStates = mutableMapOf<String, VaultSessionState>()
        private val unreadableFiles = mutableSetOf<String>()
        private const val CORRUPT_NAME = "ledgerflow_vault.enc.corrupt"

        // Locked with balances hidden, so a vault that cannot be read never opens the app (or a widget screen) up.
        private val UNREADABLE_STAND_IN = VaultSessionState(appLockEnabled = true, hideBalances = true)

        internal fun clearCacheForTests() {
            synchronized(processLock) { cachedStates.clear(); unreadableFiles.clear() }
        }
    }
}
