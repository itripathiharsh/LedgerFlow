package com.ledgerflow.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.domain.AppUpdatePolicy
import com.ledgerflow.app.domain.EligibilityResult
import com.ledgerflow.app.domain.UpdateManifest
import com.ledgerflow.app.security.AppLockController
import com.ledgerflow.app.security.AppLockPolicy
import com.ledgerflow.app.security.LockChange
import com.ledgerflow.app.security.PinAttempt
import com.ledgerflow.app.security.VaultCryptoEngine
import com.ledgerflow.app.security.VaultSessionState
import com.ledgerflow.app.security.VaultStore
import com.ledgerflow.app.update.AppReplacedReceiver
import com.ledgerflow.app.update.AppUpdateManager
import com.ledgerflow.app.update.UpdateCheckOutcome
import com.ledgerflow.app.update.UpdateInstallProgress
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.security.Key
import java.security.Security
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.xml.parsers.DocumentBuilderFactory

private const val PIN_HEX_A = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
private const val PIN_HEX_B = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"

/** Pure rules: no Android needed. */
class SecurityPolicyTest {
    @Test
    fun relockFollowsTheAutoLockTimeWhenTheAppWasLeft() {
        assertTrue(AppLockPolicy.shouldRelock(true, 10, backgroundedAtMs = 1_000, nowMs = 11_000))
        assertFalse(AppLockPolicy.shouldRelock(true, 10, backgroundedAtMs = 1_000, nowMs = 10_999))
        assertFalse(AppLockPolicy.shouldRelock(false, 0, backgroundedAtMs = 1_000, nowMs = 99_000))
        // Never left (recreate): nothing to re-lock for, even with "Immediately".
        assertFalse(AppLockPolicy.shouldRelock(true, 0, backgroundedAtMs = 0, nowMs = 99_000))
    }

    /** UX-04: a trip to the file picker or share sheet that the app itself opened is not a reason to lock. */
    @Test
    fun aTripToASystemScreenTheAppOpenedGetsAGracePeriod() {
        val left = 100_000L
        // Opened 1 s before the app stopped, back after 60 s, auto-lock "Immediately": stays unlocked.
        assertFalse(AppLockPolicy.shouldRelock(true, 0, left, left + 60_000, externalLaunchAtMs = left - 1_000))
        // Back after more than the grace period: locks.
        assertTrue(
            AppLockPolicy.shouldRelock(true, 0, left, left + AppLockPolicy.EXTERNAL_TRIP_GRACE_MS, externalLaunchAtMs = left - 1_000),
        )
        // A launch long before leaving (not the reason for leaving) does not extend anything.
        assertTrue(AppLockPolicy.shouldRelock(true, 10, left, left + 30_000, externalLaunchAtMs = left - 60_000))
        // A launch recorded after the app stopped cannot be the cause either.
        assertTrue(AppLockPolicy.shouldRelock(true, 0, left, left + 30_000, externalLaunchAtMs = left + 5))
    }

    @Test
    fun reauthenticationIsShortLived() {
        assertTrue(AppLockPolicy.reauthStillValid(1_000, 1_000 + AppLockPolicy.REAUTH_WINDOW_MS))
        assertFalse(AppLockPolicy.reauthStillValid(1_000, 1_001 + AppLockPolicy.REAUTH_WINDOW_MS))
        assertFalse(AppLockPolicy.reauthStillValid(0, 5))
    }

