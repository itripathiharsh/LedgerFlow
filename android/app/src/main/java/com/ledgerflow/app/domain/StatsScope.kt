package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.TransactionEntity

/**
 * What statistics look at once accounts the user excluded are taken out. Balances, records, budgets and
 * net worth ([NetWorth]) are unaffected: this only removes the account's records from income,
 * spending, category, bill and card figures in analytics, reports and spending summaries.
 */
object StatsScope {
    /** Marks a transfer that crosses into or out of an excluded account. */
    const val LINK_OUT_OF_SCOPE = "OUT_OF_SCOPE"

    fun accounts(accounts: List<AccountEntity>): List<AccountEntity> =
        accounts.filterNot { it.excludeFromStats }

    /**
     * Records of excluded accounts are dropped. A transfer between an included and an excluded
     * account still changes the included balance, so it stays as a one-sided movement that counts
     * towards balances but not towards income or spending.
     *
     * [accounts] must include removed accounts, so that their choice still applies to old records.
     */
    fun transactions(
        transactions: List<TransactionEntity>,
        accounts: List<AccountEntity>,
    ): List<TransactionEntity> {
        val excluded = accounts.filter { it.excludeFromStats }.mapTo(HashSet()) { it.id }
        if (excluded.isEmpty()) return transactions
        return transactions.mapNotNull { tx ->
            val sourceOut = tx.accountId in excluded
            val destination = tx.transferAccountId?.takeIf { tx.txType == "TRANSFER" }
            val destinationOut = destination != null && destination in excluded
            when {
                destination == null -> tx.takeUnless { sourceOut }
                sourceOut && destinationOut -> null
                destinationOut -> tx.copy(
                    txType = "EXPENSE",
                    amountMinor = -kotlin.math.abs(tx.amountMinor),
                    transferAccountId = null,
                    categoryId = null,
                    categoryIdsCsv = "",
                    linkType = LINK_OUT_OF_SCOPE,
                )
                sourceOut -> tx.copy(
                    accountId = destination,
                    txType = "INCOME",
                    amountMinor = kotlin.math.abs(tx.amountMinor),
                    transferAccountId = null,
                    categoryId = null,
                    categoryIdsCsv = "",
                    linkType = LINK_OUT_OF_SCOPE,
                )
                else -> tx
            }
        }
    }

    fun planned(
        planned: List<PlannedPaymentEntity>,
        accounts: List<AccountEntity>,
    ): List<PlannedPaymentEntity> {
        val excluded = accounts.filter { it.excludeFromStats }.mapTo(HashSet()) { it.id }
        return planned.filterNot { it.accountId in excluded }
    }
}
