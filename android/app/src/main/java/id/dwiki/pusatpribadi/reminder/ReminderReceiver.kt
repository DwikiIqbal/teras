package id.dwiki.pusatpribadi.reminder

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import id.dwiki.pusatpribadi.MainActivity
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.capture.PermissionChecks
import id.dwiki.pusatpribadi.sync.SyncScheduler
import kotlinx.coroutines.launch

/** Posts one deadline reminder; tapping opens the task's Moodle page, or the app for manual tasks. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        if (!PermissionChecks.hasPostNotifications(context)) return
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val url = intent.getStringExtra(EXTRA_URL)
        val open = if (url != null) {
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
        } else {
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ReminderScheduler.ensureChannel(context)
        val n = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_teras_notif)
            .setContentTitle(intent.getStringExtra(EXTRA_TITLE) ?: "Pengingat tugas")
            .setContentText(intent.getStringExtra(EXTRA_BODY).orEmpty())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIF_BASE + id, n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val ACTION = "id.dwiki.pusatpribadi.REMINDER"
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
        const val EXTRA_URL = "url"
        private const val NOTIF_BASE = 50_000
    }
}

/** Alarms are cleared on reboot: sync, which reschedules from the fresh task list. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        SyncScheduler.enqueueSoon(context)
        val container = (context.applicationContext as PusatApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                ReminderScheduler.refresh(context)
            } finally {
                pending.finish()
            }
        }
    }
}
