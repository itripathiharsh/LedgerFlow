package com.ledgerflow.app.domain

import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/** One movement read from a statement. [amountMinor] is negative for money out. */
data class StatementRow(
    val date: LocalDate,
    val description: String,
    val payee: String,
    val amountMinor: Long,
    val balanceMinor: Long?,
    /** False when nothing in the statement proves which way the money went. */
    val directionSure: Boolean,
)

data class ParsedStatement(
    /** Oldest first. */
    val rows: List<StatementRow>,
    val openingMinor: Long?,
    val closingMinor: Long?,
    /** How many running balances do not follow from the one before. Null without a balance column. */
    val balanceMismatches: Int?,
    /** Lines that began with a date but held no readable amount. */
    val unreadable: Int,
)

/**
 * Reads the text of a bank or card statement. Layouts differ between banks, so it relies only on what
 * they share: each entry starts with a date and ends with amounts, usually with a running balance
 * last. That balance is also used to check what was read.
 */
object StatementParser {
    private const val MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec"
    private val datePattern =
        """(?:\d{4}-\d{2}-\d{2}|\d{1,2}[/.\-]\d{1,2}[/.\-](?:\d{4}|\d{2})|\d{1,2}[\s\-/]?(?:$MONTHS)[a-z]*[\s\-/,]*(?:\d{4}|\d{2}(?![\d,.:])))"""
    private val leadingDate = Regex("""^\s*(?:\d{1,4}[.)]?\s+)?($datePattern)(?![\d])""", RegexOption.IGNORE_CASE)
    private val anyDate = Regex("""(?<![\d])$datePattern(?![\d])""", RegexOption.IGNORE_CASE)
    private val amountPattern = Regex(
        """(?<![\w.,])(\(?-?(?:\d{1,3}(?:,\d{2,3})+|\d+)\.\d{2}\)?)(?![\d])(\s?(?:cr|dr)\b\.?)?""",
        RegexOption.IGNORE_CASE,
    )
    private val openingLine = Regex("""(?:opening\s+balance|balance\s+(?:b/f|brought\s+forward)|brought\s+forward)""", RegexOption.IGNORE_CASE)
    private val closingLine = Regex("""(?:closing\s+balance|balance\s+(?:c/f|carried\s+forward))""", RegexOption.IGNORE_CASE)

    /** Lines that belong to the page, not to the entry above them. */
    private val furniture = Regex(
        """(?:^\s*page\b|page\s+\d+\s+of|statement\s+(?:of|summary|period)|opening\s+balance|closing\s+balance|brought\s+forward|carried\s+forward|^\s*(?:grand\s+)?total\b|computer\s+generated|^\s*date\b.*\b(?:balance|amount)\b|registered\s+office|^\s*\*{3,}|end\s+of\s+statement)""",
        RegexOption.IGNORE_CASE,
    )
    private val creditWords = Regex(
        """(?:\bcr\b|/cr/|\bcredit(?:ed)?\b(?!\s+card)|\bsalary\b|\brefund\b|\breversal\b|\binterest\s+(?:paid|credit)|\bcashback\b|\bdeposit\b|\bby\s+transfer\b)""",
        RegexOption.IGNORE_CASE,
    )

    private class Entry(val dateText: String, val first: String) {
        val more = mutableListOf<String>()
    }

    private data class Amount(val minor: Long, val marker: String?)

    private data class Raw(
        val date: LocalDate,
        val text: String,
        val amounts: List<Amount>,
    )

