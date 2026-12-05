package com.ledgerflow.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.ledgerflow.app.domain.Percentages
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class RemainingAuditFixesTest {
    @Test
    fun an23_percentagesAlwaysTotalOneHundred() {
        assertEquals(100, Percentages.wholePercents(listOf(1L, 1L, 1L)).sum())
        assertEquals(100, Percentages.wholePercents(listOf(125L, 125L, 250L, 500L)).sum())
        assertEquals(100, Percentages.wholePercents(listOf(505L, 495L)).sum())
        assertEquals(listOf(34, 33, 33), Percentages.wholePercents(listOf(1L, 1L, 1L)))
    }

    @Test
    fun an23_emptyOrZeroInputStaysZero() {
        assertEquals(listOf(0, 0), Percentages.wholePercents(listOf(0L, 0L)))
        assertEquals(emptyList<Int>(), Percentages.wholePercents(emptyList<Long>()))
        assertEquals(listOf(0, 100), Percentages.wholePercents(listOf(-1L, 1L)))
    }

    @Test
    fun s09_aBurstOfEditsLeavesOnePendingSyncAfterTheLastOne() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        try { WorkManager.initialize(
            context,
            Configuration.Builder().setExecutor { it.run() }.build(),
        ) } catch (_: IllegalStateException) { }
        repeat(5) { com.ledgerflow.app.work.SyncWorker.enqueueWhenOnline(context) }
        val infos = WorkManager.getInstance(context).getWorkInfosForUniqueWork("ledgerflow_immediate_sync").get()
        val pending = infos.filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
        assertEquals(1, pending.size)
        assertEquals(0, infos.count { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.SUCCEEDED })
        assertEquals(3L, com.ledgerflow.app.work.SyncWorker.EDIT_DEBOUNCE_SECONDS)
    }
}
