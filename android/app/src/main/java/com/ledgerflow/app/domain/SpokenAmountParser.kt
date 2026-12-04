package com.ledgerflow.app.domain

import java.math.BigDecimal

/** Splits a spoken phrase such as "250 Swiggy dinner" into an amount and a note. */
object SpokenAmountParser {
    // Digit groups of any width, so both 100,000 and 1,00,000 read as one number. "1.234" (a dot followed by
    // exactly three digits) is a thousands separator, not a 1.23 followed by a stray 4.
    private val amount = Regex(
        """(₹|\$|\brs\.?|\binr\b)?\s*(\d{1,3}(?:\.\d{3})+(?![\d.,])|\d+(?:,\d{2,3})*(?:\.\d{1,2})?(?!\d))""",
        RegexOption.IGNORE_CASE,
    )
    private val dotThousands = Regex("""\d{1,3}(?:\.\d{3})+""")
    private val leadingFiller = Regex("""^(?:for|on|at|to|spent|paid|got|received)\s+""", RegexOption.IGNORE_CASE)
    private val currencyWords = Regex("""\s*\b(?:rupees?|bucks?|inr)\b""", RegexOption.IGNORE_CASE)
    private val currencyAfter = Regex("""^\s*(?:rupees?|bucks?|inr|rs\b|dollars?)""", RegexOption.IGNORE_CASE)
    private val multiplier = Regex("""^\s*(thousand|k|lakhs?|lacs?|crores?)\b""", RegexOption.IGNORE_CASE)

    // A number followed by one of these is a quantity ("500 grams paneer"), not the price.
    private val quantityAfter = Regex(
        """^\s*(?:g|gm|gms|gram|grams|kg|kgs|kilo|kilos|kilograms?|mg|ml|l|lt|ltr|ltrs|litres?|liters?|km|kms|kilomet(?:er|re)s?|m|metres?|meters?|cm|miles?|min|mins|minutes?|hours?|hrs?|days?|pages?|pcs|pieces?|dozen|packets?|units?|%|st|nd|rd|th)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val months = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private val monthAfter = Regex("""^\s*(?:of\s+)?(?:$months)\b""", RegexOption.IGNORE_CASE)
    private val monthBefore = Regex("""\b(?:$months)\s*$""", RegexOption.IGNORE_CASE)

    private class Candidate(
        val value: BigDecimal,
        val range: IntRange,
        val namesMoney: Boolean,
        val notPrice: Boolean,
    )

    fun parse(spoken: String): Pair<String, String> {
        val original = spoken.trim()
        if (original.isBlank()) return "" to ""
        var clean = original
        var candidates = candidatesOf(clean)
        if (candidates.isEmpty()) {
            // "two hundred rupees": spell the numbers out only when no digits were said at all.
            val digits = SpokenNumberWords.toDigits(clean)
            if (digits != clean) {
                clean = digits
                candidates = candidatesOf(clean)
            }
        }
        // A number said with a currency is the money. Next best is a number that is not a quantity or a
        // date; of those the largest, since the others are usually counts ("2 coffees 300").
        val chosen = candidates.firstOrNull { it.namesMoney }
            ?: candidates.filter { !it.notPrice }.maxByOrNull { it.value }
            ?: candidates.maxByOrNull { it.value }
            ?: return "" to original
        val note = clean.removeRange(chosen.range)
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .replace(leadingFiller, "")
            .replace(currencyWords, "")
            .trim()
            .trim(',', '-', ' ')
        return chosen.value.stripTrailingZeros().toPlainString() to note
    }

    private fun candidatesOf(text: String): List<Candidate> =
        amount.findAll(text).mapNotNull { match -> candidate(text, match) }.toList()

    private fun candidate(text: String, match: MatchResult): Candidate? {
        val digits = match.groupValues[2]
        val plain = if (dotThousands.matches(digits)) digits.replace(".", "") else digits.replace(",", "")
        var value = plain.toBigDecimalOrNull() ?: return null
        var end = match.range.last + 1
        var multiplied = false
        multiplier.find(text.substring(end))?.let { word ->
            val factor = when {
                word.groupValues[1].startsWith("thousand", ignoreCase = true) -> 1_000L
                word.groupValues[1].equals("k", ignoreCase = true) -> 1_000L
                word.groupValues[1].startsWith("crore", ignoreCase = true) -> 10_000_000L
                else -> 100_000L
            }
            value = value.multiply(factor.toBigDecimal())
            end += word.range.last + 1
            multiplied = true
        }
        val after = text.substring(end)
        val namesMoney = match.groupValues[1].isNotEmpty() || currencyAfter.containsMatchIn(after)
        val notPrice = !namesMoney && !multiplied && (
            quantityAfter.containsMatchIn(after) || monthAfter.containsMatchIn(after) ||
                monthBefore.containsMatchIn(text.substring(0, match.range.first))
            )
        return Candidate(value, match.range.first until end, namesMoney, notPrice)
    }
}

/** Turns spelled-out numbers ("two hundred fifty", "five thousand") into digits. Up to 99 lakh. */
object SpokenNumberWords {
    private val small = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70,
        "eighty" to 80, "ninety" to 90,
    )
    private val scales = mapOf("hundred" to 100L, "thousand" to 1_000L, "lakh" to 100_000L, "lakhs" to 100_000L, "lac" to 100_000L, "lacs" to 100_000L)
    private val word = Regex("""[A-Za-z]+""")

    fun toDigits(text: String): String {
        val out = StringBuilder()
        var last = 0
        val tokens = word.findAll(text).toList()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i].value.lowercase()
            if (t !in small && t !in scales) { i++; continue }
            // Extend over a run of number words joined only by spaces / "and".
            var j = i
            var total = 0L
            var current = 0L
            var consumedAny = false
            while (j < tokens.size) {
                val w = tokens[j].value.lowercase()
                if (j > i) {
                    val gap = text.substring(tokens[j - 1].range.last + 1, tokens[j].range.first)
                    if (gap.isNotBlank() && gap.trim() != "-") break
                }
                if (w in small) { current += small.getValue(w); consumedAny = true }
                else if (w in scales) {
                    val s = scales.getValue(w)
                    if (s == 100L) current = (if (current == 0L) 1L else current) * 100L
                    else { total += (if (current == 0L) 1L else current) * s; current = 0L }
                    consumedAny = true
                } else if (w == "and" && j + 1 < tokens.size &&
                    (tokens[j + 1].value.lowercase() in small) && consumedAny) { /* "hundred and fifty" */ }
                else break
                j++
            }
            if (!consumedAny || j == i) { i++; continue }
            out.append(text, last, tokens[i].range.first).append(total + current)
            last = tokens[j - 1].range.last + 1
            i = j
        }
        out.append(text, last, text.length)
        return out.toString()
    }
}
