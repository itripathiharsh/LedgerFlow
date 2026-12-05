package com.ledgerflow.app.domain

import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.DebtEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SavingsGoalEntity
import com.ledgerflow.app.data.local.ShoppingItemEntity
import com.ledgerflow.app.data.local.ShoppingListEntity
import com.ledgerflow.app.data.local.TransactionEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object MoneyFormatter {
    private val symbols = DecimalFormatSymbols(Locale.US)

    fun currencySymbol(code: String): String = when (code.uppercase(Locale.US)) {
        "USD" -> "$"
        "EUR" -> "€"
        "GBP" -> "£"
        "INR" -> "₹"
        "JPY" -> "¥"
        "CAD" -> "CA$"
        "AUD" -> "A$"
        "CHF" -> "CHF "
        "SGD" -> "S$"
        else -> "${code.uppercase(Locale.US)} "
    }

    /** Decimal places a currency's minor unit represents; amounts in minor units are scaled by this. */
    fun decimalPlaces(currency: String): Int = if (currency.equals("JPY", ignoreCase = true)) 0 else 2

    fun formatMinor(
        amountMinor: Long,
        currency: String,
        showPlus: Boolean = false,
        masked: Boolean = false,
    ): String {
        if (masked) return "${currencySymbol(currency)}••••"
        val decimals = if (currency.equals("JPY", ignoreCase = true)) 0 else 2
        val divisor = if (decimals == 0) 1.0 else 100.0
        val sign = when {
            amountMinor < 0 -> "-"
            showPlus && amountMinor > 0 -> "+"
            else -> ""
        }
        if (currency.equals("INR", ignoreCase = true)) {
            return "$sign${currencySymbol(currency)}${indianGrouped(amountMinor)}"
        }
        val pattern = if (decimals == 0) "#,##0" else "#,##0.00"
        val formatted = DecimalFormat(pattern, symbols).format(abs(amountMinor) / divisor)
        return "$sign${currencySymbol(currency)}$formatted"
    }

    /** Rupees use lakh and crore grouping (12,34,567.89): the last three digits, then pairs. Exact, no floating point. */
    private fun indianGrouped(amountMinor: Long): String {
        val parts = java.math.BigInteger.valueOf(amountMinor).abs().divideAndRemainder(java.math.BigInteger.valueOf(100))
        val whole = parts[0].toString()
        val head = whole.dropLast(3)
        val grouped = buildString {
            head.reversed().chunked(2).reversed().forEachIndexed { i, chunk ->
                if (i > 0) append(',')
                append(chunk.reversed())
            }
            if (head.isNotEmpty()) append(',')
            append(whole.takeLast(3))
        }
        return "$grouped.${parts[1].toInt().toString().padStart(2, '0')}"
    }

    fun formatEditableDecimal(
        amountMinor: Long,
        currency: String,
    ): String {
        val clean = abs(amountMinor)
        if (clean == 0L) return ""
        val decimals = if (currency.equals("JPY", ignoreCase = true)) 0 else 2
        val divisor = if (decimals == 0) 1.0 else 100.0
        val pattern = if (decimals == 0) "###0" else "###0.00"
        val raw = DecimalFormat(pattern, symbols).format(clean / divisor)
        return if (raw.contains('.')) raw.trimEnd('0').trimEnd('.') else raw
    }

    private const val maxSafeMinor = 1_000_000_000_000_00L

    fun parseDecimalToMinor(
        input: String,
        currency: String = "USD",
        decimalComma: Boolean = AmountText.localeUsesDecimalComma(),
    ): Long? {
        val clean = AmountText.normalizeTyped(input.trim(), decimalComma, decimalPlaces(currency) == 0)
        if (clean.isEmpty()) return null
        val bd = clean.toBigDecimalOrNull() ?: return null
        val scaleFactor = if (currency.equals("JPY", ignoreCase = true)) BigDecimal.ONE else BigDecimal(100)
        return runCatching {
            val scaled = bd.multiply(scaleFactor).setScale(0, RoundingMode.HALF_UP).longValueExact()
            if (abs(scaled) > maxSafeMinor) null else scaled
        }.getOrNull()
    }

    fun sanitizeDecimalInput(
        raw: String,
        currency: String = "USD",
        allowNegative: Boolean = false,
        maxDecimalsOverride: Int? = null,
        decimalComma: Boolean = AmountText.localeUsesDecimalComma(),
    ): String {
        val maxDecimals = maxDecimalsOverride ?: if (currency.equals("JPY", ignoreCase = true)) 0 else 2
        val sb = StringBuilder()
        var seenDot = false
        var decimals = 0
        for ((idx, ch) in AmountText.normalizeTyped(raw, decimalComma, maxDecimals == 0).withIndex()) {
            when {
                ch == '-' && allowNegative && idx == 0 && sb.isEmpty() -> sb.append('-')
                ch.isDigit() -> {
                    if (seenDot && maxDecimals == 0) continue
                    if (!seenDot || decimals < maxDecimals) {
                        sb.append(ch)
                        if (seenDot) decimals++
                    }
                }
                ch == '.' && !seenDot -> {
                    if (maxDecimals == 0) {
                        seenDot = true
                    } else {
                        if (sb.isEmpty() || sb.toString() == "-") sb.append('0')
                        sb.append('.')
                        seenDot = true
                    }
                }
            }
        }
        return sb.toString()
    }

    /** Capitalises names typed all in one case. A name with its own capitals, such as "McKay", is kept. */
    fun toTitleCaseName(raw: String): String = raw
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word ->
            val uniform = word == word.lowercase(Locale.US) || word == word.uppercase(Locale.US)
            if (!uniform) return@joinToString word
            word.lowercase(Locale.US).replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
            }
        }
}

object FxConverter {
    private val defaultUsdRates = linkedMapOf(
        "USD" to 1.0,
        "EUR" to 0.925,
        "GBP" to 0.79,
        "INR" to 84.4,
        "JPY" to 154.2,
        "CAD" to 1.4,
        "AUD" to 1.54,
        "CHF" to 0.88,
        "CZK" to 23.4,
        "PLN" to 4.1,
        "SGD" to 1.34,
        "AED" to 3.6725,
    )

    @Volatile
    private var usdRates: Map<String, Double> = defaultUsdRates

    @Volatile
    var lastRatesSource: String = "Offline baseline"
        private set

    /** Codes the last live table actually published; empty while only the built-in baseline is in use. */
    @Volatile
    private var liveCodes: Set<String> = emptySet()

    fun supportedCurrencies(): List<String> = defaultUsdRates.keys.toList()

    /** Currencies offered when choosing a base currency: the common ones first, then every other supported code. */
    fun pickerCurrencies(): List<String> =
        (listOf("INR", "USD", "EUR", "GBP", "JPY", "CAD", "AUD", "SGD") + supportedCurrencies()).distinct()

    /**
     * Supported currencies whose rate is still the built-in figure although live rates are in use,
     * because the provider does not publish them (AED, for one). Empty before any live table arrives.
     */
    fun baselineOnlyCodes(): Set<String> =
        if (liveCodes.isEmpty()) emptySet() else defaultUsdRates.keys - liveCodes

    /** Without a rate an amount cannot be converted, so such currencies must not be let in. */
    fun hasRate(code: String): Boolean = code.trim().uppercase(Locale.US) in usdRates

    fun updateRatesFromUsdBase(rates: Map<String, Double>, sourceLabel: String? = null) {
        if (rates.isEmpty()) return
        val merged = defaultUsdRates.toMutableMap()
        val published = HashSet<String>()
        rates.forEach { (k, v) ->
            // NaN fails the comparison; Infinity would turn every conversion into nonsense.
            if (v.isFinite() && v > 0.0) {
                val code = k.uppercase(Locale.US)
                merged[code] = v
                published += code
            }
        }
        // A table with no usable entry changes nothing, not even the label.
        if (published.isEmpty()) return
        usdRates = merged
        liveCodes = published
        if (!sourceLabel.isNullOrBlank()) {
            lastRatesSource = sourceLabel
        }
    }

    internal fun resetToBaselineForTests() {
        usdRates = defaultUsdRates
        liveCodes = emptySet()
        lastRatesSource = "Offline baseline"
    }

    fun convertMinor(amountMinor: Long, fromCurrency: String, toCurrency: String): Long {
        val from = fromCurrency.uppercase(Locale.US)
        val to = toCurrency.uppercase(Locale.US)
        if (from == to) return amountMinor
        // A code with no rate is never converted: guessing "1 unit = 1 USD" would freeze a wrong
        // appliedMinor into the books. Input paths reject such codes (hasRate); data arriving from a
        // backup or another phone is carried through unchanged instead of being mis-scaled.
        val fromRate = usdRates[from] ?: return amountMinor
        val toRate = usdRates[to] ?: return amountMinor
        val ratio = toRate / fromRate
        // The rate applies to major units, and currencies differ in how many minor units make one.
        return BigDecimal.valueOf(amountMinor)
            .multiply(BigDecimal.valueOf(ratio))
            .movePointRight(MoneyFormatter.decimalPlaces(to) - MoneyFormatter.decimalPlaces(from))
            .setScale(0, RoundingMode.HALF_UP)
            .toLong()
    }
}

