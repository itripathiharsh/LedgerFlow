package com.ledgerflow.app.guards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps "green locally" and "green in CI" the same thing: every CI job runs a step of scripts/verify.sh,
 * verify.ps1 defines the same steps, and the contribution paperwork that carries the rules exists.
 */
class CiParityGuardTest {
    private val repoRoot: File = generateSequence(SourceGuards.mainKotlinRoot.absoluteFile) { it.parentFile }
        .first { File(it, ".github/workflows/ci.yml").exists() }

    private fun read(path: String) = File(repoRoot, path).readText()

    private val steps = listOf("manifest", "schema", "android", "release", "backend")

    @Test
    fun everyCiJobRunsAVerifyStep() {
        val ci = read(".github/workflows/ci.yml")
        for (step in steps) {
            assertTrue("ci.yml must run 'bash scripts/verify.sh $step'", Regex("""scripts/verify\.sh\s+$step\b""").containsMatchIn(ci))
        }
        assertTrue("ci.yml must give the schema job a full history for the schema-immutability check", "fetch-depth: 0" in ci)
    }

    @Test
    fun verifyScriptsDefineTheSameSteps() {
        val sh = read("scripts/verify.sh")
        val ps = read("scripts/verify.ps1")
        for (step in steps) {
            assertTrue("verify.sh lacks step_$step", "step_$step()" in sh)
            assertTrue("verify.ps1 lacks Step-${step.replaceFirstChar { it.uppercase() }}", "function Step-${step.replaceFirstChar { it.uppercase() }}" in ps)
        }
        // The gradle goals must be identical, or "verify" would test something CI does not.
        val goals = listOf(
            "testDirectDebugUnitTest lintDirectDebug compilePlayStoreDebugKotlin",
            "kspDirectDebugKotlin testDirectDebugUnitTest",
            "assembleDirectRelease",
            "com.ledgerflow.app.guards.*",
        )
        for (goal in goals) {
            assertTrue("verify.sh lacks '$goal'", goal in sh)
            assertTrue("verify.ps1 lacks '$goal'", goal in ps)
        }
    }

    @Test
    fun contributionRulesAreWrittenDown() {
        val template = read(".github/pull_request_template.md")
        for (rule in listOf("regression test", "Hindi", "release")) {
            assertTrue("PR template must mention '$rule'", rule.lowercase() in template.lowercase())
        }
        assertTrue(File(repoRoot, ".github/CODEOWNERS").readText().lines().any { it.startsWith("*") })
        val guide = read("docs/ENGINEERING.md")
        for (guard in listOf("ArchitectureGuardTest", "ManifestAndSchemaGuardTest", "SyncConvergenceFuzzTest", "MoneyInvariantPropertyTest", "verify")) {
            assertTrue("docs/ENGINEERING.md must describe $guard", guard in guide)
        }
        assertEquals(true, File(repoRoot, "scripts/check-schema.sh").exists())
    }
}