    fun parse(text: String): ParsedStatement {
        val lines = text.lines().map { it.replace(' ', ' ').trimEnd() }.filter { it.isNotBlank() }
        var opening: Long? = null
        var closing: Long? = null
        val entries = mutableListOf<Entry>()
        var open: Entry? = null
        for (line in lines) {
            val date = leadingDate.find(line)
            val isOpening = openingLine.containsMatchIn(line)
            val isClosing = closingLine.containsMatchIn(line)
            if (isOpening || isClosing) {
                val value = amounts(line).lastOrNull()?.let { signedBalance(it) }
                if (isOpening && opening == null) opening = value
                if (isClosing && value != null) closing = value
                open = null
                continue
            }
            if (date != null) {
                open = Entry(date.groupValues[1], line.substring(date.range.last + 1)).also { entries += it }
            } else if (furniture.containsMatchIn(line)) {
                open = null
            } else {
                open?.takeIf { it.more.size < 4 }?.more?.add(line.trim())
            }
        }

        val monthFirst = usesMonthFirst(entries.map { it.dateText })
        var unreadable = 0
        val raws = entries.mapNotNull { entry ->
            val date = readDate(entry.dateText, monthFirst) ?: run {
                unreadable++
                return@mapNotNull null
            }
            // Amounts normally sit on the first line; some banks wrap them onto a later one.
            val all = listOf(entry.first) + entry.more
            val withAmounts = all.indexOfFirst { amounts(it).isNotEmpty() }
            if (withAmounts < 0) {
                unreadable++
                return@mapNotNull null
            }
            val words = all.joinToString(" ") { line ->
                amountPattern.replace(anyDate.replace(line, " "), " ")
            }.replace(Regex("""\s{2,}"""), " ").trim().trim('-', '|', ' ')
            val found = amounts(all[withAmounts])
            val markers = amountPattern.findAll(all[withAmounts]).count()
            if (markers == 0) return@mapNotNull null
            Raw(date, words, found)
        }

        // Some banks list the newest first.
        val ordered = if (raws.size > 1 && raws.first().date.isAfter(raws.last().date)) raws.asReversed() else raws
        // A balance column exists when most entries end with a second figure.
        val hasBalance = ordered.isNotEmpty() && ordered.count { it.amounts.size >= 2 } * 2 > ordered.size

        var previous = opening
        var mismatches = 0
        val rows = ordered.mapNotNull { raw ->
            // Most banks print the balance on every row. When only some rows carry one, a row with a third
            // figure, or two non-zero figures, still ends with its balance: that last figure is not the amount.
            val rowEndsWithBalance = raw.amounts.size >= 2 &&
                (hasBalance || raw.amounts.size >= 3 || raw.amounts.none { it.minor == 0L })
            val balance = if (rowEndsWithBalance) signedBalance(raw.amounts.last()) else null
            val candidates = if (balance != null) raw.amounts.dropLast(1) else raw.amounts
            val moving = candidates.filter { it.minor != 0L }
            if (moving.isEmpty()) {
                unreadable++
                if (balance != null) previous = balance
                return@mapNotNull null
            }
            val delta = if (balance != null && previous != null) balance - previous!! else null
            val proven = delta?.let { change -> moving.firstOrNull { abs(it.minor) == abs(change) } }
            val chosen = proven ?: moving.last()
            val magnitude = abs(chosen.minor)
            var sure = true
            val signed = when {
                proven != null && delta != null -> delta
                chosen.marker == "cr" -> magnitude
                chosen.marker == "dr" -> -magnitude
                // Separate withdrawal and deposit columns, one of them printed as zero.
                candidates.size == 2 && candidates.count { it.minor == 0L } == 1 ->
                    if (candidates[0].minor != 0L) -magnitude else magnitude
                else -> {
                    sure = false
                    if (creditWords.containsMatchIn(raw.text)) magnitude else -magnitude
                }
            }
            if (delta != null && proven == null) mismatches++
            if (balance != null) previous = balance else if (previous != null) previous = previous!! + signed
            StatementRow(
                date = raw.date,
                description = raw.text.take(160).ifBlank { "Statement entry" },
                payee = payeeFrom(raw.text),
                amountMinor = signed,
                balanceMinor = balance,
                directionSure = sure,
            )
        }
        val firstWithBalance = rows.firstOrNull()?.balanceMinor
        return ParsedStatement(
            rows = rows,
            openingMinor = opening ?: firstWithBalance?.takeIf { rows.first().directionSure }
                ?.let { it - rows.first().amountMinor },
            closingMinor = closing ?: rows.lastOrNull()?.balanceMinor,
            balanceMismatches = mismatches.takeIf { hasBalance },
            unreadable = unreadable,
        )
    }

