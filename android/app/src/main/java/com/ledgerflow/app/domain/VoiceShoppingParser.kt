package com.ledgerflow.app.domain

import java.util.Locale

data class ParsedShoppingItem(
    val name: String,
    val quantityLabel: String = "1",
) {
    val displayLabel: String
        get() = formatDisplay(name, quantityLabel)

    companion object {
        fun formatDisplay(name: String, quantityLabel: String): String {
            val cleanName = name.trim()
            val cleanQty = quantityLabel.trim()
            return when {
                cleanName.isBlank() -> ""
                cleanQty.isBlank() || cleanQty == "1" -> cleanName
                else -> "$cleanQty $cleanName"
            }
        }
    }
}

/**
 * Local deterministic parser converting spoken or typed multi-item shopping sentences such as
 * `"2 kg atta, milk, 500g paneer"` or `"add 3 dozen eggs and coffee"` into structured shopping items.
 */
object VoiceShoppingParser {

    private val wordNumbers = mapOf(
        "a" to "1",
        "an" to "1",
        "one" to "1",
        "two" to "2",
        "three" to "3",
        "four" to "4",
        "five" to "5",
        "six" to "6",
        "seven" to "7",
        "eight" to "8",
        "nine" to "9",
        "ten" to "10",
        "eleven" to "11",
        "twelve" to "12",
        "thirteen" to "13",
        "fourteen" to "14",
        "fifteen" to "15",
        "sixteen" to "16",
        "seventeen" to "17",
        "eighteen" to "18",
        "nineteen" to "19",
        "twenty" to "20",
        "thirty" to "30",
        "forty" to "40",
        "fifty" to "50",
        "half" to "0.5",
        "quarter" to "0.25",
    )

    private val unitMap = mapOf(
        "kg" to "kg",
        "kgs" to "kg",
        "kilo" to "kg",
        "kilos" to "kg",
        "kilogram" to "kg",
        "kilograms" to "kg",
        "g" to "g",
        "gm" to "g",
        "gms" to "g",
        "gram" to "g",
        "grams" to "g",
        "l" to "L",
        "lt" to "L",
        "ltr" to "L",
        "ltrs" to "L",
        "liter" to "L",
        "liters" to "L",
        "litre" to "L",
        "litres" to "L",
        "ml" to "ml",
        "milliliter" to "ml",
        "milliliters" to "ml",
        "millilitre" to "ml",
        "millilitres" to "ml",
        "pc" to "pcs",
        "pcs" to "pcs",
        "piece" to "pcs",
        "pieces" to "pcs",
        "no" to "pcs",
        "nos" to "pcs",
        "unit" to "pcs",
        "units" to "pcs",
        "dozen" to "dozen",
        "doz" to "dozen",
        "dz" to "dozen",
        "pack" to "pack",
        "packs" to "pack",
        "pkt" to "pack",
        "pkts" to "pack",
        "packet" to "pack",
        "packets" to "pack",
        "bag" to "bag",
        "bags" to "bag",
        "box" to "box",
        "boxes" to "box",
        "bottle" to "bottle",
        "bottles" to "bottle",
        "jar" to "jar",
        "jars" to "jar",
        "can" to "can",
        "cans" to "can",
        "loaf" to "loaf",
        "loaves" to "loaf",
        "bunch" to "bunch",
        "bunches" to "bunch",
        "tray" to "tray",
        "trays" to "tray",
        "sachet" to "sachet",
        "sachets" to "sachet",
    )

    private val unitAlternation = unitMap.keys.sortedByDescending { it.length }.joinToString("|")
    private val numberWordAlternation = wordNumbers.keys.filter { it != "half" && it != "quarter" }
        .sortedByDescending { it.length }.joinToString("|")

    // Well-known pairs that are one item, not two joined by "and".
    private val protectedPairs = listOf(
        "mac and cheese", "bread and butter", "salt and pepper", "fish and chips", "rice and beans",
        "peanut butter and jelly", "chips and salsa", "pav and bhaji",
    )
    private const val AND_GLUE = '\u0001'

    private val leadingFillerRegex = Regex(
        """(?i)^(?:please\s+|hey\s+ledgerflow\s+|(?:can|could)\s+you\s+(?:please\s+)?)?(?:(?:i|we)\s+(?:need|want)(?:\s+to\s+(?:buy|get))?|add|buy|get|need|pick\s+up|remember\s+to\s+buy|put)\s+"""
    )

    private val trailingFillerRegex = Regex(
        """(?i)\s+(?:to\s+(?:my\s+|the\s+|our\s+)?(?:[a-z]+\s+)?list|on\s+(?:the\s+|my\s+)?list|in\s+(?:my\s+)?cart|please)$"""
    )

    private val delimiterRegex = Regex(
        """(?i)(?:[,\n;•&]+|\s+(?:and|also|plus|then)\s+)"""
    )

