package com.ledgerflow.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE deletedAtEpochMs IS NULL ORDER BY createdAtEpochMs ASC")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<AccountEntity>

    @Query("SELECT * FROM accounts")
    suspend fun getAllIncludingDeleted(): List<AccountEntity>

    /** For naming accounts on records that outlive them. */
    @Query("SELECT * FROM accounts ORDER BY createdAtEpochMs ASC")
    fun observeAllIncludingDeleted(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AccountEntity?

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(accounts: List<AccountEntity>)

    // The edit time is left alone: a balance follows from transactions and must not win an edit conflict.
    @Query("UPDATE accounts SET balanceMinor = balanceMinor + :deltaMinor, pendingSync = 1 WHERE id = :accountId")
    suspend fun adjustBalance(accountId: String, deltaMinor: Long)

    @Query("UPDATE accounts SET deletedAtEpochMs = :nowMs, updatedAtEpochMs = :nowMs, pendingSync = 1 WHERE deletedAtEpochMs IS NULL")
    suspend fun markAllDeleted(nowMs: Long)

    @Query("SELECT * FROM accounts WHERE pendingSync = 1")
    suspend fun getDirty(): List<AccountEntity>

    @Query("UPDATE accounts SET pendingSync = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** Clears the flag only if the row is still the version that was uploaded; an edit made meanwhile stays queued. */
    @Query("UPDATE accounts SET pendingSync = 0 WHERE id = :id AND updatedAtEpochMs = :updatedAtEpochMs")
    suspend fun markSyncedAt(id: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM accounts")
    suspend fun deleteAll()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE deletedAtEpochMs IS NULL ORDER BY name ASC")
    fun observeActive(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY name ASC")
    fun observeAllIncludingDeleted(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<CategoryEntity>

    @Query("SELECT * FROM categories")
    suspend fun getAllIncludingDeleted(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<CategoryEntity>

    @Query("SELECT id FROM categories")
    suspend fun getAllIds(): List<String>

    @Query("SELECT * FROM categories WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(categories: List<CategoryEntity>)

    @Query("SELECT * FROM categories WHERE pendingSync = 1")
    suspend fun getDirty(): List<CategoryEntity>

    @Query("UPDATE categories SET pendingSync = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** Clears the flag only if the row is still the version that was uploaded; an edit made meanwhile stays queued. */
    @Query("UPDATE categories SET pendingSync = 0 WHERE id = :id AND updatedAtEpochMs = :updatedAtEpochMs")
    suspend fun markSyncedAt(id: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()

    @Query("DELETE FROM categories WHERE id NOT IN (:starterIds)")
    suspend fun deleteCustomCategories(starterIds: List<String>)
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE deletedAtEpochMs IS NULL ORDER BY occurredAtEpochMs DESC")
    fun observeActive(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE deletedAtEpochMs IS NULL ORDER BY occurredAtEpochMs DESC")
    suspend fun getAllActive(): List<TransactionEntity>

    @Query("SELECT * FROM transactions")
    suspend fun getAllIncludingDeleted(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE deletedAtEpochMs IS NULL AND reviewStatus = 'PENDING_REVIEW' ORDER BY occurredAtEpochMs DESC")
    fun observePendingReview(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE deletedAtEpochMs IS NULL AND reviewStatus = 'PENDING_REVIEW' ORDER BY occurredAtEpochMs DESC")
    suspend fun getPendingReview(): List<TransactionEntity>

    /** Apps reuse notification keys, so one key can belong to several payments; newest first. */
    @Query("SELECT * FROM transactions WHERE notificationKey = :notificationKey AND :notificationKey != '' ORDER BY occurredAtEpochMs DESC, createdAtEpochMs DESC")
    suspend fun findAllByNotificationKey(notificationKey: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE referenceId = :referenceId AND :referenceId != '' AND deletedAtEpochMs IS NULL ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun findByReferenceId(referenceId: String): TransactionEntity?

    /** One reference can name a payment and the refund that quotes it, so callers pick the one they mean. */
    @Query("SELECT * FROM transactions WHERE referenceId = :referenceId AND :referenceId != '' AND deletedAtEpochMs IS NULL ORDER BY updatedAtEpochMs DESC")
    suspend fun findAllByReferenceId(referenceId: String): List<TransactionEntity>

    /** Removed rows that came from a detected alert and name this reference: what the user already rejected or deleted. */
    @Query("SELECT * FROM transactions WHERE referenceId = :referenceId AND :referenceId != '' AND deletedAtEpochMs IS NOT NULL AND notificationFingerprint != '' ORDER BY updatedAtEpochMs DESC")
    suspend fun findRemovedDetectedByReferenceId(referenceId: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE notificationFingerprint = :fingerprint AND :fingerprint != '' AND deletedAtEpochMs IS NULL ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): TransactionEntity?

    /** Includes removed rows, so an alert the user already deleted is not brought back when it is delivered again. */
    @Query("SELECT * FROM transactions WHERE notificationFingerprint = :fingerprint AND :fingerprint != '' ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun findByFingerprintEvenIfDeleted(fingerprint: String): TransactionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tx: TransactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(txs: List<TransactionEntity>)

    /** Live money movements that belong to a debt or savings goal. */
    @Query("SELECT * FROM transactions WHERE linkId != '' AND deletedAtEpochMs IS NULL")
    suspend fun getLinked(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE pendingSync = 1")
    suspend fun getDirty(): List<TransactionEntity>

    @Query("UPDATE transactions SET pendingSync = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** Clears the flag only if the row is still the version that was uploaded; an edit made meanwhile stays queued. */
    @Query("UPDATE transactions SET pendingSync = 0 WHERE id = :id AND updatedAtEpochMs = :updatedAtEpochMs")
    suspend fun markSyncedAt(id: String, updatedAtEpochMs: Long)

    @Query("UPDATE transactions SET pendingSync = 1 WHERE id IN (:ids)")
    suspend fun markDirty(ids: List<String>)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()

    @Query("DELETE FROM transactions WHERE reviewStatus != 'PENDING_REVIEW'")
    suspend fun deleteConfirmed()

    @Query("DELETE FROM transactions WHERE reviewStatus = 'PENDING_REVIEW'")
    suspend fun deletePendingReview()
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE deletedAtEpochMs IS NULL ORDER BY name ASC")
    fun observeActive(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<BudgetEntity>

    @Query("SELECT * FROM budgets WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(budget: BudgetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(budgets: List<BudgetEntity>)

    @Query("SELECT * FROM budgets WHERE pendingSync = 1")
    suspend fun getDirty(): List<BudgetEntity>

    @Query("UPDATE budgets SET pendingSync = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** Clears the flag only if the row is still the version that was uploaded; an edit made meanwhile stays queued. */
    @Query("UPDATE budgets SET pendingSync = 0 WHERE id = :id AND updatedAtEpochMs = :updatedAtEpochMs")
    suspend fun markSyncedAt(id: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM budgets")
    suspend fun deleteAll()

    @Query("UPDATE budgets SET deletedAtEpochMs = :nowMs, updatedAtEpochMs = :nowMs, pendingSync = 1 WHERE deletedAtEpochMs IS NULL")
    suspend fun markAllDeleted(nowMs: Long)
}

@Dao
interface PlannedPaymentDao {
    @Query("SELECT * FROM planned_payments WHERE deletedAtEpochMs IS NULL ORDER BY nextDueAtEpochMs ASC")
    fun observeActive(): Flow<List<PlannedPaymentEntity>>

    @Query("SELECT * FROM planned_payments WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<PlannedPaymentEntity>

    @Query("SELECT * FROM planned_payments WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<PlannedPaymentEntity>

    @Query("SELECT * FROM planned_payments WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PlannedPaymentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PlannedPaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<PlannedPaymentEntity>)

    @Query("SELECT * FROM planned_payments WHERE pendingSync = 1")
    suspend fun getDirty(): List<PlannedPaymentEntity>

    @Query("UPDATE planned_payments SET pendingSync = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** Clears the flag only if the row is still the version that was uploaded; an edit made meanwhile stays queued. */
    @Query("UPDATE planned_payments SET pendingSync = 0 WHERE id = :id AND updatedAtEpochMs = :updatedAtEpochMs")
    suspend fun markSyncedAt(id: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM planned_payments")
    suspend fun deleteAll()

    @Query("UPDATE planned_payments SET deletedAtEpochMs = :nowMs, updatedAtEpochMs = :nowMs, pendingSync = 1 WHERE deletedAtEpochMs IS NULL")
    suspend fun markAllDeleted(nowMs: Long)
}

@Dao
interface HoldingDao {
    @Query("SELECT * FROM holdings WHERE deletedAtEpochMs IS NULL ORDER BY symbol ASC")
    fun observeActive(): Flow<List<HoldingEntity>>

    @Query("SELECT * FROM holdings WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<HoldingEntity>

    @Query("SELECT * FROM holdings WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<HoldingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(holding: HoldingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(holdings: List<HoldingEntity>)

    @Query("SELECT * FROM holdings WHERE pendingSync = 1")
    suspend fun getDirty(): List<HoldingEntity>

    @Query("UPDATE holdings SET pendingSync = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** Clears the flag only if the row is still the version that was uploaded; an edit made meanwhile stays queued. */
    @Query("UPDATE holdings SET pendingSync = 0 WHERE id = :id AND updatedAtEpochMs = :updatedAtEpochMs")
    suspend fun markSyncedAt(id: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM holdings")
    suspend fun deleteAll()

    @Query("UPDATE holdings SET deletedAtEpochMs = :nowMs, updatedAtEpochMs = :nowMs, pendingSync = 1 WHERE deletedAtEpochMs IS NULL")
    suspend fun markAllDeleted(nowMs: Long)
}

@Dao
interface MagicRuleDao {
    @Query("SELECT * FROM magic_rules WHERE deletedAtEpochMs IS NULL ORDER BY createdAtEpochMs ASC")
    fun observeActive(): Flow<List<MagicRuleEntity>>

    @Query("SELECT * FROM magic_rules WHERE deletedAtEpochMs IS NULL ORDER BY createdAtEpochMs ASC")
    suspend fun getAllActive(): List<MagicRuleEntity>

    @Query("SELECT * FROM magic_rules WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<MagicRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: MagicRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<MagicRuleEntity>)

    @Query("SELECT * FROM magic_rules WHERE pendingSync = 1")
    suspend fun getDirty(): List<MagicRuleEntity>

    @Query("UPDATE magic_rules SET pendingSync = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** Clears the flag only if the row is still the version that was uploaded; an edit made meanwhile stays queued. */
    @Query("UPDATE magic_rules SET pendingSync = 0 WHERE id = :id AND updatedAtEpochMs = :updatedAtEpochMs")
    suspend fun markSyncedAt(id: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM magic_rules")
    suspend fun deleteAll()

    @Query("UPDATE magic_rules SET deletedAtEpochMs = :nowMs, updatedAtEpochMs = :nowMs, pendingSync = 1 WHERE deletedAtEpochMs IS NULL")
    suspend fun markAllDeleted(nowMs: Long)
}

@Dao
interface DebtDao {
    @Query("SELECT * FROM debts WHERE deletedAtEpochMs IS NULL ORDER BY updatedAtEpochMs DESC")
    fun observeActive(): Flow<List<DebtEntity>>

    @Query("SELECT * FROM debts WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<DebtEntity>

    @Query("SELECT * FROM debts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DebtEntity?

    @Query("SELECT * FROM debts WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<DebtEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(debt: DebtEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(debts: List<DebtEntity>)

    @Query("DELETE FROM debts")
    suspend fun deleteAll()
}

@Dao
interface SavingsGoalDao {
    @Query("SELECT * FROM savings_goals WHERE deletedAtEpochMs IS NULL ORDER BY updatedAtEpochMs DESC")
    fun observeActive(): Flow<List<SavingsGoalEntity>>

    @Query("SELECT * FROM savings_goals WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<SavingsGoalEntity>

    @Query("SELECT * FROM savings_goals WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SavingsGoalEntity?

    @Query("SELECT * FROM savings_goals WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<SavingsGoalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(goal: SavingsGoalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(goals: List<SavingsGoalEntity>)

    @Query("DELETE FROM savings_goals")
    suspend fun deleteAll()
}

@Dao
interface ShoppingListDao {
    @Query("SELECT * FROM shopping_lists WHERE deletedAtEpochMs IS NULL ORDER BY updatedAtEpochMs DESC")
    fun observeActive(): Flow<List<ShoppingListEntity>>

    @Query("SELECT * FROM shopping_lists WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<ShoppingListEntity>

    @Query("SELECT * FROM shopping_lists WHERE deletedAtEpochMs IS NULL ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun getMostRecentActive(): ShoppingListEntity?

    @Query("SELECT * FROM shopping_lists WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ShoppingListEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(list: ShoppingListEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(lists: List<ShoppingListEntity>)

    @Query("DELETE FROM shopping_lists")
    suspend fun deleteAll()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE deletedAtEpochMs IS NULL ORDER BY dueAtEpochMs ASC")
    fun observeActive(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE deletedAtEpochMs IS NULL ORDER BY dueAtEpochMs ASC")
    suspend fun getAllActive(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: ReminderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(reminders: List<ReminderEntity>)

    @Query("DELETE FROM reminders")
    suspend fun deleteAll()
}

@Dao
interface NudgeLogDao {
    @Query("SELECT * FROM nudge_log WHERE sentAtEpochMs >= :sinceMs")
    suspend fun since(sinceMs: Long): List<NudgeLogEntity>

    @Query("SELECT `key` FROM nudge_log")
    suspend fun allKeys(): List<String>

    /** Returns -1 when the key was already there, so the caller knows someone else claimed it. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(entry: NudgeLogEntity): Long

    @Query("DELETE FROM nudge_log WHERE `key` = :key")
    suspend fun remove(key: String)

    @Query("DELETE FROM nudge_log WHERE sentAtEpochMs < :beforeMs")
    suspend fun deleteBefore(beforeMs: Long)

    /** Forgets only the nudges whose key starts with [prefix] (e.g. "due:REMINDER:"), leaving every other kind. */
    @Query("DELETE FROM nudge_log WHERE `key` LIKE :prefix || '%'")
    suspend fun deleteWithKeyPrefix(prefix: String)

    @Query("DELETE FROM nudge_log")
    suspend fun deleteAll()
}

@Dao
interface ShoppingItemDao {
    @Query("SELECT * FROM shopping_items WHERE deletedAtEpochMs IS NULL ORDER BY checked ASC, createdAtEpochMs ASC")
    fun observeActive(): Flow<List<ShoppingItemEntity>>

    @Query("SELECT * FROM shopping_items WHERE deletedAtEpochMs IS NULL AND listId = :listId ORDER BY checked ASC, createdAtEpochMs ASC")
    fun observeForList(listId: String): Flow<List<ShoppingItemEntity>>

    @Query("SELECT * FROM shopping_items WHERE deletedAtEpochMs IS NULL AND listId = :listId")
    suspend fun getActiveForList(listId: String): List<ShoppingItemEntity>

    @Query("SELECT * FROM shopping_items WHERE deletedAtEpochMs IS NULL AND listId = :listId ORDER BY checked ASC, createdAtEpochMs ASC")
    suspend fun getActiveOrderedForList(listId: String): List<ShoppingItemEntity>

    @Query("SELECT * FROM shopping_items WHERE deletedAtEpochMs IS NULL")
    suspend fun getAllActive(): List<ShoppingItemEntity>

    @Query("SELECT * FROM shopping_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ShoppingItemEntity?

    @Query("SELECT * FROM shopping_items WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<ShoppingItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ShoppingItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ShoppingItemEntity>)

    @Query("DELETE FROM shopping_items")
    suspend fun deleteAll()
}

/** Counts of rows still waiting to be uploaded, tombstones included. Mirrors what the sync push sends. */
@Dao
interface SyncStatusDao {
    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM accounts WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM categories WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM transactions WHERE pendingSync = 1 AND reviewStatus != 'PENDING_REVIEW' AND accountId != '') +
          (SELECT COUNT(*) FROM budgets WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM planned_payments WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM holdings WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM magic_rules WHERE pendingSync = 1)
        """
    )
    fun observePendingUploadCount(): Flow<Int>

    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM accounts WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM categories WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM transactions WHERE pendingSync = 1 AND reviewStatus != 'PENDING_REVIEW' AND accountId != '') +
          (SELECT COUNT(*) FROM budgets WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM planned_payments WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM holdings WHERE pendingSync = 1) +
          (SELECT COUNT(*) FROM magic_rules WHERE pendingSync = 1)
        """
    )
    suspend fun pendingUploadCount(): Int
}
