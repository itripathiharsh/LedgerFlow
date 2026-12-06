package com.ledgerflow.app.widget

/**
 * What the main widget shows at a given size. Kept free of Android types so the size rules can be tested.
 * Sizes are in dp, as the launcher reports them.
 */
data class CompactWidgetShape(
    val showHeader: Boolean,
    val showCurrency: Boolean,
    val showBalance: Boolean,
    val showStats: Boolean,
    val showIncome: Boolean,
    val showIncomeButton: Boolean,
    val showPasteButton: Boolean,
    val shortLabel: Boolean,
    val balanceSp: Int,
) {
    companion object {
        fun of(widthDp: Int, heightDp: Int): CompactWidgetShape {
            val tall = heightDp >= 180
            return CompactWidgetShape(
                // A slim bar (one row) keeps only the buttons; from about two rows up the balance appears.
                showHeader = heightDp >= 110,
                showCurrency = widthDp >= 200,
                showBalance = heightDp >= 80,
                showStats = heightDp >= 130,
                showIncome = widthDp >= 280,
                showIncomeButton = widthDp >= 150,
                showPasteButton = widthDp >= 230,
                shortLabel = widthDp in 1..215,
                balanceSp = if (tall) 36 else if (heightDp >= 110) 30 else 24,
            )
        }
    }
}
