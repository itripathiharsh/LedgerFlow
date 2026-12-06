package com.ledgerflow.app.widget

/**
 * What the main widget shows at a given size. Kept free of Android types so the size rules can be tested.
 * Sizes are in dp, as the launcher reports them.
 */
data class CompactWidgetShape(
    val showHeader: Boolean,
    val showCurrency: Boolean,
    val showBalance: Boolean,
    val showBalanceLabel: Boolean,
    val showStats: Boolean,
    val showIncome: Boolean,
    val showIncomeButton: Boolean,
    val showPasteButton: Boolean,
    val shortLabel: Boolean,
    val balanceSp: Int,
) {
    companion object {
        fun of(widthDp: Int, heightDp: Int): CompactWidgetShape {
            return CompactWidgetShape(
                // A slim bar (one row) keeps only the buttons; from about two rows up the balance appears.
                showHeader = heightDp >= 125,
                showCurrency = widthDp >= 200,
                showBalance = heightDp >= 80,
                showBalanceLabel = heightDp >= 165,
                showStats = heightDp >= 190,
                showIncome = widthDp >= 280,
                showIncomeButton = widthDp >= 150,
                showPasteButton = widthDp >= 230,
                shortLabel = widthDp in 1..215,
                balanceSp = when {
                    heightDp >= 230 -> 36
                    heightDp >= 165 -> 30
                    heightDp >= 125 -> 28
                    else -> 24
                },
            )
        }
    }
}
