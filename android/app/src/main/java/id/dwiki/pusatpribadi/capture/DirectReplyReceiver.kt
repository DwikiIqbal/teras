package id.dwiki.pusatpribadi.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import id.dwiki.pusatpribadi.PusatApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Receives inline [RemoteInput] replies from [DirectReplyNotifier] and persists them cleanly
 * off the main thread via [goAsync].
 */
class DirectReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val target = QuickNoteTarget.fromIntent(intent) ?: return
        val container = (context.applicationContext as? PusatApp)?.container ?: return
        val notificationId = DirectReplyNotifier.notificationId(target.pkg, target.key, target.postedAtEpochMs)
        val replyText = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(DirectReplyNotifier.KEY_REPLY_NOTE)
            ?.toString()
        if (replyText == null) {
            container.directReplyNotifier.cancel(notificationId)
            return
        }
        val pendingResult: PendingResult? = goAsync()
        container.quickCard.queue.drop(target.pkg, target.key)

        container.appScope.launch {
            try {
                val saved = container.noteRepository.saveNote(
                    outboxId = target.outboxId,
                    pkg = target.pkg,
                    key = target.key,
                    postedAtEpochMs = target.postedAtEpochMs,
                    zoneId = target.zoneId,
                    rawNote = replyText,
                )
                if (saved) {
                    container.directReplyNotifier.showSavedConfirmation(notificationId, target.summary)
                } else {
                    container.directReplyNotifier.cancel(notificationId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "failed to save direct reply note for ${target.pkg}", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private companion object {
        const val TAG = "DirectReplyReceiver"
    }
}
