package com.ledgerflow.app.backup

import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.util.Locale

/** One export of the user's data: the file body, and a fingerprint that ignores when it was made. */
data class BackupSnapshot(val json: String, val digest: String)

sealed interface BackupResult {
    data class Written(val digest: String, val atEpochMs: Long) : BackupResult
    data object Unchanged : BackupResult

    /** There is nothing of the user's to save, and an older copy must not be replaced by emptiness. */
    data object NothingToSave : BackupResult
    data class Failed(val reason: String) : BackupResult
}

/** A backup file already in a folder. */
data class FoundBackup(val name: String, val bytes: ByteArray) {
    val encrypted: Boolean get() = BackupCrypto.isEncrypted(bytes)
}

/**
 * Keeps a folder holding the latest copy, an earlier copy, and the first copy of each of the last weeks.
 * The earlier copy is only replaced when it is at least [PREVIOUS_MIN_AGE_MS] old, so a mistake followed by
 * a few more edits cannot push the last good state out at once. The earlier copy is secured before the
 * latest is touched, and every write is read back.
 */
object AutoBackup {
    private const val BASE = "LedgerFlow-backup"
    private const val PREVIOUS = "LedgerFlow-backup-previous"
    private const val WEEKLY = "LedgerFlow-week-"
    private const val PREVIOUS_STAMP = "LedgerFlow-previous-at-"
    private const val KEPT = "LedgerFlow-kept-"
    const val WEEKS_KEPT = 4
    const val PREVIOUS_MIN_AGE_MS = 60 * 60_000L
    private const val KEPT_COPIES = 3

    private fun extension(encrypted: Boolean) = if (encrypted) ".lfb" else ".json"

    fun latestName(encrypted: Boolean) = BASE + extension(encrypted)

    private fun weekLabel(nowMs: Long, zone: ZoneId): String {
        val date = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return String.format(
            Locale.US, "%d-W%02d",
            date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
        )
    }

    /**
     * The newest copy in the folder that can really be read, preferring the latest over the one before it.
     * When [passphrases] is given, a protected file is only accepted when one of them opens it: a copy cut
     * short by a crash still looks like a long enough file. When no copy can be opened, the newest
     * well-formed one is returned so the user can be asked for its password.
     */
    fun find(folder: BackupFolder, passphrases: List<String>? = null): FoundBackup? {
        val names = folder.names()?.toSet() ?: return null
        val candidates = listOf("$BASE.lfb", "$BASE.json", "$PREVIOUS.lfb", "$PREVIOUS.json") +
            names.filter { it.startsWith(WEEKLY) }.sortedByDescending { it } +
            names.filter { it.startsWith(KEPT) }.sortedByDescending { it }
        val known = passphrases.orEmpty().filter { it.isNotEmpty() }
        var fallback: FoundBackup? = null
        for (name in candidates) {
            if (name !in names) continue
            val bytes = folder.read(name) ?: continue
            if (!looksComplete(bytes)) continue
            val found = FoundBackup(name, bytes)
            if (passphrases == null || !found.encrypted) return found
            if (known.any { BackupCrypto.decrypt(bytes, it) != null }) return found
            if (fallback == null) fallback = found
        }
        return fallback
    }

    /**
     * Keeps a copy found in a folder that is about to be written to, in a file the rotation never replaces
     * (the three newest are kept). Returns whether it was saved.
     */
    fun preserve(folder: BackupFolder, found: FoundBackup, nowMs: Long): Boolean {
        val ext = extension(found.encrypted)
        if (!writeChecked(folder, KEPT + nowMs + ext, found.bytes)) return false
        folder.names().orEmpty()
            .filter { it.startsWith(KEPT) }
            .sortedByDescending { it }
            .drop(KEPT_COPIES)
            .forEach { folder.delete(it) }
        return true
    }

    /**
     * Re-saves every latest, earlier and weekly copy under a new password (or none), so that an old
     * password stops opening old history and a removed password leaves no protected leftovers. Copies the
     * old password does not open are left alone. Returns how many could not be converted.
     */
    fun rekey(folder: BackupFolder, oldPassphrase: String, newPassphrase: String): Int {
        val names = folder.names() ?: return 0
        var failed = 0
        names.filter { n ->
            n.startsWith(BASE) || (n.startsWith(PREVIOUS) && !n.startsWith(PREVIOUS_STAMP)) || n.startsWith(WEEKLY)
        }.forEach { name ->
            val bytes = folder.read(name) ?: return@forEach
            val plain = if (BackupCrypto.isEncrypted(bytes)) {
                if (oldPassphrase.isEmpty()) null else BackupCrypto.decrypt(bytes, oldPassphrase)
            } else {
                bytes
            }
            if (plain == null) {
                failed++
                return@forEach
            }
            val encrypted = newPassphrase.isNotEmpty()
            val target = name.substringBeforeLast('.') + extension(encrypted)
            val payload = if (encrypted) BackupCrypto.encrypt(plain, newPassphrase) else plain
            if (!writeChecked(folder, target, payload)) {
                failed++
                return@forEach
            }
            if (target != name) folder.delete(name)
        }
        return failed
    }