    /** UPD-5: a build signed with another key is told so before anything is downloaded. */
    @Test
    fun anAppSignedWithAnotherKeyIsRejectedUpFront() {
        val manifest = UpdateManifest(
            versionCode = 50, versionName = "3.0.0", apkUrl = "https://example.com/a.apk",
            sha256 = PIN_HEX_A, signingCertSha256 = PIN_HEX_B,
        )
        val result = AppUpdatePolicy.evaluateEligibility(
            manifest = manifest, installedVersionCode = 1, installedCertDigests = setOf(PIN_HEX_A),
            dismissedVersionCode = 0, ignoreDismissed = false, pinnedExpectedCertHex = PIN_HEX_B,
        )
        assertTrue(result is EligibilityResult.Rejected)
        assertTrue((result as EligibilityResult.Rejected).reason.contains("official release key"))
        // Same key as the pin: available.
        assertTrue(
            AppUpdatePolicy.evaluateEligibility(
                manifest, 1, setOf(PIN_HEX_B), 0, false, pinnedExpectedCertHex = PIN_HEX_B,
            ) is EligibilityResult.Available,
        )
    }

    /** UPD-6: mandatory and the minimum supported version now mean something. */
    @Test
    fun requiredUpdatesCannotBePutOff() {
        val base = UpdateManifest(versionCode = 50, versionName = "3.0.0", apkUrl = "https://x.y/a.apk", sha256 = PIN_HEX_A)
        assertFalse(AppUpdatePolicy.isRequired(base, installedVersionCode = 40))
        assertTrue(AppUpdatePolicy.isRequired(base.copy(mandatory = true), 40))
        assertTrue(AppUpdatePolicy.isRequired(base.copy(minSupportedVersionCode = 45), 40))
        assertFalse(AppUpdatePolicy.isRequired(base.copy(minSupportedVersionCode = 45), 45))
        // A required update ignores an earlier "Later".
        val result = AppUpdatePolicy.evaluateEligibility(
            base.copy(minSupportedVersionCode = 45), 40, emptySet(), dismissedVersionCode = 50, ignoreDismissed = false,
        )
        assertTrue(result is EligibilityResult.Available)
        assertTrue(
            AppUpdatePolicy.evaluateEligibility(base, 40, emptySet(), 50, false) is EligibilityResult.Dismissed,
        )
        assertEquals(AppUpdatePolicy.LaterAction.IGNORE, AppUpdatePolicy.laterAction(false, false, required = true))
    }

    /** UPD-9: "Later" while the system is installing only closes the dialog; it must not snooze the version. */
    @Test
    fun laterDuringInstallDoesNotSnooze() {
        assertEquals(AppUpdatePolicy.LaterAction.HIDE_ONLY, AppUpdatePolicy.laterAction(false, installing = true, required = false))
        assertEquals(AppUpdatePolicy.LaterAction.IGNORE, AppUpdatePolicy.laterAction(true, false, false))
        assertEquals(AppUpdatePolicy.LaterAction.SNOOZE, AppUpdatePolicy.laterAction(false, false, false))
    }

    @Test
    fun pendingRelaunchMarkExpires() {
        val now = 10_000_000L
        assertTrue(AppUpdatePolicy.isPendingRelaunchFresh(now - 1_000, now))
        assertFalse(AppUpdatePolicy.isPendingRelaunchFresh(now - AppUpdatePolicy.PENDING_RELAUNCH_TTL_MS - 1, now))
        // A mark written by an older version has no time and is trusted once.
        assertTrue(AppUpdatePolicy.isPendingRelaunchFresh(0L, now))
    }

    /** NAV-02: only the app's own screens are accepted as a destination from an incoming intent. */
    @Test
    fun widgetRouteIsAllowListed() {
        assertEquals("records", MainActivity.sanitizeWidgetRoute(" records "))
        assertEquals(null, MainActivity.sanitizeWidgetRoute("bogus"))
        assertEquals(null, MainActivity.sanitizeWidgetRoute(""))
        assertEquals(null, MainActivity.sanitizeWidgetRoute(null))
        assertEquals(null, MainActivity.sanitizeWidgetRoute("records/../x"))
    }

    /** The allow-list must not drift from the screens the NavHost actually has. */
    @Test
    fun allowListMatchesTheNavHostRoutes() {
        val source = File("src/main/java/com/ledgerflow/app/MainActivity.kt").readText()
        val routes = Regex("""composable\("([a-z_]+)"\)""").findAll(source).map { it.groupValues[1] }.toSet()
        assertEquals(routes, MainActivity.WIDGET_ROUTES)
    }

