package com.ledgerflow.app.guards

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Ads are a test-build experiment only; the release people install must never show or start them. */
class AdsNeverInReleaseGuardTest {
    private val gradle get() = File(SourceGuards.mainKotlinRoot.parentFile.parentFile.parentFile, "build.gradle.kts").readText()
    private val gate get() = File(SourceGuards.mainKotlinRoot, "com/ledgerflow/app/ui/ads/OnlineAdBanner.kt").readText()

    @Test
    fun releaseCompilesInNoAdUnit() {
        val release = gradle.substringAfter("release {").substringBefore("debug {")
        assertTrue(Regex("""ADMOB_BANNER_UNIT_ID",\s*"\\"\\""""").containsMatchIn(release))
    }

    @Test
    fun theGateRefusesAdsOutsideDebugBuilds() {
        assertTrue(gate.contains("if (!BuildConfig.DEBUG) return false"))
    }
}
