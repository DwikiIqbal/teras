package id.dwiki.pusatpribadi.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.data.remote.PusatApi
import kotlinx.coroutines.launch
import java.io.IOException

/** True when the server gave a final answer (done, already gone, or not undoable); false means try again later. */
internal fun undoSettled(code: Int): Boolean = code in 200..299 || code == 404 || code == 409

/** Runs the undo call; null on a network error. */
internal suspend fun undoCategoryOutcome(api: PusatApi?, categoryId: Long): Boolean {
    if (api == null) return false
    return try {
        undoSettled(api.undoCategory(categoryId).code())
    } catch (_: IOException) {
        false
    }
}

/** "Batalkan" on a "Kategori baru" notice: hide the Gemini-made category on the server, then close the notice. */
class CategoryUndoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as? PusatApp)?.container ?: return
        val categoryId = intent.getLongExtra(DirectReplyNotifier.EXTRA_CATEGORY_ID, -1L).takeIf { it > 0 } ?: return
        val notifId = intent.getIntExtra(DirectReplyNotifier.EXTRA_NOTIFICATION_ID, 0)
        val pending = goAsync()
        container.appScope.launch {
            try {
                if (undoCategoryOutcome(container.api(), categoryId)) {
                    container.directReplyNotifier.cancel(notifId)
                } else {
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(context.applicationContext, "Gagal membatalkan, coba lagi", Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
