package com.ledgerflow.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.PossibleDuplicates
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.widget.LedgerWidgetCoordinator
import com.ledgerflow.app.work.SyncWorker
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Handles the "file it under …" button on a detected payment. Not reachable by other apps. */
class NudgeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CONFIRM) return
        val transactionId = intent.getStringExtra(EXTRA_TRANSACTION).orEmpty()
        val categoryId = intent.getStringExtra(EXTRA_CATEGORY).orEmpty()
        if (transactionId.isBlank() || categoryId.isBlank()) return
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                val db = LedgerDatabase.getInstance(app)
                val categoryName = confirm(db, transactionId, categoryId, VaultStore(app).read().baseCurrency)
                val id = Notifier.capturedId(transactionId)
                if (categoryName != null) {
                    Notifier.confirmed(app, id, categoryName)
                    SyncWorker.enqueueWhenOnline(app)
                    LedgerWidgetCoordinator.requestRefresh(app)
                } else {
                    val stillWaiting = db.transactionDao().getById(transactionId)
                        ?.let { it.deletedAtEpochMs == null && it.reviewStatus == TransactionEntity.STATUS_PENDING_REVIEW } == true
                    if (stillWaiting) {
                        // Nothing was saved (category gone, possible duplicate...): say so, and keep a way in.
                        Notifier.needsReview(app, id)
                    } else {
                        // Already handled elsewhere: nothing left to do.
                        Notifier.cancel(app, id)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                // A locked or failing database must not take the app down from a notification button;
                // the notification stays, and the record is still waiting in the app.
                Log.w("NudgeActionReceiver", "One-tap confirm failed", error)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val ACTION_CONFIRM = "com.ledgerflow.app.notify.CONFIRM_PAYMENT"
        private const val EXTRA_TRANSACTION = "transaction_id"
        private const val EXTRA_CATEGORY = "category_id"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun confirmIntent(context: Context, transactionId: String, categoryId: String): Intent =
            Intent(context, NudgeActionReceiver::class.java)
                .setAction(ACTION_CONFIRM)
                .putExtra(EXTRA_TRANSACTION, transactionId)
                .putExtra(EXTRA_CATEGORY, categoryId)

        /**
         * Confirms a payment still waiting for review under [categoryId], changing nothing else.
         * Returns the category's name, or null when the record can no longer be confirmed this way.
         */
        suspend fun confirm(
            db: LedgerDatabase,
            transactionId: String,
            categoryId: String,
            baseCurrency: String,
        ): String? {
            val tx = db.transactionDao().getById(transactionId) ?: return null
            if (tx.deletedAtEpochMs != null || tx.reviewStatus != TransactionEntity.STATUS_PENDING_REVIEW) return null
            if (tx.accountId.isBlank()) return null
            // One tap must not file a payment that may already be on the books under another alert.
            if (PossibleDuplicates.find(tx, db.transactionDao().getAllActive()) != null) return null
            val category = db.categoryDao().getAllActive().firstOrNull { it.id == categoryId } ?: return null
            if ((category.kind == "INCOME") != (tx.txType == "INCOME")) return null
            val saved = db.confirmOrUpdateTransactionAtomic(
                txId = tx.id,
                txType = tx.txType,
                magnitudeMinor = abs(tx.amountMinor),
                currency = tx.currency,
                accountId = tx.accountId,
                transferAccountId = tx.transferAccountId,
                categoryId = category.id,
                categoryIdsCsv = category.id,
                spendingPurpose = tx.spendingPurpose,
                merchant = tx.merchant,
                note = tx.note,
                labelsCsv = tx.labelsCsv,
                markConfirmed = true,
                baseCurrency = baseCurrency,
            )
            return category.name.takeIf { saved }
        }
    }
}
