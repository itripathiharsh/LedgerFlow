package com.ledgerflow.app.domain

/**
 * Finds what a name written in an imported file refers to. A name matches exactly, or as whole words
 * of exactly one longer name; letters inside a word never count ("Car" is not "Career").
 */
object NameMatch {
    fun <T> find(hint: String?, items: List<T>, nameOf: (T) -> String): T? {
        val wanted = hint?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        items.firstOrNull { nameOf(it).trim().equals(wanted, ignoreCase = true) }?.let { return it }
        return items.filter { containsWords(nameOf(it), wanted) }.singleOrNull()
    }

    /** Whether [phrase] appears in [text] starting and ending at word edges. */
    fun containsWords(text: String, phrase: String): Boolean {
        val wanted = phrase.trim()
        if (wanted.isEmpty()) return false
        var from = text.indexOf(wanted, ignoreCase = true)
        while (from >= 0) {
            val end = from + wanted.length
            val startsWord = from == 0 || !text[from - 1].isLetterOrDigit()
            val endsWord = end == text.length || !text[end].isLetterOrDigit()
            if (startsWord && endsWord) return true
            from = text.indexOf(wanted, from + 1, ignoreCase = true)
        }
        return false
    }
}
