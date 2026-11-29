package com.ledgerflow.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tests run on the desktop's regex engine, which accepts a lone "{" or "}". Android's engine throws
 * on it, so such a pattern passes every other test and crashes on a phone. This reads the sources.
 */
class AndroidRegexTest {
    private val declaration = Regex("""Regex\(\s*(?:"{3}(.*?)"{3}|"((?:[^"\\]|\\.)*)")""")
    private val quantifier = Regex("""\{\d+(,\d*)?\}""")

    private fun hasLoneBrace(pattern: String): Boolean {
        var i = 0
        var depth = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' -> {
                    // \p{L} and \x{..} carry braces of their own.
                    val named = pattern.getOrNull(i + 1) in listOf('p', 'P', 'x', 'N') && pattern.getOrNull(i + 2) == '{'
                    i = if (named) pattern.indexOf('}', i) + 1 else i + 2
                    continue
                }
                c == '[' -> depth++
                c == ']' && depth > 0 -> depth--
                depth == 0 && (c == '{' || c == '}') -> {
                    val match = quantifier.matchAt(pattern, i) ?: return true
                    i = match.range.last + 1
                    continue
                }
            }
            i++
        }
        return false
    }

    @Test
    fun noPatternUsesABraceAndroidRejects() {
        assertTrue(hasLoneBrace("""\{(\w+)}"""))
        assertTrue(!hasLoneBrace("""\{(\w+)\}\s{2,}[{}]\p{L}"""))
        var seen = 0
        val bad = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            declaration.findAll(file.readText()).mapNotNull { match ->
                seen++
                val raw = match.groups[1]?.value
                val pattern = (raw ?: match.groups[2]!!.value.replace("\\\\", "\\"))
                    // Kotlin template parts are filled in before the expression is compiled.
                    .replace(Regex("""\$\{[^}]*\}|\$[A-Za-z_]\w*"""), "x")
                "${file.name}: $pattern".takeIf { hasLoneBrace(pattern) }
            }
        }.toList()
        assertTrue("only $seen patterns were read", seen > 50)
        assertEquals(emptyList<String>(), bad)
    }
}
