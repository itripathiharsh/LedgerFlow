package com.ledgerflow.app.guards

import java.io.File

/**
 * Source-level "architecture lint" used by the guard tests. Everything here is a pure function of source
 * text, so each rule can be proven against a planted violation (see ArchitectureGuardTest) as well as run
 * over the real tree. No Android classes, no Robolectric: the guards cost well under a second.
 */
internal object SourceGuards {
    data class Violation(val rule: String, val file: String, val line: Int, val key: String, val detail: String) {
        override fun toString() = "[$rule] $file:$line  $detail"
    }

    class Source(val path: String, val raw: String) {
        /** Comments blanked out (line numbers kept). String literals are kept. */
        val noComments: String by lazy { stripComments(raw) }

        /** Comments blanked and string contents blanked: safe for brace and parenthesis matching. */
        val code: String by lazy { blankStrings(noComments) }
        fun lineOf(index: Int): Int = 1 + raw.take(index.coerceAtMost(raw.length)).count { it == '\n' }
    }

    // ---- locating the tree -------------------------------------------------------------------------------

    private fun appDir(): File = listOf(File("."), File("app"), File("android/app"))
        .map { it.absoluteFile.normalize() }
        .first { File(it, "src/main/AndroidManifest.xml").exists() }

    val mainKotlinRoot: File get() = File(appDir(), "src/main/java")
    val manifest: File get() = File(appDir(), "src/main/AndroidManifest.xml")
    val schemasRoot: File get() = File(appDir(), "schemas")
    val testRoot: File get() = File(appDir(), "src/test/java")
    val baselineRoot: File get() = File(appDir(), "src/test/guard-baselines")

    fun mainSources(): List<Source> = mainKotlinRoot.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .map { Source(it.relativeTo(mainKotlinRoot).path.replace('\\', '/').removePrefix("com/ledgerflow/app/"), it.readText()) }
        .sortedBy { it.path }
        .toList()

    // ---- lexing helpers ----------------------------------------------------------------------------------

