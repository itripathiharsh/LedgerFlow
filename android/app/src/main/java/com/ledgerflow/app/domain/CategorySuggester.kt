package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import java.util.Locale
import kotlin.math.pow

enum class SuggestionSource { RULE, HISTORY, KNOWN_NAME }

data class CategorySuggestion(
    val categoryId: String,
    val source: SuggestionSource,
    /** How many earlier records back it up; 0 unless it comes from history. */
    val timesUsed: Int,
    /** Strong enough to offer for confirming many records at once. */
    val confident: Boolean,
)

/**
 * Suggests a category from what the user did before. It only ever suggests: nothing is classified
 * until the user taps. Order of trust: the user's own rules, then their past choices for the same
 * payee, then a small list of well-known payees for someone with no history yet.
 */
class CategorySuggester(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    private val rules: List<MagicRuleEntity>,
    nowMs: Long = System.currentTimeMillis(),
) {
    private val active = categories.filter { it.deletedAtEpochMs == null }.associateBy { it.id }

    private class Vote(var weight: Double = 0.0, var count: Int = 0)

    private val byPayee = HashMap<String, HashMap<String, Vote>>()
    private val byFirstWord = HashMap<String, HashMap<String, Vote>>()

    init {
        for (tx in transactions) {
            val category = tx.categoryId?.let { active[it] } ?: continue
            if (tx.deletedAtEpochMs != null || tx.linkType.isNotBlank()) continue
            if (tx.reviewStatus != TransactionEntity.STATUS_CONFIRMED) continue
            if (!fits(category, tx.txType)) continue
            val payee = normalize(tx.merchant)
            if (payee.isEmpty() || payee in placeholderPayees) continue
            val ageDays = ((nowMs - tx.occurredAtEpochMs) / 86_400_000.0).coerceAtLeast(0.0)
            // A choice made half a year ago counts half as much as one made today.
            val weight = 0.5.pow(ageDays / 180.0)
            fun record(map: HashMap<String, HashMap<String, Vote>>, key: String) {
                val vote = map.getOrPut("${tx.txType}|$key") { HashMap() }.getOrPut(category.id) { Vote() }
                vote.weight += weight
                vote.count++
            }
            record(byPayee, payee)
            firstWord(payee)?.let { record(byFirstWord, it) }
        }
    }

    fun suggest(merchant: String, txType: String, note: String = ""): CategorySuggestion? {
        if (txType != "EXPENSE" && txType != "INCOME") return null
        val rule = MagicRuleEngine.apply(merchant, note, rules).categoryId
        if (rule != null && active[rule]?.let { fits(it, txType) } == true) {
            return CategorySuggestion(rule, SuggestionSource.RULE, 0, confident = true)
        }
        val payee = normalize(merchant)
        if (payee.isEmpty()) return null
        pick(byPayee["$txType|$payee"], minimumCount = 1, minimumShare = 0.6)?.let { (id, count, share) ->
            return CategorySuggestion(id, SuggestionSource.HISTORY, count, confident = count >= 2 && share >= 0.75)
        }
        firstWord(payee)?.let { word ->
            pick(byFirstWord["$txType|$word"], minimumCount = 2, minimumShare = 0.75)?.let { (id, count, _) ->
                return CategorySuggestion(id, SuggestionSource.HISTORY, count, confident = false)
            }
        }
        if (txType == "EXPENSE") {
            knownNames.firstOrNull { (name, _) -> NameMatch.containsWords(payee, name) }?.let { (_, ids) ->
                ids.firstOrNull { active[it]?.let { category -> fits(category, txType) } == true }?.let {
                    return CategorySuggestion(it, SuggestionSource.KNOWN_NAME, 0, confident = false)
                }
            }
        }
        return null
    }

    private fun pick(votes: Map<String, Vote>?, minimumCount: Int, minimumShare: Double): Triple<String, Int, Double>? {
        if (votes.isNullOrEmpty()) return null
        val total = votes.values.sumOf { it.weight }
        val best = votes.entries.maxByOrNull { it.value.weight } ?: return null
        val share = if (total > 0.0) best.value.weight / total else 0.0
        if (best.value.count < minimumCount || share < minimumShare) return null
        return Triple(best.key, best.value.count, share)
    }

    private fun fits(category: CategoryEntity, txType: String): Boolean =
        (category.kind == "INCOME") == (txType == "INCOME")

    companion object {
        /** What the app writes when no merchant was typed: not a payee to learn from. */
        private val placeholderPayees: Set<String> by lazy {
            listOf("Expense Entry", "Income Entry", "Account Transfer")
                .flatMap { listOf(it, com.ledgerflow.app.i18n.tr(it)) }.map { normalize(it) }.toSet()
        }
        private val upiHandle = Regex("""@[\w.\-]+""")
        private val notLetters = Regex("""[^\p{L}\p{M}\s]+""")
        private val noise = setOf(
            "upi", "pvt", "ltd", "private", "limited", "india", "payment", "payments", "paid", "to", "the", "store",
            "pos", "ref", "txn", "transaction", "www", "com", "in", "online", "via", "from", "at", "mr", "mrs",
        )

        /** The part of a payee's name that stays the same from one payment to the next. */
        fun normalize(merchant: String): String = merchant
            .lowercase(Locale.ROOT)
            .replace(upiHandle, " ")
            .replace(notLetters, " ")
            .split(' ', '\t', '\n')
            .filter { it.isNotBlank() && it !in noise }
            .joinToString(" ")

        private fun firstWord(payee: String): String? = payee.substringBefore(' ').takeIf { it.length >= 4 }

        private fun names(vararg words: String, ids: List<String>) = words.map { it to ids }

        /** Payees whose purpose is plain from the name, used only until the user's own history speaks. */
        private val knownNames: List<Pair<String, List<String>>> by lazy {
            names("chai", "chaay", "nashta", "samosa", "maggi", "thali", "biryani", "lassi", "juice", "tiffin", "lunch", "dinner",
                ids = listOf(SeedData.SUB_RESTAURANTS, SeedData.CAT_DINING)) +
                names("sabzi", "sabji", "doodh", "milk", "fruits", "atta", "dal", "ration", "anaj", "vegetables",
                    ids = listOf(SeedData.CAT_GROCERIES)) +
                names("auto", "rickshaw", "taxi", "cab", "bus", "local", "ticket", ids = listOf(SeedData.SUB_CAB_AUTO, SeedData.CAT_TRANSPORT)) +
                names("bijli", "light bill", "wifi", "recharge", "gas", ids = listOf(SeedData.CAT_BILLS)) +
                names("dawai", "dawa", "davai", "medicine", "tablet", ids = listOf(SeedData.SUB_PHARMACY, SeedData.CAT_HEALTH)) +
                names("kapde", "kapda", "shoes", "jutte", ids = listOf(SeedData.SUB_CLOTHING, SeedData.CAT_SHOPPING)) +
                names("swiggy", "zomato", "eatsure", ids = listOf(SeedData.SUB_FOOD_DELIVERY, SeedData.CAT_DINING)) +
                names("starbucks", "chaayos", "cafe", "coffee", ids = listOf(SeedData.SUB_COFFEE, SeedData.CAT_DINING)) +
                names("restaurant", "dhaba", "pizza", "burger", "kitchen", ids = listOf(SeedData.CAT_DINING)) +
                names("bigbasket", "blinkit", "zepto", "instamart", "dmart", "grocery", "kirana", "supermarket",
                    ids = listOf(SeedData.CAT_GROCERIES)) +
                names("uber", "ola", "rapido", ids = listOf(SeedData.SUB_CAB_AUTO, SeedData.CAT_TRANSPORT)) +
                names("metro", "irctc", "redbus", ids = listOf(SeedData.SUB_TRANSIT, SeedData.CAT_TRANSPORT)) +
                names("petrol", "indian oil", "indianoil", "bharat petroleum", "hpcl", "shell", "fuel",
                    ids = listOf(SeedData.SUB_PETROL_DIESEL, SeedData.CAT_FUEL)) +
                names("netflix", "spotify", "hotstar", "prime video", "youtube premium",
                    ids = listOf(SeedData.SUB_STREAMING, SeedData.CAT_SUBS)) +
                names("airtel", "jio", "vodafone", "bsnl", "broadband",
                    ids = listOf(SeedData.SUB_INTERNET_MOBILE, SeedData.CAT_BILLS)) +
                names("electricity", "bescom", "msedcl", "tata power",
                    ids = listOf(SeedData.SUB_ELECTRICITY, SeedData.CAT_BILLS)) +
                names("pharmacy", "apollo", "pharmeasy", "medical", "chemist",
                    ids = listOf(SeedData.SUB_PHARMACY, SeedData.CAT_HEALTH)) +
                names("amazon", "flipkart", "myntra", "ajio", "meesho", ids = listOf(SeedData.CAT_SHOPPING)) +
                names("bookmyshow", "pvr", "inox", "cinema", ids = listOf(SeedData.SUB_MOVIES, SeedData.CAT_ENTERTAINMENT))
        }
    }
}
