package com.ledgerflow.app.ui.components

import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.TransactionEntity

/** How a record names its account, including one that has since been removed. */
fun List<AccountEntity>.accountLabel(accountId: String): String {
    val account = firstOrNull { it.id == accountId } ?: return tr("Unassigned Account")
    return if (account.deletedAtEpochMs == null) account.name else tr("%s (removed)", account.name)
}

/** The removed accounts a record still refers to, so that editing it can keep them. */
fun List<AccountEntity>.removedAccountsOf(tx: TransactionEntity): List<AccountEntity> =
    filter { it.deletedAtEpochMs != null && (it.id == tx.accountId || it.id == tx.transferAccountId) }
        .map { it.copy(name = tr("%s (removed)", it.name)) }
