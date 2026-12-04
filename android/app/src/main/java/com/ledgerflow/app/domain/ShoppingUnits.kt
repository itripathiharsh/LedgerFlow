package com.ledgerflow.app.domain

import java.util.Locale

data class ShoppingUnitGroup(
    val categoryName: String,
    val units: List<String>,
)

data class ParsedQuantityAndUnit(
    val quantityValue: Double?,
    val quantityUnit: String,
    val label: String,
)

/**
 * Structured shopping unit catalog and formatting/validation utilities.
 * Supports predefined unit groups plus free-form user custom units.
 */
object ShoppingUnitCatalog {
    const val UNIT_CUSTOM_SENTINEL = "custom"

    /** Longest list title / item name kept; a pasted paragraph must not become a checklist row. */
    const val MAX_NAME_LENGTH = 120

    val unitGroups: List<ShoppingUnitGroup> = listOf(
        ShoppingUnitGroup("Weight", listOf("kg", "g", "mg")),
        ShoppingUnitGroup("Volume", listOf("litre", "ml")),
        ShoppingUnitGroup("Count", listOf("piece", "dozen")),
        ShoppingUnitGroup("Packaging", listOf("packet", "pack", "box", "bottle")),
        ShoppingUnitGroup("Length", listOf("metre", "cm")),
        ShoppingUnitGroup("Other", listOf("set", "pair", UNIT_CUSTOM_SENTINEL)),
    )

    val allPredefinedUnits: List<String> = unitGroups.flatMap { it.units }.filter { it != UNIT_CUSTOM_SENTINEL }

    fun normalizeUnit(raw: String): String {
        val clean = raw.trim()
        return when (clean.lowercase(Locale.US)) {
            "" -> ""
            "l", "lt", "ltr", "ltrs", "liter", "liters", "litres", "litre" -> "litre"
            "gm", "gms", "gram", "grams", "g" -> "g"
            "kgs", "kilo", "kilos", "kilogram", "kilograms", "kg" -> "kg"
            "mgs", "milligram", "milligrams", "mg" -> "mg"
            "milliliter", "milliliters", "millilitre", "millilitres", "ml" -> "ml"
            "pc", "pcs", "piece", "pieces" -> "piece"
            "doz", "dz", "dozens", "dozen" -> "dozen"
            "pkt", "pkts", "packet", "packets" -> "packet"
            "pack", "packs" -> "pack"
            "box", "boxes" -> "box"
            "bottle", "bottles" -> "bottle"
            "jar", "jars" -> "jar"
            "bag", "bags" -> "bag"
            "can", "cans" -> "can"
            "tray", "trays" -> "tray"
            "sachet", "sachets" -> "sachet"
            "bunch", "bunches" -> "bunch"
            "loaf", "loaves" -> "loaf"
            "m", "meter", "meters", "metre", "metres" -> "metre"
            "cm", "cms", "centimeter", "centimeters", "centimetre", "centimetres" -> "cm"
            "set", "sets" -> "set"
            "pair", "pairs" -> "pair"
            else -> clean
        }
    }

    fun formatNumber(value: Double): String {
        if (!value.isFinite() || value <= 0.0) return ""
        return if (value % 1.0 == 0.0) {
            value.toLong().toString()
        } else {
            String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')
        }
    }

    fun formatQuantityLabel(
        quantityValue: Double?,
        quantityUnit: String,
        fallbackLabel: String = "",
    ): String {
        val cleanUnit = quantityUnit.trim()
        val numStr = quantityValue?.takeIf { it.isFinite() && it > 0.0 }?.let(::formatNumber).orEmpty()
        return when {
            numStr.isNotEmpty() && cleanUnit.isNotEmpty() -> {
                val displayUnit = pluralizeIfNeeded(cleanUnit, quantityValue!!)
                "$numStr $displayUnit"
            }
            numStr.isNotEmpty() -> numStr
            cleanUnit.isNotEmpty() -> cleanUnit
            else -> fallbackLabel.trim()
        }
    }