    private val leadingAttachedQtyRegex = Regex(
        """(?i)^(\d+(?:\.\d+)?)\s*($unitAlternation)?\b\s*(?:of\s+)?(.+)$"""
    )

    private val leadingWordQtyRegex = Regex(
        """(?i)^($numberWordAlternation|half|quarter)\s+($unitAlternation)?\b\s*(?:of\s+)?(.+)$"""
    )

    private val leadingStandaloneWordQtyRegex = Regex(
        """(?i)^($numberWordAlternation|half|quarter)\s+(?:of\s+)?(.+)$"""
    )

    // "tomatoes one kg", "milk two litres": the quantity comes last, spoken as a word.
    private val trailingWordQtyRegex = Regex(
        """(?i)^(.+?)\s+($numberWordAlternation)\s+($unitAlternation)$"""
    )

    private val trailingQtyRegex = Regex(
        """(?i)^(.+?)\s+(\d+(?:\.\d+)?)\s*($unitAlternation)?$"""
    )

    private val spokenNumbers = wordNumbers.keys.filter { it != "half" && it != "quarter" }.joinToString("|")

    // "one and a half kilo" and "a kilo and a half" are single quantities, not two items.
    private val andFractionRegex = Regex(
        """(?i)\b(\d+|$spokenNumbers)\s+and\s+(?:a\s+)?(half|quarter)\b"""
    )
    private val unitAndFractionRegex = Regex(
        """(?i)\b(\d+|$spokenNumbers)\s+($unitAlternation)\s+and\s+a\s+(half|quarter)\b"""
    )

    private fun withFraction(number: String, fraction: String): String {
        val whole = (wordNumbers[number.lowercase(Locale.US)] ?: number).toBigDecimal()
        val part = wordNumbers.getValue(fraction.lowercase(Locale.US)).toBigDecimal()
        return (whole + part).toPlainString()
    }

    private fun joinSpokenFractions(text: String): String {
        val unitFirst = unitAndFractionRegex.replace(text) {
            "${withFraction(it.groupValues[1], it.groupValues[3])} ${it.groupValues[2]}"
        }
        return andFractionRegex.replace(unitFirst) { withFraction(it.groupValues[1], it.groupValues[2]) }
    }

    fun parse(
        rawTranscript: String,
        decimalComma: Boolean = AmountText.localeUsesDecimalComma(),
    ): List<ParsedShoppingItem> {
        var cleaned = rawTranscript.trim()
        if (cleaned.isBlank()) return emptyList()
        // "1,5 kg" is one and a half kilos where the comma is the decimal mark, not two items.
        if (decimalComma) cleaned = cleaned.replace(Regex("""(\d),(\d{1,2})(?!\d)"""), "$1.$2")

        cleaned = trailingFillerRegex.replace(cleaned, "").trim()
        // Strip outer command phrase once before splitting chunks
        cleaned = leadingFillerRegex.replace(cleaned, "").trim()
        if (cleaned.isBlank()) return emptyList()

        var joined = joinSpokenFractions(cleaned)
        for (pair in protectedPairs) {
            joined = Regex(Regex.escape(pair), RegexOption.IGNORE_CASE).replace(joined) { it.value.replace(" and ", " ${AND_GLUE} ") }
        }
        val rawChunks = joined.split(delimiterRegex).map { it.replace(" ${AND_GLUE} ", " and ") }
        val result = mutableListOf<ParsedShoppingItem>()
        val seenKeys = HashSet<String>()

        for (rawChunk in rawChunks) {
            var chunk = rawChunk.trim()
            if (chunk.isBlank()) continue
            chunk = leadingFillerRegex.replace(chunk, "").trim()
            chunk = trailingFillerRegex.replace(chunk, "").trim()
            if (chunk.isBlank()) continue

            val parsed = parseSingleChunk(chunk) ?: continue
            val key = normalizeKey(parsed.name)
            if (key.isEmpty() || !seenKeys.add(key)) continue
            result.add(parsed)
        }
        return result
    }

