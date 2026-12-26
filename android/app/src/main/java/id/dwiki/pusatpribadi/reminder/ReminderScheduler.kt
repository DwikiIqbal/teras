package id.dwiki.pusatpribadi.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.data.settings.pusatDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import java.time.ZoneId
import java.time.ZonedDateTime

object ReminderScheduler {
    const val CHANNEL_ID = "pengingat_tugas"
    private const val TAG = "ReminderScheduler"
    private val IDS = stringSetPreferencesKey("reminder_ids")

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Pengingat tugas", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun pending(context: Context, r: Reminder?, id: Int): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION).putExtra(ReminderReceiver.EXTRA_ID, id)
        if (r != null) {
            intent.putExtra(ReminderReceiver.EXTRA_TITLE, r.title)
                .putExtra(ReminderReceiver.EXTRA_BODY, r.body)
                .putExtra(ReminderReceiver.EXTRA_URL, r.url)
        }
        return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Cancels every reminder set last time, then sets [reminders]. Same ids replace, so moved deadlines move. */
    suspend fun replaceAll(context: Context, reminders: List<Reminder>) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val old = context.pusatDataStore.data.first()[IDS].orEmpty().mapNotNull { it.toIntOrNull() }
        old.forEach { alarms.cancel(pending(context, null, it)) }
        reminders.forEach { r ->
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at.toInstant().toEpochMilli(), pending(context, r, r.id))
        }
        context.pusatDataStore.edit { it[IDS] = reminders.map { r -> r.id.toString() }.toSet() }
    }

    /** Fetches open tasks (cache, then network) and reschedules. Never throws. */
    suspend fun refresh(context: Context) {
        try {
            val repo = (context.applicationContext as PusatApp).container.tugas
            val tasks = repo.open().last().data ?: return
            replaceAll(context, ReminderPlanner.plan(tasks, ZonedDateTime.now(ZoneId.of("Asia/Jakarta"))))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not reschedule reminders", e)
        }
    }
}
