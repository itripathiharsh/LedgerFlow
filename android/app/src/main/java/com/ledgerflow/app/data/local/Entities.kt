package com.ledgerflow.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "accounts",
    indices = [Index("updatedAtEpochMs"), Index("deletedAtEpochMs")]
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val institution: String = "",
    val accountType: String = "CHECKING", // CHECKING, CARD, CASH, SAVINGS, INVESTMENT, SHARED
    val currency: String = "USD",
    val balanceMinor: Long = 0L,
    val lastFour: String = "",
    val creditLimitMinor: Long = 0L,
    val sourceType: String = "MANUAL", // MANUAL, OPEN_BANKING, SHARED
    val syncStatus: String = "OK", // OK, RECONNECT, SYNCING
    val lastSyncedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    // balanceMinor is always openingBalanceMinor plus the account's transactions. Null until first derived.
    val openingBalanceMinor: Long? = null,
    /** Left out of analytics, reports and spending summaries. */
    val excludeFromStats: Boolean = false,
)

@Entity(
    tableName = "categories",
    indices = [Index("updatedAtEpochMs"), Index("parentCategoryId")]
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String = "EXPENSE", // EXPENSE, INCOME, TRANSFER
    val iconKey: String = "category",
    val colorHex: String = "#059669",
    val parentCategoryId: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    val description: String = "",
    /** MUST, NEED or WANT as chosen by the user; blank to follow the parent or be guessed. */
    val spendingPriority: String = "",
)

@Entity(
    tableName = "transactions",
    indices = [
        Index("accountId"),
        Index("categoryId"),
        Index("occurredAtEpochMs"),
        Index("updatedAtEpochMs"),
        // Serves the hot "live rows, newest first" query. A lone deletedAtEpochMs index never helped: nearly all rows are live.
        Index(value = ["deletedAtEpochMs", "occurredAtEpochMs"]),
        Index("reviewStatus"),
        Index("referenceId"),
        Index("notificationKey"),
        Index("notificationFingerprint"),
    ]
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val transferAccountId: String? = null,
    val categoryId: String? = null,
    val categoryIdsCsv: String = "",
    val txType: String, // EXPENSE, INCOME, TRANSFER
    val amountMinor: Long, // negative for expense, positive for income, positive magnitude on transfer
    val currency: String = "USD",
    /**
     * Informational only: nothing in analytics or the UI reads these two. Callers fill them differently (record
     * currency vs account currency) and they go stale when the base currency changes, so never rely on them for
     * money. Kept because backups and sync carry them.
     */
    val convertedMinor: Long? = null,
    val convertedCurrency: String? = null,
    val merchant: String,
    val note: String = "",
    val labelsCsv: String = "",
    val sourceTag: String = "MANUAL", // MANUAL, GPAY_AUTO, BANK_SYNC, PLANNED, IMPORT
    val autoRuleApplied: Boolean = false,
    val occurredAtEpochMs: Long,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    val reviewStatus: String = STATUS_CONFIRMED, // PENDING_REVIEW, CONFIRMED
    val spendingPurpose: String = "",
    val paymentAppName: String = "",
    val paymentAppPackage: String = "",
    val referenceId: String = "",
    val accountHint: String = "",
    val notificationKey: String = "",
    val notificationFingerprint: String = "",
    val originalParsedAmountMinor: Long? = null,
    val isRefundOrReversal: Boolean = false,
    // Signed change this row made to each account, in that account's currency, fixed when recorded.
    val appliedMinor: Long? = null,
    val appliedTransferMinor: Long? = null,
    // Ties a money movement to the debt or savings goal that produced it.
    val linkType: String = "",
    val linkId: String = "",
) {
    /**
     * A payment captured from an alert that still waits for the user. Such a row moves no balance until
     * it is confirmed; rows the user typed in without a category are pending too, but do move money.
     */
    fun isCapturedAwaitingReview(): Boolean =
        reviewStatus == STATUS_PENDING_REVIEW && notificationFingerprint.isNotBlank()

    /**
     * Where a record that waits for approval came from, kept for audit. A typed entry that is held for
     * approval carries a "manual:" marker in the fingerprint column (which makes it a held row like any
     * detected one, so no balance, analytic or forecast sees it); pasted text is tagged by the Smart Paste app name.
     */
    fun pendingOrigin(): String = when {
        notificationFingerprint.startsWith(MANUAL_HOLD_PREFIX) -> ORIGIN_MANUAL
        paymentAppName == "Smart Paste" -> ORIGIN_SMART_PASTE
        notificationFingerprint.isNotBlank() -> ORIGIN_NOTIFICATION
        else -> ORIGIN_MANUAL
    }

    companion object {
        /** Marks a typed entry that waits for approval; the rest of the value is the record's own id. */
        const val MANUAL_HOLD_PREFIX = "manual:"
        const val ORIGIN_MANUAL = "Manual"
        const val ORIGIN_NOTIFICATION = "Notification"
        const val ORIGIN_SMART_PASTE = "Smart Paste"
        const val UNASSIGNED_ACCOUNT_ID = ""
        const val STATUS_PENDING_REVIEW = "PENDING_REVIEW"
        const val STATUS_CONFIRMED = "CONFIRMED"
        const val LINK_DEBT_OPEN = "DEBT_OPEN"
        const val LINK_DEBT_REPAYMENT = "DEBT_REPAYMENT"
        const val LINK_GOAL = "GOAL"
        /** A correction the user posted to make an account match its real balance. Counts in balances, not in spending or income. */
        const val LINK_ADJUSTMENT = "ADJUSTMENT"
    }
}

