package com.ledgerflow.app.domain

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.HoldingEntity
import com.ledgerflow.app.data.local.PlannedPaymentEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class AnalyticsRangePreset(val label: String) {
    WEEKS_4("Last 4 weeks"),
    WEEKS_12("Last 12 weeks"),
    MONTH_1("This month"),
    MONTHS_3("Last 3 months"),
    MONTHS_6("Last 6 months"),
    YEAR_1("Last 12 months"),
    CUSTOM("Custom range"),
}

data class AnalyticsDateRange(
    val preset: AnalyticsRangePreset,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val label: String,
)

data class TrendPoint(
    val label: String,
    val epochMs: Long,
    val valueMinor: Long,
)

data class BalanceTrendReport(
    val points: List<TrendPoint>,
    val startBalanceMinor: Long,
    val endBalanceMinor: Long,
    val minMinor: Long,
    val maxMinor: Long,
    val changeMinor: Long,
    val changePercent: Float,
)

data class AccountBalanceRow(
    val id: String,
    val name: String,
    val accountType: String,
    val typeLabel: String,
    val currency: String,
    val nativeBalanceMinor: Long,
    val baseBalanceMinor: Long,
    val isLiability: Boolean,
    val shareRatio: Float,
)

data class CategoryNetBalanceRow(
    val categoryId: String,
    val name: String,
    val colorHex: String,
    val inflowMinor: Long,
    val outflowMinor: Long,
    val netMinor: Long,
    val txCount: Int,
)

data class PlannedTimelineItem(
    val id: String,
    val title: String,
    val txType: String,
    val cadence: String,
    val dueAtEpochMs: Long,
    val dueDateLabel: String,
    val amountBaseMinor: Long,
    val runningBalanceMinor: Long,
    val isOverdue: Boolean,
    val autoPay: Boolean,
    val accountName: String?,
)

data class BalanceForecastReport(
    val horizonDays: Int,
    val startingBalanceMinor: Long,
    val projectedEndBalanceMinor: Long,
    val netProjectedDeltaMinor: Long,
    val scheduledInflowMinor: Long,
    val scheduledOutflowMinor: Long,
    val curvePoints: List<TrendPoint>,
    val timeline: List<PlannedTimelineItem>,
)

data class CashFlowBucket(
    val label: String,
    val inflowMinor: Long,
    val outflowMinor: Long,
    val netMinor: Long,
)

data class PeriodMoverRow(
    val name: String,
    val currentMinor: Long,
    val previousMinor: Long,
    val deltaMinor: Long,
)

data class PeriodComparisonReport(
    val currentLabel: String,
    val previousLabel: String,
    val currentInflowMinor: Long,
    val previousInflowMinor: Long,
    val currentOutflowMinor: Long,
    val previousOutflowMinor: Long,
    val currentNetMinor: Long,
    val previousNetMinor: Long,
    val inflowDeltaPct: Float?,
    val outflowDeltaPct: Float?,
    val topExpenseMovers: List<PeriodMoverRow>,
    /** True when the earlier period is cut to the same number of days as the (still running) current one. */
    val previousIsSameDays: Boolean = false,
)

data class SpendingNatureSummary(
    val mustMinor: Long,
    val mustRatio: Float,
    val needsMinor: Long,
    val wantsMinor: Long,
    val savingsAndDebtMinor: Long,
    val totalClassifiedMinor: Long,
    val needsRatio: Float,
    val wantsRatio: Float,
    val savingsRatio: Float,
    val weekdaySpendMinor: Long,
    val weekendSpendMinor: Long,
    val topMerchants: List<BreakdownItem>,
)

data class CardUtilizationRow(
    val accountId: String,
    val name: String,
    val lastFour: String,
    val usedBaseMinor: Long,
    val limitBaseMinor: Long,
    val availableBaseMinor: Long,
    val utilizationPercent: Float?,
)

data class RecurringDebtRow(
    val id: String,
    val title: String,
    val subtitle: String,
    val balanceOrAmountMinor: Long,
    val monthlyEquivalentMinor: Long,
    val isAccountDebt: Boolean,
)

data class CreditAndDebtReport(
    val cards: List<CardUtilizationRow>,
    val totalCreditUsedMinor: Long,
    val totalCreditLimitMinor: Long,
    val overallUtilizationPct: Float?,
    val totalLoansOwedMinor: Long,
    val totalDebtMinor: Long,
    /** Whether there is enough history for the monthly figures to mean anything. */
    val averagesAvailable: Boolean,
    val avgMonthlyIncomeMinor: Long,
    val monthlyDebtServiceMinor: Long,
    val debtToIncomePct: Float?,
    val recurringDebtItems: List<RecurringDebtRow>,
)

data class FinancialHealthExtras(
    val liquidAssetsMinor: Long,
    val investmentValueMinor: Long,
    val investmentCostMinor: Long,
    val totalGrossAssetsMinor: Long,
    val totalLiabilitiesMinor: Long,
    /** Account balances only, the same figure Home and Accounts show. */
    val netWorthMinor: Long,
    val netWorthWithInvestmentsMinor: Long,
    val averagesAvailable: Boolean,
    val avgMonthlySpendMinor: Long,
    val emergencyRunwayMonths: Float?,
    val annualizedSubscriptionsMinor: Long,
    val avgDailySpendMinor: Long,
)

data class BreakdownItem(
    val id: String,
    val name: String,
    val colorHex: String,
    val amountMinor: Long,
    val txCount: Int,
    val ratio: Float,
)

data class AnalyticsBundle(
    val range: AnalyticsDateRange,
    val balanceTrend: BalanceTrendReport,
    val accountBalances: List<AccountBalanceRow>,
    val categoryNetBalances: List<CategoryNetBalanceRow>,
    val balanceForecast: BalanceForecastReport,
    val periodInflowMinor: Long,
    val periodOutflowMinor: Long,
    val periodNetMinor: Long,
    val periodSavingsRatePct: Int,
    val cashFlowBuckets: List<CashFlowBucket>,
    val periodComparison: PeriodComparisonReport,
    val spendingByParentCategory: List<BreakdownItem>,
    val spendingBySubcategory: List<BreakdownItem>,
    val spendingByLabels: List<BreakdownItem>,
    val spendingNature: SpendingNatureSummary,
    val creditAndDebt: CreditAndDebtReport,
    val financialHealth: FinancialHealthExtras,
)

object CategoryHierarchy {
    private val needParentIds = setOf(
        SeedData.CAT_GROCERIES,
        SeedData.CAT_FUEL,
        SeedData.CAT_TRANSPORT,
        SeedData.CAT_BILLS,
        SeedData.CAT_HEALTH,
        SeedData.CAT_EDUCATION,
        SeedData.CAT_EMI_DEBT,
    )

    // Whole words only, so "Business" is not a bus and "Premium" is not an EMI.
    private val needWords = Regex(
        """(?i)\b(grocer\w*|fuel|petrol|diesel|ev|rent(?:al)?|utilit\w*|electric(?:ity|al)?|water|gas|bills?|""" +
            """health\w*|medic\w*|doctors?|pharma\w*|transport\w*|commut\w*|metro|bus(?:es)?|edu|education\w*|""" +
            """tuition|emis?|loans?|debts?|tax(?:es)?|insur\w*)\b"""
    )

    // A name with one of these is leisure even when it also holds a need word ("Water Park", "Bus Tours").
    private val wantWords = Regex(
        """(?i)\b(parks?|tours?|snacks?|games?|gaming|movies?|cinema|party|parties|restaurants?|cafes?|dining|toys?|hobb\w*|vacations?|holidays?|travel|trips?)\b"""
    )

    fun TransactionEntity.allAssignedCategoryIds(): List<String> {
        val list = ArrayList<String>(4)
        categoryId?.trim()?.takeIf { it.isNotEmpty() }?.let { list.add(it) }
        if (categoryIdsCsv.isNotBlank()) {
            categoryIdsCsv.split(',').forEach { raw ->
                val clean = raw.trim()
                if (clean.isNotEmpty() && !list.contains(clean)) {
                    list.add(clean)
                }
            }
        }
        return list
    }

    fun resolveTopLevelCategory(
        catId: String?,
        catMap: Map<String, CategoryEntity>,
    ): CategoryEntity? = CategoryTree.rootOf(catId, catMap)

    fun isDescendantOrSelf(
        catId: String?,
        ancestorId: String?,
        catMap: Map<String, CategoryEntity>,
    ): Boolean = CategoryTree.isDescendantOrSelf(catId, ancestorId, catMap)

    fun isEssentialNeed(
        catId: String?,
        catMap: Map<String, CategoryEntity>,
    ): Boolean {
        val ancestors = CategoryTree.ancestorsOf(catId, catMap)
        if (ancestors.any { it.id in needParentIds }) return true
        // The category itself decides first: a leisure name is not made a need by a need word in a parent.
        if (ancestors.lastOrNull()?.name?.let { wantWords.containsMatchIn(it) } == true) return false
        return needWords.containsMatchIn(ancestors.joinToString(" ") { it.name })
    }

