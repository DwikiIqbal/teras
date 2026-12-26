package id.dwiki.pusatpribadi.capture

import android.util.Log
import id.dwiki.pusatpribadi.data.local.OutboxDao
import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import kotlinx.coroutines.CancellationException

/**
 * Stores one captured notification. The outbox write comes first and is independent of the
 * "last seen" bookkeeping, so a DataStore failure can never lose a notification.
 */
class CaptureHandler(
    private val dao: OutboxDao,
    private val markSeen: suspend (pkg: String, epochMs: Long) -> Unit,
    private val enqueueSync: () -> Unit,
    private val onPromptCandidate: suspend (outboxId: Long, CapturedNotification) -> Unit = { _, _ -> },
    /**
     * Offers the floating quick card. The Direct Reply prompt is posted too: banking apps (BRImo holds
     * HIDE_OVERLAY_WINDOWS) hide every overlay while they are open, so the card alone would only appear after the
     * owner leaves the app; whichever one is answered first clears the other.
     */
    private val onCardCandidate: suspend (outboxId: Long, CapturedNotification) -> Unit = { _, _ -> },
) {
    suspend fun handle(pkg: String, captured: CapturedNotification?, now: Long) {
        if (captured != null && !OneTimeCode.matches(captured.title, captured.text, captured.bigText)) {
            val id = dao.insertCaptured(RawNotificationEntity.from(captured))
            if (id != -1L) {
                enqueueSync()
                try {
                    onCardCandidate(id, captured)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "could not show quick card for ${captured.pkg}", e)
                }
                if (DirectReplyFilter.shouldPrompt(captured.pkg, captured.title, captured.text, captured.bigText)) {
                    try {
                        onPromptCandidate(id, captured)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "could not prompt direct reply for ${captured.pkg}", e)
                    }
                }
            }
        }
        try {
            markSeen(pkg, now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not record last-seen for $pkg", e)
        }
    }

    private companion object {
        const val TAG = "CaptureHandler"
    }
}
