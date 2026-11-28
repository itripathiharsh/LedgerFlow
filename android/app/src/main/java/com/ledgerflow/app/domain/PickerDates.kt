package com.ledgerflow.app.domain

import java.util.Calendar
import java.util.TimeZone

/**
 * Conversions for the Material date picker, which speaks in UTC midnights, while records are kept as
 * moments in the phone's own time zone.
 */
object PickerDates {
    private val utc: TimeZone get() = TimeZone.getTimeZone("UTC")

    /** UTC midnight of the local calendar day containing [epochMs]. */
    fun toPickerMillis(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val local = Calendar.getInstance(zone).apply { timeInMillis = epochMs }
        return Calendar.getInstance(utc).apply {
            clear()
            set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    /** [originalMs] moved to the day the picker returned, keeping its time of day. */
    fun applyDate(originalMs: Long, pickedUtcMs: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val picked = Calendar.getInstance(utc).apply { timeInMillis = pickedUtcMs }
        return Calendar.getInstance(zone).apply {
            timeInMillis = originalMs
            set(picked.get(Calendar.YEAR), picked.get(Calendar.MONTH), picked.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    fun applyTime(originalMs: Long, hour: Int, minute: Int, zone: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = originalMs
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }.timeInMillis
}
