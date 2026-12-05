package com.ledgerflow.app.domain

import com.ledgerflow.app.i18n.tr
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs

data class ParsedAmount(
    val minor: Long,
    val currencyHint: String? = null,
)

data class ImportedTxDraft(
    val merchant: String,
    val amountMinor: Long,
    val txType: String,
    val currency: String,
    val note: String,
    val categoryHint: String? = null,
    val accountHint: String? = null,
    val labelsCsv: String = "",
    val occurredAtEpochMs: Long,
    val transferAccountHint: String? = null,
    val reviewStatus: String? = null,
    /** The record's own id, present in files this app exported. */
    val externalId: String? = null,
    /** The row carried no date, so [occurredAtEpochMs] is only a placeholder for "today". */
    val undated: Boolean = false,
)

sealed class ParsedImportResult {
    data class Transactions(
        val drafts: List<ImportedTxDraft>,
        val formatLabel: String,
        /** Rows left out because their date could not be read, with one such date. */
        val unreadableDates: Int = 0,
        val unreadableExample: String? = null,
        /** Rows with no date at all, which were dated today. */
        val undated: Int = 0,
        /**
         * The file has no type, debit/credit or direction column and not one negative amount, so every row
         * was read as money in. That is wrong for a file that lists spending as positive numbers.
         */
        val everyRowReadAsIncome: Boolean = false,
    ) : ParsedImportResult()
    data class Error(val message: String) : ParsedImportResult()
}

object ImportParser {
    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

    private val currencySymbolToCode = listOf(
        "₹" to "INR",
        "€" to "EUR",
        "£" to "GBP",
        "¥" to "JPY",
        "$" to "USD",
    )

    /** Currencies written with a bare "$" or "¥"; a file in one of these means that one, not USD or JPY. */
    private val dollarCurrencies = setOf("USD", "CAD", "AUD", "SGD", "NZD", "HKD", "MXN", "TWD")
    private val yenCurrencies = setOf("JPY", "CNY")

    private fun symbolCurrency(symbol: String, code: String, preferred: String?): String = when {
        symbol == "$" && preferred != null && preferred in dollarCurrencies -> preferred
        symbol == "¥" && preferred != null && preferred in yenCurrencies -> preferred
        else -> code
    }

    private val currencyWordRegex = Regex("""(?i)(?<![a-z])(rs\.?|inr|usd|eur|gbp|jpy|cad|aud|sgd|aed|chf)(?![a-z])""")

    private val maxSafeAmountMinor = Long.MAX_VALUE / 2L

    fun detectBinaryFormatMessage(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return tr("Selected file is empty.")
        if (bytes.size >= 4 &&
            bytes[0] == 0x25.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x44.toByte() &&
            bytes[3] == 0x46.toByte()
        ) {
            return tr("PDF files cannot be imported directly. Export your transactions as CSV or JSON from the other app.")
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
        ) {
            return tr("Excel (.xlsx) or ZIP files cannot be read directly. Save or export as CSV or JSON instead.")
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0xD0.toByte() &&
            bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() &&
            bytes[3] == 0xE0.toByte()
        ) {
            return tr("Legacy .xls files cannot be read directly. Export as CSV or JSON instead.")
        }
        val hasUtf16Bom = bytes.size >= 2 && (
            (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) ||
                (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
            )
        if (!hasUtf16Bom) {
            val sampleLen = minOf(bytes.size, 512)
            var controlCount = 0
            for (i in 0 until sampleLen) {
                val b = bytes[i].toInt() and 0xFF
                if (b == 0 || (b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D)) {
                    controlCount++
                }
            }
            if (controlCount * 100 / sampleLen > 15) {
                return tr("Unsupported binary file format. Choose a CSV, TSV, or JSON transaction export.")
            }
        }
        return null
    }

    fun decodeTextBytes(bytes: ByteArray): String {
        val raw = when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            else -> String(bytes, Charsets.UTF_8)
        }
        return raw.removePrefix("\uFEFF").replace("\u0000", "")
    }

