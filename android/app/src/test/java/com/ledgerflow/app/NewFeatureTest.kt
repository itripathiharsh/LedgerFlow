package com.ledgerflow.app

import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.domain.AccountTypeCatalog
import com.ledgerflow.app.domain.AnalyticsEngine
import com.ledgerflow.app.domain.AnalyticsRangePreset
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.SpendingPriority
import com.ledgerflow.app.domain.StatsScope
import com.ledgerflow.app.domain.WidgetMetricsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NewFeatureTest {
    private val now = System.currentTimeMillis()

    @Before
    fun baselineRates() = FxConverter.resetToBaselineForTests()

    private fun account(id: String, type: String, balance: Long, limit: Long = 0L, excluded: Boolean = false) =
        AccountEntity(
            id = id, name = id, accountType = type, currency = "INR", balanceMinor = balance,
            creditLimitMinor = limit, createdAtEpochMs = 1L, updatedAtEpochMs = 1L, excludeFromStats = excluded,
        )

    private fun tx(id: String, type: String, amount: Long, from: String, to: String? = null, category: String? = null) =
        TransactionEntity(
            id = id, accountId = from, transferAccountId = to, categoryId = category, txType = type,
            amountMinor = if (type == "EXPENSE") -amount else amount, currency = "INR", merchant = id,
            occurredAtEpochMs = now - 1_000L, createdAtEpochMs = now, updatedAtEpochMs = now,
        )

    private fun category(id: String, parent: String? = null, priority: String = "") =
        CategoryEntity(
            id = id, name = id, parentCategoryId = parent, createdAtEpochMs = 1L, updatedAtEpochMs = 1L,
            spendingPriority = priority,
        )

    private fun report(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity> = emptyList(),
    ) = AnalyticsEngine.computeFullAnalytics(
        accounts = StatsScope.accounts(accounts),
        categories = categories,
        transactions = StatsScope.transactions(transactions, accounts),
        planned = emptyList(),
        holdings = emptyList(),
        baseCurrency = "INR",
        range = AnalyticsEngine.buildDateRange(AnalyticsRangePreset.WEEKS_4, now),
        nowMs = now,
    )

    @Test
    fun newAccountTypesAreOfferedAndKeepTheirMeaning() {
        listOf("OVERDRAFT", "INVESTMENT", "INSURANCE").forEach {
            assertTrue(it, it in AccountTypeCatalog.creatableTypes)
            assertEquals(it, AccountTypeCatalog.normalize(it))
        }
        // An overdraft can start below zero; savings products cannot.
        assertEquals(-500L, AccountTypeCatalog.normalizeOpeningBalanceMinor("OVERDRAFT", -500L))
        assertEquals(500L, AccountTypeCatalog.normalizeOpeningBalanceMinor("INSURANCE", -500L))
        assertTrue(AccountTypeCatalog.hasCreditLimit("OVERDRAFT"))
        // The core cloud schema only knows coarse types.
        assertEquals("INVESTMENT", AccountTypeCatalog.toSupabaseSafeType("INSURANCE"))
        assertEquals("CHECKING", AccountTypeCatalog.toSupabaseSafeType("OVERDRAFT"))
    }

    @Test
    fun longTermMoneyIsWorthButNotSpendableAndOverdraftsCountAsCredit() {
        val accounts = listOf(
            account("bank", "CHECKING", 10_000L),
            account("policy", "INSURANCE", 50_000L),
            account("od", "OVERDRAFT", -2_000L, limit = 8_000L),
        )
        assertEquals(10_000L, WidgetMetricsCalculator.computeLiquidBalanceMinor(accounts, "INR"))
        val bundle = report(accounts, emptyList())
        assertEquals(10_000L, bundle.financialHealth.liquidAssetsMinor)
        assertEquals(58_000L, bundle.financialHealth.netWorthMinor)
        assertEquals(25f, bundle.creditAndDebt.cards.single().utilizationPercent!!, 0.01f)
    }

    @Test
    fun onlyCreditAccountsReadAsOwed() {
        listOf("CREDIT_CARD", "LOAN", "OVERDRAFT").forEach {
            assertTrue(it, AccountTypeCatalog.showsAsOwed(it, -100L))
            assertEquals(it, false, AccountTypeCatalog.showsAsOwed(it, 0L))
        }
        listOf("CASH", "CHECKING", "SAVINGS", "DEBIT_CARD").forEach {
            assertEquals(it, false, AccountTypeCatalog.showsAsOwed(it, -100L))
        }
    }

    @Test
    fun excludedAccountsLeaveStatisticsButTransfersStillMoveTheBalance() {
        val accounts = listOf(
            account("bank", "CHECKING", 7_000L),
            account("hidden", "SAVINGS", 90_000L, excluded = true),
        )
        val records = listOf(
            tx("mine", "EXPENSE", 1_000L, "bank"),
            tx("theirs", "EXPENSE", 5_000L, "hidden"),
            tx("move", "TRANSFER", 2_000L, "bank", "hidden"),
        )
        val bundle = report(accounts, records)
        assertEquals(1_000L, bundle.periodOutflowMinor)
        assertEquals(0L, bundle.periodInflowMinor)
        assertEquals(listOf("bank"), bundle.accountBalances.map { it.id })
        // The balance before both movements: 7,000 now, plus the 1,000 spent and the 2,000 moved out.
        assertEquals(10_000L, bundle.balanceTrend.startBalanceMinor)
        assertEquals(7_000L, bundle.balanceTrend.endBalanceMinor)
        // Nothing is removed from the records themselves.
        assertEquals(3, records.size)
        assertEquals(records, StatsScope.transactions(records, listOf(accounts.first())))
    }

    @Test
    fun theUsersPriorityWinsAndSubcategoriesFollowTheirParent() {
        val categories = listOf(
            category("home", priority = "MUST"),
            category("rent", parent = "home"),
            category("decor", parent = "home", priority = "WANT"),
            category("treats"),
        )
        val byId = categories.associateBy { it.id }
        assertEquals(SpendingPriority.MUST, SpendingPriority.of("rent", byId))
        assertEquals(SpendingPriority.WANT, SpendingPriority.of("decor", byId))
        assertEquals(SpendingPriority.WANT, SpendingPriority.of("treats", byId))

        val nature = report(
            listOf(account("bank", "CHECKING", 0L)),
            listOf(
                tx("a", "EXPENSE", 6_000L, "bank", category = "rent"),
                tx("b", "EXPENSE", 1_000L, "bank", category = "decor"),
            ),
            categories,
        ).spendingNature
        assertEquals(6_000L, nature.mustMinor)
        assertEquals(1_000L, nature.wantsMinor)
        assertEquals(0L, nature.needsMinor)
    }
}
