package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity

/**
 * The one definition of net worth, used by Home, Accounts, Analytics and every report: the sum of the
 * balances of ALL active accounts, converted to the base currency (assets minus what is owed).
 *
 * "Exclude from statistics" does not change it. That switch only takes an account's records out of
 * income, spending, category and bill figures; the money is still the user's, so it stays in net worth.
 */
object NetWorth {
    fun minor(accounts: List<AccountEntity>, baseCurrency: String): Long =
        AnalyticsCalculator.computeAccountSummary(accounts, baseCurrency).netWorthMinor
}
