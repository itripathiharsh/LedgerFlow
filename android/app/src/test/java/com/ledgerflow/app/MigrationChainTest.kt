package com.ledgerflow.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.data.local.LedgerDatabase
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Every released schema version is rebuilt from its exported JSON (the committed source of truth),
 * filled with a couple of rows, and opened through the real migration chain. Room itself then refuses to
 * open the result unless every table, column, default and index equals the current schema, so these tests
 * cover each step (including 6->7, 7->8, 8->9, 9->10) and the whole chain from any starting version.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationChainTest {
    private lateinit var context: Context
    private val dbName = "migration_chain_test.db"
    private var opened: LedgerDatabase? = null

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        opened?.close()
        context.deleteDatabase(dbName)
    }

    private fun schemaJson(version: Int): JSONObject {
        val relative = "schemas/com.ledgerflow.app.data.local.LedgerDatabase/$version.json"
        val file = listOf(File(relative), File("app/$relative")).first { it.exists() }
        return JSONObject(file.readText()).getJSONObject("database")
    }

    /** Creates a database exactly as Room would have at [version], with an account and a record in it. */
    private fun createOldDatabase(version: Int) {
        val schema = schemaJson(version)
        val entities = schema.getJSONArray("entities")
        val sql = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(dbName).path, null)
        try {
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                sql.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    for (j in 0 until indices.length()) {
                        sql.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                }
                entity.optJSONArray("contentSyncTriggers")?.let { triggers ->
                    for (j in 0 until triggers.length()) sql.execSQL(triggers.getString(j))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) sql.execSQL(setup.getString(i))

            insertRow(sql, entities, "accounts", mapOf("id" to "a1", "name" to "Bank", "currency" to "INR", "balanceMinor" to 10_000L))
            insertRow(
                sql, entities, "transactions",
                mapOf(
                    "id" to "t1", "accountId" to "a1", "txType" to "EXPENSE", "amountMinor" to -500L, "currency" to "INR",
                    "merchant" to "Chai", "occurredAtEpochMs" to 1_000L, "createdAtEpochMs" to 1_000L, "updatedAtEpochMs" to 1_000L,
                    "reviewStatus" to "CONFIRMED",
                ),
            )
            insertRow(
                sql, entities, "debts",
                mapOf(
                    "id" to "d1", "personName" to "Ravi", "direction" to "LENT", "totalAmountMinor" to 5_000L,
                    "remainingAmountMinor" to 3_000L, "currency" to "INR", "status" to "ACTIVE",
                ),
            )
            insertRow(
                sql, entities, "planned_payments",
                mapOf("id" to "p1", "title" to "Rent", "amountMinor" to 700L, "currency" to "INR", "txType" to "EXPENSE", "cadence" to "MONTHLY"),
            )
            sql.version = version
        } finally {
            sql.close()
        }
    }

    /** Inserts one row into [table] if that version has it, filling every other NOT NULL column with a neutral value. */
    private fun insertRow(sql: SQLiteDatabase, entities: org.json.JSONArray, table: String, given: Map<String, Any>) {
        val entity = (0 until entities.length()).map { entities.getJSONObject(it) }.firstOrNull { it.getString("tableName") == table }
            ?: return
        val fields = entity.getJSONArray("fields")
        val values = android.content.ContentValues()
        for (i in 0 until fields.length()) {
            val field = fields.getJSONObject(i)
            val column = field.getString("columnName")
            val value = given[column]
            when {
                value is String -> values.put(column, value)
                value is Long -> values.put(column, value)
                field.optBoolean("notNull", false) && field.getString("affinity") == "TEXT" -> values.put(column, "")
                field.optBoolean("notNull", false) && field.getString("affinity") == "REAL" -> values.put(column, 0.0)
                field.optBoolean("notNull", false) -> values.put(column, 0L)
                else -> values.putNull(column)
            }
        }
        sql.insertOrThrow(table, null, values)
    }

    private fun openThroughChain(): LedgerDatabase =
        Room.databaseBuilder(context, LedgerDatabase::class.java, dbName)
            .addMigrations(
                LedgerDatabase.MIGRATION_1_2, LedgerDatabase.MIGRATION_2_3, LedgerDatabase.MIGRATION_3_4,
                LedgerDatabase.MIGRATION_4_5, LedgerDatabase.MIGRATION_5_6, LedgerDatabase.MIGRATION_6_7,
                LedgerDatabase.MIGRATION_7_8, LedgerDatabase.MIGRATION_8_9, LedgerDatabase.MIGRATION_9_10,
            )
            .allowMainThreadQueries()
            .build()
            .also { opened = it }

    private fun names(db: LedgerDatabase, type: String, like: String): List<String> =
        db.openHelper.writableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = '$type' AND name LIKE '$like'")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private suspend fun assertCommonOutcome(db: LedgerDatabase, from: Int) {
        // Money survives, and nothing is derived or invented for it.
        val account = db.accountDao().getById("a1")!!
        assertEquals(10_000L, account.balanceMinor)
        assertEquals("INR", account.currency)
        if (from < 7) {
            assertNull(account.openingBalanceMinor)
            assertFalse(account.excludeFromStats)
        }
        val tx = db.transactionDao().getById("t1")!!
        assertEquals(-500L, tx.amountMinor)
        assertEquals("Chai", tx.merchant)
        if (from < 7) {
            assertNull(tx.appliedMinor)
            assertNull(tx.appliedTransferMinor)
            assertEquals("", tx.linkType)
            assertEquals("", tx.linkId)
        }
        if (from >= 3) {
            val debt = db.debtDao().getById("d1")!!
            assertEquals(3_000L, debt.remainingAmountMinor)
            assertEquals(5_000L, debt.totalAmountMinor)
            if (from < 8) assertNull(debt.unlinkedPaidMinor)
            if (from < 9) assertEquals("", debt.upiId)
        }
        if (from >= 1) {
            val planned = db.plannedPaymentDao().getById("p1")!!
            assertEquals(700L, planned.amountMinor)
            if (from < 7) assertEquals(0, planned.anchorDay)
        }
        // Tables added on the way exist and are empty, and the dropped search index is gone.
        assertTrue(db.reminderDao().getAllActive().isEmpty())
        assertEquals(0, db.nudgeLogDao().allKeys().size)
        assertTrue(names(db, "table", "transactions_fts%").isEmpty())
        assertTrue(names(db, "trigger", "room_fts_content_sync%").isEmpty())
        assertEquals(
            listOf("index_transactions_deletedAtEpochMs_occurredAtEpochMs"),
            names(db, "index", "index_transactions_deletedAt%"),
        )
        // Still fully usable after the upgrade.
        db.recordTransactionAtomic(db.transactionDao().getById("t1")!!.copy(merchant = "Chai again", updatedAtEpochMs = 2_000L))
        assertEquals("Chai again", db.transactionDao().getById("t1")!!.merchant)
        assertNotNull(db.accountDao().getById("a1"))
    }

    private fun migrateFrom(from: Int) = runTest {
        createOldDatabase(from)
        assertCommonOutcome(openThroughChain(), from)
    }

    @Test fun v1ThroughTheWholeChain() = migrateFrom(1)
    @Test fun v2ThroughTheWholeChain() = migrateFrom(2)
    @Test fun v3ThroughTheWholeChain() = migrateFrom(3)
    @Test fun v4ThroughTheWholeChain() = migrateFrom(4)
    @Test fun v5ThroughTheWholeChain() = migrateFrom(5)

    /** The big one: 8 columns incl. appliedMinor and linkType, for everyone who updates from 2.1 or earlier. */
    @Test fun v6To7() = migrateFrom(6)
    @Test fun v7To8() = migrateFrom(7)
    @Test fun v8To9() = migrateFrom(8)
    @Test fun v9To10() = migrateFrom(9)
}
