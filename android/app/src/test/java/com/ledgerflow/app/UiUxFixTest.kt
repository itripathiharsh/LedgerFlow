package com.ledgerflow.app

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.ClearDataSection
import com.ledgerflow.app.domain.AppUpdatePolicy
import com.ledgerflow.app.domain.ImportParser
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.entriesFoundText
import com.ledgerflow.app.domain.importEntriesText
import com.ledgerflow.app.domain.isValidEmail
import com.ledgerflow.app.domain.lastWeeksSpendingText
import com.ledgerflow.app.domain.lockoutWaitText
import com.ledgerflow.app.domain.pinTriesLeftText
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.screens.isDeleteEverythingConfirmed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Regression tests for the UI / UX / i18n / accessibility audit (report 14). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiUxFixTest {
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun reset() {
        I18n.apply(context, "en")
    }

    private fun hindi(): Map<String, String> =
        File("src/main/assets/i18n/hi.tsv").useLines(Charsets.UTF_8) { I18n.parse(it) }

    // UX-01: rupees are grouped in lakh and crore, other currencies keep thousands grouping.
    @Test
    fun rupeesUseLakhAndCroreGrouping() {
        assertEquals("₹12,34,567.89", MoneyFormatter.formatMinor(123_456_789L, "INR"))
        assertEquals("₹1,00,000.00", MoneyFormatter.formatMinor(10_000_000L, "INR"))
        assertEquals("₹999.99", MoneyFormatter.formatMinor(99_999L, "INR"))
        assertEquals("₹1,000.00", MoneyFormatter.formatMinor(100_000L, "INR"))
        assertEquals("₹0.00", MoneyFormatter.formatMinor(0L, "INR"))
        assertEquals("₹0.05", MoneyFormatter.formatMinor(5L, "INR"))
        assertEquals("-₹12,34,567.89", MoneyFormatter.formatMinor(-123_456_789L, "INR"))
        assertEquals("+₹1,00,00,000.00", MoneyFormatter.formatMinor(1_000_000_000L, "INR", showPlus = true))
        assertEquals("₹••••", MoneyFormatter.formatMinor(123_456_789L, "INR", masked = true))
        assertEquals("₹92,23,37,20,36,85,47,758.07", MoneyFormatter.formatMinor(Long.MAX_VALUE, "INR"))
        // Other currencies are untouched.
        assertEquals("$1,234,567.89", MoneyFormatter.formatMinor(123_456_789L, "USD"))
        assertEquals("€1,234,567.89", MoneyFormatter.formatMinor(123_456_789L, "EUR"))
        assertEquals("¥1,234,567", MoneyFormatter.formatMinor(1_234_567L, "JPY"))
    }

    // I18N-08: a faulty pattern never crashes a screen, even when the English itself is not a valid pattern.
    @Test
    fun aStrayPercentSignNeverCrashes() {
        assertEquals("50% off %s", tr("50% off %s", "x"))
        assertEquals("Save 10%", tr("Save 10%", "x"))
        assertEquals("Spent 40%% so far", tr("Spent 40%% so far"))
    }

    // I18N-04: singular forms.
    @Test
    fun pluralSentencesUseTheSingularForOne() {
        assertEquals("Incorrect PIN. 1 try left before a delay.", pinTriesLeftText(1))
        assertEquals("Incorrect PIN. 3 tries left before a delay.", pinTriesLeftText(3))
        assertEquals("Too many wrong PINs. Try again in 1 second.", lockoutWaitText(1))
        assertEquals("Too many wrong PINs. Try again in 30 seconds.", lockoutWaitText(30))
        assertEquals("1 entry found", entriesFoundText(1))
        assertEquals("2 entries found", entriesFoundText(2))
        assertEquals("Import 1 entry", importEntriesText(1))
        assertEquals("Import 5 entries", importEntriesText(5))
        assertEquals("Last week • 1 day with spending", lastWeeksSpendingText(1, 1))
        assertEquals("Last 4 weeks • 3 days with spending", lastWeeksSpendingText(4, 3))
    }

    @Test
    fun singularSentencesHaveHindi() {
        I18n.apply(context, "hi")
        assertNotEquals("1 entry found", entriesFoundText(1))
        assertNotEquals("Incorrect PIN. 1 try left before a delay.", pinTriesLeftText(1))
        assertNotEquals("Last week • 1 day with spending", lastWeeksSpendingText(1, 1))
    }

    // UX-02 / IE-20: the number of sections in the copy comes from the enum, never a typed number.
    @Test
    fun clearDataCopyCountsTheRealSections() {
        val n = ClearDataSection.entries.size
        I18n.apply(context, "en")
        assertTrue(tr("Wipes all %d data sections cleanly & disconnects cloud sync", n).contains("$n data sections"))
        val table = hindi()
        assertFalse(table.keys.any { it.contains("11 data sections") })
        assertFalse(table.values.any { it.contains("सभी 11 ") })
        val settings = File("src/main/java/com/ledgerflow/app/ui/screens/SettingsScreen.kt").readText()
        assertFalse("a typed section count", Regex("""all \d+ data sections""").containsMatchIn(settings))
    }

    // UX-03: wiping everything needs the word.
    @Test
    fun deleteEverythingNeedsTheTypedWord() {
        assertFalse(isDeleteEverythingConfirmed(""))
        assertFalse(isDeleteEverythingConfirmed("DEL"))
        assertFalse(isDeleteEverythingConfirmed("yes"))
        assertTrue(isDeleteEverythingConfirmed("DELETE"))
        assertTrue(isDeleteEverythingConfirmed("  delete "))
    }

    // NAV-03: long results are not on screen for only four seconds.
    @Test
    fun longMessagesStayLonger() {
        assertEquals(SnackbarDuration.Short, snackbarDurationFor("Profile updated"))
        assertEquals(SnackbarDuration.Long, snackbarDurationFor("Imported 12 transactions (CSV). Skipped 2 already here"))
        assertEquals(
            SnackbarDuration.Indefinite,
            snackbarDurationFor("Imported 12 transactions (CSV). Skipped 2 already here, 1 with an unreadable date such as \"31/02/2024\". Account balances were adjusted by these rows"),
        )
    }

    // UX-05: the same email rule on the sign-in forms and in the view model.
    @Test
    fun emailRuleIsStrict() {
        assertTrue(isValidEmail("a@b.co"))
        assertTrue(isValidEmail("  a@b.co "))
        assertFalse(isValidEmail("a@b"))
        assertFalse(isValidEmail("a b@c.de"))
        assertFalse(isValidEmail("@b.co"))
        assertFalse(isValidEmail(""))
    }

    // I18N-07: one Hindi word per concept.
    @Test
    fun hindiTermsAreConsistent() {
        val table = hindi()
        assertNotEquals("कुल संपत्ति", table["Net worth"])
        assertEquals("निवल संपत्ति", table["Net worth"])
        assertEquals(table["Debts"], table["Debt"])
        assertNotEquals(table["Delete"], table["Remove"])
        assertNotEquals(table["Discard"], table["Delete"])
        assertNotEquals(table["Discard"], table["Remove"])
    }

    // I18N-01: messages built below the screens come out in the chosen language.
    @Test
    fun importAndUpdateMessagesFollowTheLanguage() {
        val english = ImportParser.detectBinaryFormatMessage(ByteArray(0))
        assertEquals("Selected file is empty.", english)
        I18n.apply(context, "hi")
        assertNotEquals("Selected file is empty.", ImportParser.detectBinaryFormatMessage(ByteArray(0)))
        assertNotEquals("Missing release version name", tr("Missing release version name"))
        assertNotEquals("Cloud push failed (HTTP 500)", tr("Cloud push failed (HTTP %s)", 500))
    }

    // I18N-01: no screen-bound message is left as a bare English literal in the data and domain layers.
    @Test
    fun dataAndDomainLayersWrapMessagesInTr() {
        val bare = Regex("""(?:message = |SyncOutcome\.Error\(|SyncOutcome\.LocalOnly\(|UpdateInstallProgress\.Failed\(|UpdateCheckOutcome\.Error\(|ParsedImportResult\.Error\()"[A-Z]""")
        val files = listOf(
            "data/sync/LedgerSyncRepository.kt",
            "data/remote/SupabaseSyncClient.kt",
            "domain/ImportParser.kt",
            "update/AppUpdateManager.kt",
            "update/UpdateInstallReceivers.kt",
        )
        val offenders = files.flatMap { f ->
            File("src/main/java/com/ledgerflow/app/$f").readLines().withIndex()
                .filter { bare.containsMatchIn(it.value) }.map { "$f:${it.index + 1}" }
        }
        assertEquals("untranslated messages", emptyList<String>(), offenders)
        assertTrue(AppUpdatePolicy::class.java.name.isNotEmpty())
    }

    // THEME-01 / STATE-01 / NIT-04: manifest and window setup.
    @Test
    fun manifestHandlesThemeAndFontChangesWithoutRecreating() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val main = manifest.substringAfter("android:name=\".MainActivity\"").substringBefore(">")
        listOf("uiMode", "fontScale", "density").forEach { assertTrue("MainActivity must handle $it", main.contains(it)) }
        // A language change must still rebuild the screen (tr() is not reactive).
        assertFalse(main.contains("locale"))
        assertTrue(manifest.contains("android:supportsRtl=\"false\""))
    }

    // STATE-01 / STATE-02: dialogs and editors survive a recreate, secrets never go into saved state.
    @Test
    fun settingsDialogsAreSavedButSecretsAreNot() {
        val settings = File("src/main/java/com/ledgerflow/app/ui/screens/SettingsScreen.kt").readText()
        assertTrue(settings.contains("var showClearDataSheet by rememberSaveable"))
        assertTrue(settings.contains("var showAuthDialog by rememberSaveable"))
        assertTrue(settings.contains("var password by remember {"))
        assertTrue(settings.contains("var pin by remember {"))
        assertFalse(settings.contains("var password by rememberSaveable"))
        assertFalse(settings.contains("var pin by rememberSaveable"))
        File("src/main/java/com/ledgerflow/app/ui/screens").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            val text = f.readText()
            assertFalse("${f.name} saves a password", Regex("""(?i)var \w*(password|passphrase)\w* by rememberSaveable(\([^)]*\))? \{ mutableStateOf\(""\)""").containsMatchIn(text))
        }
    }

    // NAV-01: the Add screen is an overlay; the shell is never skipped with an early return.
    @Test
    fun addScreenOverlaysTheShell() {
        val main = File("src/main/java/com/ledgerflow/app/MainActivity.kt").readText()
        val shell = main.substringAfter("private fun LedgerFlowMainShell(")
        assertFalse("early return drops the NavHost", Regex("""if \(showAddModal\) \{[\s\S]{0,700}\n\s+return\n""").containsMatchIn(shell))
        assertTrue(shell.indexOf("NavHost(") < shell.indexOf("AddTransactionScreen("))
    }

    // A11Y-02 / A11Y-03: one TalkBack stop per row, no duplicate labels.
    @Test
    fun rowsAreReadOnce() {
        val main = File("src/main/java/com/ledgerflow/app/MainActivity.kt").readText()
        assertFalse(main.contains("Icon(imageVector = icon, contentDescription = label"))
        val settings = File("src/main/java/com/ledgerflow/app/ui/screens/SettingsScreen.kt").readText()
        assertFalse("a checkbox with its own handler inside a toggleable row", settings.contains("onCheckedChange = { isChecked ->"))
    }
}
