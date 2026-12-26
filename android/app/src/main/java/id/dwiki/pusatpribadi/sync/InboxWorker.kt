package id.dwiki.pusatpribadi.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import id.dwiki.pusatpribadi.PusatApp
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** Polls /v1/inbox every 15 minutes (no FCM, spec §5) and shows Gmail-only Direct Reply prompts. */
class InboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as? PusatApp)?.container ?: return Result.success()
        return try {
            InboxPoller(container::api, PrefsSeenInbox(applicationContext)) {
                if (it.kind == "hermes") {
                    container.directReplyNotifier.showHermes(it)
                } else {
                    container.directReplyNotifier.promptInbox(it)
                }
            }.pollOnce()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE = "inbox-poll"

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<InboxWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
