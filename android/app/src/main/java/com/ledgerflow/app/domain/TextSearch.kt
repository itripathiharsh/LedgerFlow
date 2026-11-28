package com.ledgerflow.app.domain

import java.text.Normalizer
import java.util.Locale

/**
 * Search that finds any part of a word, in any script. Accents on Latin letters are ignored, so
 * "cafe" finds "Café"; vowel signs of scripts such as Devanagari are part of the word and are kept.
 */
object TextSearch {
    private val latinAccents = Regex("[\\u0300-\\u036f]")
    private val whitespace = Regex("\\s+")

    fun normalize(text: String): String =
        Normalizer.normalize(
            latinAccents.replace(Normalizer.normalize(text, Normalizer.Form.NFD), ""),
            Normalizer.Form.NFC,
        ).lowercase(Locale.ROOT)

    /** The words of a query. Punctuation separates words, except the dot inside a number. */
    fun terms(query: String): List<String> =
        normalize(query)
            .split(whitespace)
            .map { it.trim { c -> !c.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }

    /** Whether every term appears somewhere in [fields]. */
    fun matches(terms: List<String>, vararg fields: String?): Boolean {
        if (terms.isEmpty()) return false
        val haystack = normalize(fields.filterNotNull().joinToString(" "))
        return terms.all { it in haystack }
    }
}
