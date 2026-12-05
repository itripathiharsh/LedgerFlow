package com.ledgerflow.app.domain

object Percentages {
    /**
     * Whole percentages of [amountsMinor] that add up to exactly 100 (largest-remainder method), in integer
     * arithmetic. Plain per-row rounding can total 99 or 101. Negative amounts count as 0; an all-zero
     * input stays all zero.
     */
    fun wholePercents(amountsMinor: List<Long>): List<Int> {
        val clean = amountsMinor.map { it.coerceIn(0L, Long.MAX_VALUE / 100) }
        val sum = clean.sum()
        if (sum <= 0L) return clean.map { 0 }
        val floors = clean.map { (it * 100 / sum).toInt() }.toMutableList()
        var missing = 100 - floors.sum()
        val order = clean.indices.sortedByDescending { clean[it] * 100 % sum }
        for (i in order) {
            if (missing <= 0) break
            floors[i] += 1
            missing--
        }
        return floors
    }
}
