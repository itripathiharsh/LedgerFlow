package com.ledgerflow.app.domain

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Reads the date a pasted bank alert names, so an SMS pasted the next day is not filed as today.
 * Only unambiguous forms count (a month name, ISO order, or a day above 12); anything else, a date
 * in the future or one older than [MAX_AGE_DAYS] is ignored and the caller keeps its own time.
 */
object AlertDate {
    const val MAX_AGE_DAYS = 60L

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val monthNamed = Regex("""(?i)\b(\d{1,2})(?:st|nd|rd|th)?[\s\-/.,]+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[\s\-/.,]+(\d{4}|\d{2})\b""")
    private val isoOrder = Regex("""\b(20\d{2})-(\d{2})-(\d{2})\b""")
    private val numeric = Regex("""\b(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{4}|\d{2})\b""")

    /** The alert's date as epoch millis (midday local time), or null when it names none that can be trusted. */
    fun parse(text: String, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val found: LocalDate? = monthNamed.find(text)?.let { m ->
            val month = months.indexOf(m.groupValues[2].lowercase(Locale.US)) + 1
            build(year(m.groupValues[3]), month, m.groupValues[1].toInt())
        } ?: isoOrder.find(text)?.let { m ->
            build(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        } ?: numeric.find(text)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            when {
                a > 12 && b in 1..12 -> build(year(m.groupValues[3]), b, a)
                b > 12 && a in 1..12 -> build(year(m.groupValues[3]), a, b)
                else -> null // 03/04/2026 reads differently in different countries
            }
        }
        val date = found ?: return null
        if (date.isAfter(today) || date.isBefore(today.minusDays(MAX_AGE_DAYS))) return null
        if (date == today) return null // today: the time of the paste is as good as any
        return date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    private fun year(raw: String): Int = if (raw.length == 2) 2000 + raw.toInt() else raw.toInt()

    private fun build(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()
}
