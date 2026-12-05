package com.ledgerflow.app.util

import android.content.Context
import java.io.File

/** Files written only so another app can be handed them. */
object ExportCache {
    /** Long enough for the receiving app to read a file that was just shared. */
    private const val KEEP_MS = 10 * 60 * 1000L

    fun directory(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    /** Removes every file, including a recent one: nothing waiting to be shared may outlive a full delete. */
    fun purgeAll(context: Context) {
        directory(context).listFiles()?.forEach { it.delete() }
    }

    fun purge(context: Context, nowMs: Long = System.currentTimeMillis()) {
        directory(context).listFiles()
            ?.filter { nowMs - it.lastModified() >= KEEP_MS }
            ?.forEach { it.delete() }
    }
}
