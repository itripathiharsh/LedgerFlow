package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.CategoryEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.TransactionEntry
import com.ledgerflow.app.data.local.buildEnteredTransaction
import com.ledgerflow.app.data.local.defaultEntryCategoryId
import com.ledgerflow.app.domain.AmountText
import com.ledgerflow.app.domain.CategoryHierarchy
import com.ledgerflow.app.domain.CategorySuggester
import com.ledgerflow.app.domain.CategoryTree
import com.ledgerflow.app.domain.MagicRuleEngine
import com.ledgerflow.app.domain.RecordSearch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Regression tests for audit report 02 (records and categories). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordsCategoriesFixTest {
    private lateinit var context: Context
    private lateinit var db: LedgerDatabase
    private val t0 = 1_700_000_000_000L

    private companion object {
        const val BANK = "bank"
        const val DINING = "cat-dining"
        const val GROCERIES = "cat-groceries"
        const val SALARY = "cat-salary"
        const val BONUS = "cat-bonus"
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun account(id: String, currency: String = "INR") = AccountEntity(
        id = id, name = id, currency = currency, balanceMinor = 100_000L, openingBalanceMinor = 100_000L,
        createdAtEpochMs = t0, updatedAtEpochMs = t0, pendingSync = false,
    )

    private fun category(id: String, kind: String = "EXPENSE", name: String = id, parent: String? = null) =
        CategoryEntity(id, name, kind, "category", "#000000", parent, t0, t0)

    private fun rule(id: String, pattern: String, category: String?, label: String = "", createdAt: Long = t0) =
        MagicRuleEntity(id, pattern, category, label, createdAtEpochMs = createdAt, updatedAtEpochMs = createdAt)

    private fun entry(type: String, merchant: String = "", note: String = "", extra: TransactionEntry.() -> TransactionEntry = { this }) =
        TransactionEntry(
            txType = type, amountExpr = "100", currency = "INR", accountId = BANK,
            transferAccountId = if (type == "TRANSFER") "bank2" else null, merchant = merchant, note = note,
        ).extra()

    private suspend fun seed() {
        db.accountDao().upsert(account(BANK))
        db.accountDao().upsert(account("bank2"))
        db.categoryDao().upsertAll(
            listOf(
                category(SeedData.CAT_GENERAL, name = "General"),
                category(DINING), category(GROCERIES),
                category(SALARY, "INCOME"),
            ),
        )
    }

    // ---- R-02: income never lands in an expense category -------------------------------------------------

    @Test
    fun r02_incomeWithNoPickGoesToAnIncomeCategoryNeverGeneral() = runTest {
        seed()
        val tx = db.buildEnteredTransaction(entry("INCOME", "Employer"), "INR")!!
        assertEquals(SALARY, tx.categoryId)
        // Even a screen that still sends the expense "General" as the fallback is corrected.
        val withBadFallback = db.buildEnteredTransaction(entry("INCOME") { copy(fallbackCategoryId = SeedData.CAT_GENERAL) }, "INR")!!
        assertEquals(SALARY, withBadFallback.categoryId)
        // And a wrong-kind manual pick is ignored the same way.
        val withBadPick = db.buildEnteredTransaction(entry("INCOME") { copy(manualCategoryId = DINING) }, "INR")!!
        assertEquals(SALARY, withBadPick.categoryId)
        // Expenses still fall back to General.
        assertEquals(SeedData.CAT_GENERAL, db.buildEnteredTransaction(entry("EXPENSE"), "INR")!!.categoryId)
    }

    @Test
    fun r02_defaultCategoryIsKindMatchingOrNull() {
        val cats = listOf(category(SeedData.CAT_GENERAL, name = "General"), category(DINING))
        assertEquals(SeedData.CAT_GENERAL, defaultEntryCategoryId(cats, "EXPENSE"))
        // No income category at all: unfiled rather than filed under spending.
        assertNull(defaultEntryCategoryId(cats, "INCOME"))
        assertNull(defaultEntryCategoryId(cats + category(SALARY, "INCOME").copy(deletedAtEpochMs = 1L), "INCOME"))
        assertNull(defaultEntryCategoryId(cats, "TRANSFER"))
        assertEquals(SALARY, defaultEntryCategoryId(cats + category(SALARY, "INCOME"), "INCOME"))
    }

    // ---- R-03 / R-04 at the save path ---------------------------------------------------------------------

    @Test
    fun r04_aRuleForTheWrongKindOrADeletedCategoryNeverFilesTheEntry() = runTest {
        seed()
        db.magicRuleDao().upsert(rule("r1", "salary", GROCERIES))
        val income = db.buildEnteredTransaction(entry("INCOME", "March salary"), "INR")!!
        assertEquals(SALARY, income.categoryId)
        assertFalse(income.autoRuleApplied)
        db.magicRuleDao().upsert(rule("r2", "swiggy", DINING))
        db.categoryDao().upsertAll(listOf(category(DINING).copy(deletedAtEpochMs = 5L)))
        val expense = db.buildEnteredTransaction(entry("EXPENSE", "Swiggy"), "INR")!!
        assertEquals(SeedData.CAT_GENERAL, expense.categoryId)
        assertFalse(expense.autoRuleApplied)
    }

    // ---- R-05 / R-18 rule engine ----------------------------------------------------------------------------

    @Test
    fun r05_rulesMatchWholeWordsAndIgnoreAccentsAndCase() {
        val rules = listOf(rule("r", "car|ola", DINING))
        assertTrue(MagicRuleEngine.apply("Carrefour", "", rules).matched.not())
        assertTrue(MagicRuleEngine.apply("Coca Cola", "", rules).matched.not())
        assertTrue(MagicRuleEngine.apply("Car Wash", "", rules).matched)
        assertTrue(MagicRuleEngine.apply("paid to OLA cabs", "", rules).matched)
        assertTrue(MagicRuleEngine.apply("Café Mocha", "", listOf(rule("c", "cafe", DINING))).matched)
        assertTrue(MagicRuleEngine.apply("Big Bazaar Express", "", listOf(rule("c", "big bazaar", DINING))).matched)
        // The comma separator the field used to accept silently still works.
        assertTrue(MagicRuleEngine.apply("Uber trip", "", listOf(rule("c", "lyft, uber", DINING))).matched)
    }

    @Test
    fun r05_aLabelOnlyRuleDoesNotShadowALaterRuleThatFilesTheEntry() {
        val rules = listOf(
            rule("tag", "amazon", null, "online", createdAt = 1L),
            rule("cat", "amazon", GROCERIES, "", createdAt = 2L),
        )
        val match = MagicRuleEngine.apply("Amazon Pay", "", rules)
        assertEquals(GROCERIES, match.categoryId)
        assertEquals("online", match.label)
    }

    @Test
    fun r05_patternValidationRejectsTooShortOrEmptyKeywords() {
        assertNotNull(MagicRuleEngine.patternProblem(""))
        assertNotNull(MagicRuleEngine.patternProblem("  | , "))
        assertNotNull(MagicRuleEngine.patternProblem("e"))
        assertNotNull(MagicRuleEngine.patternProblem("swiggy|a"))
        assertNotNull(MagicRuleEngine.patternProblem("|+|"))
        assertNull(MagicRuleEngine.patternProblem("swiggy|zomato"))
        assertNull(MagicRuleEngine.patternProblem("ओला"))
    }

    @Test
    fun r18_ruleOrderIsOldestFirstWhateverOrderTheListArrivesIn() {
        val newer = rule("new", "uber", GROCERIES, createdAt = 9L)
        val older = rule("old", "uber", DINING, createdAt = 1L)
        assertEquals(DINING, MagicRuleEngine.apply("Uber", "", listOf(newer, older)).categoryId)
        assertEquals(DINING, MagicRuleEngine.apply("Uber", "", listOf(older, newer)).categoryId)
    }

    // ---- R-13 / R-14 / R-20 ----------------------------------------------------------------------------------

    @Test
    fun r13_aTransferNeverGetsACategoryOrRuleLabel() = runTest {
        seed()
        db.magicRuleDao().upsert(rule("r", "rent", DINING, "home"))
        val tx = db.buildEnteredTransaction(entry("TRANSFER", "rent share", "rent") { copy(manualCategoryId = DINING) }, "INR")!!
        assertNull(tx.categoryId)
        assertEquals("", tx.categoryIdsCsv)
        assertEquals("", tx.labelsCsv)
        assertFalse(tx.autoRuleApplied)
    }

    @Test
    fun r14_autoRuleMarkOnlyWhenARuleChoseTheCategory() = runTest {
        seed()
        db.magicRuleDao().upsert(rule("tag", "uber", null, "ride"))
        // Label-only match: the category comes from the fallback, so no "Auto-Rule" pill.
        val labelOnly = db.buildEnteredTransaction(entry("EXPENSE", "Uber"), "INR")!!
        assertFalse(labelOnly.autoRuleApplied)
        assertEquals("ride", labelOnly.labelsCsv)
        db.magicRuleDao().upsert(rule("cat", "zomato", DINING))
        val filed = db.buildEnteredTransaction(entry("EXPENSE", "Zomato"), "INR")!!
        assertTrue(filed.autoRuleApplied)
        assertEquals(DINING, filed.categoryId)
    }

    @Test
    fun r14_recategorisingByHandClearsTheAutoRuleMark() = runTest {
        seed()
        db.magicRuleDao().upsert(rule("cat", "zomato", DINING))
        val filed = db.buildEnteredTransaction(entry("EXPENSE", "Zomato"), "INR")!!
        db.recordTransactionAtomic(filed)
        // Same category: the mark stays.
        assertTrue(save(filed.id, DINING))
        assertTrue(db.transactionDao().getById(filed.id)!!.autoRuleApplied)
        // Another category: it goes.
        assertTrue(save(filed.id, GROCERIES))
        assertFalse(db.transactionDao().getById(filed.id)!!.autoRuleApplied)
    }

    private suspend fun save(id: String, categoryId: String?, markConfirmed: Boolean = true) =
        db.confirmOrUpdateTransactionAtomic(
            txId = id, txType = "EXPENSE", magnitudeMinor = 10_000L, currency = "INR", accountId = BANK,
            transferAccountId = null, categoryId = categoryId, categoryIdsCsv = categoryId.orEmpty(),
            spendingPurpose = "", merchant = "Zomato", note = "", labelsCsv = "", markConfirmed = markConfirmed,
            baseCurrency = "INR",
        )

    @Test
    fun r20_aBlankMerchantIsNotLearnedOrMatchedAsAPayee() = runTest {
        seed()
        db.magicRuleDao().upsert(rule("r", "expense", DINING))
        val tx = db.buildEnteredTransaction(entry("EXPENSE"), "INR")!!
        // The stored placeholder is never fed to rules (it would match "expense").
        assertFalse(tx.autoRuleApplied)
        assertEquals(SeedData.CAT_GENERAL, tx.categoryId)
        // ... nor learned by the suggester.
        val history = (1..5).map {
            tx.copy(id = "h$it", categoryId = DINING, reviewStatus = TransactionEntity.STATUS_CONFIRMED)
        }
        val suggester = CategorySuggester(history, listOf(category(DINING)), emptyList(), nowMs = t0)
        assertNull(suggester.suggest(tx.merchant, "EXPENSE"))
    }

    // ---- R-06: editing a record whose category is gone ----------------------------------------------------------

    @Test
    fun r06_aConfirmedRecordKeepsAGoneCategoryWhenOnlyTheNoteChanges() = runTest {
        seed()
        val tx = db.buildEnteredTransaction(entry("EXPENSE", "Zomato") { copy(manualCategoryId = DINING) }, "INR")!!
        db.recordTransactionAtomic(tx)
        db.categoryDao().upsertAll(listOf(category(DINING).copy(deletedAtEpochMs = 5L)))
        // The sheet now sends the unchanged historical id (or none); both save.
        assertTrue(save(tx.id, DINING))
        assertEquals(DINING, db.transactionDao().getById(tx.id)!!.categoryId)
        assertTrue(save(tx.id, null))
    }

    @Test
    fun r06_confirmingAPendingPaymentStillNeedsACategory() = runTest {
        seed()
        val pending = TransactionEntity(
            id = "pend", accountId = BANK, txType = "EXPENSE", amountMinor = -5_000L, currency = "INR", merchant = "X",
            reviewStatus = TransactionEntity.STATUS_PENDING_REVIEW,
            occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
        )
        db.recordTransactionAtomic(pending)
        assertFalse(save("pend", null))
        assertTrue(save("pend", DINING))
    }

    // ---- R-07 / R-19: reassign kind, protected General ------------------------------------------------------------

    @Test
    fun r07_aBatchDeleteNeverMovesIncomeUnderAnExpenseCategory() = runTest {
        seed()
        db.categoryDao().upsertAll(listOf(category(BONUS, "INCOME")))
        db.recordTransactionAtomic(
            TransactionEntity(
                id = "inc", accountId = BANK, txType = "INCOME", amountMinor = 9_000L, currency = "INR", merchant = "Pay",
                categoryId = BONUS, categoryIdsCsv = BONUS, occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
            ),
        )
        db.deleteCategoriesAtomic(setOf(BONUS), reassignCategoryId = GROCERIES)
        // Not moved: the record keeps its old label instead of becoming spending.
        assertEquals(BONUS, db.transactionDao().getById("inc")!!.categoryId)
        assertNotNull(db.categoryDao().getAllIncludingDeleted().first { it.id == BONUS }.deletedAtEpochMs)
    }

    @Test
    fun r07_aSameKindTargetStillMovesTheRecords_andWritesASingleIdCsv() = runTest {
        seed()
        db.categoryDao().upsertAll(listOf(category(BONUS, "INCOME")))
        db.recordTransactionAtomic(
            TransactionEntity(
                id = "inc", accountId = BANK, txType = "INCOME", amountMinor = 9_000L, currency = "INR", merchant = "Pay",
                categoryId = BONUS, categoryIdsCsv = BONUS, occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
            ),
        )
        db.deleteCategoriesAtomic(setOf(BONUS), reassignCategoryId = SALARY)
        val moved = db.transactionDao().getById("inc")!!
        assertEquals(SALARY, moved.categoryId)
        // R-26: one id, the same convention the add path writes.
        assertEquals(SALARY, moved.categoryIdsCsv)
    }

    @Test
    fun r19_generalIsProtectedByIdEvenWhenRenamed_andNeverDeletedByTheDatabase() = runTest {
        seed()
        val renamed = category(SeedData.CAT_GENERAL, name = "Misc things")
        assertTrue(CategoryTree.isProtectedDefault(renamed))
        assertTrue(CategoryTree.isProtectedDefault(category("copy", name = "general")))
        // A sub-category called General is an ordinary category.
        assertFalse(CategoryTree.isProtectedDefault(category("sub", name = "General", parent = DINING)))
        val result = db.deleteCategoryWithSafeguardsAtomic(SeedData.CAT_GENERAL)
        assertEquals(0, result.deletedCount)
        assertEquals(0, db.deleteCategoriesAtomic(setOf(SeedData.CAT_GENERAL), null).deletedCount)
        assertNull(db.categoryDao().getAllActive().first { it.id == SeedData.CAT_GENERAL }.deletedAtEpochMs)
    }

    // ---- R-11: kind change with usages ------------------------------------------------------------------------------

    @Test
    fun r11_aCategoryInUseCannotBeFlippedBetweenExpenseAndIncome() = runTest {
        seed()
        db.recordTransactionAtomic(
            TransactionEntity(
                id = "t", accountId = BANK, txType = "EXPENSE", amountMinor = -100L, currency = "INR", merchant = "m",
                categoryId = DINING, categoryIdsCsv = DINING, occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
            ),
        )
        val blocked = db.upsertCategorySafeAtomic(DINING, "Dining", "INCOME", null, "category", "#000000")
        assertTrue(blocked is LedgerDatabase.CategoryMutationResult.Error)
        assertEquals("EXPENSE", db.categoryDao().getAllActive().first { it.id == DINING }.kind)
        // Unused categories can still change, and renaming a used one is fine.
        assertTrue(db.upsertCategorySafeAtomic(GROCERIES, "Groceries", "INCOME", null, "category", "#000000")
            is LedgerDatabase.CategoryMutationResult.Success)
        assertTrue(db.upsertCategorySafeAtomic(DINING, "Eating out", "EXPENSE", null, "category", "#000000")
            is LedgerDatabase.CategoryMutationResult.Success)
    }

    @Test
    fun r11_aBudgetOnTheCategoryAlsoBlocksTheFlip() = runTest {
        seed()
        db.budgetDao().upsert(BudgetEntity("b", DINING, "Dining", 5_000, "INR", createdAtEpochMs = t0, updatedAtEpochMs = t0))
        assertTrue(db.upsertCategorySafeAtomic(DINING, "Dining", "INCOME", null, "category", "#000000")
            is LedgerDatabase.CategoryMutationResult.Error)
    }

    // ---- R-15: impact counts ----------------------------------------------------------------------------------------

    @Test
    fun r15_impactSeparatesTheCategoryItselfFromItsSubtree() = runTest {
        seed()
        db.categoryDao().upsertAll(listOf(category("kid", parent = DINING)))
        fun tx(id: String, cat: String) = TransactionEntity(
            id = id, accountId = BANK, txType = "EXPENSE", amountMinor = -100L, currency = "INR", merchant = id,
            categoryId = cat, categoryIdsCsv = cat, occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
        )
        db.recordTransactionAtomic(tx("a", DINING))
        db.recordTransactionAtomic(tx("b", "kid"))
        db.recordTransactionAtomic(tx("c", "kid"))
        val impact = db.inspectCategoryDeletionImpact(DINING)!!
        assertEquals(3, impact.linkedTransactionsCount)
        assertEquals(1, impact.ownTransactionsCount)
        assertEquals(1, impact.linkedItemsFor(deletingSubtree = false))
        assertEquals(3, impact.linkedItemsFor(deletingSubtree = true))
    }

    // ---- R-16: search -------------------------------------------------------------------------------------------------

    @Test
    fun r16_searchCoversAllCategoriesAccountAndAmount_andIgnoresPunctuationOnlyQueries() {
        val cats = listOf(category(DINING, name = "Dining"), category(GROCERIES, name = "Groceries"))
        val split = TransactionEntity(
            id = "s", accountId = BANK, txType = "EXPENSE", amountMinor = -125_050L, currency = "INR", merchant = "Mart",
            categoryId = DINING, categoryIdsCsv = "$DINING,$GROCERIES",
            occurredAtEpochMs = t0, createdAtEpochMs = t0, updatedAtEpochMs = t0,
        )
        val other = split.copy(id = "o", merchant = "Else", categoryId = null, categoryIdsCsv = "", amountMinor = -300L)
        val index = RecordSearch.index(listOf(split, other), cats, mapOf(BANK to "HDFC Savings"))
        assertEquals(listOf("s"), RecordSearch.filter(index, "groceries").map { it.id })
        assertEquals(listOf("s"), RecordSearch.filter(index, "hdfc").map { it.id }.take(1))
        assertEquals(listOf("s"), RecordSearch.filter(index, "1250.50").map { it.id })
        // Punctuation alone has no words: it must not hide every record.
        assertEquals(2, RecordSearch.filter(index, "#").size)
        assertEquals(2, RecordSearch.filter(index, "  ").size)
    }

    @Test
    fun r16_categoryTreeSearchIgnoresAccents() {
        val tree = CategoryTree.buildTree(listOf(category("c", name = "Café & Snacks")))
        assertEquals(1, CategoryTree.filterTree(tree, "cafe").size)
        assertEquals(1, CategoryTree.filterTree(tree, "CAFÉ").size)
        assertEquals(0, CategoryTree.filterTree(tree, "pizza").size)
    }

    // ---- R-21: need heuristic ----------------------------------------------------------------------------------------

    @Test
    fun r21_leisureNamesAreNotMadeNeedsByAWordInTheirName() {
        fun need(name: String, parentName: String? = null): Boolean {
            val parent = parentName?.let { category("p", name = it) }
            val child = category("c", name = name, parent = parent?.id)
            val map = listOfNotNull(parent, child).associateBy { it.id }
            return CategoryHierarchy.isEssentialNeed("c", map)
        }
        assertFalse(need("Water Park"))
        assertFalse(need("Bus Tours", "Travel"))
        assertFalse(need("Gas Station Snacks"))
        assertTrue(need("Electricity"))
        assertTrue(need("Bus Pass", "Commute"))
        assertTrue(need("Rent"))
    }

    // ---- R-22: typing a comma (by design, pinned) -------------------------------------------------------------

    @Test
    fun r22_onADotLocaleATypedCommaIsGroupingAndAPastedOneIsADecimal() {
        // Typed key by key, "1," cannot yet be told from the start of "1,000", so grouping wins (AuditRegressionTest.p03).
        var field = ""
        for (key in "1,000") field = AmountText.normalizeTyped(field + key, decimalComma = false)
        assertEquals("1000", field)
        // A whole pasted or typed-on-comma-locale value is read as a decimal.
        assertEquals("12.50", AmountText.normalizeTyped("12,50", decimalComma = false))
        assertEquals("12.5", AmountText.normalizeTyped("12,5", decimalComma = true))
    }

    // ---- R-23: orphan children ------------------------------------------------------------------------------------------

    @Test
    fun r23_aChildWhoseParentIsGoneCountsAsTopLevelForDuplicateNames() {
        val orphan = category("o", name = "Pets", parent = "deleted-parent")
        assertTrue(CategoryTree.hasDuplicateSibling("pets", "EXPENSE", null, null, listOf(orphan)))
        // A different parent is still a different place.
        val real = category("real")
        assertFalse(CategoryTree.hasDuplicateSibling("Pets", "EXPENSE", "real", null, listOf(orphan, real)))
    }

    // ---- R-24: messages are translated and say what is wrong -------------------------------------------------------------

    @Test
    fun r24_categoryErrorsNameTheProblem() = runTest {
        seed()
        val duplicate = db.upsertCategorySafeAtomic(null, "cat-dining", "EXPENSE", null, "category", "#000000")
        assertEquals("\"cat-dining\" already exists at the top level", (duplicate as LedgerDatabase.CategoryMutationResult.Error).message)
        val blank = db.upsertCategorySafeAtomic(null, " ", "EXPENSE", null, "category", "#000000")
        assertEquals("Category name is required", (blank as LedgerDatabase.CategoryMutationResult.Error).message)
    }
}
