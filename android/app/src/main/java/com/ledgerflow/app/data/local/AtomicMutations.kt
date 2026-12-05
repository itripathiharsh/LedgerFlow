package com.ledgerflow.app.data.local

import androidx.room.withTransaction

/*
 * Read-modify-write helpers for rows that other writers change at the same time.
 *
 * The DAOs upsert with REPLACE, so "read the row, copy(...), upsert" outside a transaction writes the
 * whole stale row back and silently reverts anything committed in between (a balance moved by auto-pay,
 * a goal's saved amount re-derived from its records). These helpers do the read and the write inside one
 * Room transaction, which serialises with every *Atomic write, and they re-assert the money columns that
 * the caller must never change from the UI layer.
 */

/** Edits an active account. Balance, opening balance and id always come from the row as it is now. */
suspend fun LedgerDatabase.updateAccountAtomic(
    accountId: String,
    nowMs: Long = System.currentTimeMillis(),
    transform: (AccountEntity) -> AccountEntity,
): AccountEntity? = withTransaction {
    val current = accountDao().getById(accountId)?.takeIf { it.deletedAtEpochMs == null }
        ?: return@withTransaction null
    val next = transform(current).copy(
        id = current.id,
        balanceMinor = current.balanceMinor,
        openingBalanceMinor = current.openingBalanceMinor,
        updatedAtEpochMs = nowMs,
        pendingSync = true,
    )
    accountDao().upsert(next)
    next
}

/** Edits an active planned payment against its current state. [transform] may return null to leave it alone. */
suspend fun LedgerDatabase.updatePlannedPaymentAtomic(
    plannedId: String,
    nowMs: Long = System.currentTimeMillis(),
    transform: (PlannedPaymentEntity) -> PlannedPaymentEntity?,
): PlannedPaymentEntity? = withTransaction {
    val current = plannedPaymentDao().getById(plannedId)?.takeIf { it.deletedAtEpochMs == null }
        ?: return@withTransaction null
    val next = transform(current)?.copy(id = current.id, updatedAtEpochMs = nowMs, pendingSync = true)
        ?: return@withTransaction null
    plannedPaymentDao().upsert(next)
    next
}

/** Edits an active goal. What it has saved is derived from its records, so it is never written from here. */
suspend fun LedgerDatabase.updateSavingsGoalFieldsAtomic(
    goalId: String,
    nowMs: Long = System.currentTimeMillis(),
    transform: (SavingsGoalEntity) -> SavingsGoalEntity?,
): SavingsGoalEntity? = withTransaction {
    val current = savingsGoalDao().getById(goalId)?.takeIf { it.deletedAtEpochMs == null }
        ?: return@withTransaction null
    val next = transform(current)?.copy(
        id = current.id,
        savedAmountMinor = current.savedAmountMinor,
        unlinkedSavedMinor = current.unlinkedSavedMinor,
        updatedAtEpochMs = nowMs,
        pendingSync = true,
    ) ?: return@withTransaction null
    savingsGoalDao().upsert(next)
    next
}

/** Soft-deletes a debt (its records stay as ordinary history). Returns false if it was not active. */
suspend fun LedgerDatabase.softDeleteDebtAtomic(
    debtId: String,
    nowMs: Long = System.currentTimeMillis(),
): Boolean = withTransaction {
    val current = debtDao().getById(debtId)?.takeIf { it.deletedAtEpochMs == null }
        ?: return@withTransaction false
    debtDao().upsert(current.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true))
    true
}

/**
 * Soft-deletes a savings goal. The money it moved stays in the ledger, but those contributions are
 * released from the goal and become ordinary expenses: left linked to a goal that no longer exists they
 * would count as neither spending nor savings, for ever (audit G1). Returns how many were released, or
 * null if the goal was not active.
 */
suspend fun LedgerDatabase.softDeleteSavingsGoalAtomic(
    goalId: String,
    nowMs: Long = System.currentTimeMillis(),
): Int? = withTransaction {
    val current = savingsGoalDao().getById(goalId)?.takeIf { it.deletedAtEpochMs == null }
        ?: return@withTransaction null
    val released = releaseGoalContributionsLocked(setOf(goalId), nowMs)
    savingsGoalDao().upsert(current.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true))
    released
}

private suspend fun LedgerDatabase.releaseGoalContributionsLocked(goalIds: Set<String>, nowMs: Long): Int {
    val contributions = transactionDao().getLinked().filter {
        it.linkType == TransactionEntity.LINK_GOAL && it.linkId in goalIds
    }
    contributions.forEach {
        transactionDao().upsert(it.copy(linkType = "", linkId = "", updatedAtEpochMs = maxOf(nowMs, it.updatedAtEpochMs + 1L), pendingSync = true))
    }
    return contributions.size
}

/**
 * Repairs goals deleted before contributions were released on delete (audit G1). Only goals this phone
 * knows to be deleted are touched: a contribution whose goal does not exist here belongs to a goal on
 * another phone and is left alone.
 */
suspend fun LedgerDatabase.releaseContributionsOfDeletedGoals(nowMs: Long = System.currentTimeMillis()): Int = withTransaction {
    val linkedIds = transactionDao().getLinked().filter { it.linkType == TransactionEntity.LINK_GOAL }.map { it.linkId }.toSet()
    if (linkedIds.isEmpty()) return@withTransaction 0
    val deleted = savingsGoalDao().getByIds(linkedIds.toList()).filter { it.deletedAtEpochMs != null }.map { it.id }.toSet()
    if (deleted.isEmpty()) 0 else releaseGoalContributionsLocked(deleted, nowMs)
}

/** Saves an entry and the recurring bill made from it together, so a crash cannot keep only one. */
suspend fun LedgerDatabase.recordTransactionWithBillAtomic(
    tx: TransactionEntity,
    recurringBill: PlannedPaymentEntity?,
) {
    withTransaction {
        recordTransactionAtomic(tx)
        recurringBill?.let { plannedPaymentDao().upsert(it) }
    }
}

/** Saves a new bill and, when asked, posts what is already due for it, in one step. */
suspend fun LedgerDatabase.savePlannedPaymentAtomic(
    bill: PlannedPaymentEntity,
    postDueAutoPayNowMs: Long?,
) {
    withTransaction {
        plannedPaymentDao().upsert(bill)
        if (postDueAutoPayNowMs != null) processDueAutoPayPlannedPayments(postDueAutoPayNowMs)
    }
}

/** Deletes a checklist and its items together; no item is left alive under a deleted list. */
suspend fun LedgerDatabase.deleteShoppingListAtomic(
    listId: String,
    nowMs: Long = System.currentTimeMillis(),
): Boolean = withTransaction {
    val list = shoppingListDao().getById(listId) ?: return@withTransaction false
    shoppingListDao().upsert(list.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true))
    val items = shoppingItemDao().getActiveForList(listId)
    if (items.isNotEmpty()) {
        shoppingItemDao().upsertAll(items.map { it.copy(deletedAtEpochMs = nowMs, updatedAtEpochMs = nowMs, pendingSync = true) })
    }
    true
}

/** True when [accountId] is the only active account: removing it would leave nowhere to record anything. */
suspend fun LedgerDatabase.isOnlyActiveAccount(accountId: String): Boolean {
    val active = accountDao().getAllActive()
    return active.any { it.id == accountId } && active.none { it.id != accountId }
}