    /** Replaces comments with spaces, keeping newlines, and leaving string/char literals untouched. */
    fun stripComments(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            when {
                src.startsWith("\"\"\"", i) -> {
                    val end = src.indexOf("\"\"\"", i + 3).let { if (it < 0) n - 3 else it }
                    out.append(src, i, end + 3); i = end + 3
                }
                c == '"' -> {
                    var j = i + 1
                    while (j < n && src[j] != '"' && src[j] != '\n') { if (src[j] == '\\') j++; j++ }
                    val stop = minOf(j + 1, n)
                    out.append(src, i, stop); i = stop
                }
                c == '\'' && i + 2 < n -> {
                    var j = i + 1
                    if (src[j] == '\\') j++
                    j++
                    if (j < n && src[j] == '\'') { out.append(src, i, j + 1); i = j + 1 } else { out.append(c); i++ }
                }
                src.startsWith("//", i) -> {
                    while (i < n && src[i] != '\n') { out.append(' '); i++ }
                }
                src.startsWith("/*", i) -> {
                    var depth = 0
                    while (i < n) {
                        if (src.startsWith("/*", i)) { depth++; out.append("  "); i += 2 }
                        else if (src.startsWith("*/", i)) { depth--; out.append("  "); i += 2; if (depth == 0) break }
                        else { out.append(if (src[i] == '\n') '\n' else ' '); i++ }
                    }
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    /** Keeps the quotes but blanks what is inside every string literal (same length, newlines kept). */
    fun blankStrings(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            when {
                src.startsWith("\"\"\"", i) -> {
                    val end = src.indexOf("\"\"\"", i + 3).let { if (it < 0) n - 3 else it }
                    out.append("\"\"\"")
                    for (k in i + 3 until end) out.append(if (src[k] == '\n') '\n' else ' ')
                    out.append("\"\"\""); i = end + 3
                }
                c == '"' -> {
                    var j = i + 1
                    out.append('"')
                    while (j < n && src[j] != '"' && src[j] != '\n') {
                        if (src[j] == '\\') { out.append(' '); j++ }
                        out.append(' '); j++
                    }
                    if (j < n && src[j] == '"') { out.append('"'); j++ }
                    i = j
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    /** Index just past the group opened at [open] ('(' or '{'), or -1. [code] must have its strings blanked. */
    fun matching(code: String, open: Int): Int {
        val o = code[open]
        val c = if (o == '(') ')' else if (o == '{') '}' else error("not an opener")
        var depth = 0
        for (i in open until code.length) {
            if (code[i] == o) depth++ else if (code[i] == c) { depth--; if (depth == 0) return i + 1 }
        }
        return -1
    }

    /** Splits [args] on commas that are not nested inside brackets, braces or parentheses. */
    fun topLevelArgs(args: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var inString = false
        val cur = StringBuilder()
        var i = 0
        while (i < args.length) {
            val ch = args[i]
            if (inString) {
                cur.append(ch)
                if (ch == '\\' && i + 1 < args.length) { cur.append(args[i + 1]); i++ } else if (ch == '"') inString = false
            } else when (ch) {
                '"' -> { inString = true; cur.append(ch) }
                '(', '[', '{' -> { depth++; cur.append(ch) }
                ')', ']', '}' -> { depth--; cur.append(ch) }
                ',' -> if (depth == 0) { parts += cur.toString().trim(); cur.setLength(0) } else cur.append(ch)
                else -> cur.append(ch)
            }
            i++
        }
        if (cur.isNotBlank()) parts += cur.toString().trim()
        return parts
    }

    // ---- function extraction -----------------------------------------------------------------------------

    class Fn(val name: String, val start: Int, val bodyStart: Int, val end: Int, val signature: String)

    private val fnHead = Regex("""(?m)^[ \t]*(?:@\w+(?:\([^)]*\))?[ \t]+)*(?:(?:private|internal|public|protected|override|suspend|inline|open|operator|tailrec)\s+)*fun\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?(\w+)\s*\(""")

    fun functions(src: Source): List<Fn> {
        val code = src.code
        val out = mutableListOf<Fn>()
        for (m in fnHead.findAll(code)) {
            val open = m.range.last
            val afterParams = matching(code, open)
            if (afterParams < 0) continue
            var i = afterParams
            // Skip a return type, then find '{' (block body) or '=' (expression body).
            while (i < code.length && code[i] != '{' && code[i] != '=' && code[i] != '\n') i++
            if (i >= code.length) continue
            if (code[i] == '\n') {
                // The body may start on the next line.
                var j = i
                while (j < code.length && code[j].isWhitespace()) j++
                if (j < code.length && (code[j] == '{' || code[j] == '=')) i = j else continue
            }
            val end = if (code[i] == '{') matching(code, i) else expressionEnd(code, i)
            if (end < 0) continue
            out += Fn(m.groupValues[1], m.range.first, i, end, code.substring(m.range.first, afterParams))
        }
        return out
    }

    private fun expressionEnd(code: String, eq: Int): Int {
        var depth = 0
        var i = eq + 1
        while (i < code.length) {
            val c = code[i]
            if (c == '(' || c == '{' || c == '[') depth++
            else if (c == ')' || c == '}' || c == ']') depth--
            else if (c == '\n' && depth <= 0) {
                var j = i + 1
                while (j < code.length && (code[j] == ' ' || code[j] == '\t')) j++
                val rest = code.substring(j, minOf(code.length, j + 3))
                val prev = code.substring(eq + 1, i).trimEnd()
                val continues = rest.startsWith(".") || rest.startsWith("?:") || rest.startsWith("&&") || rest.startsWith("||") ||
                    rest.startsWith("+") || prev.endsWith("&&") || prev.endsWith("||") || prev.endsWith("+") || prev.endsWith("=") || prev.endsWith("->")
                if (!continues) return i
            }
            i++
        }
        return code.length
    }

    // ---- rule 1: English literals that reach the user without tr() -----------------------------------------

    private val literalTriggers = listOf(
        // A named message / description / status given a literal directly or as the start of an expression.
        Regex("""\b(?:message|statusMessage\.value|_statusMessage\.value|contentDescription|errorMessage|errorText)\s*=(?!=)\s*"""),
        Regex("""\bText\(\s*(?:text\s*=\s*)?"""),
        Regex("""\.(?:setContentTitle|setContentText|setSubText|setTicker|setBigContentTitle|setSummaryText)\(\s*"""),
        Regex("""\bToast\.makeText\([^\n]*?,\s*"""),
        Regex("""\.setTextViewText\([^,\n]+,\s*"""),
        Regex("""\.setContentDescription\([^,\n]+,\s*"""),
    )
    private val templateOrEscape = Regex("""\$\{[^}]*}|\$\w+|\\.""")
    private val visibleWord = Regex("""[A-Za-z]{3,}""")

    /** Literals shown to the user that are not wrapped in tr(...) (or stringResource, which never appears in a literal). */
    fun untranslatedLiterals(src: Source): List<Violation> {
        val text = src.noComments
        val found = LinkedHashMap<Int, Violation>()
        for (trigger in literalTriggers) {
            for (m in trigger.findAll(text)) {
                val from = m.range.last + 1
                val to = expressionEndForLiteral(text, from)
                var i = from
                while (i < to) {
                    if (text[i] == '"' && !text.startsWith("\"\"\"", i)) {
                        var j = i + 1
                        while (j < to && text[j] != '"') { if (text[j] == '\\') j++; j++ }
                        val literal = text.substring(i + 1, minOf(j, to))
                        val before = text.substring(maxOf(0, i - 12), i).trimEnd()
                        val wrapped = before.endsWith("tr(") || before.endsWith("countOf(") || before.endsWith("stringResource(") ||
                            insideTranslatingCall(text, i, from) || comparisonOperand.containsMatchIn(before)
                        val visible = templateOrEscape.replace(literal, " ")
                        if (!wrapped && visibleWord.containsMatchIn(visible) && !isCodeToken(literal)) {
                            found.putIfAbsent(
                                i, Violation("i18n", src.path, src.lineOf(i), "${src.path}|${literal.take(60)}", "English literal not wrapped in tr(): \"${literal.take(60)}\""),
                            )
                        }
                        i = j + 1
                    } else i++
                }
            }
        }
        return found.values.toList()
    }

    private val comparisonOperand = Regex("""(==|!=|equals\(|contains\(|startsWith\(|endsWith\()$""")

    /** Enum codes (PAUSED, JPY), date patterns (d MMM yyyy), single lowercase words (ids, routes): not prose. */
    private fun isCodeToken(literal: String): Boolean {
        val plain = templateOrEscape.replace(literal, " ").trim()
        return (!plain.any { it.isLowerCase() } && plain.any { it.isLetter() }) ||
            Regex("""^[dMyHhmsaE:, \-./]+$""").matches(plain) ||
            Regex("""^[a-z_]+$""").matches(plain)
    }

    private val translatingCalls = setOf("tr", "countOf", "stringResource", "trPlural")

    /** True when the literal at [index] is an argument (at any depth) of tr(...) or countOf(...), looking back to [limit]. */
    private fun insideTranslatingCall(text: String, index: Int, limit: Int): Boolean {
        var depth = 0
        var i = index - 1
        while (i >= limit) {
            val c = text[i]
            if (c == ')') {
                depth++
            } else if (c == '(') {
                if (depth == 0) {
                    var j = i - 1
                    while (j >= limit && (text[j].isLetterOrDigit() || text[j] == '_')) j--
                    if (text.substring(j + 1, i) in translatingCalls) return true
                } else {
                    depth--
                }
            }
            i--
        }
        return false
    }

    /** The rest of the expression a literal trigger started: up to the end of the statement (continuations included). */
    private fun expressionEndForLiteral(text: String, from: Int): Int {
        var depth = 0
        var i = from
        while (i < text.length) {
            val c = text[i]
            if (c == '"') {
                i++
                while (i < text.length && text[i] != '"' && text[i] != '\n') { if (text[i] == '\\') i++; i++ }
            } else if (c == '(' || c == '{' || c == '[') depth++
            else if (c == ')' || c == '}' || c == ']') { depth--; if (depth < 0) return i }
            else if (c == '\n' && depth <= 0) {
                val prev = text.substring(from, i).trimEnd()
                var j = i + 1
                while (j < text.length && (text[j] == ' ' || text[j] == '\t')) j++
                if (!(prev.endsWith("+") || prev.endsWith("else") || prev.endsWith("->") || text.startsWith("+", j) || text.startsWith("else", j))) return i
            }
            i++
        }
        return text.length
    }

    // ---- rule 2: floating-point money --------------------------------------------------------------------

    /** Names that carry an amount of money. A `Double`/`Float` typed one is always wrong: money is Long minor units. */
    private val moneyName = Regex("""(?i)(minor|amount|balance|price|limit|salary|principal|emi|networth|fee|cost)""")
    private val floatDecl = Regex("""\b(?:val|var)\s+(\w+)\s*(?::\s*(?:Double|Float)\b\??|=\s*[^\n]*?\.(?:toDouble|toFloat)\(\))""")
    private val floatParam = Regex("""(?<![\w.])(\w+)\s*:\s*(?:Double|Float)\??\s*[,)=]""")

    /** Declarations of money-named values typed Double/Float. [allow] holds names that are not money (quantity, rate...). */
    fun floatMoney(src: Source, allow: Set<String> = emptySet()): List<Violation> {
        val out = mutableListOf<Violation>()
        for (regex in listOf(floatDecl, floatParam)) {
            for (m in regex.findAll(src.code)) {
                val name = m.groupValues[1]
                if (name in allow || !moneyName.containsMatchIn(name)) continue
                // "...Pct", "...Ratio" are derived percentages, never stored amounts.
                if (Regex("""(?i)(pct|percent|ratio|rate|share|fraction|weight)""").containsMatchIn(name)) continue
                val line = src.lineOf(m.range.first)
                out += Violation("float-money", src.path, line, "${src.path}|$name", "'$name' holds money as Double/Float; amounts must be Long minor units")
            }
        }
        return out
    }

    /** Per-file count of floating-point mentions (Double, Float, toDouble, toFloat): ratcheted so it never grows. */
    fun floatTokenCount(src: Source): Int =
        Regex("""\b(?:Double|Float)\b|\.toDouble\(\)|\.toFloat\(\)|\.toDoubleOrNull\(\)""").findAll(src.code).count()

    // ---- rule 3: multi-table writes inside one transaction ------------------------------------------------

    private val daoWrite = Regex(
        """(\w+Dao)\(\)\s*\.\s*(?:upsert|insert|update|delete|softDelete|mark|adjust|set|clear|reassign|apply|replace|remove|move)\w*\(""",
    )

    /** Ranges of `withTransaction { ... }` / `runInTransaction { ... }` blocks in a file. */
    private fun transactionBlocks(src: Source): List<IntRange> =
        Regex("""\b(?:withTransaction|runInTransaction)\b[^{\n]*\{""").findAll(src.code).map {
            val open = it.range.last
            val end = matching(src.code, open)
            open until (if (end < 0) src.code.length else end)
        }.toList()

    /**
     * A private helper is safe when every call to it sits inside a transaction block of the same file, or inside
     * another private helper that is itself only reached from transactions (followed up to a few levels).
     */
    private fun onlyCalledInsideTransactions(src: Source, fn: Fn, depth: Int = 0): Boolean {
        val modifiers = src.code.substring(fn.start, fn.bodyStart).substringBefore("fun ")
        if (!Regex("""\b(private|internal)\b""").containsMatchIn(modifiers) || depth > 4) return false
        val blocks = transactionBlocks(src)
        val fns = functions(src)
        val calls = Regex("""\b${Regex.escape(fn.name)}\s*\(""").findAll(src.code)
            .filter { it.range.first !in fn.start..fn.bodyStart }.toList()
        if (calls.isEmpty()) return false
        return calls.all { call ->
            blocks.any { call.range.first in it } || fns.filter { it.start <= call.range.first && call.range.first < it.end }
                .minByOrNull { it.end - it.start }
                ?.let { caller -> caller !== fn && onlyCalledInsideTransactions(src, caller, depth + 1) } == true
        }
    }

    /** Functions that write through two or more different DAOs without a Room transaction around them. */
    fun unprotectedMultiTableWrites(src: Source): List<Violation> {
        val out = mutableListOf<Violation>()
        for (fn in functions(src)) {
            val body = src.code.substring(fn.bodyStart, fn.end)
            val daos = daoWrite.findAll(body).map { it.groupValues[1] }.toSet()
            if (daos.size < 2) continue
            val head = src.code.substring(maxOf(0, fn.start - 80), fn.start)
            val safe = "withTransaction" in body || "runInTransaction" in body || "@Transaction" in head ||
                "@Transaction" in src.code.substring(fn.start, minOf(fn.start + 40, fn.end))
            if (!safe && !onlyCalledInsideTransactions(src, fn)) {
                out += Violation(
                    "multi-table-tx", src.path, src.lineOf(fn.start), "${src.path}|${fn.name}",
                    "fun ${fn.name} writes ${daos.sorted()} outside withTransaction",
                )
            }
        }
        return out
    }

    private val layersBelowDataLayer = listOf("ui/", "widget/", "notify/", "service/", "work/", "update/", "security/")
    private val moneyDaoWrite = Regex("""(?:transactionDao\(\)\s*\.\s*(?:upsert|insert|softDelete|delete|reassign)\w*\(|accountDao\(\)\s*\.\s*adjustBalance\()""")

    /** Money-moving DAO calls are only legal inside data/ (the *Atomic functions); screens and receivers must call those. */
    fun moneyWritesOutsideDataLayer(src: Source): List<Violation> {
        if (layersBelowDataLayer.none { src.path.startsWith(it) }) return emptyList()
        return moneyDaoWrite.findAll(src.code).map {
            Violation("money-write-layer", src.path, src.lineOf(it.range.first), "${src.path}|${it.value.take(40)}", "money DAO write '${it.value}' outside the data layer; use a *Atomic function")
        }.toList()
    }

    // ---- rule 4: coroutines launched from a ViewModel ------------------------------------------------------

    fun unsafeViewModelScopes(src: Source): List<Violation> {
        if (!Regex("""class\s+\w+\s*\([^)]*\)\s*:\s*(?:Android)?ViewModel\(""").containsMatchIn(src.code)) return emptyList()
        val out = mutableListOf<Violation>()
        fun flag(regex: Regex, why: String) = regex.findAll(src.code).forEach {
            out += Violation("viewmodel-scope", src.path, src.lineOf(it.range.first), "${src.path}|${it.value}", why)
        }
        flag(Regex("""\bGlobalScope\b"""), "GlobalScope escapes the ViewModel's lifecycle and error handler")
        flag(Regex("""\bCoroutineScope\s*\("""), "a hand-made CoroutineScope has no uncaught-exception handler; use viewModelScope")
        flag(Regex("""\bMainScope\s*\("""), "MainScope() has no uncaught-exception handler; use viewModelScope")
        flag(Regex("""import\s+androidx\.lifecycle\.viewModelScope\s*$""", RegexOption.MULTILINE), "import the lifecycle viewModelScope under an alias and wrap it with withUiErrorHandler")
        val shadow = Regex("""private\s+val\s+viewModelScope\s*:\s*CoroutineScope\s*\n?\s*get\(\)\s*=\s*[^\n]*withUiErrorHandler""")
        val usesIt = Regex("""\bviewModelScope\.launch\b""").containsMatchIn(src.code)
        if (usesIt && !shadow.containsMatchIn(src.code)) {
            out += Violation("viewmodel-scope", src.path, 1, "${src.path}|viewModelScope", "viewModelScope.launch is used but no crash-safe 'viewModelScope' member (withUiErrorHandler) is declared")
        }
        // The raw lifecycle scope may only appear once: inside that wrapper.
        val nonImport = src.code.lines().filterNot { it.trimStart().startsWith("import ") }.joinToString("\n")
        val raw = Regex("""\blifecycleViewModelScope\b""").findAll(nonImport).count()
        if (raw > 1) {
            out += Violation("viewmodel-scope", src.path, 1, "${src.path}|lifecycleViewModelScope", "lifecycleViewModelScope is used outside the crash-safe wrapper")
        }
        return out
    }

    // ---- rule 5: PendingIntents ----------------------------------------------------------------------------

    private val pendingCall = Regex("""PendingIntent\.(?:getActivity|getActivities|getBroadcast|getService|getForegroundService)\s*\(""")
    private val widgetIdName = Regex("""\b(appWidgetId|widgetId)\b""")

    fun pendingIntentProblems(src: Source): List<Violation> {
        val out = mutableListOf<Violation>()
        val fns = functions(src)
        for (m in pendingCall.findAll(src.code)) {
            val open = m.range.last
            val end = matching(src.code, open)
            if (end < 0) continue
            val line = src.lineOf(m.range.first)
            // Use the comment-free text with strings so extras/flags are visible.
            val args = topLevelArgs(src.noComments.substring(open + 1, end - 1))
            if (args.size < 4) {
                out += Violation("pending-intent", src.path, line, "${src.path}|args@$line", "PendingIntent call without an explicit flags argument")
                continue
            }
            val flags = args[3]
            val decided = Regex("""FLAG_(?:IMMUTABLE|MUTABLE)""").containsMatchIn(flags) ||
                (Regex("""^\w+$""").matches(flags) &&
                    Regex("""(?s)\b(?:val|var)\s+${Regex.escape(flags)}\b[^\n]*(?:\n[^\n]*){0,6}?FLAG_(?:IMMUTABLE|MUTABLE)""").containsMatchIn(src.noComments))
            if (!decided) {
                out += Violation("pending-intent", src.path, line, "${src.path}|flags@$line", "PendingIntent flags '$flags' do not choose FLAG_IMMUTABLE or FLAG_MUTABLE")
            }
            val requestCode = args[1]
            if (Regex("""^-?\d+$""").matches(requestCode)) {
                out += Violation("pending-intent", src.path, line, "${src.path}|code@$line", "literal request code $requestCode; use a named REQ_* constant (or one derived from the widget id)")
            }
            // Widgets: PendingIntents that differ only by the widget id must not share a request code.
            val fn = fns.filter { it.start <= m.range.first && m.range.first < it.end }.minByOrNull { it.end - it.start }
            if (fn != null && widgetIdName.containsMatchIn(fn.signature)) {
                val usesWidgetId = widgetIdName.containsMatchIn(args.getOrElse(2) { "" })
                if (usesWidgetId && !widgetIdName.containsMatchIn(requestCode)) {
                    out += Violation("pending-intent", src.path, line, "${src.path}|widget@$line", "request code '$requestCode' does not include the widget id although the intent does; two widgets would share one PendingIntent")
                }
            }
        }
        return out
    }

    /** Two REQ_* constants with the same value in different places make unrelated PendingIntents overwrite each other. */
    fun duplicateRequestCodes(all: List<Source>): List<Violation> {
        val decl = Regex("""\bval\s+(REQ_\w+)\s*=\s*(\d+)""")
        val byValue = LinkedHashMap<String, MutableList<Pair<String, Source>>>()
        for (s in all) for (m in decl.findAll(s.code)) byValue.getOrPut(m.groupValues[2]) { mutableListOf() } += m.groupValues[1] to s
        return byValue.filterValues { it.map { p -> p.first }.distinct().size > 1 }.flatMap { (value, list) ->
            list.map { (name, s) -> Violation("pending-intent", s.path, 1, "${s.path}|$name", "request code $value is shared by ${list.map { it.first }.distinct()}") }
        }
    }

    // ---- baseline (ratchet) support -------------------------------------------------------------------------

    /**
     * Existing violations are listed in a baseline file and tolerated; anything not in the baseline fails.
     * A fixed violation can simply be deleted from the file. Set GUARD_WRITE_BASELINE=1 to regenerate.
     */
    fun loadBaseline(name: String): Map<String, Int> {
        val file = File(baselineRoot, name)
        if (!file.exists()) return emptyMap()
        return file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            .groupingBy { it }.eachCount()
    }

    fun writeBaseline(name: String, header: String, keys: List<String>) {
        baselineRoot.mkdirs()
        File(baselineRoot, name).writeText(
            header.lines().joinToString("\n") { "# $it" } + "\n" + keys.sorted().joinToString("\n") + "\n",
        )
    }

    /** Violations that are not covered by the baseline (each baseline line forgives one occurrence). */
    fun newViolations(name: String, header: String, all: List<Violation>): List<Violation> {
        if (System.getenv("GUARD_WRITE_BASELINE") == "1") {
            writeBaseline(name, header, all.map { it.key })
            return emptyList()
        }
        val allowance = loadBaseline(name).toMutableMap()
        return all.filter { v ->
            val left = allowance[v.key] ?: 0
            if (left > 0) { allowance[v.key] = left - 1; false } else true
        }
    }
}
