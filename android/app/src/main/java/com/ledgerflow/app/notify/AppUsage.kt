package com.ledgerflow.app.notify

import android.content.Context

/**
 * When the user last had the app open, so the come-back reminder knows how long they have been away.
 * Kept in its own small preferences file, on this phone only (it is not synced or backed up).
 */
object AppUsage {
    private const val FILE = "ledgerflow_usage"
    private const val KEY = "last_opened_ms"

    fun markOpened(context: Context, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putLong(KEY, nowMs).apply()
    }

    /** The last time the app was in front, or when it was installed or updated if that was never recorded. */
    fun lastOpenedAtMs(context: Context): Long? {
        val stored = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getLong(KEY, 0L)
        if (stored > 0L) return stored
        return runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrNull()?.takeIf { it > 0L }
    }
}
