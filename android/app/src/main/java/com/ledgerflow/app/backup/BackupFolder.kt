package com.ledgerflow.app.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/** The few things backups need from a folder, so the rules can be tested without Android storage. */
interface BackupFolder {
    /** File names in the folder, or null when it can no longer be reached. */
    fun names(): List<String>?

    fun read(name: String): ByteArray?

    /** Creates or replaces a file. */
    fun write(name: String, bytes: ByteArray): Boolean

    fun delete(name: String): Boolean
}

/** A folder the user picked with Android's folder chooser. */
class TreeBackupFolder(private val context: Context, private val tree: Uri) : BackupFolder {
    private val resolver = context.contentResolver

    /** Name to document, for the files directly inside the folder. */
    private fun children(): Map<String, Uri>? = runCatching {
        val parent = DocumentsContract.getTreeDocumentId(tree)
        val query = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val found = LinkedHashMap<String, Uri>()
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        val cursor = resolver.query(query, columns, null, null, null) ?: return null
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val name = it.getString(1) ?: continue
                found[name] = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            }
        }
        found
    }.getOrNull()

    override fun names(): List<String>? = children()?.keys?.toList()

    override fun read(name: String): ByteArray? = runCatching {
        val document = children()?.get(name) ?: return null
        resolver.openInputStream(document)?.use { input ->
            val bytes = input.readBytes()
            bytes.takeIf { it.size <= MAX_BYTES }
        }
    }.getOrNull()

    override fun write(name: String, bytes: ByteArray): Boolean = runCatching {
        val existing = children() ?: return false
        val target = existing[name] ?: run {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val type = if (name.endsWith(".json")) "application/json" else "application/octet-stream"
            DocumentsContract.createDocument(resolver, parent, type, name)
        } ?: return false
        // "wt" empties the file first, so a shorter backup leaves nothing of the longer one behind.
        resolver.openOutputStream(target, "wt")?.use { it.write(bytes) } ?: return false
        true
    }.getOrDefault(false)

    override fun delete(name: String): Boolean = runCatching {
        val document = children()?.get(name) ?: return false
        DocumentsContract.deleteDocument(resolver, document)
    }.getOrDefault(false)

    companion object {
        private const val MAX_BYTES = 40 * 1024 * 1024
        private const val FLAGS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Keeps access to the folder after the app restarts. */
        fun keepAccess(context: Context, tree: Uri): Boolean = runCatching {
            context.contentResolver.takePersistableUriPermission(tree, FLAGS)
            true
        }.getOrDefault(false)

        fun releaseAccess(context: Context, tree: String) {
            if (tree.isBlank()) return
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(tree), FLAGS) }
        }

        /** A readable name for the chosen folder, such as "Documents/LedgerFlow". */
        fun label(tree: String): String = runCatching {
            val id = DocumentsContract.getTreeDocumentId(Uri.parse(tree))
            id.substringAfter(':').ifBlank { id }
        }.getOrDefault(tree)
    }
}
