package com.ledgerflow.app.ui

import android.content.Context

/** Keeps the weekly spending cap the user chose on this phone. It is a personal goal, so it is not synced. */
class ChallengeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ledgerflow_challenges", Context.MODE_PRIVATE)

    /** The cap in minor units of the base currency, or 0 when none is set. */
    fun weeklyCapMinor(): Long = prefs.getLong(KEY_WEEKLY_CAP, 0L)

    fun setWeeklyCapMinor(minor: Long) {
        prefs.edit().putLong(KEY_WEEKLY_CAP, minor.coerceAtLeast(0L)).apply()
    }

    private companion object {
        const val KEY_WEEKLY_CAP = "weekly_cap_minor"
    }
}
