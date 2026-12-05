package com.ledgerflow.app.guards

import com.ledgerflow.app.guards.SourceGuards.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Architecture guards over the real source tree, plus a planted-violation proof for every rule.
 *
 * The real-tree tests use a baseline (src/test/guard-baselines): problems that existed when the guard was
 * introduced are tolerated, anything new fails. Fix an old one and delete its line. Rules with no
 * baseline are strict. Regenerate with GUARD_WRITE_BASELINE=1 only after a reviewer agrees the new entry is
 * unavoidable. See docs/ENGINEERING.md.
 */
class ArchitectureGuardTest {
    private val sources by lazy { SourceGuards.mainSources() }

    private fun fail(rule: String, how: String, v: List<SourceGuards.Violation>) {
        assertTrue(
            "$rule: ${v.size} new violation(s). $how\n" + v.joinToString("\n") { "  $it" },
            v.isEmpty(),
        )
    }

    private fun src(path: String, text: String) = Source(path, text)

    // ===== 1. user-visible English must go through tr() ================================================

    @Test
    fun noNewUntranslatedUserVisibleLiterals() {
        val all = sources.filterNot { it.path.startsWith("i18n/") }.flatMap { SourceGuards.untranslatedLiterals(it) }
        val fresh = SourceGuards.newViolations(
            "i18n-literals.txt",
            "English literals that reach the user without tr(). Existing ones, tolerated until fixed.\nEach line: <file>|<literal>. Delete a line when you wrap the literal in tr() and add its Hindi to hi.tsv.",
            all,
        )
        fail("i18n", "Wrap the text in tr(\"...\") and add the Hindi to assets/i18n/hi.tsv (TranslationTest then checks it).", fresh)
    }

    @Test
    fun i18nRuleCatchesPlantedLiterals() {
        val planted = src(
            "data/Planted.kt",
            """
            fun a() = Result(success = false, message = "Could not reach the server")
            fun b() { _statusMessage.value = "Saved your changes" }
            @Composable fun c() { Text("Delete everything now") }
            fun d(v: RemoteViews) { v.setTextViewText(R.id.title, "Spent this month") }
            fun e(n: NotificationCompat.Builder) { n.setContentTitle("Update ready") }
            fun f() = Out(message = if (ok) "All good here" else "Something broke")
            """.trimIndent(),
        )
        val found = SourceGuards.untranslatedLiterals(planted)
        assertEquals(found.joinToString("\n"), 7, found.size)
    }

    @Test
    fun i18nRuleAllowsWrappedAndNonWordLiterals() {
        val clean = src(
            "ui/Clean.kt",
            """
            fun a() = Result(message = tr("Could not reach the server"))
            fun b() { _statusMessage.value = tr("Saved %s", name) }
            @Composable fun c() { Text("OK"); Text("${'$'}count"); Text(tr("Delete")); Text("• ${'$'}line") }
            // message = "a comment is not a literal"
            fun d() = Out(message = "${'$'}label")
            """.trimIndent(),
        )
        assertEquals(emptyList<SourceGuards.Violation>(), SourceGuards.untranslatedLiterals(clean))
    }

    // ===== 2. no floating-point money ===================================================================

    /** Not money: counts of units and conversion rates. */
    private val notMoney = setOf("quantity", "quantityValue", "usdRate", "rate")

    @Test
    fun moneyIsNeverDoubleOrFloat() {
        val v = sources.filterNot { it.path.startsWith("ui/") }.flatMap { SourceGuards.floatMoney(it, notMoney) }
        val fresh = SourceGuards.newViolations(
            "float-money.txt", "Money-named values typed Double/Float. Amounts are Long minor units.", v,
        )
        fail("float-money", "Keep amounts as Long minor units (see FinanceMath/FxConverter for the rounding helpers).", fresh)
    }

    @Test
    fun entitiesNeverHoldFloatingPointMoney() {
        val entities = sources.single { it.path == "data/local/Entities.kt" }
        val floats = Regex("""val\s+(\w+)\s*:\s*(?:Double|Float)""").findAll(entities.code).map { it.groupValues[1] }.toSet()
        // quantity = how many shares/units, never an amount of money.
        assertEquals("Only unit quantities may be fractional in a stored row", setOf("quantity", "quantityValue"), floats)
    }

