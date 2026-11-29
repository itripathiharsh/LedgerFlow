package com.ledgerflow.app.domain

import java.math.BigDecimal

/** Splits a spoken phrase such as "250 Swiggy dinner" into an amount and a note. */
object SpokenAmountParser {
    // Digit groups of any width, so both 100,000 and 1,00,000 read as one number.
    private val amount = Regex("""(₹|\$|\brs\.?|\binr\b)?\s*(\d+(?:,\d{2,3})*(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
    private val leadingFiller = Regex("""^(?:for|on|at|to|spent|paid|got|received)\s+""", RegexOption.IGNORE_CASE)
    private val currencyWords = Regex("""\s*\b(?:rupees?|bucks?|inr)\b""", RegexOption.IGNORE_CASE)
    private val currencyAfter = Regex("""^\s*(?:rupees?|bucks?|inr|rs\b|dollars?)""", RegexOption.IGNORE_CASE)
    private val multiplier = Regex("""^\s*(thousand|lakhs?|lacs?|crores?)\b""", RegexOption.IGNORE_CASE)

    private class Candidate(val value: BigDecimal, val range: IntRange, val namesMoney: Boolean)

    fun parse(spoken: String): Pair<String, String> {
        val clean = spoken.trim()
        if (clean.isBlank()) return "" to ""
        val candidates = amount.findAll(clean).mapNotNull { match -> candidate(clean, match) }.toList()
        // A number said with a currency is the money. Otherwise it is the largest one, since the
        // others are usually quantities ("2 coffees 300").
        val chosen = candidates.firstOrNull { it.namesMoney }
            ?: candidates.maxByOrNull { it.value }
            ?: return "" to clean
        val note = clean.removeRange(chosen.range)
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .replace(leadingFiller, "")
            .replace(currencyWords, "")
            .trim()
            .trim(',', '-', ' ')
        return chosen.value.stripTrailingZeros().toPlainString() to note
    }

    private fun candidate(text: String, match: MatchResult): Candidate? {
        var value = match.groupValues[2].replace(",", "").toBigDecimalOrNull() ?: return null
        var end = match.range.last + 1
        multiplier.find(text.substring(end))?.let { word ->
            val factor = when {
                word.groupValues[1].startsWith("thousand", ignoreCase = true) -> 1_000L
                word.groupValues[1].startsWith("crore", ignoreCase = true) -> 10_000_000L
                else -> 100_000L
            }
            value = value.multiply(factor.toBigDecimal())
            end += word.range.last + 1
        }
        val namesMoney = match.groupValues[1].isNotEmpty() || currencyAfter.containsMatchIn(text.substring(end))
        return Candidate(value, match.range.first until end, namesMoney)
    }
}
