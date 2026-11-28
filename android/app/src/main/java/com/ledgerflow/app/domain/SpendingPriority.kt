package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.CategoryEntity

/** How essential the user considers a spending category. */
enum class SpendingPriority(val key: String, val label: String, val hint: String) {
    MUST("MUST", "Must", "Unavoidable: rent, loan payments, school fees"),
    NEED("NEED", "Need", "Necessary, but you can adjust it: groceries, transport"),
    WANT("WANT", "Want", "Optional: eating out, entertainment, shopping");

    companion object {
        fun fromKey(key: String?): SpendingPriority? =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }

        /** The choice made on the category or its nearest parent, if any. */
        fun chosenFor(categoryId: String?, categories: Map<String, CategoryEntity>): SpendingPriority? =
            CategoryTree.ancestorsOf(categoryId, categories)
                .asReversed()
                .firstNotNullOfOrNull { fromKey(it.spendingPriority) }

        /** The user's choice, else a guess from what the category is: essential ones are needs. */
        fun of(categoryId: String?, categories: Map<String, CategoryEntity>): SpendingPriority =
            chosenFor(categoryId, categories)
                ?: if (CategoryHierarchy.isEssentialNeed(categoryId, categories)) NEED else WANT
    }
}