object CalculatorEngine {
    /**
     * Evaluates basic left-to-right / precedence arithmetic expressions cleanly for fast mobile entry.
     * Supports +, -, *, / (plus unicode × and ÷) and decimal values. Returns minor cents on success.
     */
    fun evaluateToMinor(expr: String, currency: String = "USD"): Long? {
        val clean = expr
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace(" ", "")
            .trim()
        if (clean.isEmpty()) return null
        val trimmed = clean.trimEnd('+', '-', '*', '/')
        if (trimmed.isEmpty()) return null
        val value = evaluateExpression(trimmed) ?: return null
        if (!value.isFinite() || value < 0.0 || value > 10_000_000_000_000.0) return null
        // Scale in decimal: 8.325 * 100.0 is 832.4999... in binary floating point and would round down.
        val minor = BigDecimal.valueOf(value)
            .movePointRight(MoneyFormatter.decimalPlaces(currency))
            .setScale(0, RoundingMode.HALF_UP)
            .toLong()
        return if (minor < 0L || minor > 1_000_000_000_000_00L) null else minor
    }

    private fun evaluateExpression(input: String): Double? {
        val tokens = mutableListOf<String>()
        val numBuf = StringBuilder()
        for (i in input.indices) {
            val ch = input[i]
            if (ch.isDigit() || ch == '.') {
                numBuf.append(ch)
            } else if (ch in listOf('+', '-', '*', '/')) {
                if (numBuf.isEmpty()) {
                    if (ch == '-' && tokens.isEmpty()) {
                        numBuf.append(ch)
                        continue
                    }
                    return null
                }
                tokens.add(numBuf.toString())
                numBuf.clear()
                tokens.add(ch.toString())
            } else {
                return null
            }
        }
        if (numBuf.isNotEmpty()) tokens.add(numBuf.toString())
        if (tokens.isEmpty() || tokens.size % 2 == 0) return null

        val numbers = mutableListOf<Double>()
        val ops = mutableListOf<String>()
        tokens.first().toDoubleOrNull()?.let { numbers.add(it) } ?: return null

        var i = 1
        while (i < tokens.size) {
            val op = tokens[i]
            val rhs = tokens[i + 1].toDoubleOrNull() ?: return null
            if (op == "*" || op == "/") {
                val lhs = numbers.removeAt(numbers.lastIndex)
                val res = if (op == "*") lhs * rhs else {
                    if (abs(rhs) < 1e-12) return null
                    lhs / rhs
                }
                numbers.add(res)
            } else {
                ops.add(op)
                numbers.add(rhs)
            }
            i += 2
        }

        var total = numbers.first()
        for (j in ops.indices) {
            total = if (ops[j] == "+") total + numbers[j + 1] else total - numbers[j + 1]
        }
        return total
    }
}

object MagicRuleEngine {
    data class MatchResult(
        val categoryId: String?,
        val label: String?,
        val matched: Boolean,
    )

    /** A keyword shorter than this would match nearly every entry ("a", "e"). */
    const val MIN_KEYWORD_LENGTH = 2

    /** The keywords of a rule: separated by "|" or ",", trimmed, case- and accent-insensitive. */
    fun keywords(matchPattern: String): List<String> =
        matchPattern.split("|", ",").map { TextSearch.normalize(it).trim() }.filter { it.isNotEmpty() }

    /** Null when [matchPattern] can be saved as a rule, else why not (an English message for [tr]). */
    fun patternProblem(matchPattern: String): String? {
        val words = keywords(matchPattern)
        return when {
            words.isEmpty() -> "Enter at least one keyword"
            words.any { it.length < MIN_KEYWORD_LENGTH || it.none { c -> c.isLetterOrDigit() } } ->
                "Each keyword needs at least 2 characters (letters or digits)"
            else -> null
        }
    }

    private fun isWordChar(c: Char): Boolean =
        c.isLetterOrDigit() || Character.getType(c).let {
            it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt()
        }

    /** [keyword] appears in [text] as a whole word or phrase ("car" is not in "carrefour"). */
    internal fun containsWord(text: String, keyword: String): Boolean {
        var from = text.indexOf(keyword)
        while (from >= 0) {
            val end = from + keyword.length
            if ((from == 0 || !isWordChar(text[from - 1])) && (end == text.length || !isWordChar(text[end]))) return true
            from = text.indexOf(keyword, from + 1)
        }
        return false
    }

    /**
     * Matches [rules] (oldest first) against the entry, whole words only. The category comes from the
     * first matching rule that yields a usable one, so a label-only rule never shadows a later rule that
     * files the entry; the label comes from the first matching rule that has one. When [categories]
     * (the active ones) is given, a rule whose category is gone, or is the wrong kind for [txType],
     * still contributes its label but never its category.
     */
    fun apply(
        merchant: String,
        note: String,
        rules: List<MagicRuleEntity>,
        categories: List<CategoryEntity>? = null,
        txType: String? = null,
    ): MatchResult {
        val haystack = TextSearch.normalize("$merchant $note")
        var categoryId: String? = null
        var label: String? = null
        var matched = false
        for (rule in rules.sortedBy { it.createdAtEpochMs }) {
            if (!rule.enabled || rule.deletedAtEpochMs != null) continue
            if (keywords(rule.matchPattern).none { containsWord(haystack, it) }) continue
            matched = true
            if (categoryId == null) categoryId = rule.targetCategoryId?.takeIf { usableTarget(it, categories, txType) }
            if (label == null) label = rule.targetLabel.ifBlank { null }
            if (categoryId != null && label != null) break
        }
        return MatchResult(categoryId = categoryId, label = label, matched = matched)
    }

    /** No category list means "not checked"; otherwise the category must be live and, given [txType], fit it. */
    fun usableTarget(categoryId: String, categories: List<CategoryEntity>?, txType: String?): Boolean {
        if (categories == null) return true
        val category = categories.firstOrNull { it.id == categoryId && it.deletedAtEpochMs == null } ?: return false
        return txType == null || (category.kind == "INCOME") == (txType == "INCOME")
    }
}

object NotificationParser {
    // Currency codes an alert can name; Settings offers these, so an alert in one is read as that money.
    private const val CODES = "INR|USD|EUR|GBP|JPY|CAD|AUD|SGD"
    private val dollarCurrencies = setOf("USD", "CAD", "AUD", "SGD", "NZD", "HKD")

    // Balances and card limits quoted in an alert are not the amount that moved.
    private val balanceClausePattern = Regex(
        """(?i)\b(?:avl\.?\s*(?:bal(?:ance)?|lmt|limit)|avail(?:able)?\.?\s*(?:credit\s*)?(?:bal(?:ance)?|lmt|limit)|(?:total\s+)?credit\s+(?:lmt|limit)|closing\s*bal(?:ance)?|total\s*bal(?:ance)?|cur\.?\s*bal(?:ance)?|updated\s*bal(?:ance)?)\b(?:\s*is)?\s*[:\-]?\s*(?:Rs\.?|INR|USD|EUR|GBP|JPY|[€$£₹¥])?\s*(?:${AmountText.ALERT_NUMBER}|[0-9,]+(?:\.[0-9]{1,2})?)"""
    )

    // Safety and helpline wording banks append to real alerts.
    private val safetyFooterPatterns = listOf(
        Regex("""(?i)\b(?:please\s+)?(?:do\s*not|don'?t|never)\s+(?:share|disclose)\b[^.!?\n]*[.!?]?"""),
        Regex("""(?i)(?:\bif\s+)?\bnot\s+(?:done\s+by\s+)?(?:you|u)\b\s*\?.*$"""),
        Regex("""(?i)\bif\s+not\s+(?:done\s+by\s+)?(?:you|u)\b.*$"""),
        Regex("""(?i)\bSMS\s+BLOCK.*$"""),
    )

    private val failurePattern = Regex(
        """(?i)\b(failed|declined|unsuccessful|could\s+not\s+(?:be\s+)?complete(?:d)?|couldn't\s+complete|not\s+completed|rejected|cancelled|canceled|timed\s*out|expired|insufficient\s+(?:balance|funds)|wrong\s+pin|incorrect\s+pin|invalid\s+pin|unable\s+to\s+process|is\s+requesting|request\s+from|requested\s+(?:money|₹|rs|inr)|collect\s+request|approve\s+(?:payment|mandate)|otp\s+is|one\s+time\s+password|verification\s+code|weekly\s+summary|monthly\s+statement)\b"""
    )

    // Wording that makes an alert not a payment at all (a code, a summary, a request for money).
    private val notAPaymentPattern = Regex(
        """(?i)\b(is\s+requesting|request\s+from|requested\s+(?:money|₹|rs|inr)|collect\s+request|approve\s+(?:payment|mandate)|otp\s+is|one\s+time\s+password|verification\s+code|weekly\s+summary|monthly\s+statement)\b"""
    )

    // Failure words that can also appear in a side remark of a completed payment ("failed payments are refunded").
    private val softFailureWord = Regex(
        """(?i)^(failed|declined|unsuccessful|rejected|cancelled|canceled|timed\s*out|expired)$"""
    )

    private val futureWording = Regex("""(?i)\b(?:will|shall|would)\s+be\b""")

    // What marks failure wording as a general remark rather than the verdict on this payment.
    private val sideRemarkCue = Regex("""(?i)\b(?:earlier|previous(?:ly)?|past|any|if|in\s+case|incase|whenever|may|might|can|could|failed\s+(?:payments?|transactions?|txns?))\b""")

