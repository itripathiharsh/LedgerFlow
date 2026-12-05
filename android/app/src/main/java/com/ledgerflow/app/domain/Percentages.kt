package com.ledgerflow.app.domain

import kotlin.math.floor

object Percentages {
    /**
     * Whole percentages for [ratios] that add up to exactly 100 when the ratios themselves add up to 1
     * (largest-remainder method). Plain per-row rounding can total 99 or 101.
     * Negative or non-finite ratios count as 0; an all-zero input stays all zero.
     */
    fun wholePercents(ratios: List<Float>): List<Int> {
        val clean = ratios.map { if (it.isFinite() && it > 0f) it.toDouble() else 0.0 }
        val sum = clean.sum()
        if (sum <= 0.0) return clean.map { 0 }
        val scaled = clean.map { it / sum * 100.0 }
        val floors = scaled.map { floor(it).toInt() }.toMutableList()
        var missing = 100 - floors.sum()
        val order = scaled.indices.sortedByDescending { scaled[it] - floors[it] }
        for (i in order) {
            if (missing <= 0) break
            floors[i] += 1
            missing--
        }
        return floors
    }
}
