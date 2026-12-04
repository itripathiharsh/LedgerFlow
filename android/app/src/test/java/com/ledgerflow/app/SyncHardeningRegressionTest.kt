package com.ledgerflow.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.BudgetEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.remote.IsoTime
import com.ledgerflow.app.data.remote.SupabaseSyncClient
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.data.sync.SyncOutcome
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.net.ServerSocket
import java.security.Key
import java.security.Security
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Regression tests for the cloud-sync audit (report 10): every test here failed before its fix. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncHardeningRegressionTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private lateinit var cloud: FakeCloud
    private val databases = mutableListOf<LedgerDatabase>()
    private val extraServers = mutableListOf<LocalLoopbackHttpServer>()

    companion object {
        private val testKeys = ConcurrentHashMap<String, Key>()
        private const val T0 = 1_700_000_000_000L

        @JvmStatic
        @BeforeClass
        fun installKeyStore() {
            testKeys.clear()
            if (Security.getProvider("AndroidKeyStore") == null) {
                Security.insertProviderAt(RobolectricAndroidKeyStoreProvider(testKeys), 1)
            }
        }

        @JvmStatic
        @AfterClass
        fun removeKeyStore() {
            Security.removeProvider("AndroidKeyStore")
            testKeys.clear()
        }
    }

    @Before
    fun setup() {
        VaultStore.clearCacheForTests()
        FxConverter.resetToBaselineForTests()
        context = ApplicationProvider.getApplicationContext()
        vault = VaultStore(context)
        cloud = FakeCloud()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork?.let { net ->
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowOf(cm).setNetworkCapabilities(net, caps)
        }
    }

    @After
    fun tearDown() {
        cloud.server.stop()
        extraServers.forEach { it.stop() }
        databases.forEach { it.close() }
        FxConverter.resetToBaselineForTests()
        VaultStore.clearCacheForTests()
    }

    private suspend fun install(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = T0)
        return db
    }

    private fun signIn(user: String) {
        cloud.activeUser = user
        vault.update { it.copy(userId = user, accessToken = "token-$user") }
    }

    private fun client(url: String = "http://127.0.0.1:${cloud.server.port}", render: String = "") =
        SupabaseSyncClient(url, "test-key", render, frankfurterUrl = "")

    private fun repo(db: LedgerDatabase, remote: SupabaseSyncClient = client()) =
        LedgerSyncRepository(context, db, vault, remote)

    private fun budget(id: String, name: String = "Budget $id", at: Long = T0 + 1_000, pending: Boolean = true) =
        BudgetEntity(id, null, name, 10_000L, "INR", "MONTHLY", createdAtEpochMs = at, updatedAtEpochMs = at, pendingSync = pending)

    private fun server(handler: (String, String) -> Pair<Int, String>) =
        LocalLoopbackHttpServer(handler = handler).also { extraServers += it }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull

    // S-01: a phone clock that runs ahead must not stamp edits in the future.
    @Test
    fun futureDatedEditIsSentWithTheCurrentTime() = runTest {
        cloud.clampsClientTime = false // prove it is the phone that holds back, not only the server
        val db = install()
        val future = System.currentTimeMillis() + 30L * 86_400_000L
        db.budgetDao().upsert(budget("b-future", at = future))
        signIn("user-s01")
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        val sent = cloud.rows("budgets").single().text("client_updated_at")
        assertTrue("sent $sent", IsoTime.parseOr(sent, 0L) <= System.currentTimeMillis() + 60_000L)
    }

    // S-01: a synced local row carrying a future time yields to the cloud's real newer edit.
    @Test
    fun cloudEditBeatsSyncedLocalRowWithFutureClock() = runTest {
        val db = install()
        val future = System.currentTimeMillis() + 30L * 86_400_000L
        db.budgetDao().upsert(budget("b-skew", name = "Old name", at = future, pending = false))
        signIn("user-s01b")
        val now = System.currentTimeMillis()
        cloud.tables.getOrPut("budgets") { LinkedHashMap() }["b-skew"] = JsonObject(
            mapOf(
                "id" to JsonPrimitive("b-skew"), "user_id" to JsonPrimitive("user-s01b"),
                "name" to JsonPrimitive("Edited on the other phone"), "limit_minor" to JsonPrimitive(10_000),
                "currency" to JsonPrimitive("INR"), "period" to JsonPrimitive("MONTHLY"),
                "created_at" to JsonPrimitive(IsoTime.format(T0)), "updated_at" to JsonPrimitive(IsoTime.format(now)),
                "client_updated_at" to JsonPrimitive(IsoTime.format(now)),
                "server_updated_at" to JsonPrimitive(IsoTime.format(now)),
            ),
        )
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        assertEquals("Edited on the other phone", db.budgetDao().getByIds(listOf("b-skew")).single().name)
    }

    // S-02: one refused row must not hold back the rest of the table.
    @Test
    fun refusedRowDoesNotBlockTheOthers() = runTest {
        val db = install()
        db.budgetDao().upsertAll((1..7).map { budget("b$it") })
        cloud.poisonIds += "b4"
        signIn("user-s02")
        val outcome = repo(db).syncNow()
        assertTrue("expected a visible error, got $outcome", outcome is SyncOutcome.Error)
        assertTrue((outcome as SyncOutcome.Error).message.contains("refused"))
        assertEquals((1..7).map { "b$it" }.filter { it != "b4" }.toSet(), cloud.rows("budgets").map { it.text("id")!! }.toSet())
        assertEquals(listOf("b4"), db.budgetDao().getDirty().map { it.id })
        assertNotNull(vault.read().lastSyncIssue)
        // Once the row is acceptable it goes up on the next sync and the issue clears.
        cloud.poisonIds.clear()
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        assertEquals(7, cloud.rows("budgets").size)
        assertNull(vault.read().lastSyncIssue)
    }

    // S-03: a network failure must be retried, not reported as a quiet local-only success.
    @Test
    fun networkFailureIsAnErrorSoTheWorkerRetries() = runTest {
        val db = install()
        db.budgetDao().upsert(budget("b1"))
        val closedPort = ServerSocket(0).use { it.localPort }
        signIn("user-s03")
        val outcome = repo(db, client("http://127.0.0.1:$closedPort")).syncNow()
        assertTrue("got $outcome", outcome is SyncOutcome.Error)
        assertEquals(listOf("b1"), db.budgetDao().getDirty().map { it.id })
    }

    // S-04: an edit made while its batch is in flight must stay queued.
    @Test
    fun editDuringUploadStaysQueued() = runTest {
        val db = install()
        db.budgetDao().upsert(budget("b1", name = "First"))
        signIn("user-s04")
        cloud.beforeWrite = { table ->
            if (table == "budgets") {
                cloud.beforeWrite = null
                runBlocking { db.budgetDao().upsert(budget("b1", name = "Renamed meanwhile", at = T0 + 5_000)) }
            }
        }
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        val local = db.budgetDao().getByIds(listOf("b1")).single()
        assertEquals("Renamed meanwhile", local.name)
        assertTrue("the newer edit must still be waiting to upload", local.pendingSync)
        // And the next sync sends it.
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        assertEquals("Renamed meanwhile", cloud.rows("budgets").single().text("name"))
        assertFalse(db.budgetDao().getByIds(listOf("b1")).single().pendingSync)
    }

    // S-05: "sent" is not "stored": an edit the server ignored is counted and the cloud copy is re-read.
    @Test
    fun ignoredEditIsReportedAndTriggersFullPull() = runTest {
        val db = install()
        db.budgetDao().upsert(budget("b1", name = "v1"))
        signIn("user-s05")
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        db.budgetDao().upsert(budget("b1", name = "v2", at = T0 + 9_000))
        cloud.beforeWrite = { table ->
            if (table == "budgets") {
                cloud.beforeWrite = null
                // Another phone's edit lands first, with a later edit time than ours.
                val store = cloud.tables.getValue("budgets")
                store["b1"] = JsonObject(
                    store.getValue("b1") + mapOf(
                        "name" to JsonPrimitive("from the other phone"),
                        "client_updated_at" to JsonPrimitive(IsoTime.format(System.currentTimeMillis() - 1_000)),
                    ),
                )
            }
        }
        val outcome = repo(db).syncNow()
        assertTrue("got $outcome", outcome is SyncOutcome.Success)
        assertEquals(0, (outcome as SyncOutcome.Success).pushedCount)
        assertTrue(vault.read().lastSyncIssue.orEmpty().contains("ignored"))
        assertNull(vault.read().lastServerCursorIso)
        // The next sync reads the cloud copy again and the newer edit wins locally.
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        assertEquals("from the other phone", db.budgetDao().getByIds(listOf("b1")).single().name)
    }

    // S-07: the account that owns this device's data is recorded before the first sync can fail.
    @Test
    fun firstSyncFailureStillGuardsAgainstAnotherAccount() = runTest {
        val db = install()
        db.budgetDao().upsert(budget("mine"))
        vault.update { it.copy(userId = "user-a", accessToken = "t") }
        val failing = server { _, _ -> 500 to "" }
        val outcome = repo(db, client("http://127.0.0.1:${failing.port}")).syncNow()
        assertTrue(outcome is SyncOutcome.Error)
        assertEquals("user-a", vault.read().lastCloudUserId)

        // The phone changes hands: B signs in. A's unsynced data must not be pushed into B's account.
        signIn("user-b")
        assertEquals(SyncOutcome.AccountSwitchRequired, repo(db).syncNow())
        assertTrue(cloud.rows("budgets", "user-b").isEmpty())
    }

    // S-08: made-up rates from the backend are not live rates and never replace cached good ones.
    @Test
    fun offlineFallbackRatesAreNotCachedOrLabelledLive() = runTest {
        val db = install()
        val requests = AtomicInteger()
        var body = """{"base":"USD","source":"frankfurter","updatedAt":"2026-12-03T00:00:00Z","rates":{"INR":90.0,"EUR":0.9}}"""
        val render = server { _, _ -> requests.incrementAndGet(); 200 to body }
        val fx = repo(db, client(render = "http://127.0.0.1:${render.port}"))

        body = """{"base":"USD","source":"offline-fallback","updatedAt":"2026-12-05T00:00:00Z","rates":{"INR":84.4}}"""
        assertFalse(fx.refreshFxRatesIfOnline(force = true))
        assertNull(vault.read().cachedFxRatesJson)
        assertEquals("Offline baseline", FxConverter.lastRatesSource)
        assertFalse(fx.fxStatus().isFresh)

        body = """{"base":"USD","source":"frankfurter","updatedAt":"2026-12-03T00:00:00Z","rates":{"INR":90.0,"EUR":0.9}}"""
        assertTrue(fx.refreshFxRatesIfOnline(force = true))
        assertEquals("ECB (2026-12-03)", FxConverter.lastRatesSource)
        val status = fx.fxStatus()
        assertTrue(status.isFresh)
        assertEquals("2026-12-03", status.rateDate)
        assertEquals("frankfurter", vault.read().cachedFxSource)

        // A later fallback answer leaves the good cache alone.
        val cached = vault.read().cachedFxRatesJson
        body = """{"base":"USD","source":"offline-fallback","updatedAt":"2026-12-05T00:00:00Z","rates":{"INR":84.4}}"""
        assertFalse(fx.refreshFxRatesIfOnline(force = true))
        assertEquals(cached, vault.read().cachedFxRatesJson)
        assertEquals("ECB (2026-12-03)", FxConverter.lastRatesSource)

        // S-09: not forced, fresh rates are not fetched again (no HTTP call per edit).
        val before = requests.get()
        assertFalse(fx.refreshFxRatesIfOnline())
        assertEquals(before, requests.get())
    }

    // S-12 / S-23: a dropped connection while refreshing the session is not "session expired".
    @Test
    fun tokenRefreshDistinguishesNetworkTroubleFromARevokedSession() = runTest {
        val db = install()
        db.budgetDao().upsert(budget("b1"))
        vault.update { it.copy(userId = "user-s12", accessToken = "old", refreshToken = "r") }
        val limited = server { _, path -> if (path.startsWith("/auth/")) 429 to "{}" else 401 to "{}" }
        val tooBusy = repo(db, client("http://127.0.0.1:${limited.port}")).syncNow()
        assertTrue("got $tooBusy", tooBusy is SyncOutcome.Error && (tooBusy as SyncOutcome.Error).message.contains("retry"))

        val revoked = server { _, path ->
            if (path.startsWith("/auth/")) 400 to """{"error_description":"Invalid Refresh Token"}""" else 401 to "{}"
        }
        val expired = repo(db, client("http://127.0.0.1:${revoked.port}")).syncNow()
        assertEquals(SyncOutcome.Error("Session expired; sign in again"), expired)
    }

    @Test
    fun authErrorsAreFriendlyAndClassified() = runTest {
        val closedPort = ServerSocket(0).use { it.localPort }
        val offline = client("http://127.0.0.1:$closedPort").signIn("a@b.co", "secret1")
        assertTrue(offline.networkError)
        assertFalse(offline.message.orEmpty().contains("127.0.0.1"))
        assertFalse(offline.message.orEmpty().contains("Failed to connect"))

        val limited = server { _, _ -> 429 to """{"msg":"over_request_rate_limit"}""" }
        val res = client("http://127.0.0.1:${limited.port}").signIn("a@b.co", "secret1")
        assertTrue(res.rateLimited)
        assertFalse(res.networkError)
    }

    // S-13: a project that caps rows per request below the page size must not lose rows.
    @Test
    fun pullReadsEverythingWhenTheServerCapsPageSize() = runTest {
        cloud.maxRows = 100
        cloud.emitContentRange = true
        val db = install()
        signIn("user-s13")
        val store = cloud.tables.getOrPut("budgets") { LinkedHashMap() }
        for (i in 1..250) {
            val stamp = IsoTime.format(System.currentTimeMillis() - 100_000L + i)
            store["rem-$i"] = JsonObject(
                mapOf(
                    "id" to JsonPrimitive("rem-$i"), "user_id" to JsonPrimitive("user-s13"),
                    "name" to JsonPrimitive("Remote $i"), "limit_minor" to JsonPrimitive(100),
                    "currency" to JsonPrimitive("INR"), "period" to JsonPrimitive("MONTHLY"),
                    "created_at" to JsonPrimitive(stamp), "updated_at" to JsonPrimitive(stamp),
                    "client_updated_at" to JsonPrimitive(stamp), "server_updated_at" to JsonPrimitive(stamp),
                    "deleted_at" to JsonNull,
                ),
            )
        }
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        assertEquals(250, db.budgetDao().getAllActive().size)
    }

    // S-17: the schema level that worked is reused for later batches.
    @Test
    fun olderCloudSchemaIsNegotiatedOncePerTable() = runTest {
        cloud.useOriginalSchema()
        val db = install()
        db.budgetDao().upsertAll((1..600).map { budget("b$it") })
        signIn("user-s17")
        assertTrue(repo(db).syncNow() is SyncOutcome.Success)
        assertEquals(600, cloud.rows("budgets").size)
        // 1 failing request at the newest level + 1 per batch (2 batches) at the level that works.
        assertEquals(3, cloud.postsByTable.getValue("budgets").get())
    }

    // S-15: the pushed count is what the cloud stored, not what was queued.
    @Test
    fun pushedCountIsRowsActuallyStored() = runTest {
        val db = install()
        db.budgetDao().upsertAll((1..5).map { budget("b$it") })
        signIn("user-s15")
        val outcome = repo(db).syncNow()
        val stored = listOf("accounts", "categories", "transactions", "budgets", "planned_payments", "holdings", "magic_rules")
            .sumOf { cloud.rows(it).size }
        assertTrue(stored >= 5)
        assertEquals(stored, (outcome as SyncOutcome.Success).pushedCount)
    }

    // S-10: signing out ends the server session; deleting the account calls the delete RPC.
    @Test
    fun signOutAndAccountDeletionReachTheServer() = runTest {
        val db = install()
        db.budgetDao().upsert(budget("b1"))
        signIn("user-s10")
        val sync = repo(db)
        assertTrue(sync.syncNow() is SyncOutcome.Success)
        assertEquals(1, cloud.rows("budgets").size)

        assertTrue(sync.endServerSession("token-user-s10"))
        assertEquals(1, cloud.loggedOut.get())

        assertTrue(sync.deleteCloudAccount())
        assertTrue("user-s10" in cloud.deletedUsers)
        assertTrue(cloud.rows("budgets").isEmpty())
        // The phone's own data is untouched.
        assertEquals(1, db.budgetDao().getAllActive().size)
    }
}
