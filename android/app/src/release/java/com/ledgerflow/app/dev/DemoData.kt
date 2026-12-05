package com.ledgerflow.app.dev

import com.ledgerflow.app.data.local.LedgerDatabase

/** Release builds carry no test data: this stub does nothing, and the real loader is not compiled in. */
object DemoData {
    const val available = false

    suspend fun load(db: LedgerDatabase, nowMs: Long = System.currentTimeMillis()): Int = 0

    suspend fun remove(db: LedgerDatabase): Int = 0
}