@Entity(
    tableName = "budgets",
    indices = [Index("updatedAtEpochMs")]
)
data class BudgetEntity(
    @PrimaryKey val id: String,
    val categoryId: String? = null,
    val name: String,
    val limitMinor: Long,
    val currency: String = "USD",
    val period: String = "MONTHLY",
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
)

@Entity(
    tableName = "planned_payments",
    indices = [Index("nextDueAtEpochMs"), Index("updatedAtEpochMs")]
)
data class PlannedPaymentEntity(
    @PrimaryKey val id: String,
    val accountId: String? = null,
    val categoryId: String? = null,
    val title: String,
    val amountMinor: Long,
    val currency: String = "USD",
    val txType: String = "EXPENSE",
    val cadence: String = "MONTHLY",
    val nextDueAtEpochMs: Long,
    val autoPay: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    // Day of month the bill is meant to fall on, so short months do not move it for good. 0 = unknown.
    val anchorDay: Int = 0,
)

@Entity(
    tableName = "holdings",
    indices = [Index("updatedAtEpochMs")]
)
data class HoldingEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val name: String,
    val assetClass: String, // STOCKS, CRYPTO, FOREX
    val exchange: String = "",
    val quantity: Double,
    val avgCostMinor: Long,
    val currentPriceMinor: Long,
    val currency: String = "USD",
    val dayChangeBps: Int = 0,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
)

@Entity(
    tableName = "magic_rules",
    indices = [Index("updatedAtEpochMs")]
)
data class MagicRuleEntity(
    @PrimaryKey val id: String,
    val matchPattern: String,
    val targetCategoryId: String? = null,
    val targetLabel: String = "",
    val enabled: Boolean = true,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
)

@Entity(
    tableName = "debts",
    indices = [Index("updatedAtEpochMs")]
)
data class DebtEntity(
    @PrimaryKey val id: String,
    val personName: String,
    val direction: String, // "LENT" or "BORROWED"
    val totalAmountMinor: Long,
    val remainingAmountMinor: Long,
    val currency: String,
    val accountId: String? = null,
    val dueAtEpochMs: Long? = null,
    val note: String = "",
    val status: String = "ACTIVE", // "ACTIVE" or "CLOSED"
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    // Repaid without a ledger record. remaining = total - this - linked repayments. Null until derived.
    val unlinkedPaidMinor: Long? = null,
    /** The other person's UPI id, for paying or asking to be paid. Blank when unknown. */
    @ColumnInfo(defaultValue = "") val upiId: String = "",
)

/** A date the user wants to be reminded of: a last day to pay, renew or submit something. */
@Entity(
    tableName = "reminders",
    indices = [Index("dueAtEpochMs")]
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    val title: String,
    val kind: String = KIND_OTHER,
    val dueAtEpochMs: Long,
    val repeat: String = REPEAT_NONE,
    /** Day of month a monthly or longer repeat is meant to fall on. 0 = unknown. */
    val anchorDay: Int = 0,
    val amountMinor: Long = 0L,
    val currency: String = "INR",
    val accountId: String? = null,
    val note: String = "",
    val remindDaysBefore: Int = 3,
    /** Set once a reminder that does not repeat has been dealt with. */
    val completedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
) {
    companion object {
        const val KIND_CARD_DUE = "CARD_DUE"
        const val KIND_EMI = "EMI"
        const val KIND_BILL = "BILL"
        const val KIND_INSURANCE = "INSURANCE"
        const val KIND_TAX = "TAX"
        const val KIND_SUBSCRIPTION = "SUBSCRIPTION"
        const val KIND_DOCUMENT = "DOCUMENT"
        const val KIND_OTHER = "OTHER"
        const val REPEAT_NONE = "NONE"
        const val REPEAT_MONTHLY = "MONTHLY"
        const val REPEAT_QUARTERLY = "QUARTERLY"
        const val REPEAT_YEARLY = "YEARLY"
    }
}

/** Which notifications were already sent, so none is sent twice. */
@Entity(tableName = "nudge_log", indices = [Index("sentAtEpochMs")])
data class NudgeLogEntity(
    @PrimaryKey val key: String,
    val sentAtEpochMs: Long,
)

@Entity(
    tableName = "savings_goals",
    indices = [Index("updatedAtEpochMs")]
)
data class SavingsGoalEntity(
    @PrimaryKey val id: String,
    val name: String,
    val targetAmountMinor: Long,
    val savedAmountMinor: Long = 0L,
    val currency: String,
    val targetDateEpochMs: Long? = null,
    val iconKey: String = "savings",
    val colorHex: String = "#059669",
    val linkedAccountId: String? = null,
    val status: String = "ACTIVE", // "ACTIVE", "PAUSED", "REACHED"
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    // Saved without a ledger record. saved = this + linked contributions. Null until derived.
    val unlinkedSavedMinor: Long? = null,
)

@Entity(
    tableName = "shopping_lists",
    indices = [Index("updatedAtEpochMs")]
)
data class ShoppingListEntity(
    @PrimaryKey val id: String,
    val title: String,
    val defaultCategoryId: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    val lastConvertedTxId: String? = null,
    val lastConvertedSignature: String = "",
)

@Entity(
    tableName = "shopping_items",
    indices = [Index("listId"), Index("updatedAtEpochMs")]
)
data class ShoppingItemEntity(
    @PrimaryKey val id: String,
    val listId: String,
    val name: String,
    val estimatedPriceMinor: Long = 0L,
    val checked: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long? = null,
    val pendingSync: Boolean = true,
    val quantityLabel: String = "",
    val quantityValue: Double? = null,
    val quantityUnit: String = "",
)