    // Reminders and future debits mention money that has not moved.
    private val notYetAPaymentPattern = Regex(
        """(?i)(\bis\s+due\b|\bdue\s+(?:on|by|date)\b|\bwill\s+be\s+(?:auto[-\s]?)?(?:debited|credited|deducted|charged|paid)\b|\bscheduled\s+(?:for|on)\b|\breminder\b|\bto\s+avoid\s+(?:late\s+)?(?:charges|fees?|penalty)\b)"""
    )

    // Advertising that banks and payment apps add around, and often after, a real alert.
    private val promotionPattern = Regex(
        """(?i)(\bget\b[^.!?]{0,40}\b(?:cashback|discount|reward|off)\b|\bwin\b[^.!?]{0,30}\b(?:cashback|rewards?|up\s*to)\b|\bup\s*to\s*(?:rs\.?|inr|₹|\$)|\bon\s+your\s+next\b|\boffer\s+(?:valid|on|ends)\b|\bapply\s+now\b|\bpre-?approved\b|\beligible\s+for\b|\buse\s+code\b|\bscratch\s+card\b)"""
    )

    private val completedPaymentVerb = Regex(
        """(?i)\b(paid|spent|charged|debited|auto-?debited|credited|received|sent|withdrawn|deducted|deposited|refunded|reversed|transferred|purchased)\b"""
    )

    // What is left hanging when the rest of a sentence is cut away: "to Swiggy and" becomes "to Swiggy".
    private val danglingJoin = Regex("""(?i)(?:\s+(?:and|also|plus|&))?[\s,;:\-]*$""")

    // Splits after . ! ? but not after the abbreviations bank alerts are full of.
    private val sentenceBreak = Regex(
        """(?<=[.!?])(?<![Rr][Ss]\.)(?<![Nn][Oo]\.)(?<![Rr]ef\.)(?<![Aa]vl\.)(?<![Aa]cct\.)\s+"""
    )

    private val refundReversalPattern = Regex(
        """(?i)\b(refund(?:ed)?|reversal|reversed\s+(?:to|back|into)|cashback\s+(?:of\s+[^.!?]{0,20}\s+)?(?:credited|received)|chargeback)\b"""
    )

    // An alert can use both kinds of word ("debited ... ; RAHUL credited"). Whichever appears first
    // describes the account holder's side, so both patterns are searched for their first position.
    private val creditPattern = Regex(
        """(?i)\b(received|credited|deposited|paid\s+(?:to\s+)?you|sent\s+(?:to\s+)?you|added\s+to\s+(?:your\s+)?(?:a/c|acct?|account|wallet)|refund(?:ed)?|reversal|reversed|chargeback|cashback)\b"""
    )

    private val debitPattern = Regex(
        """(?i)\b(paid(?!\s+(?:to\s+)?you\b)|sent(?!\s+(?:to\s+)?you\b)|spent|charged|purchase(?:d)?|debited|auto-?debited|debit\s+(?:of|for|by)|transferred|withdrawn|deducted|used\s+for|payment\s+(?:of|to|for|at))\b"""
    )

    private val paidVerbAmountPattern = Regex(
        """(?i)\b(?:paid|spent|charged|purchase(?:d)?|sent|debited|auto-?debited|debit|received|credited|refund(?:ed)?|deposited|withdrawn|deducted|transferred)\b(?:\s+(?:you|of|by|for|with|from|amount))*\s*(Rs\.?|${CODES}|[€$£₹¥])?\s*(${AmountText.ALERT_NUMBER})"""
    )

    private val amountBeforeVerbPattern = Regex(
        """(?i)(?<![A-Za-z])(Rs\.?|${CODES}|[€$£₹¥])\s*(${AmountText.ALERT_NUMBER})\s+(?:has\s+been\s+|was\s+|is\s+)?(?:paid|spent|charged|debited|credited|received|refunded|reversed|sent|deducted|withdrawn|deposited)"""
    )

    private val currencyBeforeAmountPattern = Regex(
        """(?i)(?<![A-Za-z])(Rs\.?|${CODES}|[€$£₹¥])\s*(${AmountText.ALERT_NUMBER})"""
    )

    private val currencyAfterAmountPattern = Regex(
        """(?i)\b(${AmountText.ALERT_NUMBER})\s*(${CODES})\b"""
    )

    // A bare code after the amount ("Debited 50 AED"): money in a currency this app cannot read.
    private val supportedCodeAfterAmount = Regex("""(?i)^\s*(${CODES})\b""")
    private val codeAfterAmount = Regex("""^\s*([A-Z]{3})\b""")
    private val isoCurrencyCodes: Set<String> by lazy {
        java.util.Currency.getAvailableCurrencies().map { it.currencyCode }.toSet()
    }

    private val merchantIncomeFromPattern = Regex(
        """(?i)\bfrom\s+([A-Za-z0-9][A-Za-z0-9 &'.\-]{1,64}?)(?=\s+(?:credited|deposited|received|sent|paid|via|in|into|on|to|using|for|ref|upi|utr|rrn|txn|order|with|avl)\b|\.\s|\s*[•|(\[\n]|$)"""
    )

    private val merchantPaidYouPattern = Regex(
        """(?i)^([A-Za-z0-9][A-Za-z0-9 &'.\-]{1,64}?)\s+(?:paid|sent)\s+you\b"""
    )

    private val merchantAtOrToPattern = Regex(
        """(?i)\b(?:at|to|towards)\s+([A-Za-z0-9][A-Za-z0-9 &'.\-]{1,64}?)(?=\s+(?:via|with|on|from|using|for|checking|card|a/c|acct|account|ref|refno|upi|utr|rrn|txn|order|avl|was|is|has)\b|\.\s|\s*[•|(\[\n;]|$)"""
    )

    private val referenceIdPattern = Regex(
        """(?i)\b(?:upi\s*ref(?:erence)?(?:\s*(?:no\.?|number|id))?|rrn|utr|txn\s*(?:id|no\.?|ref)?|transaction\s*(?:id|no\.?|ref(?:erence)?(?:\s*(?:no\.?|number|id))?)|order\s*id|ref(?:erence)?(?:\s*(?:no\.?|number|id|#))?)[:\s#-]*([A-Z0-9]{6,24})\b"""
    )

    private val lastFourPatterns = listOf(
        Regex("""(?i)(?:a/c|acct?|account|card|ending(?:\s+in)?|via|from|to\s+a/c)\s*(?:no\.?\s*)?(?:xx+|x+|\*+|•+)?\s*([0-9]{4})\b"""),
        Regex("""(?:••|\*\*|XX|xx)([0-9]{4})\b"""),
    )

    private val bankHintRegex = Regex(
        """(?i)\b(HDFC(?:\s+Bank)?|SBI(?:\s+YONO)?|ICICI(?:\s+Bank)?|Axis(?:\s+Bank)?|Kotak(?:\s+Bank)?|IDFC(?:\s+First)?|Bank\s+of\s+Baroda|BOB|Canara(?:\s+Bank)?|IndusInd(?:\s+Bank)?|Chase|Monzo|Revolut|Wise|Credit\s+Card|Debit\s+Card|Checking|Savings|Cash\s+Wallet)\b"""
    )

    private val genericTitleNoise = listOf(
        "google pay", "google wallet", "phonepe", "paytm", "bhim", "cred",
        "sbi", "hdfc bank", "icici bank", "axis bank", "kotak bank",
        "alert", "notification", "money received", "payment successful", "transaction successful",
        "money transfer", "bank transfer", "fund transfer", "upi transfer",
        "imps transfer", "neft transfer", "transfer successful",
    )

    enum class NotificationParseKind {
        PAYMENT,
        FAILURE_OR_DECLINED,
        IGNORED,
    }

    data class ParsedPayment(
        val merchant: String?,
        val amountMinor: Long,
        val currency: String,
        val txType: String = "EXPENSE", // EXPENSE or INCOME
        val isRefundOrReversal: Boolean = false,
        val referenceId: String? = null,
        val accountLastFour: String? = null,
        val bankOrAccountHint: String? = null,
        val sourceApp: String = "",
    )

    data class ParseInspection(
        val kind: NotificationParseKind,
        val payment: ParsedPayment? = null,
        val referenceId: String? = null,
        /** For [NotificationParseKind.FAILURE_OR_DECLINED]: the alert is a code, summary or request, not a failed payment. */
        val notAPayment: Boolean = false,
    )

    /**
     * When the only failure wording is a side remark in a sentence that names no amount, and another
     * sentence reports a completed payment, returns the parts without the remark. Null means the
     * alert really is a failure.
     */
    private fun withoutSideRemarks(parts: List<String>): List<String>? {
        var remarkSeen = false
        var completed = false
        val kept = parts.map { part ->
            part.split(sentenceBreak).filter { sentence ->
                val failure = failurePattern.findAll(sentence).toList()
                if (failure.isEmpty()) {
                    if (completedPaymentVerb.containsMatchIn(sentence) && !futureWording.containsMatchIn(sentence) &&
                        (currencyBeforeAmountPattern.containsMatchIn(sentence) ||
                            currencyAfterAmountPattern.containsMatchIn(sentence) ||
                            paidVerbAmountPattern.containsMatchIn(sentence))
                    ) {
                        completed = true
                    }
                    return@filter true
                }
                val names = failure.any { !softFailureWord.matches(it.value.trim()) } ||
                    !sideRemarkCue.containsMatchIn(sentence) ||
                    currencyBeforeAmountPattern.containsMatchIn(sentence) ||
                    currencyAfterAmountPattern.containsMatchIn(sentence) ||
                    paidVerbAmountPattern.containsMatchIn(sentence)
                if (names) return null
                remarkSeen = true
                false
            }.joinToString(" ")
        }
        return kept.takeIf { remarkSeen && completed }
    }