    @Test
    fun floatingPointUseDoesNotGrowInDomainAndDataCode() {
        val counts = sources.filterNot { it.path.startsWith("ui/") || it.path.startsWith("i18n/") }
            .associate { it.path to SourceGuards.floatTokenCount(it) }.filterValues { it > 0 }
        val baseline = SourceGuards.loadBaseline("float-usage.txt")
        if (System.getenv("GUARD_WRITE_BASELINE") == "1") {
            SourceGuards.writeBaseline(
                "float-usage.txt",
                "Per-file count of Double/Float mentions outside ui/. May only go down.\nEach line is '<file>|<count>'.",
                counts.map { "${it.key}|${it.value}" },
            )
            return
        }
        val limit = baseline.keys.associate { it.substringBeforeLast('|') to it.substringAfterLast('|').toInt() }
        val grew = counts.filter { (file, n) -> n > (limit[file] ?: 0) }
            .map { (file, n) -> "  $file: $n Double/Float mentions, baseline ${limit[file] ?: 0}" }
        assertTrue(
            "Double/Float use grew. Amounts must stay Long minor units; ratios and percentages may use Float but justify it, " +
                "then lower or raise the baseline in guard-baselines/float-usage.txt in review:\n" + grew.joinToString("\n"),
            grew.isEmpty(),
        )
    }

    @Test
    fun floatMoneyRuleCatchesPlantedViolations() {
        val planted = src(
            "domain/Planted.kt",
            """
            data class Row(val amountMinor: Double, val label: String)
            fun total(prices: List<Long>): Double { val totalPrice = prices.sum().toDouble(); return totalPrice }
            fun pay(balance: Float, rate: Double) {}
            val savedPct: Double = 1.0
            """.trimIndent(),
        )
        val names = SourceGuards.floatMoney(planted, notMoney).map { it.key.substringAfter('|') }.toSet()
        assertEquals(setOf("amountMinor", "totalPrice", "balance"), names)
    }

    // ===== 3. multi-table writes need a transaction =====================================================

    @Test
    fun multiTableWritesAreInsideATransaction() {
        val v = sources.flatMap { SourceGuards.unprotectedMultiTableWrites(it) }
        val fresh = SourceGuards.newViolations(
            "multi-table-writes.txt",
            "Functions writing through two or more DAOs without withTransaction. Each line: <file>|<function>.\nPrefer moving the work into a *Atomic function in data/local.",
            v,
        )
        fail("multi-table-tx", "Wrap the writes in db.withTransaction { } (or call/extend a *Atomic function in data/local).", fresh)
    }

    @Test
    fun screensAndReceiversNeverWriteMoneyDirectly() {
        val v = sources.flatMap { SourceGuards.moneyWritesOutsideDataLayer(it) }
        val fresh = SourceGuards.newViolations(
            "money-write-layer.txt", "Direct transaction/balance DAO writes outside data/. Should stay empty.", v,
        )
        fail("money-write-layer", "Call recordTransactionAtomic / softDeleteTransactionAtomic / confirmOrUpdateTransactionAtomic instead.", fresh)
    }

    @Test
    fun transactionRulesCatchPlantedViolations() {
        val planted = src(
            "ui/PlantedVm.kt",
            """
            class Vm {
                fun transferBad(db: LedgerDatabase) {
                    db.accountDao().upsert(a)
                    db.transactionDao().upsert(t)
                }
                suspend fun transferGood(db: LedgerDatabase) = db.withTransaction {
                    db.accountDao().upsert(a)
                    db.transactionDao().upsert(t)
                }
                @Transaction
                fun annotated(db: LedgerDatabase) {
                    db.debtDao().upsert(d); db.goalDao().upsert(g)
                }
                fun single(db: LedgerDatabase) { db.budgetDao().upsert(b) }
            }
            """.trimIndent(),
        )
        val multi = SourceGuards.unprotectedMultiTableWrites(planted)
        assertEquals(multi.joinToString("\n"), listOf("transferBad"), multi.map { it.key.substringAfter('|') })
        assertEquals(2, SourceGuards.moneyWritesOutsideDataLayer(planted).size) // both transactionDao().upsert calls: screens must use *Atomic, even inside a transaction
        assertEquals(0, SourceGuards.moneyWritesOutsideDataLayer(src("data/local/Ok.kt", "fun f() { db.transactionDao().upsert(t) }")).size)
    }

    // ===== 4. ViewModel coroutines go through the crash-safe scope =======================================