    /** Rejects a file cut short while being written. */
    private fun looksComplete(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        if (BackupCrypto.isEncrypted(bytes)) return bytes.size > 48
        var end = bytes.size - 1
        while (end > 0 && bytes[end].toInt().toChar().isWhitespace()) end--
        return bytes[0] == '{'.code.toByte() && bytes[end] == '}'.code.toByte()
    }

    fun write(
        folder: BackupFolder,
        snapshot: BackupSnapshot?,
        passphrase: String,
        lastDigest: String,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        force: Boolean = false,
    ): BackupResult {
        if (snapshot == null) return BackupResult.NothingToSave
        val names = folder.names()?.toSet()
            ?: return BackupResult.Failed("The backup folder can no longer be opened. Choose it again.")
        val encrypted = passphrase.isNotEmpty()
        val latest = latestName(encrypted)
        if (!force && snapshot.digest == lastDigest && latest in names) return BackupResult.Unchanged

        val plain = snapshot.json.toByteArray(Charsets.UTF_8)
        val payload = if (encrypted) BackupCrypto.encrypt(plain, passphrase) else plain

        // The latest copy may be of the other kind if a password was just added or removed.
        val otherLatest = latestName(!encrypted)
        val outgoing = listOf(latest, otherLatest).firstOrNull { it in names }
        if (outgoing != null) {
            val old = folder.read(outgoing)
            // A damaged latest file must not take the place of a good earlier one.
            if (old != null && looksComplete(old)) {
                val stampedAt = names.firstNotNullOfOrNull {
                    if (it.startsWith(PREVIOUS_STAMP)) it.removePrefix(PREVIOUS_STAMP).removeSuffix(".stamp").toLongOrNull() else null
                }
                val hasPrevious = names.any { it.startsWith(PREVIOUS) }
                val recent = hasPrevious && stampedAt != null && nowMs - stampedAt in 0 until PREVIOUS_MIN_AGE_MS
                if (!recent) {
                    val kept = if (encrypted && !BackupCrypto.isEncrypted(old)) {
                        BackupCrypto.encrypt(old, passphrase)
                    } else {
                        old
                    }
                    val keptName = PREVIOUS + extension(BackupCrypto.isEncrypted(kept))
                    if (!writeChecked(folder, keptName, kept)) {
                        return BackupResult.Failed("Could not keep the earlier copy, so nothing was changed.")
                    }
                    // Never leave two earlier copies of different kinds, where the older one could be preferred.
                    names.filter { it.startsWith(PREVIOUS) && it != keptName }.forEach { folder.delete(it) }
                    val stamp = PREVIOUS_STAMP + nowMs + ".stamp"
                    if (writeChecked(folder, stamp, byteArrayOf(0x31))) {
                        names.filter { it.startsWith(PREVIOUS_STAMP) && it != stamp }.forEach { folder.delete(it) }
                    }
                }
            }
        }
        if (!writeChecked(folder, latest, payload)) {
            return BackupResult.Failed("The backup could not be written. Check free space and the folder.")
        }
        if (otherLatest in names) folder.delete(otherLatest)

        val label = WEEKLY + weekLabel(nowMs, zone)
        if ("$label.json" !in names && "$label.lfb" !in names) writeChecked(folder, label + extension(encrypted), payload)
        if (encrypted) protectReadableCopies(folder, passphrase)
        folder.names().orEmpty()
            .filter { it.startsWith(WEEKLY) }
            .sortedByDescending { it }
            .drop(WEEKS_KEPT)
            .forEach { folder.delete(it) }
        return BackupResult.Written(snapshot.digest, nowMs)
    }

    /**
     * Once there is a password, readable copies must not stay behind. Each is replaced by a protected
     * one first, so no history is lost.
     */
    private fun protectReadableCopies(folder: BackupFolder, passphrase: String) {
        val names = folder.names()?.toSet() ?: return
        names.filter { (it.startsWith(PREVIOUS) || it.startsWith(WEEKLY)) && it.endsWith(".json") }
            .forEach { name ->
                val plain = folder.read(name) ?: return@forEach
                val locked = name.removeSuffix(".json") + ".lfb"
                // A protected earlier copy made in this run is newer than the readable one.
                if (folder.names().orEmpty().contains(locked) ||
                    writeChecked(folder, locked, BackupCrypto.encrypt(plain, passphrase))
                ) {
                    folder.delete(name)
                }
            }
    }

    private fun writeChecked(folder: BackupFolder, name: String, bytes: ByteArray): Boolean =
        folder.write(name, bytes) && folder.read(name)?.contentEquals(bytes) == true

    fun digestOf(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