    fun inspectNotification(
        title: String,
        text: String,
        defaultCurrency: String = "USD",
        sourceApp: String = "",
        subText: String = "",
        defaultBankHint: String? = null,
    ): ParseInspection {
        val cleanTitle = title.trim()
        val cleanText = text.trim()
        val cleanSub = subText.trim()
        val fullCombined = listOf(cleanTitle, cleanText, cleanSub).filter { it.isNotEmpty() }.joinToString(" ")
        if (fullCombined.isBlank()) return ParseInspection(NotificationParseKind.IGNORED)

        val refId = extractReferenceId(fullCombined)
        // Advertising is cut away first, so its words and amounts cannot decide anything.
        var parts = listOf(cleanTitle, cleanText, cleanSub)
            .map { cutSentences(withoutSafetyFooter(it), promotionPattern).first }

        val failureText = parts.filter { it.isNotEmpty() }.joinToString(" . ")
        if (failurePattern.containsMatchIn(failureText)) {
            parts = withoutSideRemarks(parts) ?: return ParseInspection(
                kind = NotificationParseKind.FAILURE_OR_DECLINED,
                referenceId = refId,
                notAPayment = notAPaymentPattern.containsMatchIn(failureText),
            )
        }
        val happened = parts.map { cutSentences(it, notYetAPaymentPattern) }
        val (titlePart, textPart, subPart) = happened.map { it.first }
        val statement = listOf(titlePart, textPart, subPart).filter { it.isNotEmpty() }.joinToString(" . ")
        // Once part of an alert is about the future, only a completed payment elsewhere in it counts.
        if (happened.any { it.second } && !completedPaymentVerb.containsMatchIn(statement)) {
            return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)
        }

        val firstCredit = creditPattern.find(statement)?.range?.first
        val firstDebit = debitPattern.find(statement)?.range?.first
        if (firstCredit == null && firstDebit == null) {
            return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)
        }
        val isCredit = firstCredit != null && (firstDebit == null || firstCredit < firstDebit)
        val isRefund = isCredit && refundReversalPattern.containsMatchIn(statement)
        val txType = if (isCredit) "INCOME" else "EXPENSE"

        // Strip balances so we parse the transaction amount rather than an account balance
        val titleNoBal = balanceClausePattern.replace(titlePart, " ")
        val textNoBal = balanceClausePattern.replace(textPart, " ")
        val subNoBal = balanceClausePattern.replace(subPart, " ")
        val amountSearchText = listOf(titleNoBal, textNoBal, subNoBal).filter { it.isNotBlank() }.joinToString(" ")

        val amountMatch = amountBeforeVerbPattern.find(amountSearchText)
            ?: paidVerbAmountPattern.find(amountSearchText)
            ?: currencyBeforeAmountPattern.find(amountSearchText)
            ?: currencyAfterAmountPattern.find(amountSearchText)
            ?: return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)

        var rawSym: String
        val rawNumStr: String
        if (amountMatch.groupValues[1].firstOrNull()?.isDigit() == true) {
            rawNumStr = AmountText.fromAlert(amountMatch.groupValues[1])
            rawSym = amountMatch.groupValues[2].trim().uppercase(Locale.US)
        } else {
            rawSym = amountMatch.groupValues[1].trim().uppercase(Locale.US)
            rawNumStr = AmountText.fromAlert(amountMatch.groupValues[2])
        }

        if (rawSym.isEmpty()) {
            // "Debited 50 AED": a code this app cannot read is not the user's own currency.
            val tail = amountSearchText.substring(amountMatch.range.last + 1)
            val named = supportedCodeAfterAmount.find(tail)?.groupValues?.get(1)?.uppercase(Locale.US)
            val code = codeAfterAmount.find(tail)?.groupValues?.get(1)
            if (named != null) {
                rawSym = named
            } else if (code != null && code in isoCurrencyCodes && code != defaultCurrency.trim().uppercase(Locale.US)) {
                return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)
            }
        }
        val baseCode = defaultCurrency.trim().uppercase(Locale.US)
        val currency = when (rawSym) {
            "$" -> if (baseCode in dollarCurrencies) baseCode else "USD"
            "€" -> "EUR"
            "£" -> "GBP"
            "¥" -> "JPY"
            "₹", "RS", "RS." -> "INR"
            "USD", "EUR", "GBP", "INR", "JPY", "CAD", "AUD", "SGD" -> rawSym
            else -> baseCode.ifBlank { "USD" }
        }

        val bd = rawNumStr.toBigDecimalOrNull() ?: return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)
        if (bd <= BigDecimal.ZERO) return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)
        val scale = if (currency == "JPY") BigDecimal.ONE else BigDecimal(100)
        val magMinor = runCatching {
            bd.multiply(scale).setScale(0, RoundingMode.HALF_UP).longValueExact()
        }.getOrNull() ?: return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)
        if (magMinor <= 0L || magMinor > 1_000_000_000_000_00L) {
            return ParseInspection(NotificationParseKind.IGNORED, referenceId = refId)
        }

        val signedMinor = if (txType == "INCOME") magMinor else -magMinor
        val merchant = extractMerchant(titlePart, textPart, isCredit)
        val lastFour = extractLastFour(fullCombined)
        // A bank named as the merchant ("to HDFC Bank Credit Card") is not the account the money left.
        val hintText = merchant?.takeIf { it.isNotBlank() }?.let { fullCombined.replace(it, " ", ignoreCase = true) } ?: fullCombined
        val bankHint = extractBankHint(hintText) ?: defaultBankHint?.takeIf { it.isNotBlank() }

        return ParseInspection(
            kind = NotificationParseKind.PAYMENT,
            referenceId = refId,
            payment = ParsedPayment(
                merchant = merchant,
                amountMinor = signedMinor,
                currency = currency,
                txType = txType,
                isRefundOrReversal = isRefund,
                referenceId = refId,
                accountLastFour = lastFour,
                bankOrAccountHint = bankHint,
                sourceApp = sourceApp,
            ),
        )
    }

    /** Advertising or a reminder about money that has not moved: never worth offering as a payment. */
    fun isPromotionOrReminder(text: String): Boolean =
        promotionPattern.containsMatchIn(text) || notYetAPaymentPattern.containsMatchIn(text)

    fun parsePaymentNotification(
        title: String,
        text: String,
        defaultCurrency: String = "USD",
        sourceApp: String = "",
        subText: String = "",
        defaultBankHint: String? = null,
    ): ParsedPayment? = inspectNotification(
        title = title,
        text = text,
        defaultCurrency = defaultCurrency,
        sourceApp = sourceApp,
        subText = subText,
        defaultBankHint = defaultBankHint,
    ).payment

    fun parseGooglePayNotification(title: String, text: String, defaultCurrency: String = "USD"): ParsedPayment? =
        parsePaymentNotification(title = title, text = text, defaultCurrency = defaultCurrency, sourceApp = "Google Pay")

    private fun withoutSafetyFooter(text: String): String =
        safetyFooterPatterns.fold(text) { current, pattern -> pattern.replace(current, " ") }.trim()

    /**
     * Removes from each sentence everything from the first match of [pattern]. When the match is a
     * statement about the future, the words before it survive only if they report a completed
     * payment. The second value says whether anything was cut.
     */
    private fun cutSentences(text: String, pattern: Regex): Pair<String, Boolean> {
        var cut = false
        val kept = text.split(sentenceBreak).mapNotNull { sentence ->
            val match = pattern.find(sentence) ?: return@mapNotNull sentence
            cut = true
            val before = sentence.substring(0, match.range.first).trim().replace(danglingJoin, "")
            before.takeIf { it.isNotEmpty() && (pattern === promotionPattern || completedPaymentVerb.containsMatchIn(it)) }
        }
        return kept.joinToString(" ").trim() to cut
    }

    private fun extractReferenceId(text: String): String? {
        // The first label can be followed by a word, not an id ("reference number 4123..."), so keep looking.
        return referenceIdPattern.findAll(text)
            .map { it.groupValues.getOrNull(1)?.trim()?.uppercase(Locale.US).orEmpty() }
            .firstOrNull { it.length >= 6 && it.any(Char::isDigit) }
    }

    private fun extractLastFour(text: String): String? {
        for (p in lastFourPatterns) {
            val found = p.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (found != null && found.length == 4 && found.all(Char::isDigit)) {
                return found
            }
        }
        return null
    }

    private fun extractBankHint(text: String): String? {
        val found = bankHintRegex.find(text)?.groupValues?.getOrNull(1)?.trim() ?: return null
        return found.replace(Regex("""(?i)\s+Bank$"""), "").trim()
    }

    private fun extractMerchant(title: String, text: String, isCredit: Boolean): String? {
        val rawCandidate = if (isCredit) {
            merchantPaidYouPattern.find(title)?.groupValues?.getOrNull(1)
                ?: merchantPaidYouPattern.find(text)?.groupValues?.getOrNull(1)
                ?: merchantIncomeFromPattern.find(title)?.groupValues?.getOrNull(1)
                ?: merchantIncomeFromPattern.find(text)?.groupValues?.getOrNull(1)
                ?: merchantAtOrToPattern.find(text)?.groupValues?.getOrNull(1)
        } else {
            merchantAtOrToPattern.find(title)?.groupValues?.getOrNull(1)
                ?: merchantAtOrToPattern.find(text)?.groupValues?.getOrNull(1)
        }?.let(::cleanMerchantName)

        if (!rawCandidate.isNullOrBlank()) return rawCandidate

        val fallbackTitle = title
            .takeIf { t ->
                t.isNotBlank() &&
                    genericTitleNoise.none { noise -> t.contains(noise, ignoreCase = true) } &&
                    !currencyBeforeAmountPattern.containsMatchIn(t) &&
                    !debitPattern.containsMatchIn(t) &&
                    !creditPattern.containsMatchIn(t)
            }
            ?.let(::cleanMerchantName)
        return fallbackTitle
    }

    private fun cleanMerchantName(raw: String): String? {
        val cleaned = raw
            .replace(Regex("""(?i)\b(?:a/c|acct?|account|card|upi|wallet)\b.*$"""), "")
            .trim()
            .trimEnd('.', ',', '-', ':', ';')
            .trim()
        if (cleaned.length < 2) return null
        val lower = cleaned.lowercase(Locale.US)
        if (lower in setOf("your", "a/c", "acct", "account", "upi", "bank", "card", "wallet", "transfer")) return null
        if (genericTitleNoise.any { lower == it }) return null
        return cleaned.take(64)
    }
}

