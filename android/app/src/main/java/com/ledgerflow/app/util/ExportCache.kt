package com.ledgerflow.app.util

import android.content.Context
import java.io.File

/** Files written only so another app can be handed them. */
object ExportCache {
    /** Long enough for the receiving app to read a file that was just shared. */
    private const val KEEP_MS = 10 * 60 * 1000L

    fun directory(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    fun purge(context: Context, nowMs: Long = System.currentTimeMillis()) {
        directory(context).listFiles()
            ?.filter { nowMs - it.lastModified() >= KEEP_MS }
            ?.forEach { it.delete() }
    }
}
