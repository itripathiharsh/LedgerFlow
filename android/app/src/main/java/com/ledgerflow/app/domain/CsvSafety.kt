package com.ledgerflow.app.domain

/**
 * Spreadsheets run a cell that starts like a formula. Exported text gets a leading apostrophe so it
 * stays text, and importing takes the apostrophe off again.
 */
object CsvSafety {
    private val formulaStarts = charArrayOf('=', '+', '-', '@', '\t', '\r')

    private fun looksLikeFormula(value: String): Boolean =
        value.isNotEmpty() && value[0] in formulaStarts

    fun escape(value: String): String = if (looksLikeFormula(value)) "'$value" else value

    fun unescape(value: String): String =
        if (value.startsWith("'") && looksLikeFormula(value.substring(1))) value.substring(1) else value

    /** A quoted CSV text cell. */
    fun cell(value: String): String = "\"${escape(value).replace("\"", "\"\"")}\""
}