object AccountMatcher {
    private val genericHints = setOf("credit card", "debit card", "checking", "savings", "cash wallet")

    /**
     * Deterministically matches an active account by explicit last-4 digits or bank/account hint.
     * Returns UNASSIGNED ("") rather than guessing when ambiguous or unidentifiable.
     */
    fun matchAccountId(
        accounts: List<AccountEntity>,
        bankHint: String?,
        lastFour: String?,
    ): String {
        val active = accounts.filter { it.deletedAtEpochMs == null }
        if (active.isEmpty()) return TransactionEntity.UNASSIGNED_ACCOUNT_ID

        val cleanLast4 = lastFour?.trim()?.takeIf { it.length == 4 && it.all(Char::isDigit) }
        val cleanHint = bankHint?.trim()?.lowercase(Locale.US)?.takeIf { it.length >= 2 }

        if (cleanLast4 != null) {
            val byLast4 = active.filter { it.lastFour.trim() == cleanLast4 }
            if (byLast4.size == 1) return byLast4.first().id
            if (byLast4.size > 1 && cleanHint != null) {
                val narrowed = byLast4.filter { matchesBankHint(it, cleanHint) }
                if (narrowed.size == 1) return narrowed.first().id
            }
            return TransactionEntity.UNASSIGNED_ACCOUNT_ID
        }

        if (cleanHint != null) {
            val byHint = active.filter { matchesBankHint(it, cleanHint) }
            if (byHint.size == 1) return byHint.first().id
        }

        return TransactionEntity.UNASSIGNED_ACCOUNT_ID
    }

    private fun matchesBankHint(account: AccountEntity, cleanHint: String): Boolean {
        val nameLower = account.name.lowercase(Locale.US)
        val instLower = account.institution.lowercase(Locale.US)
        // "Savings" or "Credit Card" says what kind of account, not whose: it must be the whole name.
        if (cleanHint in genericHints) return nameLower == cleanHint || instLower == cleanHint
        return nameLower.contains(cleanHint) || instLower.contains(cleanHint)
    }
}

object AnalyticsCalculator {
    data class DashboardMetrics(
        val netWorthMinor: Long,
        val inflowMinor: Long,
        val outflowMinor: Long,
        val netSavingsMinor: Long,
        val savingsRatePercent: Int,
        val weeklyInflow: List<Long>,
        val weeklyOutflow: List<Long>,
    )

    data class BudgetProgress(
        val budget: BudgetEntity,
        val spentMinor: Long,
        val remainingMinor: Long,
        val ratio: Float,
        val onTrack: Boolean,
    )

    data class PortfolioSummary(
        val totalValueMinor: Long,
        val totalCostMinor: Long,
        val gainMinor: Long,
        val gainPercent: Double,
        val stocksValueMinor: Long,
        val cryptoValueMinor: Long,
        val forexValueMinor: Long,
    )

    data class CategorySpendSlice(
        val categoryId: String?,
        val name: String,
        val colorHex: String,
        val amountMinor: Long,
        val txCount: Int,
        val ratio: Float,
    )

    data class DailySpendCell(
        val dayStartMs: Long,
        val dayOfMonth: Int,
        val label: String,
        val totalMinor: Long,
        val txCount: Int,
        val level: Int,
        val isFuture: Boolean = false,
    )

    data class MonthlyHeatmapData(
        val monthLabel: String,
        val firstDayWeekdayOffset: Int, // 0 = Mon .. 6 = Sun
        val cells: List<DailySpendCell>,
        val activeDays: Int,
        val maxDailyMinor: Long,
        val totalMonthMinor: Long,
        val todayDayOfMonth: Int,
    )

    data class RollingHeatmapData(
        val weekCount: Int,
        val cells: List<DailySpendCell>, // Always weekCount * 7 ordered week-by-week (Mon..Sun)
        val activeDays: Int,
        val maxDailyMinor: Long,
        val totalPeriodMinor: Long,
    )

    fun computeDashboard(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        baseCurrency: String,
        monthStartEpochMs: Long,
    ): DashboardMetrics {
        val netWorthMinor = NetWorth.minor(accounts, baseCurrency)

        val monthTx = transactions.filter { CashFlow.counts(it) && it.occurredAtEpochMs >= monthStartEpochMs }
        var inflow = 0L
        var outflow = 0L
        val weekIn = LongArray(4)
        val weekOut = LongArray(4)

        for (tx in monthTx) {
            val converted = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            val daysOffset = ((tx.occurredAtEpochMs - monthStartEpochMs) / 86_400_000L).toInt().coerceIn(0, 27)
            val weekIdx = (daysOffset / 7).coerceIn(0, 3)
            when (tx.txType) {
                "INCOME" -> {
                    inflow += converted
                    weekIn[weekIdx] += converted
                }
                "EXPENSE" -> {
                    outflow += converted
                    weekOut[weekIdx] += converted
                }
            }
        }

        val net = inflow - outflow
        val rate = if (inflow > 0) ((net.toDouble() / inflow.toDouble()) * 100.0).roundToLong().toInt().coerceIn(-999, 100) else 0
        return DashboardMetrics(
            netWorthMinor = netWorthMinor,
            inflowMinor = inflow,
            outflowMinor = outflow,
            netSavingsMinor = net,
            savingsRatePercent = rate,
            weeklyInflow = weekIn.toList(),
            weeklyOutflow = weekOut.toList(),
        )
    }

