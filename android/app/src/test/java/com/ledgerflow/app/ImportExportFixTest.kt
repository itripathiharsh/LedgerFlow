package com.ledgerflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ledgerflow.app.backup.AutoBackup
import com.ledgerflow.app.backup.BackupCrypto
import com.ledgerflow.app.backup.BackupResult
import com.ledgerflow.app.backup.BackupSnapshot
import com.ledgerflow.app.backup.FoundBackup
import com.ledgerflow.app.data.local.LedgerDatabase
import com.ledgerflow.app.data.local.ReminderEntity
import com.ledgerflow.app.data.local.SeedData
import com.ledgerflow.app.data.sync.LedgerSyncRepository
import com.ledgerflow.app.domain.CsvSafety
import com.ledgerflow.app.domain.FxConverter
import com.ledgerflow.app.domain.ImportParser
import com.ledgerflow.app.domain.ParsedImportResult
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
import java.io.File
import java.security.Key
import java.security.Security
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Regression tests for audit report 09 (import / export / backup). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportExportFixTest {
    private lateinit var context: Context
    private lateinit var vault: VaultStore
    private val databases = mutableListOf<LedgerDatabase>()
    private val day = 86_400_000L
    private val hour = 3_600_000L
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
        File(context.filesDir, "backups").deleteRecursively()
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

    private fun parse(csv: String, currency: String = "INR") =
        ImportParser.parseTransactionsCsvOrJson(csv, currency, nowMs = 1_780_000_000_000L)

    private fun snapshot(text: String) = BackupSnapshot("{\"v\":\"$text\"}", AutoBackup.digestOf(text))

    private fun write(folder: MemoryFolder, text: String, at: Long, password: String = "") =
        AutoBackup.write(folder, snapshot(text), password, "", at, ZoneOffset.UTC)

    // ---- IE-01: preview, sign inference, undo ----

    @Test
    fun ie01_aFileOfPositiveNumbersWithoutATypeColumnIsFlaggedAndCanBeFlipped() {
        val csv = "Date,Description,Amount\n2026-11-01,Tea,120.00\n2026-11-02,Milk,60.00\n"
        val parsed = parse(csv) as ParsedImportResult.Transactions
        assertTrue(parsed.everyRowReadAsIncome)
        assertEquals(listOf("INCOME", "INCOME"), parsed.drafts.map { it.txType })
        val flipped = ImportParser.flipDirections(parsed.drafts)
        assertEquals(listOf("EXPENSE", "EXPENSE"), flipped.map { it.txType })
        assertEquals(listOf(-12_000L, -6_000L), flipped.map { it.amountMinor })

        // One negative amount, or a type column, means the file does say which way the money went.
        val signed = parse("Date,Description,Amount\n2026-11-01,Tea,-120.00\n2026-11-02,Pay,60.00\n")
            as ParsedImportResult.Transactions
        assertFalse(signed.everyRowReadAsIncome)
        val typed = parse("Date,Description,Amount,Type\n2026-11-01,Tea,120.00,Expense\n") as ParsedImportResult.Transactions
        assertFalse(typed.everyRowReadAsIncome)
    }

    @Test
    fun ie01_previewNamesTheAccountThenImportCanBeFlippedAndUndone() = runTest {
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        val account = db.accountDao().getAllActive().first()
        val before = account.balanceMinor
        val csv = "Date,Description,Amount\n2026-11-01,Tea,120.00\n2026-11-02,Milk,60.00\n".toByteArray()

        val preview = repo.previewExternalImport(csv, account.id, "INR")!!
        assertEquals(account.name, preview.accountName)
        assertEquals(2, preview.incomeCount)
        assertEquals(0, preview.expenseCount)
        assertEquals(18_000L, preview.incomeByCurrency["INR"])
        assertTrue(preview.everyRowReadAsIncome)
        // Previewing writes nothing.
        assertEquals(before, db.accountDao().getById(account.id)!!.balanceMinor)
        assertTrue(repo.previewExternalImport(csv, account.id, "INR", flipDirection = true)!!.expenseCount == 2)

        val outcome = repo.importExternalDataOffline(csv, account.id, "INR", flipDirection = true)
        assertEquals(2, outcome.importedTransactions)
        assertEquals(2, outcome.importedIds.size)
        assertEquals(before - 18_000L, db.accountDao().getById(account.id)!!.balanceMinor)

        assertEquals(2, repo.undoImport(outcome.importedIds, outcome.createdAccountIds))
        assertEquals(before, db.accountDao().getById(account.id)!!.balanceMinor)
        assertEquals(0, repo.undoImport(outcome.importedIds, outcome.createdAccountIds))
    }

    @Test
    fun ie01_aBackupOrABrokenFileIsNotPreviewedAsTransactions() = runTest {
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        assertNull(repo.previewExternalImport("%PDF-1.7 x".toByteArray(), null, "INR"))
        assertNull(repo.previewExternalImport(repo.exportVaultJson().toByteArray(), null, "INR"))
        assertNotNull(repo.previewExternalImport("nothing useful here\nat all".toByteArray(), null, "INR")!!.error)
    }

    // ---- IE-02 ----

    @Test
    fun ie02_aDollarSignMeansTheUsersOwnDollar() {
        assertEquals("CAD", ImportParser.parseAmountCell("$12.50", null, "CAD")!!.currencyHint)
        assertEquals("AUD", ImportParser.parseAmountCell("$12.50", null, "AUD")!!.currencyHint)
        assertEquals("USD", ImportParser.parseAmountCell("$12.50", null, "INR")!!.currencyHint)
        assertEquals("CNY", ImportParser.parseAmountCell("¥5", null, "CNY")!!.currencyHint)
        assertEquals("JPY", ImportParser.parseAmountCell("¥5", null, "USD")!!.currencyHint)
        val rows = parse("Date,Description,Amount\n2026-11-01,Tea,\$12.50\n", "SGD") as ParsedImportResult.Transactions
        assertEquals("SGD", rows.drafts.single().currency)
    }

    // ---- IE-12 ----

    @Test
    fun ie12_oneDotAndThreeDigitsIsAThousandsSeparator() {
        assertEquals(123_400L, ImportParser.parseAmountCell("1.234", null, "INR")!!.minor)
        assertEquals(1_234_500L, ImportParser.parseAmountCell("12.345", null, "EUR")!!.minor)
        assertEquals(123_456L, ImportParser.parseAmountCell("1.234,56", null, "EUR")!!.minor)
        // Still decimals: two digits, a leading zero,.
        assertEquals(1_250L, ImportParser.parseAmountCell("12.50", null, "INR")!!.minor)
        assertEquals(12L, ImportParser.parseAmountCell("0.123", null, "INR")!!.minor)
    }

    // ---- IE-13 ----

    @Test
    fun ie13_importingAnUndatedFileTwiceAddsNothingTheSecondTime() = runTest {
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        val csv = "Description,Amount\nTea,-40.00\nMilk,-60.00\n".toByteArray()
        assertEquals(2, repo.importExternalDataOffline(csv, null, "INR").importedTransactions)
        Thread.sleep(1_100)
        val again = repo.importExternalDataOffline(csv, null, "INR")
        assertEquals(0, again.importedTransactions)
    }

    // ---- IE-14 / IE-15 ----

    @Test
    fun ie14_anAccountTypeColumnIsNotTheTypeColumn() {
        val parsed = parse(
            "Date,Description,Account Type,Amount\n2026-11-01,Tea,Credit Card,-50.00\n2026-11-02,Pay,Savings,70.00\n",
        ) as ParsedImportResult.Transactions
        assertEquals(listOf("EXPENSE", "INCOME"), parsed.drafts.map { it.txType })
        assertNull(parsed.drafts[0].accountHint)
    }

    @Test
    fun ie15_aValueDateIsNeverReadAsTheAmount() {
        val parsed = parse(
            "Description,Value Date,Debit,Credit\nTea,28/11/2026,,\nCoffee,28/11/2026,50.00,\n",
        ) as ParsedImportResult.Transactions
        assertEquals(listOf("Coffee"), parsed.drafts.map { it.merchant })
        assertEquals(-5_000L, parsed.drafts.single().amountMinor)
    }

    // ---- IE-30 ----

    @Test
    fun ie30_aTextThatReallyStartsWithAnApostropheComesBackUnchanged() {
        listOf("'=x", "=x", "'abc", "-5", "''+1", "plain", "'").forEach { text ->
            assertEquals(text, CsvSafety.unescape(CsvSafety.escape(text)))
        }
        assertEquals("'=x", CsvSafety.escape("=x"))
    }

    // ---- IE-03 / IE-07: files left on the phone ----

    @Test
    fun ie03_deletingEverythingRemovesTheSafetyCopiesAndTheyAreProtectedByThePassword() = runTest {
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        val plainCopy = repo.saveDeviceBackup("before-clear")
        assertTrue(plainCopy.name.endsWith(".json"))
        vault.update { it.copy(autoBackupPassphrase = "secret-pass") }
        val lockedCopy = repo.saveDeviceBackup("before-clear")
        assertTrue(lockedCopy.name.endsWith(".lfb"))
        assertFalse(lockedCopy.readBytes().decodeToString().contains("accounts"))
        assertNotNull(BackupCrypto.decrypt(lockedCopy.readBytes(), "secret-pass"))
        assertNotNull(repo.latestDeviceBackup())

        repo.deleteDeviceBackups()
        assertNull(repo.latestDeviceBackup())
        assertFalse(File(context.filesDir, "backups").exists())
    }

    // ---- IE-04 / IE-08 / IE-09 / IE-19 ----

    @Test
    fun ie04_aTruncatedNewestFileFallsBackToTheEarlierCopy() {
        val folder = MemoryFolder()
        write(folder, "one", start, "secret-pass")
        write(folder, "two", start + day, "secret-pass")
        val latest = folder.files.getValue("LedgerFlow-backup.lfb")
        folder.files["LedgerFlow-backup.lfb"] = latest.copyOf(latest.size - 7)
        val found = AutoBackup.find(folder, listOf("secret-pass"))!!
        assertEquals("LedgerFlow-backup-previous.lfb", found.name)
        assertEquals("{\"v\":\"one\"}", BackupCrypto.decrypt(found.bytes, "secret-pass")!!.decodeToString())
        // With nothing readable, the newest well-formed file is still offered so a password can be asked for.
        assertNotNull(AutoBackup.find(folder, listOf("another-pass")))
    }

    @Test
    fun ie08_oneMoreEditCannotReplaceTheEarlierCopyAtOnce() {
        val folder = MemoryFolder()
        write(folder, "good", start)
        write(folder, "cleared", start + 10 * 60_000L)
        write(folder, "cleared-and-edited", start + 20 * 60_000L)
        assertEquals("{\"v\":\"good\"}", folder.files.getValue("LedgerFlow-backup-previous.json").decodeToString())
        // An hour later the earlier copy is allowed to move on.
        write(folder, "later", start + 2 * hour)
        assertEquals("{\"v\":\"cleared-and-edited\"}", folder.files.getValue("LedgerFlow-backup-previous.json").decodeToString())
    }

    @Test
    fun ie09_aBackupFoundInANewFolderStaysAfterTheRotation() {
        val folder = MemoryFolder()
        val other = FoundBackup("LedgerFlow-backup.json", "{\"v\":\"other phone\"}".toByteArray())
        assertTrue(AutoBackup.preserve(folder, other, start))
        (0..5).forEach { write(folder, "mine-$it", start + it * 2 * hour) }
        val kept = folder.files.keys.single { it.startsWith("LedgerFlow-kept-") }
        assertEquals("{\"v\":\"other phone\"}", folder.files.getValue(kept).decodeToString())
    }

    @Test
    fun ie19_changingThePasswordRetiresTheOldOneEverywhere() {
        val folder = MemoryFolder()
        write(folder, "one", start, "old-password")
        write(folder, "two", start + day, "old-password")
        assertEquals(0, AutoBackup.rekey(folder, "old-password", "new-password"))
        folder.files.filterKeys { it.endsWith(".lfb") && !it.startsWith("LedgerFlow-kept") }.forEach { (name, bytes) ->
            assertNull(name, BackupCrypto.decrypt(bytes, "old-password"))
            assertNotNull(name, BackupCrypto.decrypt(bytes, "new-password"))
        }
        // Removing the password leaves readable files only, with no leftover protected copy.
        assertEquals(0, AutoBackup.rekey(folder, "new-password", ""))
        assertTrue(folder.files.keys.toString(), folder.files.keys.none { it.endsWith(".lfb") })
        assertEquals("{\"v\":\"one\"}", folder.files.getValue("LedgerFlow-backup-previous.json").decodeToString())
    }

    // ---- IE-26 ----

    @Test
    fun ie26_newFilesUseMoreRoundsAndOldOnesStillOpen() {
        val locked = BackupCrypto.encrypt("data".toByteArray(), "long-enough-1")
        assertEquals("LFB2", locked.copyOf(4).decodeToString())
        assertEquals("data", BackupCrypto.decrypt(locked, "long-enough-1")!!.decodeToString())

        // A file written by the previous version: LFB1, 150,000 rounds.
        val salt = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { (it + 3).toByte() }
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec("old-style-pw".toCharArray(), salt, 150_000, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val magic = "LFB1".toByteArray()
        cipher.updateAAD(magic)
        val legacy = magic + salt + iv + cipher.doFinal("older file".toByteArray())
        assertTrue(BackupCrypto.isEncrypted(legacy))
        assertEquals("older file", BackupCrypto.decrypt(legacy, "old-style-pw")!!.decodeToString())
    }

    // ---- IE-10 / IE-11 ----

    @Test
    fun ie10_restoringABackupWithoutAReminderSectionKeepsTheCurrentReminders() = runTest {
        val db = database()
        val now = System.currentTimeMillis()
        db.saveReminderAtomic(
            ReminderEntity(id = "rem", title = "Premium", dueAtEpochMs = now + day, createdAtEpochMs = now, updatedAtEpochMs = now),
            now,
        )
        val repo = LedgerSyncRepository(context, db, vault)
        val full = repo.exportVaultJson()
        // A backup made before reminders existed has no such key at all.
        val old = full.replace(Regex("\"reminders\"\\s*:\\s*\\[[^\\]]*\\]\\s*,?"), "")
        assertFalse(old.contains("\"reminders\""))
        repo.importExternalDataOffline(old.toByteArray(), defaultCurrency = "INR", replaceExisting = true)
        assertNotNull(db.reminderDao().getById("rem")!!.takeIf { it.deletedAtEpochMs == null })
        // A backup that has the section, empty, does replace.
        val empty = full.replace(Regex("\"reminders\"\\s*:\\s*\\[[^\\]]*\\]"), "\"reminders\": []")
        repo.importExternalDataOffline(empty.toByteArray(), defaultCurrency = "INR", replaceExisting = true)
        assertNotNull(db.reminderDao().getById("rem")!!.deletedAtEpochMs)
    }

    @Test
    fun ie11_aRestoreBringsBackTheCurrencyAndSettings() = runTest {
        vault.update { it.copy(baseCurrency = "INR", userName = "Asha", themeMode = "DARK", myUpiId = "asha@upi", hideBalances = true) }
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        val json = repo.exportVaultJson()

        vault.update { it.copy(baseCurrency = "EUR", userName = "", themeMode = "LIGHT", myUpiId = "", hideBalances = false) }
        val other = database()
        LedgerSyncRepository(context, other, vault)
            .importExternalDataOffline(json.toByteArray(), defaultCurrency = "EUR", replaceExisting = true)
        val state = vault.read()
        assertEquals("INR", state.baseCurrency)
        assertEquals("Asha", state.userName)
        assertEquals("DARK", state.themeMode)
        assertEquals("asha@upi", state.myUpiId)
        assertTrue(state.hideBalances)
        // Secrets and the app lock never travel.
        assertFalse(json.contains("pinHash"))
        assertFalse(json.contains("accessToken"))
    }

    @Test
    fun ie06_theBackupReadsInOneTransactionAndStaysConsistent() = runTest {
        val db = database()
        val repo = LedgerSyncRepository(context, db, vault)
        val snapshot = repo.backupSnapshot()
        assertEquals(snapshot.digest, repo.backupSnapshot().digest)
        assertTrue(snapshot.json.contains("\"settings\""))
    }

    @Test
    fun ie04_aBackupWrittenByTheRunnerIsFoundWithItsPassword() {
        val folder = MemoryFolder()
        val result = write(folder, "one", start, "secret-pass")
        assertTrue(result is BackupResult.Written)
        assertNotNull(AutoBackup.find(folder, listOf("secret-pass")))
    }
}
