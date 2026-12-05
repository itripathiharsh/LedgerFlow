package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.TransactionEntity
import java.math.BigDecimal

/**
 * What the Records search looks at: merchant, note, labels, purpose, reference, EVERY category of the
 * record (not only the first), the account names and the amount. The text of each record is normalised
 * once when the data changes, so typing only has to look for the words.
 */
object RecordSearch {
    /** The text is only built when a query first needs it, so a list nobody searches costs nothing. */
    class Entry(val tx: TransactionEntity, text: () -> String) {
        val haystack: String by lazy(text)
    }

    fun index(
        rows: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        accountNames: Map<String, String>,
    ): List<Entry> {
        val names = categories.associate { it.id to it.name }
        return rows.map { tx ->
            Entry(tx) {
                val categoryNames = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }.mapNotNull { names[it] }
                val magnitude = kotlin.math.abs(tx.amountMinor)
                val plain = BigDecimal.valueOf(magnitude, MoneyFormatter.decimalPlaces(tx.currency)).toPlainString()
                TextSearch.normalize(listOf(
                tx.merchant, tx.note, tx.labelsCsv, tx.spendingPurpose, tx.referenceId,
                categoryNames.joinToString(" "), names[tx.categoryId],
                accountNames[tx.accountId], tx.transferAccountId?.let { accountNames[it] },
                plain, MoneyFormatter.formatMinor(magnitude, tx.currency),
                ).filterNotNull().joinToString(" "))
            }
        }
    }

    /** All records when the query has no words (blank, or only punctuation); else those holding every word. */
    fun filter(index: List<Entry>, query: String): List<TransactionEntity> {
        val terms = TextSearch.terms(query)
        if (terms.isEmpty()) return index.map { it.tx }
        return index.filter { entry -> terms.all { it in entry.haystack } }.map { it.tx }
    }
}
