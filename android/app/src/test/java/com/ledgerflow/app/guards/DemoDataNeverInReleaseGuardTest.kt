package com.ledgerflow.app.guards

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Fake test data exists only in the debug source set; a release build gets an empty stub. */
class DemoDataNeverInReleaseGuardTest {
    private val appDir get() = SourceGuards.mainKotlinRoot.parentFile.parentFile.parentFile

    @Test
    fun theLoaderLivesOnlyInDebugAndReleaseHasAStub() {
        val main = File(appDir, "src/main/java").walkTopDown().filter { it.extension == "kt" }
        assertFalse(main.any { it.readText().contains("object DemoData") })
        val stub = File(appDir, "src/release/java/com/ledgerflow/app/dev/DemoData.kt").readText()
        assertTrue(stub.contains("const val available = false"))
        assertFalse(stub.contains("TransactionEntity"))
    }
}