    fun computeBudgets(
        budgets: List<BudgetEntity>,
        transactions: List<TransactionEntity>,
        baseCurrency: String,
        monthStartEpochMs: Long,
        dayOfMonthFraction: Float,
        categories: List<CategoryEntity> = emptyList(),
    ): List<BudgetProgress> {
        val catMap = categories.associateBy { it.id }
        // The end of today is worked out once, and the cheap month bound is tested first (audit B4).
        val endOfToday = CashFlow.endOfDay(System.currentTimeMillis())
        val monthExpenses = transactions.filter {
            it.occurredAtEpochMs >= monthStartEpochMs && it.txType == "EXPENSE" && CashFlow.countsUntil(it, endOfToday)
        }
        return budgets.filter { it.deletedAtEpochMs == null }.map { budget ->
            var largest = 0L
            val spent = monthExpenses.sumOf { tx ->
                val txMag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, budget.currency))
                val part = if (budget.categoryId == null) {
                    txMag
                } else {
                    val assigned = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
                    val shares = CategoryHierarchy.allocateAcrossIds(txMag, assigned)
                    shares.sumOf { (cid, share) ->
                        val matches = cid != null && (cid == budget.categoryId || CategoryHierarchy.isDescendantOrSelf(cid, budget.categoryId, catMap))
                        if (matches) share else 0L
                    }
                }
                if (part > largest) largest = part
                part
            }
            val limit = budget.limitMinor.coerceAtLeast(1L)
            val ratio = (spent.toFloat() / limit.toFloat()).coerceAtLeast(0f)
            val convertedSpent = FxConverter.convertMinor(spent, budget.currency, baseCurrency)
            val convertedRemaining = FxConverter.convertMinor(budget.limitMinor - spent, budget.currency, baseCurrency)
            // One big payment (rent, an EMI) says nothing about pace: judge such a budget on its limit alone (audit U1).
            val lumpy = spent > 0L && largest * 2 >= spent
            BudgetProgress(
                budget = budget,
                spentMinor = convertedSpent,
                remainingMinor = convertedRemaining,
                ratio = ratio,
                onTrack = ratio <= 1.0f && (lumpy || ratio <= dayOfMonthFraction + 0.10f),
            )
        }
    }

    /**
     * Computes monthly expenses covered by active budgets without double-counting transactions
     * when overall (categoryId == null) and per-category budgets coexist, rolling subcategories up cleanly.
     */
    fun computeTotalBudgetedSpent(
        budgets: List<BudgetEntity>,
        transactions: List<TransactionEntity>,
        baseCurrency: String,
        monthStartEpochMs: Long,
        categories: List<CategoryEntity> = emptyList(),
    ): Long {
        val activeBudgets = budgets.filter { it.deletedAtEpochMs == null }
        if (activeBudgets.isEmpty()) return 0L
        val catMap = categories.associateBy { it.id }
        val hasOverall = activeBudgets.any { it.categoryId == null }
        val budgetedCatIds = activeBudgets.mapNotNull { it.categoryId }.toSet()
        val endOfToday = CashFlow.endOfDay(System.currentTimeMillis())
        return transactions
            .asSequence()
            .filter { it.occurredAtEpochMs >= monthStartEpochMs && it.txType == "EXPENSE" && CashFlow.countsUntil(it, endOfToday) }
            .sumOf { tx ->
                val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
                if (hasOverall) {
                    mag
                } else {
                    val assigned = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
                    val shares = CategoryHierarchy.allocateAcrossIds(mag, assigned)
                    shares.sumOf { (cid, share) ->
                        val matches = cid != null && (cid in budgetedCatIds || budgetedCatIds.any { bId -> CategoryHierarchy.isDescendantOrSelf(cid, bId, catMap) })
                        if (matches) share else 0L
                    }
                }
            }
    }

    /**
     * The monthly total the user has budgeted. An overall budget is the cap and wins over category budgets
     * (audit B2). Without one, a category budget nested inside another budgeted category is already part
     * of its parent's limit, so only the outermost budgets are added up (audit B1), the same way spending
     * counts a row once. Two budgets on one scope count once, with the larger limit.
     */
    fun computeTotalBudgetLimit(
        budgets: List<BudgetEntity>,
        baseCurrency: String,
        categories: List<CategoryEntity> = emptyList(),
    ): Long {
        val active = budgets.filter { it.deletedAtEpochMs == null }
        if (active.isEmpty()) return 0L
        fun limitOf(b: BudgetEntity) = FxConverter.convertMinor(b.limitMinor.coerceAtLeast(0L), b.currency, baseCurrency)
        val overall = active.filter { it.categoryId == null }.maxOfOrNull { limitOf(it) } ?: 0L
        if (overall > 0L) return overall
        val byCategory = active.filter { it.categoryId != null }
            .groupBy { it.categoryId!! }
            .mapValues { (_, list) -> list.maxOf { limitOf(it) } }
        val catMap = categories.associateBy { it.id }
        return byCategory.entries.filter { (id, _) ->
            byCategory.keys.none { other -> other != id && CategoryHierarchy.isDescendantOrSelf(id, other, catMap) }
        }.sumOf { it.value }
    }

    /** What the single-category budgets add up to, for the hint shown when it exceeds the overall cap. */
    fun computeCategoryBudgetSum(
        budgets: List<BudgetEntity>,
        baseCurrency: String,
        categories: List<CategoryEntity> = emptyList(),
    ): Long = computeTotalBudgetLimit(budgets.filter { it.categoryId != null }, baseCurrency, categories)

    data class SafeToSpend(val netRemainingMinor: Long, val freeAfterBillsMinor: Long, val perDayMinor: Long)

    /**
     * What is really free: the budgets' remainder less the bills still due this month, shared over the
     * days left including today (audit B3). Never negative.
     */
    fun computeSafeToSpend(limitMinor: Long, spentMinor: Long, upcomingBillsMinor: Long, daysLeftInclToday: Int): SafeToSpend {
        val net = limitMinor - spentMinor
        val free = (net - upcomingBillsMinor.coerceAtLeast(0L)).coerceAtLeast(0L)
        return SafeToSpend(net, free, free / daysLeftInclToday.coerceAtLeast(1))
    }

    fun computePortfolio(holdings: List<HoldingEntity>, baseCurrency: String): PortfolioSummary {
        var total = 0L
        var cost = 0L
        var stocks = 0L
        var crypto = 0L
        var forex = 0L
        for (h in holdings.filter { it.deletedAtEpochMs == null }) {
            if (!h.quantity.isFinite() || h.quantity <= 0.0) continue
            val rawValue = safeMultiplyMinor(h.quantity, h.currentPriceMinor)
            val rawCost = safeMultiplyMinor(h.quantity, h.avgCostMinor)
            val valBase = FxConverter.convertMinor(rawValue, h.currency, baseCurrency)
            val costBase = FxConverter.convertMinor(rawCost, h.currency, baseCurrency)
            total += valBase
            cost += costBase
            when (h.assetClass) {
                "STOCKS" -> stocks += valBase
                "CRYPTO" -> crypto += valBase
                "FOREX" -> forex += valBase
            }
        }
        val gain = total - cost
        val gainPct = if (cost > 0) (gain.toDouble() / cost.toDouble()) * 100.0 else 0.0
        return PortfolioSummary(
            totalValueMinor = total,
            totalCostMinor = cost,
            gainMinor = gain,
            gainPercent = gainPct,
            stocksValueMinor = stocks,
            cryptoValueMinor = crypto,
            forexValueMinor = forex,
        )
    }

    fun safeMultiplyMinor(quantity: Double, unitPriceMinor: Long): Long {
        if (!quantity.isFinite() || quantity <= 0.0 || unitPriceMinor <= 0L) return 0L
        return runCatching {
            val res = BigDecimal.valueOf(quantity)
                .multiply(BigDecimal.valueOf(unitPriceMinor))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
            res.coerceIn(0L, 1_000_000_000_000_00L)
        }.getOrDefault(0L)
    }

    fun computeCategoryBreakdown(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        baseCurrency: String,
        monthStartEpochMs: Long,
    ): List<CategorySpendSlice> {
        val catMap = categories.associateBy { it.id }
        val fallbackColors = listOf("#059669", "#0284C7", "#D97706", "#6366F1", "#E11D48", "#0D9488", "#64748B")
        val rawSums = HashMap<String?, Long>()
        val rawCounts = HashMap<String?, Int>()

        for (tx in transactions) {
            if (!CashFlow.counts(tx) || tx.txType != "EXPENSE" || tx.occurredAtEpochMs < monthStartEpochMs) continue
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            if (mag <= 0L) continue
            val assigned = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
            val topIds = assigned.mapNotNull { CategoryHierarchy.resolveTopLevelCategory(it, catMap)?.id }.distinct()
            val shares = CategoryHierarchy.allocateAcrossIds(mag, topIds)
            for ((cid, share) in shares) {
                rawSums[cid] = (rawSums[cid] ?: 0L) + share
                rawCounts[cid] = (rawCounts[cid] ?: 0) + 1
            }
        }

        val rawTotals = rawSums.map { (catId, sum) ->
            Triple(catId, rawCounts[catId] ?: 0, sum)
        }.filter { it.third > 0L }.sortedByDescending { it.third }

        val grandTotal = rawTotals.sumOf { it.third }.coerceAtLeast(1L)
        return rawTotals.mapIndexed { idx, (catId, count, sum) ->
            val cat = catId?.let { catMap[it] }
            CategorySpendSlice(
                categoryId = catId,
                name = cat?.name ?: "Other",
                colorHex = cat?.colorHex?.takeIf { it.isNotBlank() } ?: fallbackColors[idx % fallbackColors.size],
                amountMinor = sum,
                txCount = count,
                ratio = (sum.toFloat() / grandTotal.toFloat()).coerceIn(0f, 1f),
            )
        }
    }

    fun computeMonthlySpendHeatmap(
        transactions: List<TransactionEntity>,
        baseCurrency: String,
        year: Int? = null,
        monthZeroBased: Int? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): MonthlyHeatmapData {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val targetYear = year ?: nowCal.get(Calendar.YEAR)
        val targetMonth = monthZeroBased ?: nowCal.get(Calendar.MONTH)

        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, targetYear)
            set(Calendar.MONTH, targetMonth)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val monthStartMs = cal.timeInMillis
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val nextMonthCal = (cal.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        val monthEndMs = nextMonthCal.timeInMillis

        // Convert Calendar.DAY_OF_WEEK (Sun=1, Mon=2..Sat=7) into Mon=0..Sun=6 offset
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val firstDayOffset = (dow + 5) % 7

        val monthLabel = SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(monthStartMs))
        val dayFmt = SimpleDateFormat("MMM d", Locale.US)

        val buckets = LongArray(daysInMonth)
        val counts = IntArray(daysInMonth)
        val cursor = Calendar.getInstance()

        for (tx in transactions) {
            if (!CashFlow.counts(tx, nowMs) || tx.txType != "EXPENSE") continue
            if (tx.occurredAtEpochMs < monthStartMs || tx.occurredAtEpochMs >= monthEndMs) continue
            cursor.timeInMillis = tx.occurredAtEpochMs
            val idx = (cursor.get(Calendar.DAY_OF_MONTH) - 1).coerceIn(0, daysInMonth - 1)
            buckets[idx] += abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            counts[idx]++
        }

        val maxDaily = buckets.maxOrNull() ?: 0L
        val totalMonth = buckets.sum()
        val activeDays = counts.count { it > 0 }
        val isCurrentMonth = nowCal.get(Calendar.YEAR) == targetYear && nowCal.get(Calendar.MONTH) == targetMonth
        val todayDom = if (isCurrentMonth) nowCal.get(Calendar.DAY_OF_MONTH) else -1

        val cells = (0 until daysInMonth).map { idx ->
            val dayNum = idx + 1
            val dayCal = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, dayNum) }
            val dayMs = dayCal.timeInMillis
            val amount = buckets[idx]
            val future = isCurrentMonth && dayNum > todayDom
            DailySpendCell(
                dayStartMs = dayMs,
                dayOfMonth = dayNum,
                label = dayFmt.format(Date(dayMs)),
                totalMinor = amount,
                txCount = counts[idx],
                level = intensityLevel(amount, maxDaily),
                isFuture = future,
            )
        }

        return MonthlyHeatmapData(
            monthLabel = monthLabel,
            firstDayWeekdayOffset = firstDayOffset,
            cells = cells,
            activeDays = activeDays,
            maxDailyMinor = maxDaily,
            totalMonthMinor = totalMonth,
            todayDayOfMonth = todayDom,
        )
    }

    fun computeRollingSpendHeatmap(
        transactions: List<TransactionEntity>,
        baseCurrency: String,
        weeks: Int = 12,
        nowMs: Long = System.currentTimeMillis(),
    ): RollingHeatmapData {
        val clampedWeeks = weeks.coerceIn(4, 26)
        val todayEnd = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis

        val todayMidnight = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayDowOffset = (todayMidnight.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val thisWeekMonday = (todayMidnight.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, -todayDowOffset)
        }
        val gridStartCal = (thisWeekMonday.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, -(clampedWeeks - 1) * 7)
        }
        val gridStartMs = gridStartCal.timeInMillis
        val totalDays = clampedWeeks * 7
        val gridEndCal = (gridStartCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, totalDays) }
        val gridEndMs = gridEndCal.timeInMillis

        val buckets = LongArray(totalDays)
        val counts = IntArray(totalDays)

        // Group using local calendar day differences rather than raw 86,400,000 ms division to stay DST-safe.
        val dayIndexByKey = HashMap<Long, Int>(totalDays * 2)
        val dayMsArray = LongArray(totalDays)
        val dayDomArray = IntArray(totalDays)
        val dayCursor = gridStartCal.clone() as Calendar
        for (i in 0 until totalDays) {
            val key = dayKey(dayCursor)
            dayIndexByKey[key] = i
            dayMsArray[i] = dayCursor.timeInMillis
            dayDomArray[i] = dayCursor.get(Calendar.DAY_OF_MONTH)
            dayCursor.add(Calendar.DAY_OF_MONTH, 1)
        }

        val txCal = Calendar.getInstance()
        for (tx in transactions) {
            if (!CashFlow.counts(tx, nowMs) || tx.txType != "EXPENSE") continue
            if (tx.occurredAtEpochMs < gridStartMs || tx.occurredAtEpochMs >= gridEndMs) continue
            txCal.timeInMillis = tx.occurredAtEpochMs
            val idx = dayIndexByKey[dayKey(txCal)] ?: continue
            buckets[idx] += abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            counts[idx]++
        }

        val maxDaily = buckets.maxOrNull() ?: 0L
        val dayFmt = SimpleDateFormat("MMM d", Locale.US)
        val cells = (0 until totalDays).map { i ->
            val ms = dayMsArray[i]
            DailySpendCell(
                dayStartMs = ms,
                dayOfMonth = dayDomArray[i],
                label = dayFmt.format(Date(ms)),
                totalMinor = buckets[i],
                txCount = counts[i],
                level = intensityLevel(buckets[i], maxDaily),
                isFuture = ms > todayEnd,
            )
        }

        return RollingHeatmapData(
            weekCount = clampedWeeks,
            cells = cells,
            activeDays = counts.count { it > 0 },
            maxDailyMinor = maxDaily,
            totalPeriodMinor = buckets.sum(),
        )
    }

    private fun dayKey(cal: Calendar): Long =
        (cal.get(Calendar.YEAR).toLong() * 1000L) + cal.get(Calendar.DAY_OF_YEAR).toLong()

    private fun intensityLevel(amountMinor: Long, maxMinor: Long): Int {
        if (amountMinor <= 0L || maxMinor <= 0L) return 0
        val ratio = amountMinor.toDouble() / maxMinor.toDouble()
        return when {
            ratio <= 0.25 -> 1
            ratio <= 0.50 -> 2
            ratio <= 0.75 -> 3
            else -> 4
        }
    }

    data class AccountSummaryMetrics(
        val assetsMinor: Long,
        val liabilitiesMinor: Long,
        val netWorthMinor: Long,
    )

    fun computeAccountSummary(
        accounts: List<AccountEntity>,
        baseCurrency: String,
    ): AccountSummaryMetrics {
        var assets = 0L
        var liabilities = 0L
        for (acc in accounts) {
            if (acc.deletedAtEpochMs != null) continue
            val converted = FxConverter.convertMinor(acc.balanceMinor, acc.currency, baseCurrency)
            if (converted >= 0L) {
                assets += converted
            } else {
                liabilities += abs(converted)
            }
        }
        return AccountSummaryMetrics(
            assetsMinor = assets,
            liabilitiesMinor = liabilities,
            netWorthMinor = assets - liabilities,
        )
    }

    /**
     * The next due date. A monthly or yearly bill returns to [anchorDay] after a shorter month, so a
     * bill due on the 31st does not move to the 28th for good. Zero keeps the current day.
     */
    fun advanceDueDate(currentDueMs: Long, cadence: String, anchorDay: Int = 0): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = currentDueMs }
        when (cadence.uppercase(Locale.US)) {
            "DAILY" -> cal.add(Calendar.DAY_OF_YEAR, 1)
            "WEEKLY" -> cal.add(Calendar.DAY_OF_YEAR, 7)
            "QUARTERLY" -> cal.add(Calendar.MONTH, 3)
            "YEARLY" -> cal.add(Calendar.YEAR, 1)
            else -> cal.add(Calendar.MONTH, 1)
        }
        if (anchorDay > 0 && cadence.uppercase(Locale.US) !in setOf("DAILY", "WEEKLY")) {
            cal.set(Calendar.DAY_OF_MONTH, minOf(anchorDay, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
        }
        return cal.timeInMillis
    }

    /**
     * Counts remaining upcoming scheduled EXPENSE bill occurrences falling inside
     * [monthStartEpochMs .. monthEndEpochMs], preventing yearly bills due months away
     * or already-paid bills (advanced into next month) from distorting Monthly Safe-to-Spend.
     */
    fun dayOfMonth(epochMs: Long): Int =
        Calendar.getInstance().apply { timeInMillis = epochMs }.get(Calendar.DAY_OF_MONTH)

    /** The day a bill is meant to fall on: its stored anchor, else its current due day. */
    fun anchorDayOf(item: PlannedPaymentEntity): Int =
        if (item.anchorDay > 0) item.anchorDay else dayOfMonth(item.nextDueAtEpochMs)

    fun computeMonthlyPlannedExpenseMinor(
        planned: List<PlannedPaymentEntity>,
        baseCurrency: String,
        monthStartEpochMs: Long,
        monthEndEpochMs: Long,
    ): Long {
        var total = 0L
        for (p in planned) {
            if (p.deletedAtEpochMs != null || p.amountMinor <= 0L) continue
            if (!p.txType.equals("EXPENSE", ignoreCase = true)) continue
            if (p.nextDueAtEpochMs > monthEndEpochMs) continue
            val perOccurrence = abs(FxConverter.convertMinor(p.amountMinor, p.currency, baseCurrency))
            var due = p.nextDueAtEpochMs
            var guard = 0
            if (due < monthStartEpochMs) {
                // The overdue backlog counts once; occurrences that fall inside this month count on top (audit P5).
                total += perOccurrence
                while (due < monthStartEpochMs && guard < 1000) {
                    val next = advanceDueDate(due, p.cadence, anchorDayOf(p))
                    if (next <= due) break
                    due = next
                    guard++
                }
                guard = 0
            }
            while (due in monthStartEpochMs..monthEndEpochMs && guard < 32) {
                total += perOccurrence
                val next = advanceDueDate(due, p.cadence, anchorDayOf(p))
                if (next <= due) break
                due = next
                guard++
            }
        }
        return total
    }

    data class DebtSummary(
        val toReceiveMinor: Long,
        val toPayMinor: Long,
        val activeLentCount: Int,
        val activeBorrowedCount: Int,
        val closedCount: Int,
    )

    data class GoalProgress(
        val goal: SavingsGoalEntity,
        val savedBaseMinor: Long,
        val targetBaseMinor: Long,
        val remainingBaseMinor: Long,
        val ratio: Float,
        val percent: Int,
    )

    data class ShoppingListSummary(
        val list: ShoppingListEntity,
        val totalItems: Int,
        val checkedItems: Int,
        val uncheckedItems: Int,
        val estimatedTotalMinor: Long,
        val checkedTotalMinor: Long,
        val remainingTotalMinor: Long = (estimatedTotalMinor - checkedTotalMinor).coerceAtLeast(0L),
    )

    fun computeDebtSummary(
        debts: List<DebtEntity>,
        baseCurrency: String,
    ): DebtSummary {
        var toReceive = 0L
        var toPay = 0L
        var lentCount = 0
        var borrowedCount = 0
        var closedCount = 0
        for (debt in debts) {
            if (debt.deletedAtEpochMs != null) continue
            val isClosed = debt.status == "CLOSED" || debt.remainingAmountMinor <= 0L
            if (isClosed) {
                closedCount++
                continue
            }
            val remBase = abs(FxConverter.convertMinor(debt.remainingAmountMinor, debt.currency, baseCurrency))
            if (debt.direction.equals("BORROWED", ignoreCase = true)) {
                toPay += remBase
                borrowedCount++
            } else {
                toReceive += remBase
                lentCount++
            }
        }
        return DebtSummary(
            toReceiveMinor = toReceive,
            toPayMinor = toPay,
            activeLentCount = lentCount,
            activeBorrowedCount = borrowedCount,
            closedCount = closedCount,
        )
    }

    fun computeGoalProgress(
        goal: SavingsGoalEntity,
        baseCurrency: String,
    ): GoalProgress {
        val targetBase = abs(FxConverter.convertMinor(goal.targetAmountMinor, goal.currency, baseCurrency)).coerceAtLeast(1L)
        val savedBase = abs(FxConverter.convertMinor(goal.savedAmountMinor, goal.currency, baseCurrency))
        val remaining = (targetBase - savedBase).coerceAtLeast(0L)
        val ratio = (savedBase.toFloat() / targetBase.toFloat()).coerceIn(0f, 1f)
        val pct = ((savedBase.toDouble() / targetBase.toDouble()) * 100.0).roundToLong().toInt().coerceIn(0, 999)
        return GoalProgress(
            goal = goal,
            savedBaseMinor = savedBase,
            targetBaseMinor = targetBase,
            remainingBaseMinor = remaining,
            ratio = ratio,
            percent = pct,
        )
    }

    fun summarizeShoppingList(
        list: ShoppingListEntity,
        items: List<ShoppingItemEntity>,
    ): ShoppingListSummary {
        val active = items.filter { it.deletedAtEpochMs == null && it.listId == list.id }
        val checkedList = active.filter { it.checked }
        val estTotal = active.sumOf { abs(it.estimatedPriceMinor) }
        val checkedTotal = checkedList.sumOf { abs(it.estimatedPriceMinor) }
        val remainingTotal = (estTotal - checkedTotal).coerceAtLeast(0L)
        return ShoppingListSummary(
            list = list,
            totalItems = active.size,
            checkedItems = checkedList.size,
            uncheckedItems = active.size - checkedList.size,
            estimatedTotalMinor = estTotal,
            checkedTotalMinor = checkedTotal,
            remainingTotalMinor = remainingTotal,
        )
    }

    data class PendingReviewSummary(
        val count: Int,
        val totalOutflowMinor: Long,
        val totalInflowMinor: Long,
        val netImpactMinor: Long,
        val totalVolumeMinor: Long,
        val unassignedCount: Int,
    )

    fun computePendingReviewSummary(
        transactions: List<TransactionEntity>,
        baseCurrency: String,
    ): PendingReviewSummary {
        val pending = transactions.filter { it.deletedAtEpochMs == null && it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW }
        var outflow = 0L
        var inflow = 0L
        var unassigned = 0
        for (tx in pending) {
            if (tx.accountId.isBlank()) unassigned++
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            if (tx.txType == "INCOME") {
                inflow += mag
            } else {
                outflow += mag
            }
        }
        return PendingReviewSummary(
            count = pending.size,
            totalOutflowMinor = outflow,
            totalInflowMinor = inflow,
            netImpactMinor = inflow - outflow,
            totalVolumeMinor = outflow + inflow,
            unassignedCount = unassigned,
        )
    }
}

