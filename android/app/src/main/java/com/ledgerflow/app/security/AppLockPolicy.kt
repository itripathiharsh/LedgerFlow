package com.ledgerflow.app.security

/** When the app lock closes again after the app has been out of sight. */
object AppLockPolicy {
    /** How long a trip to a system screen the app opened itself (file picker, share sheet, settings) may take. */
    const val EXTERNAL_TRIP_GRACE_MS = 2 * 60_000L

    /** A system screen counts as the reason for leaving only if it was opened this soon before the app stopped. */
    private const val LAUNCH_TO_STOP_MS = 10_000L

    /**
     * Whether coming back to the app should show the lock screen.
     *
     * @param backgroundedAtMs when the app went out of sight (running clock), or 0 if it did not (a rotation or
     *   a language change recreates the screen without ever leaving the app).
     * @param externalLaunchAtMs when the app last opened a system screen itself, or 0.
     */
    fun shouldRelock(
        lockEnabled: Boolean,
        autoLockSeconds: Int,
        backgroundedAtMs: Long,
        nowMs: Long,
        externalLaunchAtMs: Long = 0L,
    ): Boolean {
        if (!lockEnabled || backgroundedAtMs <= 0L) return false
        var allowedMs = autoLockSeconds.coerceAtLeast(0) * 1000L
        val openedBeforeLeaving = externalLaunchAtMs in 1L..backgroundedAtMs &&
            backgroundedAtMs - externalLaunchAtMs <= LAUNCH_TO_STOP_MS
        if (openedBeforeLeaving) allowedMs = maxOf(allowedMs, EXTERNAL_TRIP_GRACE_MS)
        return nowMs - backgroundedAtMs >= allowedMs
    }

    /** How long a PIN or screen-lock confirmation for changing the lock stays valid. */
    const val REAUTH_WINDOW_MS = 60_000L

    fun reauthStillValid(reauthAtMs: Long, nowMs: Long): Boolean =
        reauthAtMs > 0L && nowMs - reauthAtMs in 0L..REAUTH_WINDOW_MS
}
