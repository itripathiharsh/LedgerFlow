package com.ledgerflow.app.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.plus
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps one action per key from running twice, so a double tap on "Record" or "Skip" cannot post or
 * skip two occurrences. A second call while the first is still running is dropped, and so is one that
 * arrives within [cooldownMs] after it finished (a fast action can be done, and the screen already
 * showing the next state, before the second tap lands). Actions that must also survive a deliberate
 * second tap check the state they were shown (e.g. the bill's due date) inside their transaction.
 */
class ActionGuard(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val blockedUntil = ConcurrentHashMap<String, Long>()

    fun isRunning(key: String): Boolean = key in running

    /** Runs [block] unless [key] is running or cooling down; returns null when it was dropped. */
    suspend fun <T> runOnce(key: String, cooldownMs: Long = 0L, block: suspend () -> T): T? {
        if (!running.add(key)) return null
        if ((blockedUntil[key] ?: 0L) > nowMs()) {
            running.remove(key)
            return null
        }
        try {
            return block()
        } finally {
            if (cooldownMs > 0L) blockedUntil[key] = nowMs() + cooldownMs
            running.remove(key)
        }
    }
}

/**
 * Makes a ViewModel scope survive a failing database write: an exception that nothing caught is
 * handed to [onError] (to show the user a message) instead of crashing the process. Cancellation is
 * never reported, it is how coroutines end normally.
 */
fun CoroutineScope.withUiErrorHandler(onError: (Throwable) -> Unit): CoroutineScope =
    this + CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) onError(throwable)
    }
