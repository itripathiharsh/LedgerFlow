package com.ledgerflow.app

import android.appwidget.AppWidgetManager
import android.content.Context
import android.speech.SpeechRecognizer
import android.view.View
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.MagicRuleEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.local.TransactionEntry
import com.ledgerflow.app.data.local.recordEnteredTransaction
import com.ledgerflow.app.domain.ParsedShoppingItem
import com.ledgerflow.app.domain.ShoppingUnitCatalog
import com.ledgerflow.app.domain.SpokenAmountParser
import com.ledgerflow.app.domain.VoiceShoppingParser
import com.ledgerflow.app.security.VaultSessionState
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.ui.theme.ThemeModes
import com.ledgerflow.app.widget.LedgerWidgetCoordinator
import com.ledgerflow.app.widget.WidgetShoppingActionReceiver
import com.ledgerflow.app.widget.sanitizeOverlayAmount
import com.ledgerflow.app.widget.speechErrorMessage
import com.ledgerflow.app.widget.voiceSaveMessage
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.security.Key
import java.security.Security
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/** Regression tests for the shopping / voice / widget audit fixes (SV-* and W-* findings). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShopWidgetFixesTest {
    private lateinit var context: Context
    private lateinit var db: LedgerDatabase
    private lateinit var vault: VaultStore

    companion object {
        private val testKeys = ConcurrentHashMap<String, Key>()

        @JvmStatic
        @BeforeClass
        fun installKeyStore() {
            testKeys.clear()
            if (Security.getProvider("AndroidKeyStore") == null) {
                Security.insertProviderAt(RobolectricAndroidKeyStoreProvider(testKeys), 1)
            }
        }

        @JvmStatic
        @AfterClass
        fun removeKeyStore() {
            Security.removeProvider("AndroidKeyStore")
            testKeys.clear()
        }
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "ledgerflow_vault.enc").delete()
        db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).allowMainThreadQueries().build()
        vault = VaultStore(context)
        vault.update {
            VaultSessionState(baseCurrency = "INR", themeMode = ThemeModes.FLOW_DARK, onboardingCompleted = true)
        }
    }

    @After
    fun tearDown() {
        LedgerWidgetCoordinator.cancelPendingRefreshes()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        db.close()
        File(context.filesDir, "ledgerflow_vault.enc").delete()
        VaultStore.clearCacheForTests()
    }

    // ---- W-01 / W-05: the widget overlay shares the in-app write path --------------------------------

    @Test
    fun enteredTransaction_noCategoryFallsBackAndWaitsForApproval() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val cash = db.accountDao().getAllActive().first()
        val tx = db.recordEnteredTransaction(
            TransactionEntry(txType = "EXPENSE", amountExpr = "120", currency = "INR", accountId = cash.id, merchant = "Chai"),
            baseCurrency = "INR",
        )
        assertNotNull(tx)
        // Typed entries now wait in Pending Review and move no balance until approved.
        assertEquals(TransactionEntity.STATUS_PENDING_REVIEW, tx!!.reviewStatus)
        assertNotNull(tx.categoryId)
        assertEquals(-12_000L, tx.amountMinor)
        assertEquals(0L, db.accountDao().getById(cash.id)!!.balanceMinor)
    }

    @Test
    fun enteredTransaction_runsMagicRulesAndCalculatorExpressions() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val cash = db.accountDao().getAllActive().first()
        db.magicRuleDao().upsert(
            MagicRuleEntity(
                id = "r1", matchPattern = "swiggy", targetCategoryId = SeedData.CAT_DINING, targetLabel = "food",
                createdAtEpochMs = 1L, updatedAtEpochMs = 1L,
            )
        )
        val tx = db.recordEnteredTransaction(
            TransactionEntry(txType = "EXPENSE", amountExpr = "250+30", currency = "INR", accountId = cash.id, merchant = "Swiggy order"),
            baseCurrency = "INR",
        )!!
        assertEquals(-28_000L, tx.amountMinor)
        assertEquals(SeedData.CAT_DINING, tx.categoryId)
        assertEquals("food", tx.labelsCsv)
        assertTrue(tx.autoRuleApplied)
    }

    @Test
    fun enteredTransaction_rejectsBadAmountAndWritesNothing() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val cash = db.accountDao().getAllActive().first()
        assertNull(db.recordEnteredTransaction(TransactionEntry("EXPENSE", "0", "INR", cash.id), "INR"))
        assertNull(db.recordEnteredTransaction(TransactionEntry("EXPENSE", "abc", "INR", cash.id), "INR"))
        assertEquals(0, db.transactionDao().getAllActive().size)
    }

    @Test
    fun enteredTransaction_foreignAccountGetsConvertedAmountAgainstVaultBase() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val cash = db.accountDao().getAllActive().first()
        val usd = cash.copy(id = "usd-acc", name = "USD", currency = "USD", balanceMinor = 0L)
        db.accountDao().upsert(usd)
        val tx = db.recordEnteredTransaction(
            TransactionEntry("EXPENSE", "10", "USD", usd.id, merchant = "Book"), baseCurrency = "INR",
        )!!
        assertEquals(-1_000L, tx.amountMinor)
        assertEquals("INR", tx.convertedCurrency)
        assertNotNull(tx.convertedMinor)
    }

    @Test
    fun overlayAmountField_keepsExpressionsAndStillSanitisesPlainNumbers() {
        assertEquals("250+30", sanitizeOverlayAmount("250+30", "INR"))
        assertEquals("12.34", sanitizeOverlayAmount("12.345", "INR"))
    }

    // ---- SV-01 / SV-02: visible voice failures ---------------------------------------------------------

    @Test
    fun everySpeechErrorHasAMessageThatSaysWhatToDo() {
        val codes = listOf(
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_AUDIO,
        )
        val messages = codes.map { speechErrorMessage(it) }
        assertTrue(messages.all { it.isNotBlank() })
        assertTrue(messages.toSet().size >= 4)
        assertTrue(speechErrorMessage(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS).contains("settings"))
    }

    @Test
    fun manifestDeclaresSpeechRecognitionQuery() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.speech.RecognitionService"))
    }

    // ---- SV-09 / SV-37 / SV-11-ish: voice save --------------------------------------------------------

    @Test
    fun voiceAdd_reportsSkippedNamesAndStoresNoQuantityForBareOne() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val first = db.addParsedShoppingItemsAtomic(null, listOf(ParsedShoppingItem("Milk", "1"), ParsedShoppingItem("Atta", "2 kg")), nowMs = 2_000L)
        val milk = db.shoppingItemDao().getActiveOrderedForList(first.listId).first { it.name == "Milk" }
        assertEquals("", milk.quantityLabel)
        assertNull(milk.quantityValue)
        val second = db.addParsedShoppingItemsAtomic(first.listId, listOf(ParsedShoppingItem("atta", "5 kg"), ParsedShoppingItem("Rice", "1")), nowMs = 3_000L)
        assertEquals(listOf("atta"), second.skippedNames)
        val message = voiceSaveMessage(second)
        assertTrue(message, message.contains("atta"))
        assertEquals("No new items added", voiceSaveMessage(db.addParsedShoppingItemsAtomic(first.listId, emptyList())))
    }

    // ---- SV-05 / SV-20 / SV-14 / W-15: shopping DB ------------------------------------------------------

    private suspend fun listWithPricedItem(): Pair<String, String> {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val added = db.addParsedShoppingItemsAtomic(null, listOf(ParsedShoppingItem("Atta", "2 kg")), nowMs = 2_000L)
        val item = db.shoppingItemDao().getActiveOrderedForList(added.listId).single()
        db.updateShoppingItemAtomic(item.id, "Atta", 2.0, "kg", 10_000L, nowMs = 2_500L)
        return added.listId to item.id
    }

    @Test
    fun convert_ignoresACategoryThatWasDeleted() = runTest {
        val (listId, itemId) = listWithPricedItem()
        val account = db.accountDao().getAllActive().first()
        val groceries = db.categoryDao().getById(SeedData.CAT_GROCERIES)!!
        db.categoryDao().upsert(groceries.copy(deletedAtEpochMs = 5_000L))
        val result = db.convertShoppingItemsToExpenseAtomic(
            listId, listOf(itemId), account.id, SeedData.CAT_GROCERIES, 10_000L, "INR", "Atta run", nowMs = 6_000L,
        )
        assertTrue(result.succeeded)
        assertNull(db.transactionDao().getById(result.transactionId!!)!!.categoryId)
    }

    @Test
    fun convert_duplicateGuardOnlyCoversRecentTwins() = runTest {
        val (listId, itemId) = listWithPricedItem()
        val account = db.accountDao().getAllActive().first()
        suspend fun convert(at: Long) = db.convertShoppingItemsToExpenseAtomic(
            listId, listOf(itemId), account.id, SeedData.CAT_GROCERIES, 10_000L, "INR", "Atta run", nowMs = at,
        )
        assertTrue(convert(10_000L).succeeded)
        assertEquals(LedgerDatabase.ConvertShoppingOutcomeStatus.DUPLICATE_ALREADY_CONVERTED, convert(20_000L).status)
        // The same basket a week later is a new purchase, not a double tap.
        assertTrue(convert(10_000L + 7 * 24 * 3_600_000L).succeeded)
    }

    @Test
    fun convert_refusesAnAbsurdTotal() = runTest {
        val (listId, itemId) = listWithPricedItem()
        val account = db.accountDao().getAllActive().first()
        val result = db.convertShoppingItemsToExpenseAtomic(
            listId, listOf(itemId), account.id, null, Long.MAX_VALUE / 4, "INR", "x",
        )
        assertEquals(LedgerDatabase.ConvertShoppingOutcomeStatus.INVALID_INPUT, result.status)
    }

    @Test
    fun deleteList_removesListAndItemsTogether_andItemDeleteTouchesTheList() = runTest {
        val (listId, itemId) = listWithPricedItem()
        val before = db.shoppingListDao().getById(listId)!!.updatedAtEpochMs
        assertTrue(db.deleteShoppingItemAtomic(itemId, nowMs = 9_000L))
        assertTrue(db.shoppingListDao().getById(listId)!!.updatedAtEpochMs > before)
        db.addShoppingItemAtomic(listId, "Rice", null, "", 0L, nowMs = 9_500L)
        assertTrue(db.deleteShoppingListAtomic(listId, nowMs = 10_000L))
        assertTrue(db.shoppingItemDao().getActiveForList(listId).isEmpty())
        assertFalse(db.deleteShoppingListAtomic(listId))
    }

    @Test
    fun staleWidgetTapSetsTheItemInsteadOfFlippingIt() = runTest {
        val (_, itemId) = listWithPricedItem()
        // Ticked in the app already; a widget still drawn "unchecked" asks for checked=true.
        db.toggleShoppingItemCheckedAtomic(itemId, nowMs = 3_000L)
        db.toggleShoppingItemCheckedAtomic(itemId, nowMs = 4_000L, desiredChecked = true)
        assertTrue(db.shoppingItemDao().getById(itemId)!!.checked)
        db.toggleShoppingItemCheckedAtomic(itemId, nowMs = 5_000L, desiredChecked = false)
        assertFalse(db.shoppingItemDao().getById(itemId)!!.checked)
        val intent = WidgetShoppingActionReceiver.toggleIntent(context, itemId, targetChecked = true)
        assertTrue(intent.getBooleanExtra(WidgetShoppingActionReceiver.EXTRA_TARGET_CHECKED, false))
    }

    @Test
    fun itemNamesAreCapped() = runTest {
        val (listId, _) = listWithPricedItem()
        val item = db.addShoppingItemAtomic(listId, "x".repeat(500), null, "", 0L)!!
        assertEquals(ShoppingUnitCatalog.MAX_NAME_LENGTH, item.name.length)
    }

    // ---- SV-08 / W-12 / W-03 / SV-27 / W-09 / W-11 / W-06: widgets --------------------------------------

    @Test
    fun unpinnedShoppingWidgetPinsItsFirstListAndStopsHoppingAfterTicksElsewhere() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val a = db.addParsedShoppingItemsAtomic(null, listOf(ParsedShoppingItem("Atta", "1 kg")), "Weekly", nowMs = 2_000L)
        db.shoppingListDao().upsert(
            com.ledgerflow.app.data.local.ShoppingListEntity(id = "list-b", title = "Hardware", createdAtEpochMs = 3_500L, updatedAtEpochMs = 3_500L)
        )
        val widgetId = 77
        val first = LedgerWidgetCoordinator.loadSnapshot(context, db, vault, deviceLockedOverride = false, appWidgetId = widgetId)
        val pinned = first.activeListId
        assertNotNull(pinned)
        assertEquals(pinned, vault.read().widgetListSelections[widgetId.toString()])
        // Activity on the other list makes it the most recently updated one...
        val otherId = listOf(a.listId, "list-b").first { it != pinned }
        val other = db.shoppingListDao().getById(otherId)!!
        db.shoppingListDao().upsert(other.copy(updatedAtEpochMs = 99_000L))
        // ...but the widget stays on the list it was showing.
        val again = LedgerWidgetCoordinator.loadSnapshot(context, db, vault, deviceLockedOverride = false, appWidgetId = widgetId)
        assertEquals(pinned, again.activeListId)
    }

    @Test
    fun widgetIntentsAreAddressedPerWidgetSoTwentyApartIdsCannotShareOne() {
        fun toggleFor(widgetId: Int) = with(LedgerWidgetCoordinator) {
            WidgetShoppingActionReceiver.toggleIntent(context, "item", targetChecked = true).scopedTo(widgetId, "toggle", "item")
        }
        val one = toggleFor(5)
        val twentyApart = toggleFor(25)
        val fiftyApart = toggleFor(55)
        assertFalse(one.filterEquals(twentyApart))
        assertFalse(one.filterEquals(fiftyApart))
        assertTrue(one.filterEquals(toggleFor(5)))
    }

    @Test
    fun lockedPhoneHidesListTextOnTheWidgetUnlessAllowed() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        db.addParsedShoppingItemsAtomic(null, listOf(ParsedShoppingItem("Secret Medicine", "1")), nowMs = 2_000L)
        val locked = LedgerWidgetCoordinator.loadSnapshot(context, db, vault, deviceLockedOverride = true, appWidgetId = 3)
        assertTrue(locked.namesMasked)
        assertTrue(locked.checklistRows.none { it.name.contains("Secret") })
        val open = LedgerWidgetCoordinator.loadSnapshot(context, db, vault, deviceLockedOverride = false, appWidgetId = 3)
        assertFalse(open.namesMasked)
        assertTrue(open.checklistRows.any { it.name.contains("Secret") })
    }

    @Test
    fun quickExpenseWidgetKeepsTodayWordingAndTheAmountAtNarrowWidths() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val snap = LedgerWidgetCoordinator.loadSnapshot(context, db, vault, deviceLockedOverride = false)
        val narrow = android.os.Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 150) }
        val root = LedgerWidgetCoordinator.buildQuickExpenseRemoteViews(context, snap, narrow)
            .apply(context, android.widget.FrameLayout(context))
        val amount = root.findViewById<TextView>(R.id.quick_today_spend_text)
        assertTrue(amount.text.toString(), amount.text.toString().contains("today"))
        // Only the brand label yields; the block holding the amount stays on screen.
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.quick_brand_pill).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.quick_brand_label).visibility)
    }

    @Test
    fun liquidBalanceShowsOverdrawnAccountsAndSkipsOnesExcludedFromStats() = runTest {
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_000L)
        val cash = db.accountDao().getAllActive().first()
        db.accountDao().upsert(cash.copy(balanceMinor = 50_000L))
        db.accountDao().upsert(cash.copy(id = "overdrawn", name = "Chk", accountType = "CHECKING", balanceMinor = -10_000L))
        db.accountDao().upsert(cash.copy(id = "hidden", name = "Side", accountType = "SAVINGS", balanceMinor = 90_000L, excludeFromStats = true))
        val snap = LedgerWidgetCoordinator.loadSnapshot(context, db, vault, deviceLockedOverride = false)
        assertEquals(WidgetMetricsCalculatorExpected.format(40_000L), snap.liquidBalanceDisplay)
    }

    @Test
    fun nextMidnightIsTheNextLocalDayStartEvenAcrossDst() {
        val tz = TimeZone.getTimeZone("America/New_York")
        val spring = Calendar.getInstance(tz).apply { clear(); set(2026, Calendar.MARCH, 7, 15, 0) }.timeInMillis
        val next = LedgerWidgetCoordinator.nextLocalMidnightMs(spring, tz)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = next }
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertTrue(next > spring)
    }

    // ---- SpokenAmountParser (SV-07, SV-31) -------------------------------------------------------------

    @Test
    fun spokenAmount_quantitiesDoNotBeatThePrice() {
        assertEquals("80", SpokenAmountParser.parse("bought 500 grams paneer for 80").first)
        assertEquals("240", SpokenAmountParser.parse("Uber 12 km 240").first)
        assertEquals("500", SpokenAmountParser.parse("paid 15 jan 500").first)
        assertEquals("300", SpokenAmountParser.parse("2 coffees 300").first)
    }

    @Test
    fun spokenAmount_kSuffixThousandsDotsAndSpelledNumbers() {
        assertEquals("10000", SpokenAmountParser.parse("rent 10k").first)
        assertEquals("1234", SpokenAmountParser.parse("laptop bag 1.234").first)
        assertEquals("250", SpokenAmountParser.parse("two hundred fifty rupees lunch").first)
        assertEquals("5000", SpokenAmountParser.parse("five thousand for fuel").first)
        assertEquals("100000" to "rent", SpokenAmountParser.parse("1,00,000 rent"))
    }

    // ---- VoiceShoppingParser (SV-06, SV-22, SV-23) -----------------------------------------------------

    @Test
    fun hindiItemsWithDifferentVowelSignsAreDifferentKeys() {
        assertNotEquals(VoiceShoppingParser.normalizeKey("चीनी"), VoiceShoppingParser.normalizeKey("चना"))
        assertEquals(2, VoiceShoppingParser.parse("चीनी, चना", decimalComma = false).size)
    }

    @Test
    fun parserHandlesCommonSpokenForms() {
        fun one(text: String) = VoiceShoppingParser.parse(text, decimalComma = false).single()
        assertEquals(ParsedShoppingItem("Apple", "1"), one("an apple"))
        assertEquals(ParsedShoppingItem("Eggs", "20"), one("twenty eggs"))
        assertEquals(ParsedShoppingItem("Cabbage", "0.5"), one("half cabbage"))
        assertEquals(ParsedShoppingItem("Sugar", "500 g"), one("a half kilo of sugar"))
        assertEquals(ParsedShoppingItem("Rice", "250 g"), one("quarter kg rice"))
        assertEquals(ParsedShoppingItem("Tomatoes", "1 kg"), one("tomatoes one kg"))
        assertEquals(ParsedShoppingItem("Milk", "1"), one("I need milk"))
        assertEquals(ParsedShoppingItem("Milk", "1"), one("add milk to my grocery list"))
        assertEquals(ParsedShoppingItem("Mac And Cheese", "1"), one("mac and cheese"))
    }

    @Test
    fun decimalCommaLocaleReadsOnePointFiveKilo() {
        val items = VoiceShoppingParser.parse("1,5 kg flour", decimalComma = true)
        assertEquals(listOf(ParsedShoppingItem("Flour", "1.5 kg")), items)
    }

    // ---- ShoppingUnits (SV-10, SV-35, SV-36) -----------------------------------------------------------

    @Test
    fun unitsPluraliseAtDisplayTimeBothWays() {
        assertEquals("1 piece", ShoppingUnitCatalog.formatQuantityLabel(1.0, ShoppingUnitCatalog.normalizeUnit("pcs")))
        assertEquals("3 jars", ShoppingUnitCatalog.formatQuantityLabel(3.0, "jar"))
        assertEquals("2 packs", ShoppingUnitCatalog.formatQuantityLabel(2.0, "pack"))
        assertEquals("5 bags", ShoppingUnitCatalog.formatQuantityLabel(5.0, "bag"))
        assertEquals("1 jar", ShoppingUnitCatalog.formatQuantityLabel(1.0, "jars"))
        assertEquals("1 piece", ShoppingUnitCatalog.formatQuantityLabel(1.0, "pieces"))
        assertEquals("2 dozen", ShoppingUnitCatalog.formatQuantityLabel(2.0, "dozen"))
        assertEquals("piece", ShoppingUnitCatalog.normalizeUnit("pcs"))
        assertEquals(ShoppingUnitCatalog.normalizeUnit("pieces"), ShoppingUnitCatalog.normalizeUnit("piece"))
    }

    @Test
    fun legacyLabelsWithFractionsAndThousandsSeparators() {
        val half = ShoppingUnitCatalog.parseLegacyLabel("1/2 kg")
        assertEquals(0.5, half.quantityValue!!, 0.0001)
        assertEquals("kg", half.quantityUnit)
        val grams = ShoppingUnitCatalog.parseLegacyLabel("1,000 g")
        assertEquals(1000.0, grams.quantityValue!!, 0.0001)
        assertEquals("g", grams.quantityUnit)
    }
}

/** Formats minor units the way the widget does, so the test reads in rupees. */
private object WidgetMetricsCalculatorExpected {
    fun format(minor: Long): String = com.ledgerflow.app.domain.MoneyFormatter.formatMinor(minor, "INR")
}
