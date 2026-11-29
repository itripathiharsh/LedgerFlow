package com.ledgerflow.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.domain.countOf
import com.ledgerflow.app.i18n.I18n
import com.ledgerflow.app.i18n.tr
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationTest {
    private lateinit var context: Context

    /** Example names and handles that read the same in every language. */
    private val leftInEnglish = setOf("name@bank", "HDFC Debit Card", "SBI Cashback Card")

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

    @Test
    fun theChosenLanguageWinsOverThePhones() {
        I18n.apply(context, "", Locale("hi", "IN"))
        assertEquals("सेटिंग्स", tr("Settings"))
        I18n.apply(context, "en", Locale("hi", "IN"))
        assertEquals("Settings", tr("Settings"))
        // A language with no translation falls back to English.
        I18n.apply(context, "", Locale.FRANCE)
        assertEquals("en", I18n.current)
        I18n.apply(context, "hi", Locale.US)
        assertEquals("3 भुगतान", countOf(3, "payment"))
        assertEquals("Not translated yet", tr("Not translated yet"))
    }

    /** A translation with the wrong placeholders would show nonsense, so each one is filled in here. */
    @Test
    fun everyTranslationTakesTheSameValuesAsItsEnglish() {
        val placeholder = Regex("""%(?:(\d+)\$)?([sd])""")
        fun slots(text: String): Map<Int, String> {
            var next = 0
            return placeholder.findAll(text.replace("%%", "")).associate {
                (it.groupValues[1].toIntOrNull() ?: ++next) to it.groupValues[2]
            }
        }
        val table = hindi()
        assertTrue("only ${table.size} translations", table.size > 1_000)
        table.forEach { (english, translated) ->
            val wanted = slots(english)
            assertEquals("$english -> $translated", wanted, slots(translated))
            if (wanted.isNotEmpty()) {
                val values: Array<Any> = (1..wanted.size).map { if (wanted[it] == "d") it as Any else "v$it" }.toTypedArray()
                String.format(Locale.US, translated, *values)
            }
        }
    }

    /** New screen text has to come with its Hindi, or this fails and names it. */
    @Test
    fun everySentenceWrittenInTheCodeHasATranslation() {
        val table = hindi()
        val call = Regex("""\btr\(\s*"((?:[^"\\$]|\\.|\$(?![A-Za-z_{]))*)"""")
        fun unescape(text: String) = text.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
        val missing = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> call.findAll(file.readText()).map { unescape(it.groupValues[1]) } }
            .filter { text -> text.any { it.isLetter() } && text !in table && text !in leftInEnglish }
            .toSortedSet()
        assertEquals("sentences without Hindi", emptySet<String>(), missing)
    }
}
