package com.ledgerflow.app.data.local

import com.ledgerflow.app.domain.CalculatorEngine
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.MagicRuleEngine
import com.ledgerflow.app.i18n.tr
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
    /**
     * True (the rule) saves the entry as a pending record: it moves no balance and is counted nowhere until
     * the user approves it. Only code that must post money at once (none today) passes false.
     */
    val holdForApproval: Boolean = true,
)

/**
 * Default category when the user picked none: an active category of the SAME kind as the entry (a
 * top-level "General" first, else the first one), or null when there is none. Income never lands in an
 * expense category or the other way round; transfers have no category.
 */
fun defaultEntryCategoryId(categories: List<CategoryEntity>, txType: String): String? {
    if (txType == "TRANSFER") return null
    val ofKind = categories.filter { it.deletedAtEpochMs == null && it.kind == txType }
    return ofKind.firstOrNull { it.parentCategoryId == null && it.name.equals("General", ignoreCase = true) }?.id
        ?: ofKind.firstOrNull()?.id
}

/** Whether [categoryId] is an active category that fits an entry of [txType]. */
private fun fitsEntry(categoryId: String, categories: List<CategoryEntity>, txType: String): Boolean =
    txType != "TRANSFER" && categories.any { it.id == categoryId && it.deletedAtEpochMs == null && it.kind == txType }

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

    val typedMerchant = entry.merchant.trim()
    // A name the user did not type is stored in their language; rules and suggestions never see it.
    val cleanMerchant = typedMerchant.ifBlank {
        when (entry.txType) {
            "INCOME" -> tr("Income Entry")
            "TRANSFER" -> tr("Account Transfer")
            else -> tr("Expense Entry")
        }
    }
    val isTransfer = entry.txType == "TRANSFER"
    val activeCategories = categoryDao().getAllActive()
    // A rule only files under a category that still exists and fits this kind of entry; a transfer has none.
    val ruleMatch = if (isTransfer) {
        MagicRuleEngine.MatchResult(null, null, false)
    } else {
        MagicRuleEngine.apply(typedMerchant, entry.note, magicRuleDao().getAllActive(), activeCategories, entry.txType)
    }
    // Whatever the screen asked for must still exist and be of this kind; otherwise it is ignored.
    val cleanExtraIds = if (isTransfer) emptyList() else
        entry.selectedCategoryIds.map { it.trim() }.filter { it.isNotEmpty() && fitsEntry(it, activeCategories, entry.txType) }.distinct()
    val primaryFromList = cleanExtraIds.firstOrNull()
    val manualId = entry.manualCategoryId?.takeIf { fitsEntry(it, activeCategories, entry.txType) }
    val fallback = entry.fallbackCategoryId?.takeIf { fitsEntry(it, activeCategories, entry.txType) }
        ?: defaultEntryCategoryId(activeCategories, entry.txType)
    val effectiveCategoryId = manualId ?: primaryFromList ?: ruleMatch.categoryId ?: fallback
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

    val newId = UUID.randomUUID().toString()
    val tx = TransactionEntity(
        id = newId,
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
        // "Auto-Rule" only when a rule is what chose the category.
        autoRuleApplied = manualId == null && primaryFromList == null && ruleMatch.categoryId != null &&
            effectiveCategoryId == ruleMatch.categoryId,
        occurredAtEpochMs = entry.occurredAtEpochMs ?: nowMs,
        createdAtEpochMs = nowMs,
        updatedAtEpochMs = nowMs,
        pendingSync = true,
        reviewStatus = if (entry.holdForApproval) TransactionEntity.STATUS_PENDING_REVIEW else TransactionEntity.STATUS_CONFIRMED,
        notificationFingerprint = if (entry.holdForApproval) TransactionEntity.MANUAL_HOLD_PREFIX + newId else "",
        originalParsedAmountMinor = if (entry.holdForApproval) signedMinor else null,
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