    // Canonical singular -> plural. Units are stored singular and shown as "1 jar" / "3 jars".
    private val pluralOf = mapOf(
        "litre" to "litres", "packet" to "packets", "piece" to "pieces", "bottle" to "bottles",
        "metre" to "metres", "box" to "boxes", "pack" to "packs", "jar" to "jars", "bag" to "bags",
        "can" to "cans", "tray" to "trays", "sachet" to "sachets", "bunch" to "bunches", "loaf" to "loaves",
        "set" to "sets", "pair" to "pairs",
    )
    private val singularOf = pluralOf.entries.associate { (s, p) -> p to s }

    private fun pluralizeIfNeeded(unit: String, value: Double): String {
        val lower = unit.lowercase(Locale.US)
        val singular = singularOf[lower] ?: lower
        val plural = pluralOf[singular] ?: return unit
        return if (value == 1.0) singular else plural
    }

    /**
     * Parses a legacy label like `"5 kg"`, `"2 litres"`, `"12 pcs"`, or `"3 jars"` into
     * structured numeric quantity and unit strings while preserving exact compatibility.
     */
    fun parseLegacyLabel(rawLabel: String): ParsedQuantityAndUnit {
        val cleaned = rawLabel.trim()
        if (cleaned.isBlank()) {
            return ParsedQuantityAndUnit(quantityValue = null, quantityUnit = "", label = "")
        }
        // "1/2 kg" is half a kilo and "1,000 g" a thousand grams, not "1" plus a unit "/2 kg" or ",000 g".
        val fraction = Regex("""^(\d+)\s*/\s*(\d+)\s*(.*)$""").find(cleaned)
        val grouped = Regex("""^(\d{1,3}(?:,\d{3})+(?:\.\d+)?)\s*(.*)$""").find(cleaned)
        val numUnitMatch = fraction ?: grouped ?: Regex("""^(\d+(?:\.\d+)?)\s*(.*)$""").find(cleaned)
        if (numUnitMatch != null) {
            val value = when {
                fraction != null -> {
                    val denominator = fraction.groupValues[2].toDoubleOrNull() ?: 0.0
                    if (denominator > 0.0) (fraction.groupValues[1].toDoubleOrNull() ?: 0.0) / denominator else null
                }
                else -> numUnitMatch.groupValues[1].replace(",", "").toDoubleOrNull()
            }?.takeIf { it.isFinite() && it > 0.0 }
            val unitRaw = (if (fraction != null) fraction.groupValues[3] else numUnitMatch.groupValues[2]).trim()
            val normUnit = if (unitRaw.isNotEmpty()) normalizeUnit(unitRaw) else ""
            if (value != null) {
                return ParsedQuantityAndUnit(
                    quantityValue = value,
                    quantityUnit = normUnit,
                    label = formatQuantityLabel(value, normUnit, cleaned),
                )
            }
        }
        return ParsedQuantityAndUnit(quantityValue = null, quantityUnit = cleaned, label = cleaned)
    }

    /**
     * Validates an item quantity string typed by the user. Blank is allowed (optional quantity).
     * Negative, zero, NaN, or oversized (> 1,000,000) values return null with an error message.
     */
    fun validateQuantityInput(rawInput: String): Pair<Double?, String?> {
        val clean = rawInput.trim()
        if (clean.isEmpty()) return null to null
        if (clean.startsWith("-")) return null to "Quantity cannot be negative"
        val parsed = clean.toDoubleOrNull()
        return when {
            parsed == null || !parsed.isFinite() -> null to "Enter a valid number for quantity"
            parsed <= 0.0 -> null to "Quantity must be greater than 0"
            parsed > 1_000_000.0 -> null to "Quantity exceeds maximum allowed limit"
            else -> parsed to null
        }
    }
}
