package com.ledgerflow.app.security

import android.os.SystemClock

enum class LockChange { DONE, NEEDS_REAUTH, PIN_TOO_SHORT }

/**
 * Session-side rules of the app lock: when it closes again, and that switching it off or replacing
 * the PIN needs the owner to prove who they are first. Kept out of the screen code so it can be tested.
 */
class AppLockController(
    private val vault: VaultStore,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private var backgroundedAtMs = 0L
    private var externalLaunchAtMs = 0L
    private var reauthAtMs = 0L

    /** [configChange] is true when the screen is only being recreated (rotation, language), not left. */
    fun onBackgrounded(configChange: Boolean = false) {
        if (!configChange) backgroundedAtMs = clock()
    }

    /** The app opened a system screen itself (file picker, share sheet, a settings page). */
    fun onExternalActivityLaunched() {
        externalLaunchAtMs = clock()
    }

    /** True when coming back should show the lock screen. Each trip out of sight is judged once. */
    fun shouldRelockOnReturn(state: VaultSessionState): Boolean {
        val relock = AppLockPolicy.shouldRelock(
            lockEnabled = state.appLockEnabled,
            autoLockSeconds = state.autoLockSeconds,
            backgroundedAtMs = backgroundedAtMs,
            nowMs = clock(),
            externalLaunchAtMs = externalLaunchAtMs,
        )
        backgroundedAtMs = 0L
        externalLaunchAtMs = 0L
        return relock
    }

    /** Checks the current PIN for a change of the lock. Wrong guesses count towards the same lockout as the lock screen. */
    fun reauthenticateWithPin(pin: String): PinAttempt {
        val result = vault.attemptPin(pin)
        if (result is PinAttempt.Success) markReauthenticated()
        return result
    }

    /** The phone's own biometric or screen-lock prompt succeeded. */
    fun markReauthenticated() {
        reauthAtMs = clock().coerceAtLeast(1L)
    }

    private fun mayChangeLock(): Boolean =
        !vault.read().appLockEnabled || AppLockPolicy.reauthStillValid(reauthAtMs, clock())

    fun configurePin(pin: String): LockChange {
        if (pin.length < 4) return LockChange.PIN_TOO_SHORT
        if (!mayChangeLock()) return LockChange.NEEDS_REAUTH
        vault.setPin(pin)
        reauthAtMs = 0L
        return LockChange.DONE
    }

    fun disable(): LockChange {
        if (!mayChangeLock()) return LockChange.NEEDS_REAUTH
        vault.update {
            it.copy(
                appLockEnabled = false,
                pinHashBase64 = null,
                pinSaltBase64 = null,
                pinIterations = LEGACY_PIN_ITERATIONS,
                pinFailedAttempts = 0,
                pinLockedUntilEpochMs = 0L,
                pinLockDurationMs = 0L,
            )
        }
        reauthAtMs = 0L
        return LockChange.DONE
    }
}
