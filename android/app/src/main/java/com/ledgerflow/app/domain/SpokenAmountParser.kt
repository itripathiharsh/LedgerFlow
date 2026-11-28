package com.ledgerflow.app.domain

/** Splits a spoken phrase such as "250 Swiggy dinner" into an amount and a note. */
object SpokenAmountParser {
    // Digit groups of any width, so both 100,000 and 1,00,000 read as one number.
    private val amount = Regex("""(?:₹|rs\.?|inr|\$)?\s*(\d+(?:,\d{2,3})*(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
    private val leadingFiller = Regex("""^(?:for|on|at|to|spent|paid|got|received)\s+""", RegexOption.IGNORE_CASE)
    private val currencyWords = Regex("""\s*\b(?:rupees?|bucks?|inr)\b""", RegexOption.IGNORE_CASE)
    private val multiplier = Regex("""^\s*(thousand|lakhs?|lacs?|crores?)\b""", RegexOption.IGNORE_CASE)

    fun parse(spoken: String): Pair<String, String> {
        val clean = spoken.trim()
        if (clean.isBlank()) return "" to ""
        val match = amount.find(clean) ?: return "" to clean
        var value = match.groupValues[1].replace(",", "").toBigDecimalOrNull() ?: return "" to clean
        var end = match.range.last + 1
        multiplier.find(clean.substring(end))?.let { word ->
            val factor = when {
                word.groupValues[1].startsWith("thousand", ignoreCase = true) -> 1_000L
                word.groupValues[1].startsWith("crore", ignoreCase = true) -> 10_000_000L
                else -> 100_000L
            }
            value = value.multiply(factor.toBigDecimal())
            end += word.range.last + 1
        }
        val note = clean.removeRange(match.range.first, end)
            .trim()
            .replace(leadingFiller, "")
            .replace(currencyWords, "")
            .trim()
            .trim(',', '-', ' ')
        return value.stripTrailingZeros().toPlainString() to note
    }
}