    fun normalizeKey(name: String): String =
        name.trim()
            .lowercase(Locale.US)
            // Keep combining marks (\p{M}): Devanagari vowel signs are marks, and dropping them made
            // different words ("चीनी", "चना") compare equal.
            .replace(Regex("""[^\p{L}\p{M}\p{N}\s]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun parseSingleChunk(chunk: String): ParsedShoppingItem? {
        // Handle special phrase "half kg <item>" -> "500 g <item>" or "0.5 kg <item>"
        val halfUnitMatch = Regex("""(?i)^(?:a\s+)?(half|quarter)\s+(?:a\s+)?($unitAlternation)\b\s*(?:of\s+)?(.+)$""").find(chunk)
        if (halfUnitMatch != null) {
            val quarter = halfUnitMatch.groupValues[1].equals("quarter", ignoreCase = true)
            val rawUnit = halfUnitMatch.groupValues[2].lowercase(Locale.US)
            val normUnit = unitMap[rawUnit] ?: rawUnit
            val itemName = cleanItemName(halfUnitMatch.groupValues[3])
            if (itemName.isBlank()) return null
            val qty = when (normUnit) {
                "kg" -> if (quarter) "250 g" else "500 g"
                "L" -> if (quarter) "250 ml" else "500 ml"
                else -> "${if (quarter) "0.25" else "0.5"} $normUnit"
            }
            return ParsedShoppingItem(name = itemName, quantityLabel = qty)
        }

        // 1. Leading numeric qty + optional unit ("2 kg atta", "500g paneer", "2 milk")
        val leadNumMatch = leadingAttachedQtyRegex.find(chunk)
        if (leadNumMatch != null) {
            val num = normalizeNumberToken(leadNumMatch.groupValues[1])
            val rawUnit = leadNumMatch.groupValues[2].lowercase(Locale.US)
            val rest = leadNumMatch.groupValues[3]
            val itemName = cleanItemName(rest)
            if (itemName.isNotBlank()) {
                val qty = if (rawUnit.isNotBlank()) {
                    val unit = unitMap[rawUnit] ?: rawUnit
                    "$num $unit"
                } else {
                    num
                }
                return ParsedShoppingItem(name = itemName, quantityLabel = qty)
            }
        }

        // 2. Leading word number + unit ("two packets of biscuits", "three dozen eggs")
        val leadWordUnitMatch = leadingWordQtyRegex.find(chunk)
        if (leadWordUnitMatch != null && leadWordUnitMatch.groupValues[2].isNotBlank()) {
            val num = wordNumbers[leadWordUnitMatch.groupValues[1].lowercase(Locale.US)] ?: "1"
            val unit = unitMap[leadWordUnitMatch.groupValues[2].lowercase(Locale.US)]
                ?: leadWordUnitMatch.groupValues[2]
            val itemName = cleanItemName(leadWordUnitMatch.groupValues[3])
            if (itemName.isNotBlank()) {
                return ParsedShoppingItem(name = itemName, quantityLabel = "$num $unit")
            }
        }

        // 3. Leading standalone plural word number without unit ("two apples", "three bananas")
        val leadWordMatch = leadingStandaloneWordQtyRegex.find(chunk)
        if (leadWordMatch != null) {
            val num = wordNumbers[leadWordMatch.groupValues[1].lowercase(Locale.US)] ?: "1"
            val itemName = cleanItemName(leadWordMatch.groupValues[2])
            if (itemName.isNotBlank()) {
                return ParsedShoppingItem(name = itemName, quantityLabel = num)
            }
        }

        // 3b. Trailing word quantity with a unit ("tomatoes one kg")
        val trailWordMatch = trailingWordQtyRegex.find(chunk)
        if (trailWordMatch != null) {
            val itemName = cleanItemName(trailWordMatch.groupValues[1])
            val num = wordNumbers[trailWordMatch.groupValues[2].lowercase(Locale.US)] ?: "1"
            val rawUnit = trailWordMatch.groupValues[3].lowercase(Locale.US)
            if (itemName.isNotBlank()) {
                return ParsedShoppingItem(name = itemName, quantityLabel = "$num ${unitMap[rawUnit] ?: rawUnit}")
            }
        }

        // 4. Trailing numeric qty ("tomatoes 1 kg", "paneer 500g", "eggs 6")
        val trailMatch = trailingQtyRegex.find(chunk)
        if (trailMatch != null) {
            val itemName = cleanItemName(trailMatch.groupValues[1])
            val num = normalizeNumberToken(trailMatch.groupValues[2])
            val rawUnit = trailMatch.groupValues[3].lowercase(Locale.US)
            if (itemName.isNotBlank()) {
                val qty = if (rawUnit.isNotBlank()) {
                    val unit = unitMap[rawUnit] ?: rawUnit
                    "$num $unit"
                } else {
                    num
                }
                return ParsedShoppingItem(name = itemName, quantityLabel = qty)
            }
        }

        // 5. Plain item without explicit quantity ("milk", "bread")
        val plain = cleanItemName(chunk)
        return if (plain.isNotBlank()) ParsedShoppingItem(name = plain, quantityLabel = "1") else null
    }

    private fun normalizeNumberToken(raw: String): String {
        val d = raw.toDoubleOrNull() ?: return raw
        return if (d % 1.0 == 0.0) d.toLong().toString() else raw.trimEnd('0').trimEnd('.')
    }

    private fun cleanItemName(raw: String): String {
        val stripped = raw
            .replace(Regex("""^(?:of|for)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^[\s\-:.]+|[\s\-:.]+$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (stripped.isBlank()) return ""
        return stripped.split(' ').joinToString(" ") { token ->
            token.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
            }
        }
    }
}
