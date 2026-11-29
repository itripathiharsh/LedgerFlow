package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.backup.AutoBackup
import com.ledgerflow.app.backup.BackupCrypto
import com.ledgerflow.app.backup.BackupFolder
import com.ledgerflow.app.backup.BackupResult
import com.ledgerflow.app.backup.BackupRunner
import com.ledgerflow.app.backup.BackupSnapshot
import com.ledgerflow.app.data.local.AccountEntity
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.local.TransactionEntity
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.security.VaultStore
import kotlinx.coroutines.test.runTest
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
import org.robolectric.annotation.Config
import java.security.Key
import java.security.Security
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

internal class MemoryFolder : BackupFolder {
    val files = LinkedHashMap<String, ByteArray>()
    var reachable = true

    /** Cuts the next write of this file short, as a full disk would. */
    var failWriting: String? = null

    override fun names(): List<String>? = if (reachable) files.keys.toList() else null
    override fun read(name: String): ByteArray? = files[name]
    override fun write(name: String, bytes: ByteArray): Boolean {
        if (name == failWriting) {
            files[name] = bytes.copyOf(bytes.size / 2)
            return false
        }
        files[name] = bytes.copyOf()
        return true
    }
    override fun delete(name: String): Boolean = files.remove(name) != null
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private val databases = mutableListOf<LedgerDatabase>()
    private val day = 86_400_000L
    private val start = 1_780_000_000_000L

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
        FxConverter.resetToBaselineForTests()
        context = ApplicationProvider.getApplicationContext()
        vault = VaultStore(context)
    }

    @After
    fun tearDown() {
        databases.forEach { it.close() }
        VaultStore.clearCacheForTests()
    }

    private suspend fun database(): LedgerDatabase {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        databases.add(db)
        SeedData.ensureMinimalSetup(db, defaultCurrency = "INR", nowMs = 1_700_000_000_000L)
        return db
    }

    private fun snapshot(text: String) = BackupSnapshot("{\"v\":\"$text\"}", AutoBackup.digestOf(text))

    private fun MemoryFolder.text(name: String) = files[name]?.decodeToString()

    private fun write(
        folder: MemoryFolder, text: String, at: Long, password: String = "", lastDigest: String = "",
    ) = AutoBackup.write(folder, snapshot(text), password, lastDigest, at, ZoneOffset.UTC)

    @Test
    fun aPasswordOpensOnlyItsOwnFile() {
        val plain = "hello ledger".toByteArray()
        val locked = BackupCrypto.encrypt(plain, "secret-1")
        assertTrue(BackupCrypto.isEncrypted(locked))
        assertFalse(locked.decodeToString().contains("hello"))
        assertEquals("hello ledger", BackupCrypto.decrypt(locked, "secret-1")!!.decodeToString())
        assertNull(BackupCrypto.decrypt(locked, "secret-2"))
        assertNull(BackupCrypto.decrypt(locked.copyOf(locked.size - 1), "secret-1"))
        assertNull(BackupCrypto.decrypt(plain, "secret-1"))
    }

    @Test
    fun theEarlierCopySurvivesAFailedWrite() {
        val folder = MemoryFolder()
        write(folder, "one", start)
        write(folder, "two", start + day)
        assertEquals("{\"v\":\"two\"}", folder.text("LedgerFlow-backup.json"))
        assertEquals("{\"v\":\"one\"}", folder.text("LedgerFlow-backup-previous.json"))

        folder.failWriting = "LedgerFlow-backup.json"
        assertTrue(write(folder, "three", start + 2 * day) is BackupResult.Failed)
        val found = AutoBackup.find(folder)!!
        assertEquals("{\"v\":\"two\"}", found.bytes.decodeToString())
        // The broken file never becomes the earlier copy.
        folder.failWriting = null
        write(folder, "four", start + 3 * day)
        assertEquals("{\"v\":\"two\"}", folder.text("LedgerFlow-backup-previous.json"))
    }

    @Test
    fun unchangedDataIsNotWrittenAgainAndWeeksAreLimited() {
        val folder = MemoryFolder()
        val first = write(folder, "same", start) as BackupResult.Written
        assertEquals(BackupResult.Unchanged, write(folder, "same", start + day, lastDigest = first.digest))
        // A deleted file is written again even though the data is the same.
        folder.files.remove("LedgerFlow-backup.json")
        assertTrue(write(folder, "same", start + day, lastDigest = first.digest) is BackupResult.Written)
        (1..9).forEach { week -> write(folder, "w$week", start + week * 7 * day) }
        assertEquals(AutoBackup.WEEKS_KEPT, folder.files.keys.count { it.startsWith("LedgerFlow-week-") })
    }

    @Test
    fun addingAPasswordProtectsOlderCopiesWithoutLosingThem() {
        val folder = MemoryFolder()
        write(folder, "one", start)
        write(folder, "two", start + 8 * day)
        write(folder, "three", start + 16 * day, password = "secret-1")
        assertTrue(folder.files.keys.toString(), folder.files.keys.none { it.endsWith(".json") })
        fun open(name: String) = BackupCrypto.decrypt(folder.files.getValue(name), "secret-1")!!.decodeToString()
        assertEquals("{\"v\":\"three\"}", open("LedgerFlow-backup.lfb"))
        assertEquals("{\"v\":\"two\"}", open("LedgerFlow-backup-previous.lfb"))
        assertEquals(3, folder.files.keys.count { it.startsWith("LedgerFlow-week-") })
        // Removing it again leaves one latest file, the readable one.
        write(folder, "four", start + 17 * day)
        assertEquals("{\"v\":\"four\"}", AutoBackup.find(folder)!!.bytes.decodeToString())
        assertFalse("LedgerFlow-backup.lfb" in folder.files)
    }

    @Test
    fun anEmptyPhoneNeverReplacesABackup() = runTest {
        val folder = MemoryFolder()
        write(folder, "mine", start)
        vault.update { it.copy(autoBackupFolder = "content://folder", baseCurrency = "INR") }
        val db = database()
        val result = BackupRunner.run(db, LedgerSyncRepository(context, db, vault), vault, { folder }, force = true)
        assertEquals(BackupResult.NothingToSave, result)
        assertEquals("{\"v\":\"mine\"}", folder.text("LedgerFlow-backup.json"))
    }

    @Test
    fun aBackupBringsEverythingBackAndNotesAFolderThatDisappeared() = runTest {
        val now = System.currentTimeMillis()
        vault.update {
            it.copy(
                autoBackupFolder = "content://folder", baseCurrency = "INR", userName = "Asha",
                autoBackupPassphrase = "secret-1",
            )
        }
        val db = database()
        db.accountDao().upsert(
            AccountEntity(
                "aaaaaaaa-0000-4000-8000-00000000000a", "Bank", accountType = "CHECKING", currency = "INR", balanceMinor = 100_000L,
                createdAtEpochMs = now, updatedAtEpochMs = now,
            )
        )
        db.recordTransactionAtomic(
            TransactionEntity(
                id = "aaaaaaaa-0000-4000-8000-000000000001", accountId = "aaaaaaaa-0000-4000-8000-00000000000a",
                txType = "EXPENSE", amountMinor = -5_000L, currency = "INR", merchant = "Tea",
                occurredAtEpochMs = now, createdAtEpochMs = now, updatedAtEpochMs = now,
            )
        )
        db.saveReminderAtomic(
            ReminderEntity(
                id = "rem", title = "Premium", dueAtEpochMs = now + day, createdAtEpochMs = now, updatedAtEpochMs = now,
            ),
            now,
        )
        val repo = LedgerSyncRepository(context, db, vault)
        assertEquals(repo.backupSnapshot().digest, repo.backupSnapshot().digest)

        val folder = MemoryFolder()
        assertTrue(BackupRunner.run(db, repo, vault, { folder }) is BackupResult.Written)
        assertTrue(vault.read().autoBackupAtEpochMs > 0L)
        assertEquals(BackupResult.Unchanged, BackupRunner.run(db, repo, vault, { folder }))

        val found = AutoBackup.find(folder)!!
        assertTrue(found.encrypted)
        val plain = BackupCrypto.decrypt(found.bytes, "secret-1")!!
        assertEquals("Asha", repo.readBackup(plain)!!.userName)
        val other = database()
        LedgerSyncRepository(context, other, vault)
            .importExternalDataOffline(plain, defaultCurrency = "INR", replaceExisting = true)
        assertNotNull(other.reminderDao().getById("rem"))
        assertEquals(
            95_000L, other.accountDao().getById("aaaaaaaa-0000-4000-8000-00000000000a")!!.balanceMinor,
        )

        folder.reachable = false
        assertTrue(BackupRunner.run(db, repo, vault, { folder }) is BackupResult.Failed)
        assertTrue(vault.read().autoBackupError.isNotBlank())
    }
}
