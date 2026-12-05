package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.TransactionEntity
import kotlin.math.abs
import kotlin.math.max

/** Small rules the accounts screens share, kept out of the composables so they can be tested. */
object AccountRules {
    /** Most rows the account detail sheet lists. */
    const val RECENT_ACTIVITY_LIMIT = 15

    /**
     * What a record did to [accountId], in that account's own currency. Uses the amounts frozen when the
     * record was made, which are what the balance was built from, so the listed rows add up to the
     * balance change whatever the rates have done since. Only a row without them falls back to today's rate.
     */
    fun signedAmountForAccount(tx: TransactionEntity, accountId: String, accountCurrency: String): Long {
        val incoming = tx.txType == "TRANSFER" && tx.transferAccountId == accountId && tx.accountId != accountId
        if (incoming) {
            tx.appliedTransferMinor?.let { return it }
            return abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, accountCurrency))
        }
        tx.appliedMinor?.let { return it }
        val magnitude = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, accountCurrency))
        return if (tx.txType == "INCOME") magnitude else -magnitude
    }

    /**
     * What a debt account is credited when [paidMinor] (in [payCurrency]) is paid towards it. Normally the
     * converted amount; but when that lands within the rounding of one minor unit of paying the whole
     * [owedMinor] it is exactly the amount owed, so a full cross-currency repayment settles to zero
     * instead of leaving a stray paisa (or flipping the card to a tiny credit).
     */
    fun repaymentCreditMinor(paidMinor: Long, payCurrency: String, debtCurrency: String, owedMinor: Long): Long {
        val converted = FxConverter.convertMinor(paidMinor, payCurrency, debtCurrency)
        if (payCurrency.equals(debtCurrency, ignoreCase = true)) return converted
        val oneUnit = max(1L, abs(FxConverter.convertMinor(1L, payCurrency, debtCurrency)))
        return if (abs(converted - abs(owedMinor)) <= oneUnit) abs(owedMinor) else converted
    }
}

/** How trustworthy the exchange rates behind every "≈" figure are, for the screens that show them. */
enum class FxNoticeKind { BUILT_IN, STALE, LIVE }

object FxNotice {
    /**
     * [fetchedAtEpochMs] is 0 when this phone never fetched live rates (the built-in table is in use).
     * Returns the kind plus the age in whole days for STALE.
     */
    fun classify(fetchedAtEpochMs: Long, isFresh: Boolean, nowMs: Long): Pair<FxNoticeKind, Int> = when {
        fetchedAtEpochMs <= 0L -> FxNoticeKind.BUILT_IN to 0
        !isFresh -> FxNoticeKind.STALE to ((nowMs - fetchedAtEpochMs).coerceAtLeast(0L) / 86_400_000L).toInt()
        else -> FxNoticeKind.LIVE to 0
    }
}
