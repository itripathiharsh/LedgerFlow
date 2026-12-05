package com.ledgerflow.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/** What a highlight is about. The screen turns each kind into a plain sentence. */
enum class HighlightKind {
    OVERSPENT, SAVING_WELL, SAVING_LOW, TOP_CATEGORY, SPENDING_UP, SPENDING_DOWN,
    BIGGEST_MOVER, OVERDUE_BILLS, LOW_FORECAST, CREDIT_HIGH, RUNWAY_SHORT, RUNWAY_OK,
}

/** WATCH is shown first, then good news, then plain facts. */
enum class HighlightTone { WATCH, GOOD, NEUTRAL }

/** The Analytics tab that explains a highlight in full. */
enum class HighlightTarget { BALANCE, CASH_FLOW, SPENDING, DEBT }

data class Highlight(
    val kind: HighlightKind,
    val tone: HighlightTone,
    val target: HighlightTarget,
    val label: String = "",
    val amountMinor: Long = 0L,
    val percent: Int = 0,
)

/** Picks the few things in the report most worth telling the user, most important first. */
object AnalyticsHighlights {
    fun from(bundle: AnalyticsBundle, max: Int = 5): List<Highlight> {
        val found = mutableListOf<Highlight>()

        val inflow = bundle.periodInflowMinor
        val outflow = bundle.periodOutflowMinor
        if (inflow > 0L && bundle.periodNetMinor < 0L) {
            found += Highlight(
                HighlightKind.OVERSPENT, HighlightTone.WATCH, HighlightTarget.CASH_FLOW,
                amountMinor = -bundle.periodNetMinor,
            )
        } else if (inflow > 0L) {
            val rate = bundle.periodSavingsRatePct
            found += if (rate >= 20) {
                Highlight(HighlightKind.SAVING_WELL, HighlightTone.GOOD, HighlightTarget.CASH_FLOW, percent = rate)
            } else {
                Highlight(HighlightKind.SAVING_LOW, HighlightTone.NEUTRAL, HighlightTarget.CASH_FLOW, percent = rate)
            }
        }

        val comparison = bundle.periodComparison
        val change = comparison.outflowDeltaPct
        if (change != null && comparison.previousOutflowMinor > 0L) {
            val whole = change.roundToInt()
            if (whole >= 10) {
                found += Highlight(HighlightKind.SPENDING_UP, HighlightTone.WATCH, HighlightTarget.CASH_FLOW, percent = whole)
            } else if (whole <= -10) {
                found += Highlight(HighlightKind.SPENDING_DOWN, HighlightTone.GOOD, HighlightTarget.CASH_FLOW, percent = abs(whole))
            }
        }

        if (outflow > 0L) {
            bundle.spendingByParentCategory.firstOrNull()?.let { top ->
                found += Highlight(
                    HighlightKind.TOP_CATEGORY, HighlightTone.NEUTRAL, HighlightTarget.SPENDING,
                    label = top.name, amountMinor = top.amountMinor, percent = (top.ratio * 100f).roundToInt(),
                )
            }
        }

        comparison.topExpenseMovers.firstOrNull { it.deltaMinor > 0L }?.let { mover ->
            found += Highlight(
                HighlightKind.BIGGEST_MOVER, HighlightTone.NEUTRAL, HighlightTarget.CASH_FLOW,
                label = mover.name, amountMinor = mover.deltaMinor,
            )
        }

        val overdue = bundle.balanceForecast.timeline.count { it.isOverdue }
        if (overdue > 0) {
            found += Highlight(HighlightKind.OVERDUE_BILLS, HighlightTone.WATCH, HighlightTarget.BALANCE, percent = overdue)
        }
        if (bundle.balanceForecast.projectedEndBalanceMinor < 0L) {
            found += Highlight(
                HighlightKind.LOW_FORECAST, HighlightTone.WATCH, HighlightTarget.BALANCE,
                amountMinor = bundle.balanceForecast.projectedEndBalanceMinor,
            )
        }

        bundle.creditAndDebt.overallUtilizationPct?.let { used ->
            if (used >= 30f) {
                found += Highlight(
                    HighlightKind.CREDIT_HIGH,
                    if (used >= 70f) HighlightTone.WATCH else HighlightTone.NEUTRAL,
                    HighlightTarget.DEBT, percent = used.roundToInt(),
                )
            }
        }

        val health = bundle.financialHealth
        val runway = health.emergencyRunwayMonths
        if (health.averagesAvailable && runway != null) {
            val months = runway.roundToInt()
            if (runway < 3f) {
                found += Highlight(HighlightKind.RUNWAY_SHORT, HighlightTone.WATCH, HighlightTarget.DEBT, percent = months)
            } else if (runway >= 6f) {
                found += Highlight(HighlightKind.RUNWAY_OK, HighlightTone.GOOD, HighlightTarget.DEBT, percent = months)
            }
        }

        return found.sortedBy { it.tone.ordinal }.take(max)
    }
}