object AccountTypeCatalog {
    val creatableTypes: List<String> = listOf(
        "CASH",
        "DEBIT_CARD",
        "CREDIT_CARD",
        "LOAN",
        "CHECKING",
        "SAVINGS",
        "OVERDRAFT",
        "INVESTMENT",
        "INSURANCE",
    )

    fun normalize(raw: String): String = when (raw.trim().uppercase(Locale.US)) {
        "CASH" -> "CASH"
        "DEBIT_CARD", "DEBIT" -> "DEBIT_CARD"
        "CREDIT_CARD", "CREDIT" -> "CREDIT_CARD"
        "LOAN", "LOAD", "MORTGAGE", "EMI" -> "LOAN"
        "CHECKING" -> "CHECKING"
        "SAVINGS" -> "SAVINGS"
        "CARD" -> "CARD"
        "INVESTMENT" -> "INVESTMENT"
        "INSURANCE" -> "INSURANCE"
        "OVERDRAFT", "OVER_DRAFT", "OD" -> "OVERDRAFT"
        "SHARED" -> "SHARED"
        else -> "CHECKING"
    }

    /** Money held for the long term: part of net worth, not available to spend. */
    fun isLongTermAsset(accountType: String): Boolean {
        val norm = normalize(accountType)
        return norm == "INVESTMENT" || norm == "INSURANCE"
    }

