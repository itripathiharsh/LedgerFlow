package com.ledgerflow.app.domain

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** Pure rules for the Investments screen, kept out of the UI so they can be tested. */
object HoldingMath {
    /** A manually entered price older than this many days is flagged as possibly out of date. */
    const val STALE_AFTER_DAYS = 7

    /** The most decimals a quantity is entered and shown with (a satoshi is 8). */
    const val QUANTITY_DECIMALS = 8

    /** A quantity without trailing zeros; a small one (0.0004) is never rounded to "0". */
    fun formatQty(quantity: Double): String {
        if (!quantity.isFinite()) return "0"
        val value = BigDecimal.valueOf(quantity).setScale(QUANTITY_DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (value.signum() == 0 && quantity != 0.0) "<0.00000001" else value.toPlainString()
    }

    /** Whole days since [updatedAtEpochMs], never negative. */
    fun daysSince(updatedAtEpochMs: Long, nowMs: Long): Int =
        ((nowMs - updatedAtEpochMs).coerceAtLeast(0L) / 86_400_000L).toInt()

    fun isStale(updatedAtEpochMs: Long, nowMs: Long): Boolean = daysSince(updatedAtEpochMs, nowMs) >= STALE_AFTER_DAYS

    /**
     * The average cost per unit after buying [addedQuantity] more at [addedCostMinor], weighted by quantity
     * and rounded to the nearest minor unit (never below 1).
     */
    fun mergedAverageCost(quantity: Double, avgCostMinor: Long, addedQuantity: Double, addedCostMinor: Long): Long {
        val total = BigDecimal.valueOf(quantity).add(BigDecimal.valueOf(addedQuantity))
        if (total.signum() <= 0) return addedCostMinor.coerceAtLeast(1L)
        val spent = BigDecimal.valueOf(quantity).multiply(BigDecimal.valueOf(avgCostMinor))
            .add(BigDecimal.valueOf(addedQuantity).multiply(BigDecimal.valueOf(addedCostMinor)))
        return spent.divide(total, 0, RoundingMode.HALF_UP).toLong().coerceAtLeast(1L)
    }

    enum class Issue { SYMBOL, QUANTITY, PRICE, PRICE_TOO_SMALL }

    /**
     * What is wrong with a holding form, or null. [priceText] is what was typed and [parsedPriceMinor] what it
     * parsed to: a price like 0.004 parses to zero because prices are stored in whole minor units, which is
     * explained rather than leaving the button silently disabled.
     */
    fun issue(symbol: String, quantity: Double, priceText: String, parsedPriceMinor: Long): Issue? = when {
        symbol.isBlank() -> Issue.SYMBOL
        !quantity.isFinite() || quantity <= 0.0 || quantity > 1_000_000_000.0 -> Issue.QUANTITY
        parsedPriceMinor > 0L -> null
        priceText.any { it in '1'..'9' } -> Issue.PRICE_TOO_SMALL
        else -> Issue.PRICE
    }

    /** True when [price] has a value but would round to zero in minor units. */
    fun isBelowMinorUnit(price: Double, currency: String): Boolean =
        price > 0.0 && abs(price) * Math.pow(10.0, MoneyFormatter.decimalPlaces(currency).toDouble()) < 0.5
}
