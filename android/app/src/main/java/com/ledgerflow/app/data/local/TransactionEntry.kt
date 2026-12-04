package com.ledgerflow.app.data.local

import com.ledgerflow.app.domain.CalculatorEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MagicRuleEngine
import java.util.UUID
import kotlin.math.abs

/**
 * A transaction as the user typed it (app sheet or widget overlay), before rules, fallback category,
 * sign and FX are applied. [recordEnteredTransaction] is the single write path for such entries so the
 * same entry lands identically whichever screen it came from.
 */
data class TransactionEntry(
    val txType: String,
    val amountExpr: String,
    val currency: String,
    val accountId: String,
    val transferAccountId: String? = null,
    val manualCategoryId: String? = null,
    val merchant: String = "",
    val note: String = "",
    val labelsCsv: String = "",
    val fallbackCategoryId: String? = null,
    val selectedCategoryIds: List<String> = emptyList(),
    val occurredAtEpochMs: Long? = null,
    val sourceTag: String = "MANUAL",
)

/** Default category when the user picked none: "General" (any kind) else the first active category of this kind. */
fun defaultEntryCategoryId(categories: List<CategoryEntity>, txType: String): String? {
    if (txType == "TRANSFER") return null
    val active = categories.filter { it.deletedAtEpochMs == null }
    val selectable = active.filter { it.kind == txType || it.name.equals("General", ignoreCase = true) }
        .ifEmpty { active }
    return selectable.firstOrNull { it.name.equals("General", ignoreCase = true) }?.id
        ?: selectable.firstOrNull()?.id
}

/**
 * Validates, applies magic rules / fallback category, signs and FX-converts [entry] and returns the transaction WITHOUT writing it (callers that must save it together with something else, such as a recurring bill, write it themselves). See [recordEnteredTransaction] for build + write. Formerly wrote it with
 * [LedgerDatabase.recordTransactionAtomic]. Returns the stored transaction, or null if the entry is invalid
 * (zero/garbled amount, or a transfer without a distinct destination); nothing is written then.
 */
suspend fun LedgerDatabase.buildEnteredTransaction(
    entry: TransactionEntry,
    baseCurrency: String,
    nowMs: Long = System.currentTimeMillis(),
): TransactionEntity? {
    val activeAccountIds = accountDao().getAllActive().map { it.id }.toSet()
    if (entry.accountId !in activeAccountIds) return null
    if (entry.txType == "TRANSFER" && entry.transferAccountId !in activeAccountIds) return null
    val magnitudeMinor = CalculatorEngine.evaluateToMinor(entry.amountExpr, entry.currency)
    if (magnitudeMinor == null || magnitudeMinor <= 0L) return null
    if (entry.txType == "TRANSFER" &&
        (entry.transferAccountId.isNullOrBlank() || entry.transferAccountId == entry.accountId)
    ) return null

    val cleanMerchant = entry.merchant.trim().ifBlank {
        when (entry.txType) {
            "INCOME" -> "Income Entry"
            "TRANSFER" -> "Account Transfer"
            else -> "Expense Entry"
        }
    }
    val rules = magicRuleDao().getAllActive()
    // A rule only files under a category that still exists and fits this kind of entry.
    val ruleMatch = MagicRuleEngine.apply(cleanMerchant, entry.note, rules, categoryDao().getAllActive(), entry.txType)
    val cleanExtraIds = entry.selectedCategoryIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val primaryFromList = cleanExtraIds.firstOrNull()
    val fallback = entry.fallbackCategoryId ?: defaultEntryCategoryId(categoryDao().getAllActive(), entry.txType)
    val effectiveCategoryId = entry.manualCategoryId ?: primaryFromList ?: ruleMatch.categoryId ?: fallback
    val allCategoryIds = buildList {
        effectiveCategoryId?.let { add(it) }
        cleanExtraIds.forEach { if (!contains(it)) add(it) }
    }
    val mergedLabels = listOfNotNull(
        entry.labelsCsv.trim().ifBlank { null },
        ruleMatch.label?.takeIf { !entry.labelsCsv.contains(it, ignoreCase = true) },
    ).joinToString(",")

    val signedMinor = if (entry.txType == "EXPENSE") -abs(magnitudeMinor) else abs(magnitudeMinor)
    val converted = if (!entry.currency.equals(baseCurrency, ignoreCase = true)) {
        FxConverter.convertMinor(signedMinor, entry.currency, baseCurrency)
    } else null

    val tx = TransactionEntity(
        id = UUID.randomUUID().toString(),
        accountId = entry.accountId,
        transferAccountId = if (entry.txType == "TRANSFER") entry.transferAccountId else null,
        categoryId = effectiveCategoryId,
        // Same convention as split bills, shopping and imports: the list always names every category, even one.
        categoryIdsCsv = allCategoryIds.joinToString(","),
        txType = entry.txType,
        amountMinor = signedMinor,
        currency = entry.currency,
        convertedMinor = converted,
        convertedCurrency = if (converted != null) baseCurrency else null,
        merchant = cleanMerchant,
        note = entry.note.trim(),
        labelsCsv = mergedLabels,
        sourceTag = entry.sourceTag,
        autoRuleApplied = entry.manualCategoryId == null && primaryFromList == null && ruleMatch.matched,
        occurredAtEpochMs = entry.occurredAtEpochMs ?: nowMs,
        createdAtEpochMs = nowMs,
        updatedAtEpochMs = nowMs,
        pendingSync = true,
    )
    return tx
}

/** [buildEnteredTransaction] then [LedgerDatabase.recordTransactionAtomic]. Null (nothing written) if the entry is invalid. */
suspend fun LedgerDatabase.recordEnteredTransaction(
    entry: TransactionEntry,
    baseCurrency: String,
    nowMs: Long = System.currentTimeMillis(),
): TransactionEntity? {
    val tx = buildEnteredTransaction(entry, baseCurrency, nowMs) ?: return null
    recordTransactionAtomic(tx)
    return tx
}