    fun parseTransactionsCsvOrJson(
        text: String,
        defaultCurrency: String = "USD",
        nowMs: Long = System.currentTimeMillis(),
    ): ParsedImportResult {
        val cleanCur = normalizeCurrencyCode(defaultCurrency) ?: "USD"
        val trimmed = text.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) return ParsedImportResult.Error(tr("Selected file is empty."))

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return parseGenericJson(trimmed, cleanCur, nowMs)
        }

        val delimiter = detectDelimiter(trimmed)
        val rows = parseDelimitedRecords(trimmed, delimiter)
            .map { row -> row.map(CsvSafety::unescape) }
            .filter { row -> row.any { it.isNotBlank() } }
        if (rows.size < 2) {
            return ParsedImportResult.Error(tr("File does not contain enough rows to import."))
        }

        val headerResult = locateHeaderRow(rows)
            ?: return ParsedImportResult.Error(
                "Could not recognize transaction columns. Include headers like Amount (or Debit/Credit) and Description/Merchant/Category."
            )

        val (headerRowIndex, mapping) = headerResult
        val drafts = mutableListOf<ImportedTxDraft>()
        val dateOrder = ImportDates.detectOrder(
            rows.drop(headerRowIndex + 1).mapNotNull { row -> mapping.dateIdx?.let { row.getOrNull(it) } },
            fallback = defaultDateOrder(cleanCur),
        )
        val dates = DateTally()
        val signOnly = mapping.typeIdx == null && mapping.debitIdx == null && mapping.creditIdx == null

        for (i in (headerRowIndex + 1) until rows.size) {
            val cols = rows[i]
            val rawCurrency = mapping.currencyIdx?.let { cols.getOrNull(it) }.orEmpty()
            val rowCurrency = normalizeCurrencyCode(rawCurrency, cleanCur)
            val parsedAmountAndType = resolveCsvRowAmountAndType(cols, mapping, rowCurrency, cleanCur) ?: continue
            val (signedMinor, txType, amtCurrencyHint) = parsedAmountAndType
            if (signedMinor == 0L) continue

            val currency = rowCurrency ?: amtCurrencyHint ?: cleanCur

            val merchant = listOfNotNull(
                mapping.merchantIdx?.let { cols.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } },
                mapping.categoryIdx?.let {
                    cols.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() && !s.equals("transfer", ignoreCase = true) }
                },
                mapping.noteIdx?.let { cols.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } },
            ).firstOrNull() ?: "Imported Transaction"

            val note = mapping.noteIdx?.let { cols.getOrNull(it)?.trim() }.orEmpty()
            val categoryHint = mapping.categoryIdx?.let { cols.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            val accountHint = mapping.accountIdx?.let { cols.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            val labelsCsv = mapping.labelsIdx?.let { cols.getOrNull(it)?.trim() }.orEmpty()
            val rawDate = mapping.dateIdx?.let { cols.getOrNull(it)?.trim() }.orEmpty()
            val fallbackTime = nowMs - (i - headerRowIndex) * 1000L
            val occurredAt = dates.resolve(rawDate, dateOrder, fallbackTime) ?: continue

            drafts.add(
                ImportedTxDraft(
                    merchant = merchant.take(160),
                    amountMinor = when (txType) {
                        "EXPENSE" -> -abs(signedMinor)
                        "INCOME" -> abs(signedMinor)
                        else -> abs(signedMinor)
                    },
                    txType = txType,
                    currency = currency,
                    note = note.take(400),
                    categoryHint = categoryHint,
                    accountHint = accountHint,
                    labelsCsv = labelsCsv.take(160),
                    occurredAtEpochMs = occurredAt,
                    transferAccountHint = mapping.transferAccountIdx?.let { cols.getOrNull(it)?.trim()?.takeIf { s -> s.isNotEmpty() } },
                    reviewStatus = mapping.statusIdx?.let { cols.getOrNull(it)?.trim()?.uppercase(Locale.US)?.takeIf { s -> s.isNotEmpty() } },
                    externalId = mapping.idIdx?.let { cols.getOrNull(it)?.trim()?.takeIf(::isRecordId) },
                    undated = rawDate.isBlank(),
                )
            )
        }

        val formatLabel = if (delimiter == '\t') "TSV" else "CSV"
        return if (drafts.isEmpty()) {
            ParsedImportResult.Error(
                dates.unreadableExample?.let { "No rows had a readable date (for example \"$it\")." }
                    ?: "No valid transaction rows found inside $formatLabel file."
            )
        } else {
            ParsedImportResult.Transactions(
                drafts, formatLabel, dates.unreadable, dates.unreadableExample, dates.undated,
                everyRowReadAsIncome = signOnly && drafts.none { it.txType != "INCOME" },
            )
        }
    }

    private fun parseGenericJson(
        trimmed: String,
        defaultCurrency: String,
        nowMs: Long,
    ): ParsedImportResult {
        val root = runCatching { lenientJson.parseToJsonElement(trimmed) }.getOrNull()
            ?: return ParsedImportResult.Error(tr("Invalid JSON file format."))

        val array: JsonArray? = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                listOf("transactions", "records", "data", "expenses", "items", "entries", "history", "rows")
                    .firstNotNullOfOrNull { key -> root[key] as? JsonArray }
                    ?: root.values.firstOrNull { it is JsonArray } as? JsonArray
            }
            else -> null
        }

        if (array == null || array.isEmpty()) {
            return ParsedImportResult.Error(tr("No transaction list found inside JSON file."))
        }

        val drafts = mutableListOf<ImportedTxDraft>()
        val dateKeys = arrayOf("occurredAt", "occurred_at", "occurredAtEpochMs", "date", "timestamp", "createdAt", "created_at", "time")
        val dateOrder = ImportDates.detectOrder(
            array.mapNotNull { (it as? JsonObject)?.let { obj -> firstString(obj, *dateKeys) } },
            fallback = defaultDateOrder(defaultCurrency),
        )
        val dates = DateTally()
        var sawUntypedRow = false
        var sawTypedRow = false
        array.forEachIndexed { idx, el ->
            val obj = el as? JsonObject ?: return@forEachIndexed
            val rowCurrency = normalizeCurrencyCode(firstString(obj, "currency", "ccy", "currencyCode"), defaultCurrency)
            val amountMinorPair = extractJsonAmountMinor(obj, rowCurrency, defaultCurrency) ?: return@forEachIndexed
            val (parsedMinor, amtCurrencyHint) = amountMinorPair
            if (parsedMinor == 0L) return@forEachIndexed

            val typeRaw = firstString(obj, "txType", "tx_type", "type", "kind", "direction", "flow")
            val isExpenseBool = (obj["isExpense"] ?: obj["is_expense"] ?: obj["expense"])?.jsonPrimitiveOrNull()?.booleanOrNull
            val txType = when {
                isExpenseBool == true -> "EXPENSE"
                isExpenseBool == false -> "INCOME"
                !typeRaw.isNullOrBlank() -> classifyTypeToken(typeRaw) ?: if (parsedMinor < 0) "EXPENSE" else "INCOME"
                parsedMinor < 0 -> "EXPENSE"
                else -> "INCOME"
            }

            val merchant = firstString(
                obj,
                "merchant", "title", "description", "payee", "name", "item", "narration", "category", "note"
            )?.takeIf { it.isNotBlank() } ?: "Imported Transaction"

            val note = firstString(obj, "note", "memo", "remarks", "comment", "details").orEmpty()
            val categoryHint = firstString(obj, "category", "categoryName", "category_name", "group")
            val accountHint = firstString(obj, "account", "accountName", "account_name", "wallet", "paymentMode")
            val labelsCsv = extractLabels(obj)
            val currency = rowCurrency
                ?: amtCurrencyHint
                ?: defaultCurrency
            val rawDate = firstString(obj, *dateKeys).orEmpty()
            val occurredAt = dates.resolve(rawDate, dateOrder, nowMs - idx * 1000L) ?: return@forEachIndexed

            drafts.add(
                ImportedTxDraft(
                    merchant = merchant.take(160),
                    amountMinor = if (txType == "EXPENSE") -abs(parsedMinor) else abs(parsedMinor),
                    txType = txType,
                    currency = currency,
                    note = note.take(400),
                    categoryHint = categoryHint,
                    accountHint = accountHint,
                    labelsCsv = labelsCsv.take(160),
                    occurredAtEpochMs = occurredAt,
                    undated = rawDate.isBlank(),
                )
            )
            if (typeRaw.isNullOrBlank() && isExpenseBool == null) sawUntypedRow = true else sawTypedRow = true
        }

        return if (drafts.isEmpty()) {
            ParsedImportResult.Error(
                dates.unreadableExample?.let { "No entries had a readable date (for example \"$it\")." }
                    ?: "No valid transaction objects found inside JSON file."
            )
        } else {
            ParsedImportResult.Transactions(
                drafts, "JSON", dates.unreadable, dates.unreadableExample, dates.undated,
                everyRowReadAsIncome = sawUntypedRow && !sawTypedRow && drafts.none { it.txType != "INCOME" },
            )
        }
    }

    private class DateTally {
        var unreadable = 0
        var unreadableExample: String? = null
        var undated = 0

        /** The moment for a row, or null when it has a date that cannot be read. */
        fun resolve(raw: String, order: ImportDates.Order, fallbackMs: Long): Long? {
            if (raw.isBlank()) {
                undated++
                return fallbackMs
            }
            val parsed = ImportDates.parseOrNull(raw, order)
            if (parsed == null) {
                unreadable++
                if (unreadableExample == null) unreadableExample = raw.take(30)
            }
            return parsed
        }
    }

    private fun extractJsonAmountMinor(
        obj: JsonObject,
        rowCurrency: String?,
        defaultCurrency: String,
    ): ParsedAmount? {
        val minorRaw = firstPrimitiveContent(obj, "amountMinor", "amount_minor", "valueMinor")
        if (minorRaw != null) {
            val minor = minorRaw.toLongOrNull()
            if (minor != null && minor != 0L && abs(minor) <= maxSafeAmountMinor) {
                return ParsedAmount(minor)
            }
        }
        val majorRaw = firstPrimitiveContent(obj, "amount", "value", "total", "price", "cost", "sum") ?: return null
        return parseAmountCell(majorRaw, rowCurrency, defaultCurrency)
    }

    private fun extractLabels(obj: JsonObject): String {
        val el = obj["labelsCsv"] ?: obj["labels_csv"] ?: obj["labels"] ?: obj["tags"] ?: obj["tag"] ?: return ""
        return when (el) {
            is JsonArray -> el.mapNotNull { it.jsonPrimitiveOrNull()?.content?.trim() }.filter { it.isNotEmpty() }.joinToString(",")
            is JsonPrimitive -> el.content.trim()
            else -> ""
        }
    }

    private fun firstString(obj: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { k ->
            obj[k]?.jsonPrimitiveOrNull()?.content?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }

    private fun firstPrimitiveContent(obj: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { k ->
            val p = obj[k]?.jsonPrimitiveOrNull() ?: return@firstNotNullOfOrNull null
            p.content.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive

    /**
     * Parses a major-unit amount into minor units. The scale follows [rowCurrency] (a currency column),
     * else a symbol or code inside the cell, else [defaultCurrency].
     */
    fun parseAmountCell(
        cell: String,
        rowCurrency: String? = null,
        defaultCurrency: String = "USD",
    ): ParsedAmount? {
        val trimmed = cell.trim()
        if (trimmed.isEmpty() || trimmed == "-" || trimmed == "--" || trimmed.equals("N/A", ignoreCase = true)) {
            return null
        }

        var currencyHint: String? = null
        for ((sym, code) in currencySymbolToCode) {
            if (trimmed.contains(sym)) {
                currencyHint = symbolCurrency(sym, code, normalizeCurrencyCode(defaultCurrency))
                break
            }
        }
        if (currencyHint == null) {
            val wordMatch = currencyWordRegex.find(trimmed)?.value?.uppercase(Locale.US)?.replace(".", "")
            currencyHint = when (wordMatch) {
                "RS" -> "INR"
                null -> null
                else -> normalizeCurrencyCode(wordMatch)
            }
        }

        val parensNegative = trimmed.startsWith("(") && trimmed.endsWith(")")
        val trailingMinus = trimmed.endsWith("-") && !trimmed.startsWith("-")
        val hasLeadingMinus = trimmed.startsWith("-")
        val crDrNegative = Regex("""(?i)\b(dr|debit)\b""").containsMatchIn(trimmed)

        // Remove currency symbols and words BEFORE extracting numeric punctuation (prevents "Rs. 500" -> ".500").
        val noWords = currencyWordRegex.replace(trimmed, " ")
            .replace(Regex("""(?i)\b(dr|cr|debit|credit)\b"""), " ")
        var numeric = noWords.replace(Regex("""[^\d.,\-+]"""), "")
        if (numeric.isEmpty()) return null

        val leadingSignNegative = numeric.startsWith("-") || hasLeadingMinus || parensNegative || trailingMinus || crDrNegative
        numeric = numeric.replace("-", "").replace("+", "")
        if (numeric.isEmpty()) return null

        val decimals = MoneyFormatter.decimalPlaces(rowCurrency ?: currencyHint ?: defaultCurrency)
        val normalized = normalizeDecimalSeparators(numeric, decimals) ?: return null
        val parsed = runCatching {
            var bd = BigDecimal(normalized)
            if (leadingSignNegative && bd > BigDecimal.ZERO) {
                bd = bd.negate()
            }
            val minorBd = bd.movePointRight(decimals).setScale(0, RoundingMode.HALF_UP)
            val longVal = minorBd.longValueExact()
            if (abs(longVal) > maxSafeAmountMinor) return@runCatching null
            longVal
        }.getOrNull() ?: return null

        return ParsedAmount(parsed, currencyHint)
    }

    private fun normalizeDecimalSeparators(raw: String, decimals: Int = 2): String? {
        val dots = raw.count { it == '.' }
        val commas = raw.count { it == ',' }
        return when {
            dots == 0 && commas == 0 -> raw
            dots == 1 && commas == 0 -> {
                val before = raw.substringBefore('.')
                // "1.234" cannot be a price in a currency with fewer than three decimals, so the dot is a
                // thousands separator (European style). "0.123" and 3-decimal currencies keep the dot.
                if (decimals < 3 && raw.substringAfter('.').length == 3 &&
                    before.length in 1..3 && before.trimStart('0').isNotEmpty()
                ) {
                    raw.replace(".", "")
                } else {
                    raw
                }
            }
            dots == 0 && commas == 1 -> {
                val afterComma = raw.substringAfter(',')
                if (afterComma.length == 3 && raw.substringBefore(',').isNotEmpty()) {
                    // Treat "1,000" as thousands grouping
                    raw.replace(",", "")
                } else {
                    // Treat "45,50" as decimal comma
                    raw.replace(',', '.')
                }
            }
            dots > 1 && commas == 0 -> raw.replace(".", "")
            commas > 1 && dots == 0 -> raw.replace(",", "")
            else -> {
                val lastDot = raw.lastIndexOf('.')
                val lastComma = raw.lastIndexOf(',')
                if (lastComma > lastDot) {
                    // European: 1.234,56
                    raw.replace(".", "").replace(',', '.')
                } else {
                    // US/India: 1,234.56
                    raw.replace(",", "")
                }
            }
        }
    }

    fun parseDateEpochMs(raw: String, fallbackMs: Long): Long = ImportDates.parseOrNull(raw) ?: fallbackMs

    private fun defaultDateOrder(currency: String): ImportDates.Order =
        if (currency == "USD") ImportDates.Order.MONTH_FIRST else ImportDates.Order.DAY_FIRST

    fun normalizeCurrencyCode(raw: String?, preferred: String? = null): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        for ((sym, code) in currencySymbolToCode) {
            if (clean == sym || clean.contains(sym)) return symbolCurrency(sym, code, preferred)
        }
        val upper = clean.uppercase(Locale.US)
        if (upper.length == 3 && upper.all { it in 'A'..'Z' }) return upper
        return null
    }

    private fun detectDelimiter(text: String): Char {
        val sample = text.lineSequence().take(12).joinToString("\n")
        val candidates = listOf(',', ';', '\t', '|')
        var best = ','
        var bestScore = -1
        for (delim in candidates) {
            val rows = parseDelimitedRecords(sample, delim).filter { r -> r.any { it.isNotBlank() } }
            if (rows.isEmpty()) continue
            val multiColRows = rows.count { it.size >= 2 }
            val maxCols = rows.maxOf { it.size }
            val score = multiColRows * 10 + maxCols
            if (multiColRows > 0 && score > bestScore) {
                bestScore = score
                best = delim
            }
        }
        return best
    }

    /** The other reading of a file whose rows were all taken as money in (or all as money out). */
    fun flipDirections(drafts: List<ImportedTxDraft>): List<ImportedTxDraft> = drafts.map { draft ->
        when (draft.txType) {
            "INCOME" -> draft.copy(txType = "EXPENSE", amountMinor = -abs(draft.amountMinor))
            "EXPENSE" -> draft.copy(txType = "INCOME", amountMinor = abs(draft.amountMinor))
            else -> draft
        }
    }

    fun parseDelimitedRecords(text: String, delimiter: Char): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < text.length && text[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == delimiter && !inQuotes -> {
                    currentRow.add(cell.toString().trim())
                    cell.clear()
                }
                (c == '\n' || c == '\r') && !inQuotes -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') {
                        i++
                    }
                    currentRow.add(cell.toString().trim())
                    cell.clear()
                    records.add(currentRow.toList())
                    currentRow.clear()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString().trim())
            records.add(currentRow.toList())
        }
        return records
    }

    private data class CsvHeaderMapping(
        val merchantIdx: Int?,
        val amountIdx: Int?,
        val debitIdx: Int?,
        val creditIdx: Int?,
        val typeIdx: Int?,
        val currencyIdx: Int?,
        val noteIdx: Int?,
        val categoryIdx: Int?,
        val accountIdx: Int?,
        val dateIdx: Int?,
        val labelsIdx: Int?,
        val transferAccountIdx: Int?,
        val statusIdx: Int?,
        val idIdx: Int?,
    )

    private val recordIdRegex = Regex("""[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}""")

    private fun isRecordId(value: String): Boolean = recordIdRegex.matches(value)

    private fun exactCol(headers: List<String>, vararg aliases: String): Int? =
        aliases.firstNotNullOfOrNull { alias -> headers.indexOf(alias).takeIf { it >= 0 } }

    private fun locateHeaderRow(rows: List<List<String>>): Pair<Int, CsvHeaderMapping>? {
        val limit = minOf(rows.size - 1, 15)
        for (idx in 0 until limit) {
            val norm = rows[idx].map { it.lowercase(Locale.US).trim() }
            if (norm.size < 2) continue

            val debitIdx = findCol(norm, "debit amt", "withdrawal amt", "debit", "withdrawal", "outflow", "spent", "paid")
            val creditIdx = findCol(norm, "credit amt", "deposit amt", "credit", "deposit", "inflow", "received")
            val amountIdx = findCol(norm, "amount", "net amount", "value", "total", "sum", "price", "cost", "amt", skip = dateHeader)

            if (amountIdx == null && debitIdx == null && creditIdx == null) continue

            val merchantIdx = findCol(
                norm,
                "merchant", "title", "description", "payee", "narration", "particulars",
                "name", "item", "vendor", "counterparty", "recipient", "remark", "details", "summary", "desc"
            )
            val categoryIdx = findCol(norm, "category", "cat", "group")
            val noteIdx = findCol(norm, "note", "memo", "comment", "notes", "remarks", "subcategory", "sub-category")
            val dateIdx = findCol(norm, "date", "occurred", "timestamp", "time", "created", "posted", "value date")

            // Require at least one descriptive or date/category column alongside amount(s) to avoid false banner hits.
            if (merchantIdx == null && categoryIdx == null && noteIdx == null && dateIdx == null) continue

            val mapping = CsvHeaderMapping(
                merchantIdx = merchantIdx,
                amountIdx = amountIdx,
                debitIdx = debitIdx,
                creditIdx = creditIdx,
                typeIdx = findCol(norm, "txtype", "tx_type", "transaction type", "txn type", "type", "kind", "dr/cr", "d/c", "direction", "flow", "income/expense"),
                currencyIdx = findCol(norm, "currency", "curr", "ccy"),
                noteIdx = noteIdx,
                categoryIdx = categoryIdx,
                accountIdx = findCol(norm, "account", "wallet", "bank", "card", "payment mode", "mode", skip = typeHeader),
                dateIdx = dateIdx,
                labelsIdx = findCol(norm, "labels", "label", "tags", "tag"),
                transferAccountIdx = exactCol(norm, "transferaccount", "transfer account", "to account"),
                statusIdx = exactCol(norm, "status"),
                idIdx = exactCol(norm, "id"),
            )
            return idx to mapping
        }
        return null
    }

    private val dateHeader = Regex("""date|time|day""")
    private val typeHeader = Regex("""type|kind""")

    /** Words too short or common to recognise a column by ("Account Type" is not the Type column). */
    private val exactOnlyAliases = setOf(
        "type", "kind", "flow", "value", "total", "sum", "price", "cost", "amt", "cat", "group", "name", "item",
        "mode", "bank", "card", "tag", "label", "desc", "curr", "ccy",
    )

    private fun findCol(headers: List<String>, vararg aliases: String, skip: Regex? = null): Int? {
        for (alias in aliases) {
            val exact = headers.indexOfFirst { it == alias }
            if (exact >= 0) return exact
        }
        for (alias in aliases) {
            if (alias in exactOnlyAliases) continue
            val partial = headers.indexOfFirst { it.contains(alias) && (skip == null || !skip.containsMatchIn(it)) }
            if (partial >= 0) return partial
        }
        return null
    }

    private fun resolveCsvRowAmountAndType(
        cols: List<String>,
        mapping: CsvHeaderMapping,
        rowCurrency: String?,
        defaultCurrency: String,
    ): Triple<Long, String, String?>? {
        fun parse(cell: String) = parseAmountCell(cell, rowCurrency, defaultCurrency)
        val typeToken = mapping.typeIdx?.let { cols.getOrNull(it) }.orEmpty()
        val explicitType = classifyTypeToken(typeToken)

        val debitParsed = mapping.debitIdx?.let { idx -> cols.getOrNull(idx)?.let(::parse) }
        val creditParsed = mapping.creditIdx?.let { idx -> cols.getOrNull(idx)?.let(::parse) }

        if (debitParsed != null && debitParsed.minor != 0L && (creditParsed == null || creditParsed.minor == 0L)) {
            return Triple(-abs(debitParsed.minor), explicitType ?: "EXPENSE", debitParsed.currencyHint)
        }
        if (creditParsed != null && creditParsed.minor != 0L && (debitParsed == null || debitParsed.minor == 0L)) {
            return Triple(abs(creditParsed.minor), explicitType ?: "INCOME", creditParsed.currencyHint)
        }

        val amountIdx = mapping.amountIdx?.takeIf { it != mapping.dateIdx } ?: return null
        val cell = cols.getOrNull(amountIdx) ?: return null
        val parsed = parse(cell) ?: return null
        if (parsed.minor == 0L) return null

        val txType = explicitType ?: if (parsed.minor < 0L) "EXPENSE" else "INCOME"
        val signedMinor = when (txType) {
            "EXPENSE" -> -abs(parsed.minor)
            "INCOME" -> abs(parsed.minor)
            else -> abs(parsed.minor)
        }
        return Triple(signedMinor, txType, parsed.currencyHint)
    }

    private fun classifyTypeToken(raw: String): String? {
        val clean = raw.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return null
        return when {
            clean in setOf("-", "dr", "d", "expense", "exp", "debit", "outflow", "withdrawal", "spent", "paid") ||
                clean.contains("expense") || clean.contains("debit") || clean.contains("withdraw") || clean.contains("outflow") -> "EXPENSE"
            clean in setOf("+", "cr", "c", "income", "inc", "credit", "inflow", "deposit", "received", "salary") ||
                clean.contains("income") || clean.contains("credit") || clean.contains("deposit") || clean.contains("inflow") -> "INCOME"
            clean.contains("transfer") -> "TRANSFER"
            else -> null
        }
    }
}