    /** Types with an agreed amount of credit: a card limit or an overdraft limit. */
    fun hasCreditLimit(accountType: String): Boolean {
        val norm = normalize(accountType)
        return norm == "CREDIT_CARD" || norm == "CARD" || norm == "OVERDRAFT"
    }

    fun isLiability(accountType: String): Boolean {
        val norm = normalize(accountType)
        return norm == "CREDIT_CARD" || norm == "LOAN"
    }

    /** Only credit is "owed"; any other account that dips below zero shows a negative balance. */
    fun showsAsOwed(accountType: String, balanceMinor: Long): Boolean =
        balanceMinor < 0L && (isLiability(accountType) || normalize(accountType) == "OVERDRAFT")

    /** A liability that was paid past zero: the bank now owes the user. */
    fun isInCredit(accountType: String, balanceMinor: Long): Boolean =
        balanceMinor > 0L && isLiability(accountType)

    /** "Repay" belongs to credit: a card or loan, or an overdraft that is overdrawn, with something owed. */
    fun canRepay(accountType: String, balanceMinor: Long): Boolean = showsAsOwed(accountType, balanceMinor)

    /** An account that can pay a debt off: ordinary spendable money, not another debt or a long-term holding. */
    fun canPayDebtFrom(accountType: String): Boolean = !isLiability(accountType) && !isLongTermAsset(accountType)

    /**
     * Fixing a wrongly chosen type. Only within the same side of the books (debt to debt, asset to asset):
     * moving an account across would flip the meaning of its balance, which is what "Adjust balance" is for.
     */
    fun canChangeType(from: String, to: String): Boolean {
        val target = normalize(to)
        if (target !in creatableTypes) return false
        return isLiability(from) == isLiability(target)
    }

    /** The balance an account should hold when the user states its real figure (an amount owed for a debt). */
    fun targetBalanceMinor(accountType: String, enteredMinor: Long, overdrawn: Boolean = false): Long =
        // A debt is always stored negative; an everyday account is below zero only when the user says so.
        if (overdrawn && !isLiability(accountType)) -abs(enteredMinor)
        else normalizeOpeningBalanceMinor(accountType, abs(enteredMinor))

    fun supportsLastFour(accountType: String): Boolean {
        val norm = normalize(accountType)
        return norm == "DEBIT_CARD" || norm == "CREDIT_CARD" || norm == "CARD"
    }

    fun normalizeOpeningBalanceMinor(accountType: String, enteredMinor: Long): Long =
        when (normalize(accountType)) {
            "CREDIT_CARD", "LOAN" -> if (enteredMinor == 0L) 0L else -abs(enteredMinor)
            "CASH", "CHECKING", "SAVINGS", "DEBIT_CARD", "INVESTMENT", "INSURANCE" -> abs(enteredMinor)
            else -> enteredMinor
        }

    fun displayLabel(accountType: String): String = tr(englishLabel(accountType))

    private fun englishLabel(accountType: String): String = when (normalize(accountType)) {
        "CASH" -> "Cash"
        "DEBIT_CARD" -> "Debit Card"
        "CREDIT_CARD" -> "Credit Card"
        "LOAN" -> "Loan"
        "CHECKING" -> "Checking"
        "SAVINGS" -> "Savings"
        "CARD" -> "Card"
        "INVESTMENT" -> "Investment"
        "INSURANCE" -> "Insurance"
        "OVERDRAFT" -> "Overdraft"
        "SHARED" -> "Shared"
        else -> accountType
    }

    fun iconKey(accountType: String): String = when (normalize(accountType)) {
        "CASH" -> "payments"
        "DEBIT_CARD", "CREDIT_CARD", "CARD" -> "credit_card"
        "LOAN" -> "loan"
        "INSURANCE" -> "shield"
        "INVESTMENT" -> "trending"
        else -> "bank"
    }

    fun toSupabaseSafeType(accountType: String): String = when (normalize(accountType)) {
        "CASH" -> "CASH"
        "SAVINGS" -> "SAVINGS"
        "INVESTMENT", "INSURANCE" -> "INVESTMENT"
        "DEBIT_CARD", "CREDIT_CARD", "CARD" -> "CARD"
        "LOAN", "SHARED" -> "SHARED"
        else -> "CHECKING"
    }
}