    private fun amounts(line: String): List<Amount> = amountPattern.findAll(anyDate.replace(line, " ")).mapNotNull { match ->
        val body = match.groupValues[1]
        val negative = body.startsWith("(") || body.contains('-')
        val digits = body.filter { it.isDigit() }
        if (digits.length > 15) return@mapNotNull null
        val minor = digits.toLongOrNull() ?: return@mapNotNull null
        val marker = match.groupValues[2].lowercase(Locale.ROOT).filter { it.isLetter() }.ifEmpty { null }
        Amount(if (negative) -minor else minor, marker ?: if (negative) "dr" else null)
    }.toList()

    /** A balance marked "Dr" is money owed to the bank. */
    private fun signedBalance(amount: Amount): Long =
        if (amount.marker == "dr") -abs(amount.minor) else amount.minor

    private fun usesMonthFirst(dates: List<String>): Boolean {
        val numeric = dates.mapNotNull { Regex("""^(\d{1,2})[/.\-](\d{1,2})[/.\-]\d+$""").find(it.trim()) }
        val dayFirstProven = numeric.any { it.groupValues[1].toInt() > 12 }
        val monthFirstProven = numeric.any { it.groupValues[2].toInt() > 12 }
        return monthFirstProven && !dayFirstProven
    }

    private val isoDate = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")
    private val numericDate = Regex("""^(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{2}|\d{4})$""")
    private val namedMonthDate = Regex("""^(\d{1,2})[\s\-/]?($MONTHS)[a-z]*[\s\-/,]*(\d{4}|\d{2})$""")

    internal fun readDate(text: String, monthFirst: Boolean = false): LocalDate? {
        val clean = text.trim().lowercase(Locale.ROOT)
        fun year(value: String) = value.toInt().let { if (value.length == 2) 2000 + it else it }
        return try {
            isoDate.find(clean)?.destructured?.let { (y, m, d) ->
                LocalDate.of(y.toInt(), m.toInt(), d.toInt())
            } ?: numericDate.find(clean)?.destructured?.let { (a, b, y) ->
                val day = if (monthFirst) b else a
                val month = if (monthFirst) a else b
                LocalDate.of(year(y), month.toInt(), day.toInt())
            } ?: namedMonthDate.find(clean)?.destructured
                ?.let { (d, m, y) ->
                    val month = MONTHS.split('|').indexOf(m) + 1
                    LocalDate.of(year(y), month, d.toInt())
                }
        } catch (_: DateTimeException) {
            null
        }?.takeIf { it.year in 1990..2100 }
    }

    private val bankCode = Regex("""^[A-Z]{4}0[A-Z0-9]{6}$""", RegexOption.IGNORE_CASE)
    private val channelWords = setOf(
        "upi", "dr", "cr", "p2m", "p2a", "p2p", "neft", "imps", "rtgs", "ach", "pos", "atm", "payment", "pay",
        "transfer", "to", "by", "mb", "ib", "nach", "ecom", "purchase", "neft cr", "neft dr", "imps cr", "imps dr",
        "upi dr", "upi cr",
    )

    /** The part of a narration that names the other party, as UPI and transfer entries bury it. */
    fun payeeFrom(narration: String): String {
        val channel = Regex("""^\s*(?:to\s+|by\s+)?(?:upi|neft|imps|rtgs|ach|nach|pos|ecom)\b""", RegexOption.IGNORE_CASE)
        if (!channel.containsMatchIn(narration)) return narration.take(80).trim()
        val separator = if (narration.count { it == '/' } >= 2) '/' else '-'
        val name = narration.split(separator).map { it.trim() }.firstOrNull { part ->
            part.length >= 3 && part.lowercase(Locale.ROOT) !in channelWords && '@' !in part &&
                !bankCode.matches(part) && part.count { it.isLetter() } * 2 > part.length &&
                !channel.matches(part)
        }
        return (name ?: narration).take(80).trim()
    }
}
