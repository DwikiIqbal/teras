package id.dwiki.pusatpribadi.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.capture.AllowedApps
import id.dwiki.pusatpribadi.capture.ListenerWatchdog
import id.dwiki.pusatpribadi.data.local.OutboxDao
import id.dwiki.pusatpribadi.data.local.PendingNoteDao
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.reminder.ReminderScheduler
import kotlinx.coroutines.flow.first

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as PusatApp).container
        checkListener(container)
        val result = executeSync(
            outbox = container.database.outboxDao(),
            pendingNotes = container.database.pendingNoteDao(),
            pendingChoices = container.database.pendingChoiceDao(),
            pendingScans = container.database.pendingScanDao(),
            api = container::api,
        )
        // Refresh the task list and move deadline reminders after every sync (spec §17).
        ReminderScheduler.refresh(applicationContext)
        return result
    }

    private suspend fun checkListener(container: id.dwiki.pusatpribadi.AppContainer) {
        val lastSeenMax = AllowedApps.packages.mapNotNull { container.settings.lastSeen(it).first() }.maxOrNull()
        val granted = ListenerWatchdog.isGranted(applicationContext)
        if (ListenerWatchdog.shouldRebind(lastSeenMax, System.currentTimeMillis(), granted)) {
            Log.w(TAG, "no allow-listed notification for 6 h, requesting listener rebind")
            ListenerWatchdog.requestRebind(applicationContext)
        }
    }

    internal companion object {
        private const val TAG = "SyncWorker"
        private const val OUTBOX_RETENTION_MS = 30L * 24 * 60 * 60 * 1000

        internal suspend fun executeSync(
            outbox: OutboxDao,
            pendingNotes: PendingNoteDao,
            pendingChoices: id.dwiki.pusatpribadi.data.local.PendingChoiceDao? = null,
            pendingScans: id.dwiki.pusatpribadi.data.local.PendingScanDao? = null,
            nowMs: () -> Long = System::currentTimeMillis,
            api: suspend () -> PusatApi?,
        ): Result {
            val result = SyncRunner(outbox, pendingNotes, pendingChoices, pendingScans, api).runOnce()
            Log.i(TAG, "sync: $result")
            return when (result) {
                is SyncResult.Sent, SyncResult.NothingToSend, SyncResult.NotConfigured -> {
                    outbox.pruneSentOlderThan(nowMs() - OUTBOX_RETENTION_MS)
                    Result.success()
                }
                is SyncResult.Failed -> if (result.reason == "unauthorized") {
                    Result.failure()
                } else {
                    // Only let retrying notes run without blocking 30-day outbox cleanup once the outbox itself is drained.
                    if (outbox.pending(1).isEmpty()) {
                        outbox.pruneSentOlderThan(nowMs() - OUTBOX_RETENTION_MS)
                    }
                    Result.retry()
                }
            }
        }
    }
}