    /** N-3 / SEC-6 / W-10: only the components that must be reachable from other apps are exported. */
    @Test
    fun onlyTheIntendedComponentsAreExported() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val exported = mutableSetOf<String>()
        for (tag in listOf("activity", "receiver", "service", "provider")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as org.w3c.dom.Element
                if (el.getAttribute("android:exported") == "true") exported += el.getAttribute("android:name")
            }
        }
        assertEquals(
            setOf(
                ".MainActivity",
                ".widget.CompactActionBarWidgetProvider", ".widget.SpendShoppingWidgetProvider",
                ".widget.CompactFinanceWidgetProvider", ".widget.QuickExpenseWidgetProvider",
                ".service.PayAndTrackNotificationListenerService",
            ),
            exported,
        )
        val text = File("src/main/AndroidManifest.xml").readText()
        for (permission in listOf("ACCESS_ADSERVICES_ATTRIBUTION", "ACCESS_ADSERVICES_TOPICS", "ACCESS_ADSERVICES_AD_ID")) {
            assertTrue(permission, Regex("""android\.permission\.$permission"[^>]*tools:node="remove"""").containsMatchIn(text))
        }
    }

    /** STATE-02: the password must not be written into the saved-instance-state bundle. */
    @Test
    fun onboardingPasswordIsNotSavedState() {
        val source = File("src/main/java/com/ledgerflow/app/ui/screens/OnboardingScreen.kt").readText()
        assertFalse(Regex("""var password by rememberSaveable""").containsMatchIn(source))
        assertTrue(Regex("""var password by remember \{""").containsMatchIn(source))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SecurityUpdaterRegressionTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private lateinit var vaultFile: File

    companion object {
        private val keys = ConcurrentHashMap<String, Key>()

        @JvmStatic @BeforeClass
        fun installKeyStore() {
            if (Security.getProvider("AndroidKeyStore") == null) {
                Security.insertProviderAt(RobolectricAndroidKeyStoreProvider(keys), 1)
            }
        }

        @JvmStatic @AfterClass
        fun removeKeyStore() = Security.removeProvider("AndroidKeyStore")
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
        context = ApplicationProvider.getApplicationContext()
        vaultFile = File(context.filesDir, "ledgerflow_vault.enc")
        listOf(vaultFile, File(context.filesDir, "ledgerflow_vault.enc.corrupt"), File(context.filesDir, "ledgerflow_vault.enc.tmp"))
            .forEach { it.deleteRecursively() }
        vault = VaultStore(context)
    }

    @After
    fun tearDown() {
        VaultStore.clearCacheForTests()
    }

    private fun goOnline() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork?.let { net ->
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowOf(cm).setNetworkCapabilities(net, caps)
        }
    }

    // ---- SEC-1 -------------------------------------------------------------------------------------------

    @Test
    fun unreadableVaultIsNeverOverwritten() {
        vault.update { it.copy(appLockEnabled = true, baseCurrency = "INR", onboardingCompleted = true) }
        val original = vaultFile.readBytes()

        // Damage the file, as a torn write or an unusable key would.
        vaultFile.writeBytes(ByteArray(64) { 7 })
        VaultStore.clearCacheForTests()
        val damaged = vaultFile.readBytes()

        val state = vault.read()
        assertTrue(vault.isUnreadable())
        // Fails closed: locked, balances hidden, nothing opens up.
        assertTrue(state.appLockEnabled)
        assertTrue(state.hideBalances)

        // A background write (the update check, a worker) must leave the file alone.
        val after = vault.update { it.copy(lastUpdateCheckEpochMs = 123L) }
        assertTrue(after.appLockEnabled)
        assertTrue(vaultFile.readBytes().contentEquals(damaged))

        // The unreadable copy is kept once and never replaced.
        val corrupt = File(context.filesDir, "ledgerflow_vault.enc.corrupt")
        assertTrue(corrupt.readBytes().contentEquals(damaged))
        vaultFile.writeBytes(ByteArray(64) { 9 })
        VaultStore.clearCacheForTests()
        vault.read()
        assertTrue(corrupt.readBytes().contentEquals(damaged))

        // A passing failure heals: the intact file reads again with every setting.
        vaultFile.writeBytes(original)
        VaultStore.clearCacheForTests()
        val healed = vault.read()
        assertFalse(vault.isUnreadable())
        assertEquals("INR", healed.baseCurrency)
        assertTrue(healed.appLockEnabled)
        assertTrue(healed.onboardingCompleted)
    }

    @Test
    fun resettingAnUnreadableVaultIsExplicitAndKeepsTheOldFile() {
        vault.update { it.copy(baseCurrency = "EUR") }
        vaultFile.writeBytes(ByteArray(40) { 3 })
        VaultStore.clearCacheForTests()
        assertTrue(vault.isUnreadable())

        val fresh = vault.resetUnreadableVault()
        assertFalse(vault.isUnreadable())
        assertEquals("USD", fresh.baseCurrency)
        assertFalse(fresh.appLockEnabled)
        assertTrue(File(context.filesDir, "ledgerflow_vault.enc.corrupt").exists())
        // Writable again.
        assertEquals("GBP", vault.update { it.copy(baseCurrency = "GBP") }.baseCurrency)
        assertEquals("GBP", VaultStore(context).also { VaultStore.clearCacheForTests() }.read().baseCurrency)
    }

    /** SEC-5: a failed write degrades instead of crashing the receiver or worker that asked. */
    @Test
    fun aFailedVaultWriteDoesNotThrow() {
        vault.update { it.copy(baseCurrency = "INR") }
        // A directory where the temporary file must go makes every write fail.
        File(context.filesDir, "ledgerflow_vault.enc.tmp").mkdirs()
        val result = vault.update { it.copy(baseCurrency = "JPY") }
        assertEquals("INR", result.baseCurrency)
        assertEquals("INR", vault.read().baseCurrency)
        File(context.filesDir, "ledgerflow_vault.enc.tmp").deleteRecursively()
        assertEquals("JPY", vault.update { it.copy(baseCurrency = "JPY") }.baseCurrency)
    }

    // ---- SEC-4 -------------------------------------------------------------------------------------------

    @Test
    fun newPinsUseMoreRoundsAndOldPinsStillWork() {
        vault.setPin("1234")
        val s = vault.read()
        assertEquals(VaultCryptoEngine.PIN_ITERATIONS, s.pinIterations)
        assertTrue(s.pinIterations > 10_000)
        assertTrue(vault.checkPin("1234"))
        assertFalse(vault.checkPin("1235"))

        // A PIN saved by an earlier version (10,000 rounds, no count stored).
        val salt = ByteArray(16) { it.toByte() }
        val legacyHash = VaultCryptoEngine.hashPin("4321", salt, 10_000)
        vault.update {
            it.copy(
                pinSaltBase64 = Base64.getEncoder().encodeToString(salt),
                pinHashBase64 = Base64.getEncoder().encodeToString(legacyHash),
                pinIterations = 10_000,
            )
        }
        assertTrue(vault.checkPin("4321"))
        assertFalse(vault.checkPin("1234"))
        // And an old vault file without the new field decodes to the legacy count.
        assertEquals(10_000, VaultSessionState().pinIterations)
    }

    // ---- SEC-2 / UX-04 -----------------------------------------------------------------------------------

    private class FakeClock(var now: Long = 1_000_000L) : () -> Long {
        override fun invoke() = now
    }

    @Test
    fun turningOffTheLockNeedsTheCurrentPin() {
        val clock = FakeClock()
        val lock = AppLockController(vault, clock)
        // First-time set-up needs no proof.
        assertEquals(LockChange.DONE, lock.configurePin("2468"))
        assertTrue(vault.read().appLockEnabled)

        // Unlocked phone in someone else's hands: nothing changes without the PIN.
        assertEquals(LockChange.NEEDS_REAUTH, lock.disable())
        assertEquals(LockChange.NEEDS_REAUTH, lock.configurePin("1111"))
        assertTrue(vault.read().appLockEnabled)
        assertTrue(vault.checkPin("2468"))

        // A wrong PIN proves nothing, and counts towards the same lockout as the lock screen.
        assertTrue(lock.reauthenticateWithPin("0000") is PinAttempt.Wrong)
        assertEquals(1, vault.read().pinFailedAttempts)
        assertEquals(LockChange.NEEDS_REAUTH, lock.disable())

        // The right PIN allows exactly one change within a minute.
        assertEquals(PinAttempt.Success, lock.reauthenticateWithPin("2468"))
        assertEquals(LockChange.DONE, lock.disable())
        val off = vault.read()
        assertFalse(off.appLockEnabled)
        assertEquals(null, off.pinHashBase64)
        assertEquals(0, off.pinFailedAttempts)
    }

    @Test
    fun reauthenticationExpiresAndEnablingAgainStartsClean() {
        val clock = FakeClock()
        val lock = AppLockController(vault, clock)
        lock.configurePin("2468")
        lock.reauthenticateWithPin("2468")
        clock.now += AppLockPolicy.REAUTH_WINDOW_MS + 1
        assertEquals(LockChange.NEEDS_REAUTH, lock.disable())

        // The phone's own screen lock counts as proof too.
        lock.markReauthenticated()
        assertEquals(LockChange.DONE, lock.configurePin("1357"))
        assertTrue(vault.checkPin("1357"))
        assertFalse(vault.checkPin("2468"))
        // The proof was used up by that change.
        assertEquals(LockChange.NEEDS_REAUTH, lock.disable())
        assertEquals(LockChange.PIN_TOO_SHORT, lock.configurePin("12"))
    }

    @Test
    fun relockSkipsRecreateAndGivesExternalTripsAGracePeriod() {
        val clock = FakeClock(500_000L)
        val lock = AppLockController(vault, clock)
        lock.configurePin("2468")
        vault.update { it.copy(autoLockSeconds = 0) } // "Immediately"
        val state = vault.read()

        // Language change: recreate() stops and starts the activity without leaving the app.
        lock.onBackgrounded(configChange = true)
        clock.now += 50
        assertFalse(lock.shouldRelockOnReturn(state))

        // A real trip out of the app locks at once with "Immediately".
        lock.onBackgrounded()
        clock.now += 50
        assertTrue(lock.shouldRelockOnReturn(state))

        // The same trip to a file picker the app opened does not.
        lock.onExternalActivityLaunched()
        clock.now += 300
        lock.onBackgrounded()
        clock.now += 45_000
        assertFalse(lock.shouldRelockOnReturn(state))

        // Each trip is judged once: a later plain foreground does not inherit the old timestamp.
        clock.now += 10
        assertFalse(lock.shouldRelockOnReturn(state))
    }

    // ---- UPD-1 -------------------------------------------------------------------------------------------

    @Test
    fun staleInstallMarkIsExpiredAndDoesNotRelaunch() {
        val now = System.currentTimeMillis()
        val staleSince = now - AppUpdatePolicy.PENDING_RELAUNCH_TTL_MS - 60_000
        vault.update {
            it.copy(pendingUpdateRelaunch = true, pendingUpdateVersionName = "9.9.9", pendingUpdateSinceEpochMs = staleSince)
        }
        AppUpdateManager(context, vault, selfUpdateEnabled = true).expireStalePendingRelaunch(now)
        val s = vault.read()
        assertFalse(s.pendingUpdateRelaunch)
        assertEquals(null, s.pendingUpdateVersionName)

        // A cancelled fallback install, then an unrelated package replace: no stale "updated" screen.
        vault.update {
            it.copy(pendingUpdateRelaunch = true, pendingUpdateVersionName = "9.9.9", pendingUpdateSinceEpochMs = staleSince)
        }
        AppReplacedReceiver().onReceive(context, android.content.Intent(android.content.Intent.ACTION_MY_PACKAGE_REPLACED))
        assertFalse(vault.read().pendingUpdateRelaunch)
        assertEquals(null, vault.read().justUpdatedVersionName)

        // A fresh mark still behaves as before.
        vault.update {
            it.copy(pendingUpdateRelaunch = true, pendingUpdateVersionName = "9.9.9", pendingUpdateSinceEpochMs = System.currentTimeMillis())
        }
        AppReplacedReceiver().onReceive(context, android.content.Intent(android.content.Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals("9.9.9", vault.read().justUpdatedVersionName)
    }

    // ---- UPD-2 -------------------------------------------------------------------------------------------

    @Test
    fun aFailedInstallSessionIsAbandoned() {
        val updater = AppUpdateManager(context, vault, selfUpdateEnabled = true)
        val method = AppUpdateManager::class.java.getDeclaredMethod(
            "installViaPackageInstallerSession", File::class.java, UpdateManifest::class.java,
        ).apply { isAccessible = true }
        val manifest = UpdateManifest(versionCode = 99, versionName = "9.9.9", apkUrl = "https://x.y/a.apk", sha256 = PIN_HEX_A)
        // The file does not exist, so writing the session fails after it was created.
        val failed = runCatching { method.invoke(updater, File(context.cacheDir, "missing.apk"), manifest) }
        assertTrue(failed.isFailure)
        assertTrue(context.packageManager.packageInstaller.mySessions.isEmpty())
    }

    // ---- UPD-3 / UPD-4 -----------------------------------------------------------------------------------

    private fun client(body: (okhttp3.Request) -> ResponseBody): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body(chain.request())).build()
        }.build()

    @Test
    fun anOversizeManifestIsRefused() = runTest {
        goOnline()
        val huge = "x".repeat(200_000)
        val updater = AppUpdateManager(
            context, vault,
            client { ResponseBody.create("application/json".toMediaType(), huge) },
            selfUpdateEnabled = true,
        )
        val outcome = updater.checkForUpdate()
        assertTrue(outcome is UpdateCheckOutcome.Error)
        assertTrue((outcome as UpdateCheckOutcome.Error).message.contains("too large"))
    }

    @Test
    fun anOversizeApkDownloadLeavesNoPartFile() = runTest {
        goOnline()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        val zeros = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                val n = minOf(byteCount, 65_536L).toInt()
                sink.write(ByteArray(n))
                return n.toLong()
            }
            override fun timeout() = Timeout.NONE
            override fun close() = Unit
        }
        val endless = object : ResponseBody() {
            override fun contentType() = null
            override fun contentLength() = -1L
            override fun source(): BufferedSource = zeros.buffer()
        }
        val updater = AppUpdateManager(context, vault, client { endless }, selfUpdateEnabled = true)
        val manifest = UpdateManifest(
            versionCode = 9_999, versionName = "99.0.0", apkUrl = "https://example.com/x.apk",
            apkSizeBytes = 0L, sha256 = PIN_HEX_A,
        )
        var last: UpdateInstallProgress? = null
        val ok = updater.downloadVerifyAndInstall(manifest) { last = it }
        assertFalse(ok)
        assertTrue(last is UpdateInstallProgress.Failed)
        assertTrue((last as UpdateInstallProgress.Failed).message.contains("safety size limit"))
        val leftovers = File(context.cacheDir, "updates").listFiles().orEmpty().filter { it.name.endsWith(".part") }
        assertEquals(emptyList<File>(), leftovers)
    }

    @Test
    fun unrelatedReleaseNotesStaySmallEnoughToParse() {
        // Guards the manifest cap: today's real manifest is far below 64 KB.
        val size = File("../../update-manifest.json").length()
        assertTrue("manifest is ${size} bytes", size in 1..64 * 1024)
        assertNotEquals(0, size)
    }
}