    /**
     * Splits [amountMinor] across [ids] deterministically without losing remainder minor units
     * or inflating totals across multi-selected categories.
     */
    fun allocateAcrossIds(amountMinor: Long, ids: List<String>): List<Pair<String?, Long>> {
        if (ids.isEmpty()) return listOf(null to amountMinor)
        if (ids.size == 1) return listOf(ids.first() to amountMinor)
        val count = ids.size.toLong()
        val baseShare = amountMinor / count
        var rem = amountMinor - (baseShare * count)
        return ids.mapIndexed { idx, id ->
            val extra = if (rem > 0L) {
                rem--
                1L
            } else {
                0L
            }
            id to (baseShare + extra)
        }
    }
}

object AnalyticsEngine {

    internal fun dayStart(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    internal fun dayEnd(ms: Long): Long = Calendar.getInstance().apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis

    /** The part of [range] that has happened: a custom end in the future adds no days to any average. */
    internal fun elapsedEnd(range: AnalyticsDateRange, nowMs: Long): Long =
        minOf(range.endEpochMs, dayEnd(nowMs)).coerceAtLeast(range.startEpochMs)

    fun buildDateRange(
        preset: AnalyticsRangePreset,
        nowMs: Long = System.currentTimeMillis(),
        customStartMs: Long? = null,
        customEndMs: Long? = null,
    ): AnalyticsDateRange {
        // A custom range typed backwards is put the right way round before the day bounds are taken, so
        // both boundary days stay inside it.
        var customFrom = customStartMs
        var customTo = customEndMs
        if (preset == AnalyticsRangePreset.CUSTOM && customFrom != null && customTo != null && customFrom > customTo) {
            val swap = customFrom
            customFrom = customTo
            customTo = swap
        }
        val endCal = Calendar.getInstance().apply {
            timeInMillis = if (preset == AnalyticsRangePreset.CUSTOM && customTo != null) customTo else nowMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        val startCal = Calendar.getInstance().apply {
            timeInMillis = endCal.timeInMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        when (preset) {
            AnalyticsRangePreset.WEEKS_4 -> startCal.add(Calendar.DAY_OF_YEAR, -27)
            AnalyticsRangePreset.WEEKS_12 -> startCal.add(Calendar.DAY_OF_YEAR, -83)
            AnalyticsRangePreset.MONTH_1 -> startCal.set(Calendar.DAY_OF_MONTH, 1)
            AnalyticsRangePreset.MONTHS_3 -> {
                startCal.set(Calendar.DAY_OF_MONTH, 1)
                startCal.add(Calendar.MONTH, -2)
            }
            AnalyticsRangePreset.MONTHS_6 -> {
                startCal.set(Calendar.DAY_OF_MONTH, 1)
                startCal.add(Calendar.MONTH, -5)
            }
            AnalyticsRangePreset.YEAR_1 -> {
                startCal.set(Calendar.DAY_OF_MONTH, 1)
                startCal.add(Calendar.MONTH, -11)
            }
            AnalyticsRangePreset.CUSTOM -> {
                if (customFrom != null) {
                    startCal.timeInMillis = customFrom
                    startCal.set(Calendar.HOUR_OF_DAY, 0)
                    startCal.set(Calendar.MINUTE, 0)
                    startCal.set(Calendar.SECOND, 0)
                    startCal.set(Calendar.MILLISECOND, 0)
                } else {
                    startCal.add(Calendar.DAY_OF_YEAR, -29)
                }
            }
        }
        // Only a start with no end of its own can still lie after the end: the range then becomes that
        // single day instead of a window that has lost both of its boundary days.
        val finalStart = minOf(startCal.timeInMillis, dayStart(endCal.timeInMillis))
        val finalEnd = endCal.timeInMillis
        val fmt = SimpleDateFormat("MMM d", Locale.US)
        val fmtYear = SimpleDateFormat("MMM d, yy", Locale.US)
        val spanDays = ((finalEnd - finalStart) / 86_400_000L) + 1L
        val label = if (spanDays > 180L) {
            "${fmtYear.format(Date(finalStart))} - ${fmtYear.format(Date(finalEnd))}"
        } else {
            "${fmt.format(Date(finalStart))} - ${fmt.format(Date(finalEnd))}"
        }
        return AnalyticsDateRange(
            preset = preset,
            startEpochMs = finalStart,
            endEpochMs = finalEnd,
            label = label,
        )
    }

    fun computeFullAnalytics(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>,
        planned: List<PlannedPaymentEntity>,
        holdings: List<HoldingEntity>,
        baseCurrency: String,
        range: AnalyticsDateRange,
        nowMs: Long = System.currentTimeMillis(),
        // Net worth counts every account, even one left out of statistics (see [NetWorth]). Only flows
        // (income, spending, categories, bills, cards) follow [accounts]/[transactions], which are already
        // reduced by [StatsScope]. The defaults keep callers without exclusions unchanged.
        ledgerAccounts: List<AccountEntity> = accounts,
        ledgerTransactions: List<TransactionEntity> = transactions,
    ): AnalyticsBundle {
        val activeAccounts = accounts.filter { it.deletedAtEpochMs == null }
        val activeLedgerAccounts = ledgerAccounts.filter { it.deletedAtEpochMs == null }
        val activeCategories = categories.filter { it.deletedAtEpochMs == null }
        val catMap = activeCategories.associateBy { it.id }
        val activeTxs = transactions.filter { it.deletedAtEpochMs == null }
        val activePlanned = planned.filter { it.deletedAtEpochMs == null }

        // Balances follow every record; spending and income figures only real cash flow.
        val flowTxs = activeTxs.filter { CashFlow.counts(it, nowMs) }
        val periodTxs = flowTxs.filter { it.occurredAtEpochMs in range.startEpochMs..range.endEpochMs }

        var inflow = 0L
        var outflow = 0L
        for (tx in periodTxs) {
            val amt = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            when (tx.txType) {
                "INCOME" -> inflow += amt
                "EXPENSE" -> outflow += amt
            }
        }
        val netFlow = inflow - outflow
        val savingsRate = if (inflow > 0L) {
            ((netFlow.toDouble() / inflow.toDouble()) * 100.0).roundToLong().toInt().coerceIn(-999, 100)
        } else {
            0
        }

        // Days that have happened: a custom end in the future must not dilute the daily average.
        val spanDays = (((elapsedEnd(range, nowMs) - range.startEpochMs) / 86_400_000L) + 1L).coerceAtLeast(1L)

        val accountSummary = AnalyticsCalculator.computeAccountSummary(activeLedgerAccounts, baseCurrency)
        // History follows the accounts that are counted today; records of removed ones do not move it.
        val countedIds = activeLedgerAccounts.mapTo(HashSet()) { it.id }
        val trendTxs = ledgerTransactions
            .filter { it.deletedAtEpochMs == null && (it.accountId in countedIds || it.transferAccountId in countedIds) }
        val balanceTrend = computeBalanceTrend(activeLedgerAccounts, trendTxs, baseCurrency, range, nowMs)
        val accountBalances = computeBalanceByAccounts(activeLedgerAccounts, baseCurrency, accountSummary)
        val categoryNetBalances = computeCategoryNetBalances(periodTxs, catMap, baseCurrency)
        val forecastHorizonDays = spanDays.toInt().coerceIn(30, 120)
        val balanceForecast = computeForecastAndTimeline(
            startingBalanceMinor = accountSummary.netWorthMinor,
            planned = activePlanned,
            accounts = activeAccounts,
            baseCurrency = baseCurrency,
            horizonDays = forecastHorizonDays,
            nowMs = nowMs,
        )
        val cashFlowBuckets = computeCashFlowBuckets(periodTxs, baseCurrency, range.copy(endEpochMs = elapsedEnd(range, nowMs)))
        val periodComparison = computePeriodComparison(flowTxs, catMap, baseCurrency, range, nowMs)

        val spendingByParent = computeSpendingBreakdown(periodTxs, catMap, baseCurrency, rollUpToParent = true)
        val spendingBySub = computeSpendingBreakdown(periodTxs, catMap, baseCurrency, rollUpToParent = false)
        val spendingByLabels = computeSpendingByLabels(periodTxs, baseCurrency)
        val nature = computeSpendingNature(periodTxs, activeAccounts, catMap, baseCurrency)
        val averages = averageWindow(flowTxs, range, nowMs)
        val creditDebt = computeCreditAndDebt(
            activeAccounts = activeAccounts,
            activePlanned = activePlanned,
            averages = averages,
            catMap = catMap,
            baseCurrency = baseCurrency,
        )
        val health = computeFinancialHealth(
            activeAccounts = activeLedgerAccounts,
            holdings = holdings,
            periodTxs = periodTxs,
            activePlanned = activePlanned,
            catMap = catMap,
            baseCurrency = baseCurrency,
            spanDays = spanDays,
            periodOutflowMinor = outflow,
            accountSummary = accountSummary,
            averages = averages,
        )

        return AnalyticsBundle(
            range = range,
            balanceTrend = balanceTrend,
            accountBalances = accountBalances,
            categoryNetBalances = categoryNetBalances,
            balanceForecast = balanceForecast,
            periodInflowMinor = inflow,
            periodOutflowMinor = outflow,
            periodNetMinor = netFlow,
            periodSavingsRatePct = savingsRate,
            cashFlowBuckets = cashFlowBuckets,
            periodComparison = periodComparison,
            spendingByParentCategory = spendingByParent,
            spendingBySubcategory = spendingBySub,
            spendingByLabels = spendingByLabels,
            spendingNature = nature,
            creditAndDebt = creditDebt,
            financialHealth = health,
        )
    }

    private fun computeBalanceTrend(
        activeAccounts: List<AccountEntity>,
        activeTxs: List<TransactionEntity>,
        baseCurrency: String,
        range: AnalyticsDateRange,
        nowMs: Long,
    ): BalanceTrendReport {
        val currentNetWorth = AnalyticsCalculator.computeAccountSummary(activeAccounts, baseCurrency).netWorthMinor
        val effectiveEnd = minOf(range.endEpochMs, nowMs)
        // No history is drawn for the time before there was any data.
        val startMs = trendStart(range.startEpochMs, effectiveEnd, activeAccounts, activeTxs)
        val spanMs = (effectiveEnd - startMs).coerceAtLeast(86_400_000L)
        val bucketCount = when {
            spanMs <= 35L * 86_400_000L -> ((spanMs / 86_400_000L).toInt() + 1).coerceIn(2, 15)
            spanMs <= 120L * 86_400_000L -> 12
            else -> 12
        }
        val dayFmt = SimpleDateFormat("MMM d", Locale.US)
        val counted = activeAccounts.mapTo(HashSet()) { it.id }

        val timestamps = (0 until bucketCount).map { idx ->
            if (idx == bucketCount - 1) effectiveEnd
            else startMs + ((spanMs.toDouble() * idx.toDouble()) / (bucketCount - 1).coerceAtLeast(1)).roundToLong()
        }

        val accById = activeAccounts.associateBy { it.id }
        val points = timestamps.map { t ->
            // Point-in-time balance: current net worth minus what moved the stored balances after t. Stored
            // balances already include records dated ahead (they are applied when saved), so those are taken
            // back out of every earlier point too; the point at "now" is the figure Home shows.
            val deltaAfter = if (t >= nowMs) 0L else activeTxs
                .asSequence()
                .filter { it.occurredAtEpochMs > t }
                .sumOf { tx -> balanceDeltaBase(tx, accById, counted, baseCurrency) }
            TrendPoint(
                label = dayFmt.format(Date(t)),
                epochMs = t,
                valueMinor = currentNetWorth - deltaAfter,
            )
        }

        val startBal = points.firstOrNull()?.valueMinor ?: currentNetWorth
        val endBal = points.lastOrNull()?.valueMinor ?: currentNetWorth
        val minBal = points.minOfOrNull { it.valueMinor } ?: currentNetWorth
        val maxBal = points.maxOfOrNull { it.valueMinor } ?: currentNetWorth
        val change = endBal - startBal
        val changePct = if (startBal != 0L) ((change.toDouble() / abs(startBal).toDouble()) * 100.0).toFloat() else 0f
        return BalanceTrendReport(
            points = points,
            startBalanceMinor = startBal,
            endBalanceMinor = endBal,
            minMinor = minBal,
            maxMinor = maxBal,
            changeMinor = change,
            changePercent = changePct,
        )
    }

    /**
     * How [tx] changed account [account]'s stored balance, in the account's own currency. The amounts that
     * were applied when the record was saved are used, not today's exchange rate; a payment still waiting
     * for review has moved nothing.
     */
    internal fun deltaOnAccount(tx: TransactionEntity, account: AccountEntity): Long {
        if (tx.isCapturedAwaitingReview() && tx.appliedMinor == null) return 0L
        val stored = tx.linkType != StatsScope.LINK_OUT_OF_SCOPE
        val magnitude = abs(tx.amountMinor)
        var delta = 0L
        if (tx.accountId == account.id) {
            delta += tx.appliedMinor?.takeIf { stored }
                ?: FxConverter.convertMinor(if (tx.txType == "INCOME") magnitude else -magnitude, tx.currency, account.currency)
        }
        if (tx.txType == "TRANSFER" && tx.transferAccountId == account.id) {
            delta += tx.appliedTransferMinor?.takeIf { stored }
                ?: FxConverter.convertMinor(magnitude, tx.currency, account.currency)
        }
        return delta
    }

    /** The change [tx] made to the total of the counted accounts, in [baseCurrency]. */
    private fun balanceDeltaBase(
        tx: TransactionEntity,
        accounts: Map<String, AccountEntity>,
        counted: Set<String>,
        baseCurrency: String,
    ): Long {
        var total = 0L
        val ids = if (tx.txType == "TRANSFER" && tx.transferAccountId != null) listOf(tx.accountId, tx.transferAccountId) else listOf(tx.accountId)
        for (id in ids.distinct()) {
            if (id !in counted) continue
            val acc = accounts[id] ?: continue
            total += FxConverter.convertMinor(deltaOnAccount(tx, acc), acc.currency, baseCurrency)
        }
        return total
    }

    /** The later of the requested start and the first day that has an account or a record. */
    private fun trendStart(
        requestedStartMs: Long,
        endMs: Long,
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
    ): Long {
        val firstSeen = (accounts.map { it.createdAtEpochMs } + transactions.map { it.occurredAtEpochMs })
            .minOrNull() ?: return requestedStartMs
        val firstDay = Calendar.getInstance().apply {
            timeInMillis = firstSeen
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return maxOf(requestedStartMs, minOf(firstDay, endMs - 86_400_000L))
    }

    fun computeAccountBalanceTrend(
        account: AccountEntity,
        transactions: List<TransactionEntity>,
        days: Int = 30,
        nowMs: Long = System.currentTimeMillis(),
    ): BalanceTrendReport {
        val activeTxs = transactions.filter {
            it.deletedAtEpochMs == null && (it.accountId == account.id || it.transferAccountId == account.id)
        }
        val effectiveSpanDays = days.coerceIn(7, 90)
        val startMs = trendStart(
            nowMs - (effectiveSpanDays.toLong() * 86_400_000L), nowMs, listOf(account), activeTxs,
        )
        val bucketCount = (((nowMs - startMs) / 86_400_000L).toInt() + 1).coerceIn(2, 8)
        val spanMs = (nowMs - startMs).coerceAtLeast(86_400_000L)
        val fmt = SimpleDateFormat("MMM d", Locale.US)

        val timestamps = (0 until bucketCount).map { idx ->
            if (idx == bucketCount - 1) nowMs
            else startMs + ((spanMs.toDouble() * idx.toDouble()) / (bucketCount - 1).coerceAtLeast(1)).roundToLong()
        }

        val points = timestamps.map { t ->
            val deltaAfter = if (t >= nowMs) 0L else activeTxs
                .asSequence()
                .filter { it.occurredAtEpochMs > t }
                .sumOf { tx -> deltaOnAccount(tx, account) }
            TrendPoint(
                label = fmt.format(Date(t)),
                epochMs = t,
                valueMinor = account.balanceMinor - deltaAfter,
            )
        }

        val startBal = points.firstOrNull()?.valueMinor ?: account.balanceMinor
        val endBal = points.lastOrNull()?.valueMinor ?: account.balanceMinor
        val minBal = points.minOfOrNull { it.valueMinor } ?: account.balanceMinor
        val maxBal = points.maxOfOrNull { it.valueMinor } ?: account.balanceMinor
        val change = endBal - startBal
        val changePct = if (startBal != 0L) ((change.toDouble() / abs(startBal).toDouble()) * 100.0).toFloat() else 0f
        return BalanceTrendReport(
            points = points,
            startBalanceMinor = startBal,
            endBalanceMinor = endBal,
            minMinor = minBal,
            maxMinor = maxBal,
            changeMinor = change,
            changePercent = changePct,
        )
    }

    private fun computeBalanceByAccounts(
        activeAccounts: List<AccountEntity>,
        baseCurrency: String,
        summary: AnalyticsCalculator.AccountSummaryMetrics,
    ): List<AccountBalanceRow> {
        val assetDenom = summary.assetsMinor.coerceAtLeast(1L).toFloat()
        val debtDenom = summary.liabilitiesMinor.coerceAtLeast(1L).toFloat()
        return activeAccounts.map { acc ->
            val converted = FxConverter.convertMinor(acc.balanceMinor, acc.currency, baseCurrency)
            val isDebt = converted < 0L || AccountTypeCatalog.isLiability(acc.accountType)
            val ratio = if (converted < 0L) {
                (abs(converted).toFloat() / debtDenom).coerceIn(0f, 1f)
            } else {
                (converted.toFloat() / assetDenom).coerceIn(0f, 1f)
            }
            AccountBalanceRow(
                id = acc.id,
                name = acc.name,
                accountType = acc.accountType,
                typeLabel = AccountTypeCatalog.displayLabel(acc.accountType),
                currency = acc.currency,
                nativeBalanceMinor = acc.balanceMinor,
                baseBalanceMinor = converted,
                isLiability = isDebt,
                shareRatio = ratio,
            )
        }.sortedByDescending { abs(it.baseBalanceMinor) }
    }

    private fun computeCategoryNetBalances(
        periodTxs: List<TransactionEntity>,
        catMap: Map<String, CategoryEntity>,
        baseCurrency: String,
    ): List<CategoryNetBalanceRow> {
        val inflowAcc = HashMap<String, Long>()
        val outflowAcc = HashMap<String, Long>()
        val counts = HashMap<String, Int>()
        val names = HashMap<String, String>()
        val colors = HashMap<String, String>()

        for (tx in periodTxs) {
            if (tx.txType != "INCOME" && tx.txType != "EXPENSE") continue
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            if (mag == 0L) continue
            val assignedIds = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
            val topIds = assignedIds.map { CategoryHierarchy.resolveTopLevelCategory(it, catMap)?.id ?: "__uncat__" }.distinct()
            val allocations = CategoryHierarchy.allocateAcrossIds(mag, topIds.filter { it != "__uncat__" }.ifEmpty { emptyList() })
            for ((catId, share) in allocations) {
                val cat = catId?.let { catMap[it] }
                val key = cat?.id ?: "__uncat__"
                names.putIfAbsent(key, cat?.name ?: "Uncategorized")
                colors.putIfAbsent(key, cat?.colorHex ?: "#64748B")
                if (tx.txType == "INCOME") {
                    inflowAcc[key] = (inflowAcc[key] ?: 0L) + share
                } else {
                    outflowAcc[key] = (outflowAcc[key] ?: 0L) + share
                }
                counts[key] = (counts[key] ?: 0) + 1
            }
        }

        return names.keys.map { key ->
            val inf = inflowAcc[key] ?: 0L
            val out = outflowAcc[key] ?: 0L
            CategoryNetBalanceRow(
                categoryId = key,
                name = names[key] ?: "Other",
                colorHex = colors[key] ?: "#64748B",
                inflowMinor = inf,
                outflowMinor = out,
                netMinor = inf - out,
                txCount = counts[key] ?: 0,
            )
        }.sortedByDescending { abs(it.netMinor) }
    }

    fun computeForecastAndTimeline(
        startingBalanceMinor: Long,
        planned: List<PlannedPaymentEntity>,
        accounts: List<AccountEntity>,
        baseCurrency: String,
        horizonDays: Int = 60,
        nowMs: Long = System.currentTimeMillis(),
    ): BalanceForecastReport {
        val horizonMs = nowMs + horizonDays.toLong() * 86_400_000L
        val accNames = accounts.associate { it.id to it.name }
        val todayStart = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        data class RawEvent(
            val id: String,
            val title: String,
            val txType: String,
            val cadence: String,
            val dueMs: Long,
            val amountBaseMinor: Long,
            val isOverdue: Boolean,
            val autoPay: Boolean,
            val accountName: String?,
        )

        val events = mutableListOf<RawEvent>()
        for (p in planned) {
            if (p.deletedAtEpochMs != null || p.amountMinor <= 0L) continue
            val amountBase = abs(FxConverter.convertMinor(p.amountMinor, p.currency, baseCurrency))
            var due = p.nextDueAtEpochMs
            var steps = 0
            // Include overdue occurrence first at today's effective milestone, then step future cycles within horizon
            if (due < todayStart) {
                events.add(
                    RawEvent(
                        id = "${p.id}_overdue",
                        title = p.title,
                        txType = p.txType,
                        cadence = p.cadence,
                        dueMs = due,
                        amountBaseMinor = amountBase,
                        isOverdue = true,
                        autoPay = p.autoPay,
                        accountName = p.accountId?.let { accNames[it] },
                    )
                )
                while (due < todayStart && steps < MAX_BILL_STEPS) {
                    val next = AnalyticsCalculator.advanceDueDate(due, p.cadence, AnalyticsCalculator.anchorDayOf(p))
                    if (next <= due) break
                    due = next
                    steps++
                }
            }
            var horizonSteps = 0
            while (due <= horizonMs && horizonSteps < MAX_BILL_STEPS) {
                events.add(
                    RawEvent(
                        id = "${p.id}_$horizonSteps",
                        title = p.title,
                        txType = p.txType,
                        cadence = p.cadence,
                        dueMs = due,
                        amountBaseMinor = amountBase,
                        isOverdue = false,
                        autoPay = p.autoPay,
                        accountName = p.accountId?.let { accNames[it] },
                    )
                )
                val next = AnalyticsCalculator.advanceDueDate(due, p.cadence, AnalyticsCalculator.anchorDayOf(p))
                if (next <= due) break
                due = next
                horizonSteps++
            }
        }

        val sorted = events.sortedBy { it.dueMs }
        val fmt = SimpleDateFormat("MMM d", Locale.US)
        var running = startingBalanceMinor
        var scheduledIn = 0L
        var scheduledOut = 0L

        val timeline = sorted.map { ev ->
            val signed = if (ev.txType.equals("INCOME", ignoreCase = true)) ev.amountBaseMinor else -ev.amountBaseMinor
            if (signed >= 0L) scheduledIn += signed else scheduledOut += abs(signed)
            running += signed
            PlannedTimelineItem(
                id = ev.id,
                title = ev.title,
                txType = ev.txType,
                cadence = ev.cadence,
                dueAtEpochMs = ev.dueMs,
                dueDateLabel = fmt.format(Date(ev.dueMs)),
                amountBaseMinor = ev.amountBaseMinor,
                runningBalanceMinor = running,
                isOverdue = ev.isOverdue,
                autoPay = ev.autoPay,
                accountName = ev.accountName,
            )
        }

        val curveCount = 8
        val stepMs = (horizonDays.toLong() * 86_400_000L) / (curveCount - 1)
        val curve = (0 until curveCount).map { idx ->
            val targetMs = nowMs + idx * stepMs
            var bal = startingBalanceMinor
            for (ev in sorted) {
                val effectiveMs = maxOf(ev.dueMs, nowMs)
                if (effectiveMs <= targetMs) {
                    bal += if (ev.txType.equals("INCOME", ignoreCase = true)) ev.amountBaseMinor else -ev.amountBaseMinor
                }
            }
            TrendPoint(
                label = if (idx == 0) "Today" else fmt.format(Date(targetMs)),
                epochMs = targetMs,
                valueMinor = bal,
            )
        }

        return BalanceForecastReport(
            horizonDays = horizonDays,
            startingBalanceMinor = startingBalanceMinor,
            projectedEndBalanceMinor = running,
            netProjectedDeltaMinor = running - startingBalanceMinor,
            scheduledInflowMinor = scheduledIn,
            scheduledOutflowMinor = scheduledOut,
            curvePoints = curve,
            timeline = timeline,
        )
    }

    private fun computeCashFlowBuckets(
        periodTxs: List<TransactionEntity>,
        baseCurrency: String,
        range: AnalyticsDateRange,
    ): List<CashFlowBucket> {
        val spanDays = ((range.endEpochMs - range.startEpochMs) / 86_400_000L) + 1L
        val useMonthly = spanDays > 92L
        val end = Calendar.getInstance().apply { timeInMillis = range.endEpochMs }
        val monthFmt = SimpleDateFormat("MMM yy", Locale.US)
        val weekFmt = SimpleDateFormat("MMM d", Locale.US)

        data class BucketSlot(val key: String, val startMs: Long, val endMs: Long, var inflow: Long = 0L, var outflow: Long = 0L)
        val slots = mutableListOf<BucketSlot>()
        val cursor = Calendar.getInstance().apply {
            timeInMillis = range.startEpochMs
            if (useMonthly) set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // A long range switches to quarters, then years, so no month of it is dropped from the chart.
        val monthsSpanned = ((end.get(Calendar.YEAR) - cursor.get(Calendar.YEAR)) * 12 +
            (end.get(Calendar.MONTH) - cursor.get(Calendar.MONTH))) + 1
        val monthStep = when {
            !useMonthly -> 0
            monthsSpanned <= 26 -> 1
            monthsSpanned <= 78 -> 3
            else -> 12
        }
        val yearFmt = SimpleDateFormat("yyyy", Locale.US)
        while (cursor.timeInMillis <= range.endEpochMs) {
            val s = cursor.timeInMillis
            val label = when {
                monthStep == 12 -> yearFmt.format(Date(s))
                useMonthly -> monthFmt.format(Date(s))
                else -> weekFmt.format(Date(s))
            }
            if (useMonthly) cursor.add(Calendar.MONTH, monthStep) else cursor.add(Calendar.DAY_OF_YEAR, 7)
            val e = minOf(cursor.timeInMillis - 1L, range.endEpochMs)
            slots.add(BucketSlot(label, s, e))
        }
        for (tx in periodTxs) {
            val slot = slots.firstOrNull { tx.occurredAtEpochMs in it.startMs..it.endMs } ?: continue
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            when (tx.txType) {
                "INCOME" -> slot.inflow += mag
                "EXPENSE" -> slot.outflow += mag
            }
        }
        return slots.map {
            CashFlowBucket(
                label = it.key,
                inflowMinor = it.inflow,
                outflowMinor = it.outflow,
                netMinor = it.inflow - it.outflow,
            )
        }
    }

    private fun computePeriodComparison(
        activeTxs: List<TransactionEntity>,
        catMap: Map<String, CategoryEntity>,
        baseCurrency: String,
        range: AnalyticsDateRange,
        nowMs: Long,
    ): PeriodComparisonReport {
        val (prevStart, prevEnd, partial) = previousWindow(range, nowMs)

        val currTxs = activeTxs.filter { it.occurredAtEpochMs in range.startEpochMs..range.endEpochMs }
        val prevTxs = activeTxs.filter { it.occurredAtEpochMs in prevStart..prevEnd }

        var curIn = 0L; var curOut = 0L
        var prevIn = 0L; var prevOut = 0L
        val curByCat = HashMap<String, Long>()
        val prevByCat = HashMap<String, Long>()
        val catNames = HashMap<String, String>()

        fun accumulate(txs: List<TransactionEntity>, targetMap: HashMap<String, Long>, onInOut: (Long, Long) -> Unit) {
            var inf = 0L; var out = 0L
            for (tx in txs) {
                val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
                when (tx.txType) {
                    "INCOME" -> inf += mag
                    "EXPENSE" -> {
                        out += mag
                        val ids = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
                        val topIds = ids.map { CategoryHierarchy.resolveTopLevelCategory(it, catMap)?.id ?: "__uncat__" }.distinct()
                        val shares = CategoryHierarchy.allocateAcrossIds(mag, topIds.filter { it != "__uncat__" })
                        for ((cid, share) in shares) {
                            val key = cid ?: "__uncat__"
                            catNames.putIfAbsent(key, cid?.let { catMap[it]?.name } ?: "Uncategorized")
                            targetMap[key] = (targetMap[key] ?: 0L) + share
                        }
                    }
                }
            }
            onInOut(inf, out)
        }

        accumulate(currTxs, curByCat) { i, o -> curIn = i; curOut = o }
        accumulate(prevTxs, prevByCat) { i, o -> prevIn = i; prevOut = o }

        val fmt = SimpleDateFormat("MMM d", Locale.US)
        val prevLabel = "${fmt.format(Date(prevStart))} - ${fmt.format(Date(prevEnd))}"

        val movers = (curByCat.keys + prevByCat.keys).distinct().map { key ->
            val c = curByCat[key] ?: 0L
            val p = prevByCat[key] ?: 0L
            PeriodMoverRow(
                name = catNames[key] ?: "Other",
                currentMinor = c,
                previousMinor = p,
                deltaMinor = c - p,
            )
        }.sortedByDescending { abs(it.deltaMinor) }.take(5)

        val infPct = if (prevIn > 0L) ((curIn - prevIn).toFloat() / prevIn.toFloat()) * 100f else null
        val outPct = if (prevOut > 0L) ((curOut - prevOut).toFloat() / prevOut.toFloat()) * 100f else null

        return PeriodComparisonReport(
            currentLabel = range.label,
            previousLabel = prevLabel,
            currentInflowMinor = curIn,
            previousInflowMinor = prevIn,
            currentOutflowMinor = curOut,
            previousOutflowMinor = prevOut,
            currentNetMinor = curIn - curOut,
            previousNetMinor = prevIn - prevOut,
            inflowDeltaPct = infPct,
            outflowDeltaPct = outPct,
            topExpenseMovers = movers,
            previousIsSameDays = partial,
        )
    }

    private val monthPresets = setOf(
        AnalyticsRangePreset.MONTH_1, AnalyticsRangePreset.MONTHS_3,
        AnalyticsRangePreset.MONTHS_6, AnalyticsRangePreset.YEAR_1,
    )

    /**
     * The period [range] is compared with, as (start, end, sameDays). A calendar-month range that is still
     * running (This month on the 5th) is compared with the same days of the months before it, never with the
     * trailing days that happen to precede it, which would straddle a month boundary and compare a partial
     * month with the end of another. Other ranges are compared with the equally long window before them;
     * days of a custom range that lie in the future are not counted.
     */
    internal fun previousWindow(range: AnalyticsDateRange, nowMs: Long): Triple<Long, Long, Boolean> {
        val dayMs = 86_400_000L
        val elapsedEnd = elapsedEnd(range, nowMs)
        if (range.preset in monthPresets) {
            val startCal = Calendar.getInstance().apply { timeInMillis = range.startEpochMs }
            val endCal = Calendar.getInstance().apply { timeInMillis = range.endEpochMs }
            val months = (endCal.get(Calendar.YEAR) - startCal.get(Calendar.YEAR)) * 12 +
                (endCal.get(Calendar.MONTH) - startCal.get(Calendar.MONTH)) + 1
            val prevStartCal = Calendar.getInstance().apply {
                timeInMillis = range.startEpochMs
                add(Calendar.MONTH, -months)
            }
            val fullPrevEnd = range.startEpochMs - 1L
            val elapsedDays = ((dayStart(elapsedEnd) - dayStart(range.startEpochMs)) / dayMs).toInt() + 1
            val sameDaysEnd = Calendar.getInstance().apply {
                timeInMillis = prevStartCal.timeInMillis
                add(Calendar.DAY_OF_YEAR, elapsedDays - 1)
            }.timeInMillis
            val prevEnd = minOf(fullPrevEnd, dayEnd(sameDaysEnd))
            return Triple(prevStartCal.timeInMillis, prevEnd, prevEnd < fullPrevEnd)
        }
        val durationMs = (elapsedEnd - range.startEpochMs + 1L).coerceAtLeast(dayMs)
        val prevEnd = range.startEpochMs - 1L
        return Triple(prevEnd - durationMs + 1L, prevEnd, false)
    }

    private fun computeSpendingBreakdown(
        periodTxs: List<TransactionEntity>,
        catMap: Map<String, CategoryEntity>,
        baseCurrency: String,
        rollUpToParent: Boolean,
    ): List<BreakdownItem> {
        val amounts = HashMap<String, Long>()
        val counts = HashMap<String, Int>()
        val names = HashMap<String, String>()
        val colors = HashMap<String, String>()
        var grandTotal = 0L

        for (tx in periodTxs) {
            if (tx.txType != "EXPENSE") continue
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            if (mag <= 0L) continue
            grandTotal += mag
            val assignedIds = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
            val mappedIds = if (rollUpToParent) {
                assignedIds.map { CategoryHierarchy.resolveTopLevelCategory(it, catMap)?.id }.filterNotNull().distinct()
            } else {
                assignedIds
            }
            val shares = CategoryHierarchy.allocateAcrossIds(mag, mappedIds)
            for ((cid, share) in shares) {
                val cat = cid?.let { catMap[it] }
                val key = cat?.id ?: "__uncat__"
                val displayName = if (!rollUpToParent && cat != null) {
                    CategoryTree.breadcrumbPath(cat.id, catMap)
                } else {
                    cat?.name ?: "Uncategorized"
                }
                names.putIfAbsent(key, displayName)
                colors.putIfAbsent(key, cat?.colorHex ?: "#64748B")
                amounts[key] = (amounts[key] ?: 0L) + share
                counts[key] = (counts[key] ?: 0) + 1
            }
        }

        if (grandTotal <= 0L) return emptyList()
        return amounts.entries
            .sortedByDescending { it.value }
            .map { (key, amt) ->
                BreakdownItem(
                    id = key,
                    name = names[key] ?: "Uncategorized",
                    colorHex = colors[key] ?: "#64748B",
                    amountMinor = amt,
                    txCount = counts[key] ?: 0,
                    ratio = (amt.toFloat() / grandTotal.toFloat()).coerceIn(0f, 1f),
                )
            }
    }

    private fun computeSpendingByLabels(
        periodTxs: List<TransactionEntity>,
        baseCurrency: String,
    ): List<BreakdownItem> {
        val amounts = HashMap<String, Long>()
        val counts = HashMap<String, Int>()
        val labelPalette = listOf("#059669", "#0284C7", "#D97706", "#8B5CF6", "#EC4899", "#14B8A6")

        for (tx in periodTxs) {
            if (tx.txType != "EXPENSE") continue
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            if (mag <= 0L || tx.labelsCsv.isBlank()) continue
            val labels = tx.labelsCsv.split(',')
                .map { it.trim().trimStart('#').lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .distinct()
            if (labels.isEmpty()) continue
            val shares = CategoryHierarchy.allocateAcrossIds(mag, labels)
            for ((lbl, share) in shares) {
                val key = lbl ?: continue
                amounts[key] = (amounts[key] ?: 0L) + share
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        val totalLabeled = amounts.values.sum()
        if (totalLabeled <= 0L) return emptyList()
        return amounts.entries
            .sortedByDescending { it.value }
            .mapIndexed { idx, (lbl, amt) ->
                BreakdownItem(
                    id = lbl,
                    name = "#$lbl",
                    colorHex = labelPalette[idx % labelPalette.size],
                    amountMinor = amt,
                    txCount = counts[lbl] ?: 0,
                    ratio = (amt.toFloat() / totalLabeled.toFloat()).coerceIn(0f, 1f),
                )
            }
    }

    private fun computeSpendingNature(
        periodTxs: List<TransactionEntity>,
        activeAccounts: List<AccountEntity>,
        catMap: Map<String, CategoryEntity>,
        baseCurrency: String,
    ): SpendingNatureSummary {
        val accMap = activeAccounts.associateBy { it.id }
        var must = 0L
        var needs = 0L
        var wants = 0L
        var savingsDebt = 0L
        var weekday = 0L
        var weekend = 0L
        val cardRepaid = HashMap<String, Long>()
        val cardSpent = HashMap<String, Long>()
        val merchantTotals = HashMap<String, Long>()
        val merchantCounts = HashMap<String, Int>()
        val cal = Calendar.getInstance()

        for (tx in periodTxs) {
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            if (mag <= 0L) continue
            when (tx.txType) {
                "EXPENSE" -> {
                    if (isCard(accMap[tx.accountId])) cardSpent.merge(tx.accountId, mag, Long::plus)
                    cal.timeInMillis = tx.occurredAtEpochMs
                    val dow = cal.get(Calendar.DAY_OF_WEEK)
                    if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) weekend += mag else weekday += mag

                    val assignedIds = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
                    val shares = CategoryHierarchy.allocateAcrossIds(mag, assignedIds)
                    for ((cid, share) in shares) {
                        when (SpendingPriority.of(cid, catMap)) {
                            SpendingPriority.MUST -> must += share
                            SpendingPriority.NEED -> needs += share
                            SpendingPriority.WANT -> wants += share
                        }
                    }

                    val mKey = tx.merchant.trim().ifBlank { "General Expense" }
                    merchantTotals[mKey] = (merchantTotals[mKey] ?: 0L) + mag
                    merchantCounts[mKey] = (merchantCounts[mKey] ?: 0) + 1
                }
                "TRANSFER" -> {
                    val targetAcc = tx.transferAccountId?.let { accMap[it] }
                    val targetNorm = targetAcc?.let { AccountTypeCatalog.normalize(it.accountType) }
                    if (isCard(targetAcc)) {
                        cardRepaid.merge(targetAcc!!.id, mag, Long::plus)
                    } else if (targetNorm in setOf("LOAN", "SAVINGS", "INVESTMENT", "INSURANCE")) {
                        savingsDebt += mag
                    }
                }
            }
        }
        savingsDebt += repaidBeyondSpending(cardRepaid, cardSpent)

        val totalClassified = must + needs + wants + savingsDebt
        val denom = totalClassified.coerceAtLeast(1L).toFloat()
        val expTotal = (weekday + weekend).coerceAtLeast(1L).toFloat()
        val topMerchants = merchantTotals.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { (m, amt) ->
                BreakdownItem(
                    id = m,
                    name = m,
                    colorHex = "#059669",
                    amountMinor = amt,
                    txCount = merchantCounts[m] ?: 0,
                    ratio = (amt.toFloat() / expTotal).coerceIn(0f, 1f),
                )
            }

        return SpendingNatureSummary(
            mustMinor = must,
            mustRatio = if (totalClassified > 0L) must / denom else 0f,
            needsMinor = needs,
            wantsMinor = wants,
            savingsAndDebtMinor = savingsDebt,
            totalClassifiedMinor = totalClassified,
            needsRatio = if (totalClassified > 0L) needs / denom else 0f,
            wantsRatio = if (totalClassified > 0L) wants / denom else 0f,
            savingsRatio = if (totalClassified > 0L) savingsDebt / denom else 0f,
            weekdaySpendMinor = weekday,
            weekendSpendMinor = weekend,
            topMerchants = topMerchants,
        )
    }

    /** How many times a year a bill with [cadence] falls due (every cadence [AnalyticsCalculator.advanceDueDate] knows). */
    internal fun timesPerYear(cadence: String): Long = when (cadence.uppercase(Locale.US)) {
        "DAILY" -> 365L
        "WEEKLY" -> 52L
        "QUARTERLY" -> 4L
        "YEARLY" -> 1L
        else -> 12L
    }

    internal fun monthlyEquivalent(amountMinor: Long, cadence: String): Long =
        ((amountMinor.toDouble() * timesPerYear(cadence)) / 12.0).roundToLong()

    /** Safety stop only: a daily bill needs ~120 steps for the longest horizon and years of overdue days. */
    private const val MAX_BILL_STEPS = 4_000

    private const val DAY_MS = 86_400_000L
    private const val MIN_AVERAGE_DAYS = 30
    private const val USUAL_AVERAGE_DAYS = 90
    private const val DAYS_PER_MONTH = 30.4375

    /** The records monthly figures are averaged over: the latest whole number of months. */
    private class AverageWindow(val transactions: List<TransactionEntity>, val months: Int) {
        val available: Boolean get() = months > 0
        fun monthly(total: Long): Long = if (available) (total.toDouble() / months).roundToLong() else 0L
    }

    /**
     * Whole months ending with the chosen period: as long as that period and at least three months,
     * limited by the history there is. Whole months keep one salary per month in the figures, and a
     * month that has barely started is never mistaken for a full one.
     */
    private fun averageWindow(
        flowTxs: List<TransactionEntity>,
        range: AnalyticsDateRange,
        nowMs: Long,
    ): AverageWindow {
        fun dayStart(ms: Long) = Calendar.getInstance().apply {
            timeInMillis = ms
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = minOf(range.endEpochMs, dayStart(nowMs) + DAY_MS - 1L)
        val first = flowTxs.filter { it.occurredAtEpochMs <= end }.minOfOrNull { it.occurredAtEpochMs }
            ?: return AverageWindow(emptyList(), 0)
        val historyDays = ((end - dayStart(first)) / DAY_MS).toInt() + 1
        if (historyDays < MIN_AVERAGE_DAYS) return AverageWindow(emptyList(), 0)
        val periodDays = ((end - dayStart(range.startEpochMs)) / DAY_MS).toInt() + 1
        val months = (minOf(maxOf(periodDays, USUAL_AVERAGE_DAYS), historyDays) / MIN_AVERAGE_DAYS).coerceAtLeast(1)
        val days = (months * DAYS_PER_MONTH).roundToInt().coerceAtMost(historyDays)
        val start = dayStart(end - (days - 1L) * DAY_MS)
        return AverageWindow(flowTxs.filter { it.occurredAtEpochMs in start..end }, months)
    }

    private fun isCard(account: AccountEntity?): Boolean =
        account != null && AccountTypeCatalog.normalize(account.accountType) in setOf("CREDIT_CARD", "CARD")

    /** Paying off what was just bought on a card is not new money out; only the excess pays down debt. */
    private fun repaidBeyondSpending(repaid: Map<String, Long>, spent: Map<String, Long>): Long =
        repaid.entries.sumOf { (id, amount) -> (amount - (spent[id] ?: 0L)).coerceAtLeast(0L) }

    private val debtWords = Regex("""(?i)\b(emis?|loans?|credit card)\b""")

    /** Loan and instalment categories. Premiums, bank charges and investments filed beside them are not debt. */
    private fun isDebtCategory(categoryId: String?, categories: Map<String, CategoryEntity>): Boolean {
        val chain = CategoryTree.ancestorsOf(categoryId, categories).map { it.id }
        return SeedData.CAT_EMI_DEBT in chain && chain.none {
            it == SeedData.SUB_INSURANCE || it == SeedData.SUB_BANKING_FEES || it == SeedData.SUB_SAVINGS_INVEST
        }
    }

    private fun computeCreditAndDebt(
        activeAccounts: List<AccountEntity>,
        activePlanned: List<PlannedPaymentEntity>,
        averages: AverageWindow,
        catMap: Map<String, CategoryEntity>,
        baseCurrency: String,
    ): CreditAndDebtReport {
        val accMap = activeAccounts.associateBy { it.id }
        val cardRows = mutableListOf<CardUtilizationRow>()
        val recurringRows = mutableListOf<RecurringDebtRow>()
        var totalUsed = 0L
        var totalLimit = 0L
        var totalLoans = 0L

        for (acc in activeAccounts) {
            val normType = AccountTypeCatalog.normalize(acc.accountType)
            val balBase = FxConverter.convertMinor(acc.balanceMinor, acc.currency, baseCurrency)
            val usedBase = if (balBase < 0L) abs(balBase) else 0L
            if (normType == "CREDIT_CARD" || (normType == "CARD" && (acc.creditLimitMinor > 0L || balBase < 0L))) {
                val limitBase = FxConverter.convertMinor(acc.creditLimitMinor.coerceAtLeast(0L), acc.currency, baseCurrency)
                val availBase = if (limitBase > 0L) (limitBase - usedBase).coerceAtLeast(0L) else 0L
                val utilPct = if (limitBase > 0L) (usedBase.toDouble() / limitBase.toDouble() * 100.0).toFloat() else null
                cardRows.add(
                    CardUtilizationRow(
                        accountId = acc.id,
                        name = acc.name,
                        lastFour = acc.lastFour,
                        usedBaseMinor = usedBase,
                        limitBaseMinor = limitBase,
                        availableBaseMinor = availBase,
                        utilizationPercent = utilPct,
                    )
                )
                totalUsed += usedBase
                if (limitBase > 0L) totalLimit += limitBase
                if (usedBase > 0L) {
                    recurringRows.add(
                        RecurringDebtRow(
                            id = acc.id,
                            title = acc.name,
                            subtitle = if (acc.lastFour.isNotBlank()) "Credit Card ••${acc.lastFour}" else "Credit Card",
                            balanceOrAmountMinor = usedBase,
                            // What is owed is not a monthly cost; no payment schedule is known for a card.
                            monthlyEquivalentMinor = 0L,
                            isAccountDebt = true,
                        )
                    )
                }
            } else if (normType == "OVERDRAFT") {
                val limitBase = FxConverter.convertMinor(acc.creditLimitMinor.coerceAtLeast(0L), acc.currency, baseCurrency)
                cardRows.add(
                    CardUtilizationRow(
                        accountId = acc.id,
                        name = acc.name,
                        lastFour = "",
                        usedBaseMinor = usedBase,
                        limitBaseMinor = limitBase,
                        availableBaseMinor = (limitBase - usedBase).coerceAtLeast(0L),
                        utilizationPercent = if (limitBase > 0L) {
                            (usedBase.toDouble() / limitBase.toDouble() * 100.0).toFloat()
                        } else {
                            null
                        },
                    )
                )
                totalUsed += usedBase
                if (limitBase > 0L) totalLimit += limitBase
                if (usedBase > 0L) {
                    recurringRows.add(
                        RecurringDebtRow(
                            id = acc.id,
                            title = acc.name,
                            subtitle = "Overdraft",
                            balanceOrAmountMinor = usedBase,
                            monthlyEquivalentMinor = 0L,
                            isAccountDebt = true,
                        )
                    )
                }
            } else if (normType == "LOAN") {
                totalLoans += usedBase
                if (usedBase > 0L) {
                    recurringRows.add(
                        RecurringDebtRow(
                            id = acc.id,
                            title = acc.name,
                            subtitle = acc.institution.ifBlank { "Loan Account" },
                            balanceOrAmountMinor = usedBase,
                            monthlyEquivalentMinor = 0L,
                            isAccountDebt = true,
                        )
                    )
                }
            }
        }

        var scheduledMonthlyDebt = 0L
        for (p in activePlanned) {
            if (!p.txType.equals("EXPENSE", ignoreCase = true) || p.amountMinor <= 0L) continue
            val isDebtBill = isDebtCategory(p.categoryId, catMap) || debtWords.containsMatchIn(p.title)
            if (isDebtBill) {
                val baseAmt = abs(FxConverter.convertMinor(p.amountMinor, p.currency, baseCurrency))
                val monthlyEq = monthlyEquivalent(baseAmt, p.cadence)
                scheduledMonthlyDebt += monthlyEq
                recurringRows.add(
                    RecurringDebtRow(
                        id = p.id,
                        title = p.title,
                        subtitle = "${p.cadence.lowercase().replaceFirstChar { it.uppercase() }} scheduled",
                        balanceOrAmountMinor = baseAmt,
                        monthlyEquivalentMinor = monthlyEq,
                        isAccountDebt = false,
                    )
                )
            }
        }

        var periodIncome = 0L
        var periodDebtRepaid = 0L
        val cardRepaid = HashMap<String, Long>()
        val cardSpent = HashMap<String, Long>()
        for (tx in averages.transactions) {
            val mag = abs(FxConverter.convertMinor(tx.amountMinor, tx.currency, baseCurrency))
            if (tx.txType == "INCOME") {
                periodIncome += mag
            } else if (tx.txType == "TRANSFER") {
                val target = tx.transferAccountId?.let { accMap[it] }
                if (isCard(target)) {
                    cardRepaid.merge(target!!.id, mag, Long::plus)
                } else if (target != null && AccountTypeCatalog.normalize(target.accountType) == "LOAN") {
                    periodDebtRepaid += mag
                }
            } else if (tx.txType == "EXPENSE") {
                if (isCard(accMap[tx.accountId])) cardSpent.merge(tx.accountId, mag, Long::plus)
                if (isDebtCategory(tx.categoryId, catMap)) periodDebtRepaid += mag
            }
        }
        periodDebtRepaid += repaidBeyondSpending(cardRepaid, cardSpent)
        val avgMonthlyIncome = averages.monthly(periodIncome)
        val avgMonthlyRepaid = averages.monthly(periodDebtRepaid)
        val effectiveMonthlyDebtService = maxOf(scheduledMonthlyDebt, avgMonthlyRepaid)
        val dtiPct = if (avgMonthlyIncome > 0L) {
            ((effectiveMonthlyDebtService.toDouble() / avgMonthlyIncome.toDouble()) * 100.0).toFloat()
        } else {
            null
        }
        val overallUtilPct = if (totalLimit > 0L) {
            ((totalUsed.toDouble() / totalLimit.toDouble()) * 100.0).toFloat()
        } else {
            null
        }

        return CreditAndDebtReport(
            cards = cardRows.sortedByDescending { it.utilizationPercent ?: -1f },
            totalCreditUsedMinor = totalUsed,
            totalCreditLimitMinor = totalLimit,
            overallUtilizationPct = overallUtilPct,
            totalLoansOwedMinor = totalLoans,
            totalDebtMinor = totalUsed + totalLoans,
            averagesAvailable = averages.available,
            avgMonthlyIncomeMinor = avgMonthlyIncome,
            monthlyDebtServiceMinor = effectiveMonthlyDebtService,
            debtToIncomePct = dtiPct,
            recurringDebtItems = recurringRows,
        )
    }

    private fun computeFinancialHealth(
        activeAccounts: List<AccountEntity>,
        holdings: List<HoldingEntity>,
        periodTxs: List<TransactionEntity>,
        activePlanned: List<PlannedPaymentEntity>,
        catMap: Map<String, CategoryEntity>,
        baseCurrency: String,
        spanDays: Long,
        periodOutflowMinor: Long,
        accountSummary: AnalyticsCalculator.AccountSummaryMetrics,
        averages: AverageWindow,
    ): FinancialHealthExtras {
        val portfolio = AnalyticsCalculator.computePortfolio(holdings, baseCurrency)
        fun positiveTotal(accounts: List<AccountEntity>) =
            accounts.sumOf { FxConverter.convertMinor(it.balanceMinor, it.currency, baseCurrency).coerceAtLeast(0L) }
        val (longTerm, spendable) = activeAccounts
            .filter { !AccountTypeCatalog.isLiability(it.accountType) }
            .partition { AccountTypeCatalog.isLongTermAsset(it.accountType) }
        val liquidAssets = positiveTotal(spendable)
        val longTermAssets = positiveTotal(longTerm)
        val totalGrossAssets = accountSummary.assetsMinor + portfolio.totalValueMinor
        val netWorthWithInvestments = totalGrossAssets - accountSummary.liabilitiesMinor

        val avgMonthlySpend = averages.monthly(
            averages.transactions.filter { it.txType == "EXPENSE" }
                .sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, baseCurrency)) }
        )
        val runway = if (avgMonthlySpend > 0L) (liquidAssets.toDouble() / avgMonthlySpend.toDouble()).toFloat() else null
        val avgDailySpend = periodOutflowMinor / spanDays.coerceAtLeast(1L)

        var annualSubs = 0L
        for (p in activePlanned) {
            if (!p.txType.equals("EXPENSE", ignoreCase = true) || p.amountMinor <= 0L) continue
            val topCatId = CategoryHierarchy.resolveTopLevelCategory(p.categoryId, catMap)?.id
            if (topCatId == SeedData.CAT_SUBS) {
                val baseAmt = abs(FxConverter.convertMinor(p.amountMinor, p.currency, baseCurrency))
                annualSubs += baseAmt * timesPerYear(p.cadence)
            }
        }
        if (annualSubs == 0L) {
            val subPeriod = averages.transactions
                .filter { it.txType == "EXPENSE" && CategoryHierarchy.resolveTopLevelCategory(it.categoryId, catMap)?.id == SeedData.CAT_SUBS }
                .sumOf { abs(FxConverter.convertMinor(it.amountMinor, it.currency, baseCurrency)) }
            annualSubs = averages.monthly(subPeriod) * 12L
        }

        return FinancialHealthExtras(
            liquidAssetsMinor = liquidAssets,
            investmentValueMinor = portfolio.totalValueMinor + longTermAssets,
            investmentCostMinor = portfolio.totalCostMinor,
            totalGrossAssetsMinor = totalGrossAssets,
            totalLiabilitiesMinor = accountSummary.liabilitiesMinor,
            netWorthMinor = accountSummary.netWorthMinor,
            netWorthWithInvestmentsMinor = netWorthWithInvestments,
            averagesAvailable = averages.available,
            avgMonthlySpendMinor = avgMonthlySpend,
            emergencyRunwayMonths = runway,
            annualizedSubscriptionsMinor = annualSubs,
            avgDailySpendMinor = avgDailySpend,
        )
    }
}

object ReportExporter {
    private fun csvCell(v: String): String = CsvSafety.cell(v)

    private fun fmtDecimal(minor: Long, currency: String): String =
        java.math.BigDecimal.valueOf(minor, MoneyFormatter.decimalPlaces(currency)).toPlainString()

    /** Excel reads a UTF-8 file as ANSI unless it starts with a byte order mark, which mangles non-ASCII text. */
    fun withByteOrderMark(csv: String): String = if (csv.startsWith("\uFEFF")) csv else "\uFEFF" + csv

    /**
     * The records the income and expense statement lists: exactly the ones its totals are made of, so the
     * Amount column adds up to the header. Lending, repayments, goal money, payments awaiting review,
     * records dated after today and transfers are not income or spending.
     */
    fun statementRows(
        transactions: List<TransactionEntity>,
        range: AnalyticsDateRange,
        nowMs: Long = System.currentTimeMillis(),
    ): List<TransactionEntity> = transactions.filter {
        CashFlow.counts(it, nowMs) && (it.txType == "INCOME" || it.txType == "EXPENSE") &&
            it.occurredAtEpochMs in range.startEpochMs..range.endEpochMs
    }

    fun buildCashFlowReportCsv(bundle: AnalyticsBundle, currency: String): String {
        val sb = StringBuilder()
        sb.append("Report,LedgerFlow Cash Flow Statement\n")
        sb.append("Period,${csvCell(bundle.range.label)}\n")
        sb.append("Currency,$currency\n")
        sb.append("Total Inflow,${fmtDecimal(bundle.periodInflowMinor, currency)}\n")
        sb.append("Total Outflow,${fmtDecimal(bundle.periodOutflowMinor, currency)}\n")
        sb.append("Net Cash Flow,${fmtDecimal(bundle.periodNetMinor, currency)}\n")
        sb.append("Savings Rate %,${bundle.periodSavingsRatePct}%\n\n")
        sb.append("Bucket,Inflow ($currency),Outflow ($currency),Net Cash Flow ($currency)\n")
        for (b in bundle.cashFlowBuckets) {
            sb.append(csvCell(b.label)).append(',')
                .append(fmtDecimal(b.inflowMinor, currency)).append(',')
                .append(fmtDecimal(b.outflowMinor, currency)).append(',')
                .append(fmtDecimal(b.netMinor, currency)).append('\n')
        }
        return sb.toString()
    }

    fun buildIncomeExpenseReportCsv(
        bundle: AnalyticsBundle,
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        accounts: List<AccountEntity>,
        currency: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val catMap = categories.associateBy { it.id }
        val accMap = accounts.associateBy { it.id }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder()
        sb.append("Report,LedgerFlow Income & Expense Statement\n")
        sb.append("Period,${csvCell(bundle.range.label)}\n")
        sb.append("Currency,$currency\n")
        sb.append("Income Total,${fmtDecimal(bundle.periodInflowMinor, currency)}\n")
        sb.append("Expense Total,${fmtDecimal(bundle.periodOutflowMinor, currency)}\n")
        sb.append("Net Surplus,${fmtDecimal(bundle.periodNetMinor, currency)}\n\n")
        sb.append("Date,Type,Merchant,Category,Account,Amount ($currency),Original Currency,Labels,Note\n")
        val filtered = statementRows(transactions, bundle.range, nowMs)
            .sortedByDescending { it.occurredAtEpochMs }
        for (tx in filtered) {
            val baseAmt = FxConverter.convertMinor(tx.amountMinor, tx.currency, currency)
            val catNames = with(CategoryHierarchy) { tx.allAssignedCategoryIds() }
                .mapNotNull { catMap[it]?.name }
                .joinToString(" | ")
                .ifBlank { "Uncategorized" }
            val accName = accMap[tx.accountId]?.name ?: tx.accountId
            sb.append(csvCell(fmt.format(Date(tx.occurredAtEpochMs)))).append(',')
                .append(csvCell(tx.txType)).append(',')
                .append(csvCell(tx.merchant)).append(',')
                .append(csvCell(catNames)).append(',')
                .append(csvCell(accName)).append(',')
                .append(fmtDecimal(baseAmt, currency)).append(',')
                .append(csvCell(tx.currency)).append(',')
                .append(csvCell(tx.labelsCsv)).append(',')
                .append(csvCell(tx.note)).append('\n')
        }
        return sb.toString()
    }

    fun buildFinancialAssetsReportCsv(
        bundle: AnalyticsBundle,
        holdings: List<HoldingEntity>,
        currency: String,
        asOfEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val sb = StringBuilder()
        sb.append("Report,LedgerFlow Financial Assets & Net Worth Statement\n")
        sb.append("As of,").append(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(asOfEpochMs))).append('\n')
        sb.append("Period,").append(csvCell(bundle.range.label)).append('\n')
        sb.append("Currency,$currency\n")
        sb.append("Liquid Cash & Bank Assets,${fmtDecimal(bundle.financialHealth.liquidAssetsMinor, currency)}\n")
        sb.append("Investments & Insurance (holdings and long-term accounts),${fmtDecimal(bundle.financialHealth.investmentValueMinor, currency)}\n")
        sb.append("Total Gross Assets,${fmtDecimal(bundle.financialHealth.totalGrossAssetsMinor, currency)}\n")
        sb.append("Total Liabilities (Cards & Loans),${fmtDecimal(bundle.financialHealth.totalLiabilitiesMinor, currency)}\n")
        sb.append("Net Worth (all accounts),${fmtDecimal(bundle.financialHealth.netWorthMinor, currency)}\n")
        sb.append("Net Worth with investments,${fmtDecimal(bundle.financialHealth.netWorthWithInvestmentsMinor, currency)}\n\n")
        sb.append("Section,Item Name,Type / Class,Currency,Native Balance,Value ($currency),Price Updated\n")
        for (acc in bundle.accountBalances) {
            sb.append("Account,").append(csvCell(acc.name)).append(',')
                .append(csvCell(acc.typeLabel)).append(',')
                .append(csvCell(acc.currency)).append(',')
                .append(fmtDecimal(acc.nativeBalanceMinor, acc.currency)).append(',')
                .append(fmtDecimal(acc.baseBalanceMinor, currency)).append(",\n")
        }
        for (h in holdings.filter { it.deletedAtEpochMs == null && it.quantity > 0.0 }) {
            val valNative = AnalyticsCalculator.safeMultiplyMinor(h.quantity, h.currentPriceMinor)
            val valBase = FxConverter.convertMinor(valNative, h.currency, currency)
            sb.append("Holding,").append(csvCell("${h.symbol} (${h.name})")).append(',')
                .append(csvCell(h.assetClass)).append(',')
                .append(csvCell(h.currency)).append(',')
                .append(fmtDecimal(valNative, h.currency)).append(',')
                .append(fmtDecimal(valBase, currency)).append(',')
                .append(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(h.updatedAtEpochMs))).append('\n')
        }
        return sb.toString()
    }
}
