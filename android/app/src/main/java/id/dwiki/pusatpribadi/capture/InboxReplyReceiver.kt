package id.dwiki.pusatpribadi.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.sync.InboxReplySender
import kotlinx.coroutines.launch

/** Inline reply on a Gmail-only prompt: PATCH the transaction note, then close the inbox item. */
class InboxReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as? PusatApp)?.container ?: return
        val txId = intent.getLongExtra(DirectReplyNotifier.EXTRA_TX_ID, -1L).takeIf { it > 0 } ?: return
        val inboxId = intent.getLongExtra(DirectReplyNotifier.EXTRA_INBOX_ID, -1L).takeIf { it > 0 } ?: return
        val summary = intent.getStringExtra(DirectReplyNotifier.EXTRA_INBOX_SUMMARY).orEmpty()
        val notifId = DirectReplyNotifier.inboxNotificationId(inboxId)
        if (intent.action == DirectReplyNotifier.ACTION_INBOX_DISMISS) {
            val pending = goAsync()
            container.appScope.launch {
                try {
                    InboxReplySender(container::api).dismiss(inboxId)
                } finally {
                    pending.finish()
                }
            }
            return
        }
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(DirectReplyNotifier.KEY_REPLY_NOTE)
            ?.toString()?.trim()
        if (text.isNullOrEmpty()) {
            container.directReplyNotifier.cancel(notifId)
            return
        }
        val pending = goAsync()
        container.appScope.launch {
            try {
                if (InboxReplySender(container::api).send(txId, inboxId, text)) {
                    container.directReplyNotifier.showSavedConfirmation(notifId, summary)
                } else {
                    container.directReplyNotifier.showFailed(notifId, summary)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
