package com.ledgerflow.app.i18n

import android.content.Context
import java.util.IllegalFormatException
import java.util.Locale

/** A language the app can be shown in. [tag] is empty for "same as the phone". */
data class AppLanguage(val tag: String, val label: String)

/**
 * Translations are looked up by the English text, so code stays readable and a missing entry falls
 * back to English. Each language is one file in assets/i18n: English, a tab, the translation.
 * "%s" and "%d" mark the parts filled in at run time.
 */
object I18n {
    val languages = listOf(
        AppLanguage("", "Same as phone"),
        AppLanguage("en", "English"),
        AppLanguage("hi", "हिन्दी"),
        // Screens stay in English; the voice of stories and reminders is Hinglish.
        AppLanguage("hinglish", "Hinglish"),
    )
    private val translated = setOf("hi")

    @Volatile
    private var table: Map<String, String> = emptyMap()

    /** The language in use: "en" or one of the translated tags. */
    @Volatile
    var current: String = "en"
        private set

    /** What stories and reminders speak: "en", "hi" or "hinglish". */
    @Volatile
    var voiceLanguage: String = "en"
        private set

    private val cache = HashMap<String, Map<String, String>>()

    /** Switches to [chosen], or to the phone's language when it is blank. */
    @Synchronized
    fun apply(context: Context, chosen: String, phone: Locale = Locale.getDefault()) {
        val wanted = chosen.ifBlank { phone.language }
        val tag = if (wanted in translated) wanted else "en"
        table = if (tag == "en") emptyMap() else cache.getOrPut(tag) { load(context, tag) }
        current = tag
        voiceLanguage = if (chosen == "hinglish") "hinglish" else tag
    }

    /** Month and day names in dates follow the app's language. */
    fun dateLocale(): Locale = if (current == "hi") Locale("hi", "IN") else Locale.US

    internal fun parse(lines: Sequence<String>): Map<String, String> = lines
        .filter { it.isNotBlank() && !it.startsWith("# ") }
        .mapNotNull { line ->
            val cut = line.indexOf('\t')
            if (cut <= 0) return@mapNotNull null
            unescape(line.substring(0, cut)) to unescape(line.substring(cut + 1))
        }
        .toMap()

    private fun unescape(text: String) = text.replace("\\n", "\n")

    private fun load(context: Context, tag: String): Map<String, String> = runCatching {
        context.assets.open("i18n/$tag.tsv").bufferedReader(Charsets.UTF_8).useLines { parse(it) }
    }.getOrDefault(emptyMap())

    fun text(english: String, vararg args: Any?): String {
        val pattern = table[english] ?: english
        if (args.isEmpty()) return pattern
        return try {
            String.format(Locale.US, pattern, *args)
        } catch (_: IllegalFormatException) {
            // A faulty translation must never break a screen.
            // Even the English pattern can be unusable (a stray "%"), and then the raw text is shown.
            try {
                String.format(Locale.US, english, *args)
            } catch (_: IllegalFormatException) {
                english
            }
        }
    }
}

/** The text for [english] in the app's language, with any "%s" or "%d" filled from [args]. */
fun tr(english: String, vararg args: Any?): String = I18n.text(english, *args)
