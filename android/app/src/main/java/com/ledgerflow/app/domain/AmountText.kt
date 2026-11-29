package com.ledgerflow.app.domain

import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Reads numbers that may write the decimal point as a comma (12,50) or group thousands with commas
 * or dots (1,00,000 or 1.234,56). Both returned forms use "." as the only separator.
 */
object AmountText {
    private val dotGrouped = Regex("""^-?\d{1,3}(?:\.\d{3})+,\d*$""")
    private val loneComma = Regex("""^-?\d*,\d{1,2}$""")

    /** A number as payment alerts write it, for use inside a larger pattern. */
    const val ALERT_NUMBER =
        """(?:\d{1,3}(?:\.\d{3})+(?:,\d{1,2})?(?!\d)|\d+,\d(?!\d)|\d+(?:,\d{2,3})*(?:\.\d{1,2})?)"""
    private val alertDotGrouped = Regex("""^\d{1,3}(?:\.\d{3})+(?:,\d{1,2})?$""")

    /** Whether this phone writes 12,50 rather than 12.50. */
    fun localeUsesDecimalComma(locale: Locale = Locale.getDefault()): Boolean =
        DecimalFormatSymbols.getInstance(locale).decimalSeparator == ','

    /**
     * Normalises what a person typed or pasted into an amount box. [wholeUnitsOnly] is for
     * currencies without minor units, where a comma can only be grouping.
     */
    fun normalizeTyped(raw: String, decimalComma: Boolean, wholeUnitsOnly: Boolean = false): String {
        val text = raw.replace(" ", "").replace(" ", "")
        if (',' !in text) return text
        return when {
            dotGrouped.matches(text) -> text.replace(".", "").replace(',', '.')
            wholeUnitsOnly || '.' in text || text.count { it == ',' } > 1 -> text.replace(",", "")
            decimalComma || loneComma.matches(text) -> text.replace(',', '.')
            else -> text.replace(",", "")
        }
    }

    /** A number matched by [ALERT_NUMBER]. A final group of one or two digits is the decimal part. */
    fun fromAlert(number: String): String {
        if (alertDotGrouped.matches(number)) return number.replace(".", "").replace(',', '.')
        val tail = number.substringAfterLast(',', "")
        return if ('.' !in number && tail.length in 1..2) {
            number.substringBeforeLast(',').replace(",", "") + "." + tail
        } else {
            number.replace(",", "")
        }
    }
}
