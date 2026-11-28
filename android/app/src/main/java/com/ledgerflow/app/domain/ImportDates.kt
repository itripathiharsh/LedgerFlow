package com.ledgerflow.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

/** Reads the date spellings found in bank and app exports. Anything else is refused, never guessed. */
object ImportDates {
    /** How a file writes dates such as 03/04/2026. */
    enum class Order { DAY_FIRST, MONTH_FIRST }

    private val yearFirst = Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(.*)$""")
    private val yearLast = Regex("""^(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})(?!\d)(.*)$""")
    private val dayMonthName = Regex("""^(\d{1,2})(?:st|nd|rd|th)?[-/. ]\s*([A-Za-z]{3,9})\.?,?[-/. ]\s*(\d{4}|\d{2})(?!\d)(.*)$""")
    private val monthNameDay = Regex("""^([A-Za-z]{3,9})\.?[-/. ]\s*(\d{1,2})(?:st|nd|rd|th)?,?[-/. ]\s*(\d{4}|\d{2})(?!\d)(.*)$""")
    private val weekdayPrefix = Regex("""^(?:mon|tue|wed|thu|fri|sat|sun)[a-z]*,?\s+""", RegexOption.IGNORE_CASE)
    private val timeOfDay = Regex("""^[T,\s]*(?:at\s+)?(\d{1,2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?\s*([AaPp]\.?[Mm]\.?)?""")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /**
     * Decides the order for a whole file: a value above 12 in either position settles it. A file with
     * no such value is read with [fallback].
     */
    fun detectOrder(rawDates: List<String>, fallback: Order = Order.DAY_FIRST): Order {
        var dayFirst = 0
        var monthFirst = 0
        for (raw in rawDates) {
            val match = yearLast.find(raw.trim().replace(weekdayPrefix, "")) ?: continue
            val first = match.groupValues[1].toInt()
            val second = match.groupValues[2].toInt()
            if (first > 12 && second <= 12) dayFirst++
            if (second > 12 && first <= 12) monthFirst++
        }
        return when {
            dayFirst > monthFirst -> Order.DAY_FIRST
            monthFirst > dayFirst -> Order.MONTH_FIRST
            else -> fallback
        }
    }

    fun parseOrNull(raw: String, order: Order = Order.DAY_FIRST, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        text.toLongOrNull()?.let { number ->
            return when {
                number >= 1_000_000_000_000L -> number
                number in 1_000_000_000L..9_999_999_999L -> number * 1000L
                // Compact form such as 20261128.
                number in 19_000_101L..29_991_231L && text.length == 8 -> epoch(
                    (number / 10_000).toInt(), ((number / 100) % 100).toInt(), (number % 100).toInt(), "", zone,
                )
                else -> null
            }
        }
        runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(text).toEpochMilli() }

        val value = text.replace(weekdayPrefix, "")
        yearFirst.find(value)?.let { m ->
            val (year, month, day, rest) = m.destructured
            return epoch(year.toInt(), month.toInt(), day.toInt(), rest, zone)
        }
        yearLast.find(value)?.let { m ->
            val (first, second, year, rest) = m.destructured
            val a = first.toInt()
            val b = second.toInt()
            // A value above 12 can only be the day, whatever the rest of the file does.
            val dayIsFirst = when {
                a > 12 -> true
                b > 12 -> false
                else -> order == Order.DAY_FIRST
            }
            return epoch(fullYear(year), if (dayIsFirst) b else a, if (dayIsFirst) a else b, rest, zone)
        }
        dayMonthName.find(value)?.let { m ->
            val (day, name, year, rest) = m.destructured
            return monthNumber(name)?.let { epoch(fullYear(year), it, day.toInt(), rest, zone) }
        }
        monthNameDay.find(value)?.let { m ->
            val (name, day, year, rest) = m.destructured
            return monthNumber(name)?.let { epoch(fullYear(year), it, day.toInt(), rest, zone) }
        }
        return null
    }

    private fun fullYear(raw: String): Int = raw.toInt().let { if (raw.length == 2) 2000 + it else it }

    private fun monthNumber(name: String): Int? {
        val index = months.indexOf(name.lowercase(Locale.US).take(3))
        return if (index >= 0) index + 1 else null
    }

    private fun epoch(year: Int, month: Int, day: Int, rest: String, zone: ZoneId): Long? = runCatching {
        val time = timeOfDay.find(rest.trim())?.let { m ->
            var hour = m.groupValues[1].toInt()
            val marker = m.groupValues[4].lowercase(Locale.US)
            if (marker.startsWith("p") && hour < 12) hour += 12
            if (marker.startsWith("a") && hour == 12) hour = 0
            LocalTime.of(hour, m.groupValues[2].toInt(), m.groupValues[3].ifEmpty { "0" }.toInt())
        } ?: LocalTime.MIDNIGHT
        LocalDateTime.of(LocalDate.of(year, month, day), time).atZone(zone).toInstant().toEpochMilli()
    }.getOrNull()
}