    @Test
    fun viewModelsLaunchOnlyOnTheSafeScope() {
        val v = sources.flatMap { SourceGuards.unsafeViewModelScopes(it) }
        fail("viewmodel-scope", "Use viewModelScope.launch inside LedgerViewModel (it is the withUiErrorHandler-wrapped member).", v)
        assertTrue("LedgerViewModel not found", sources.any { it.path == "ui/LedgerViewModel.kt" })
    }

    @Test
    fun viewModelScopeRuleCatchesPlantedViolations() {
        val unsafe = src(
            "ui/OtherViewModel.kt",
            """
            import androidx.lifecycle.viewModelScope
            class OtherViewModel(app: Application) : AndroidViewModel(app) {
                fun a() { viewModelScope.launch { db.write() } }
                fun b() { GlobalScope.launch { db.write() } }
                fun c() { CoroutineScope(Dispatchers.IO).launch { db.write() } }
            }
            """.trimIndent(),
        )
        val kinds = SourceGuards.unsafeViewModelScopes(unsafe).map { it.detail.substringBefore(' ') }
        assertTrue(kinds.toString(), kinds.size >= 4)
        val safe = src(
            "ui/GoodViewModel.kt",
            """
            import androidx.lifecycle.viewModelScope as lifecycleViewModelScope
            class GoodViewModel(app: Application) : AndroidViewModel(app) {
                private val viewModelScope: CoroutineScope
                    get() = lifecycleViewModelScope.withUiErrorHandler { e -> log(e) }
                fun a() { viewModelScope.launch { db.write() } }
            }
            """.trimIndent(),
        )
        assertEquals(emptyList<SourceGuards.Violation>(), SourceGuards.unsafeViewModelScopes(safe))
    }

    // ===== 5. PendingIntents ===============================================================================

    @Test
    fun everyPendingIntentDecidesMutabilityAndHasADistinctRequestCode() {
        val v = sources.flatMap { SourceGuards.pendingIntentProblems(it) } + SourceGuards.duplicateRequestCodes(sources)
        val fresh = SourceGuards.newViolations("pending-intents.txt", "PendingIntent problems. Should stay empty.", v)
        fail("pending-intent", "Pass FLAG_IMMUTABLE (or FLAG_MUTABLE with a reason) and a unique, named request code.", fresh)
    }

    @Test
    fun pendingIntentRuleCatchesPlantedViolations() {
        val planted = src(
            "widget/PlantedWidget.kt",
            """
            const val REQ_A = 10
            const val REQ_B = 10
            fun render(context: Context, appWidgetId: Int) {
                val noFlags = PendingIntent.getBroadcast(context, REQ_A, Intent(context, X::class.java), PendingIntent.FLAG_UPDATE_CURRENT)
                val literal = PendingIntent.getActivity(context, 7, Intent(context, X::class.java), PendingIntent.FLAG_IMMUTABLE)
                val shared = PendingIntent.getBroadcast(
                    context,
                    REQ_A,
                    Intent(context, X::class.java).putExtra("id", appWidgetId),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val fine = PendingIntent.getBroadcast(
                    context,
                    REQ_A + appWidgetId,
                    Intent(context, X::class.java).putExtra("id", appWidgetId),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            """.trimIndent(),
        )
        val kinds = SourceGuards.pendingIntentProblems(planted).map { it.key.substringAfter('|').substringBefore('@') }
        assertEquals(listOf("flags", "code", "widget"), kinds)
        assertEquals(2, SourceGuards.duplicateRequestCodes(listOf(planted)).size)
    }

    // ===== helper sanity ====================================================================================

    @Test
    fun scannerSurvivesCommentsAndStringsThatLookLikeCode() {
        val tricky = src(
            "domain/Tricky.kt",
            """
            /* fun fake() { db.accountDao().upsert(a); db.debtDao().upsert(b) } */
            // message = "not visible"
            fun real() { val s = "db.accountDao().upsert(a) db.debtDao().upsert(b) {"; db.budgetDao().upsert(x) }
            """.trimIndent(),
        )
        assertEquals(emptyList<SourceGuards.Violation>(), SourceGuards.unprotectedMultiTableWrites(tricky))
        assertEquals(emptyList<SourceGuards.Violation>(), SourceGuards.untranslatedLiterals(tricky))
        assertEquals(listOf("real"), SourceGuards.functions(tricky).map { it.name })
    }
}
