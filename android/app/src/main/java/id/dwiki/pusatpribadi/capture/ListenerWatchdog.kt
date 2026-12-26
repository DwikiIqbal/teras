package id.dwiki.pusatpribadi.capture

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/** Detects a silently unbound listener (common on Samsung) and asks the system to rebind it. */
object ListenerWatchdog {
    const val SILENCE_MS = 6 * 60 * 60 * 1000L

    fun shouldRebind(lastSeenMax: Long?, now: Long, granted: Boolean): Boolean =
        granted && (lastSeenMax == null || now - lastSeenMax > SILENCE_MS)

    fun isGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun requestRebind(context: Context) {
        NotificationListenerService.requestRebind(ComponentName(context, CaptureListener::class.java))
    }
}
