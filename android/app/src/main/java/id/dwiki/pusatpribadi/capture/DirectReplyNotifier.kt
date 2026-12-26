package id.dwiki.pusatpribadi.capture

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import id.dwiki.pusatpribadi.MainActivity
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.data.remote.InboxItemDto

data class QuickNoteTarget(
    val outboxId: Long?,
    val pkg: String,
    val key: String,
    val postedAtEpochMs: Long,
    val zoneId: String,
    val summary: String,
    val detail: String = "",
) {
    fun writeTo(intent: Intent) {
        intent.putExtras(toBundle())
    }

    fun writeTo(bundle: Bundle) {
        outboxId?.let { bundle.putLong(EXTRA_OUTBOX_ID, it) } ?: bundle.remove(EXTRA_OUTBOX_ID)
        bundle.putString(EXTRA_PKG, pkg)
        bundle.putString(EXTRA_KEY, key)
        bundle.putLong(EXTRA_POSTED_AT_EPOCH_MS, postedAtEpochMs)
        bundle.putString(EXTRA_ZONE_ID, zoneId)
        bundle.putString(EXTRA_SUMMARY, summary)
        bundle.putString(EXTRA_DETAIL, detail)
    }

    fun toBundle(): Bundle = Bundle().apply { writeTo(this) }

    companion object {
        private const val EXTRA_OUTBOX_ID = "id.dwiki.pusatpribadi.extra.OUTBOX_ID"
        private const val EXTRA_PKG = "id.dwiki.pusatpribadi.extra.PKG"
        private const val EXTRA_KEY = "id.dwiki.pusatpribadi.extra.KEY"
        private const val EXTRA_POSTED_AT_EPOCH_MS = "id.dwiki.pusatpribadi.extra.POSTED_AT_EPOCH_MS"
        private const val EXTRA_ZONE_ID = "id.dwiki.pusatpribadi.extra.ZONE_ID"
        private const val EXTRA_SUMMARY = "id.dwiki.pusatpribadi.extra.SUMMARY"
        private const val EXTRA_DETAIL = "id.dwiki.pusatpribadi.extra.DETAIL"

        fun fromIntent(intent: Intent?): QuickNoteTarget? = fromBundle(intent?.extras)

        fun clearFrom(intent: Intent) {
            if (intent.action == DirectReplyNotifier.ACTION_QUICK_NOTE) {
                intent.action = null
            }
            intent.removeExtra(EXTRA_OUTBOX_ID)
            intent.removeExtra(EXTRA_PKG)
            intent.removeExtra(EXTRA_KEY)
            intent.removeExtra(EXTRA_POSTED_AT_EPOCH_MS)
            intent.removeExtra(EXTRA_ZONE_ID)
            intent.removeExtra(EXTRA_SUMMARY)
            intent.removeExtra(EXTRA_DETAIL)
        }

        fun fromBundle(bundle: Bundle?): QuickNoteTarget? {
            if (bundle == null) return null
            val pkg = bundle.getString(EXTRA_PKG) ?: return null
            val key = bundle.getString(EXTRA_KEY) ?: return null
            if (!bundle.containsKey(EXTRA_POSTED_AT_EPOCH_MS)) return null
            val postedAtEpochMs = bundle.getLong(EXTRA_POSTED_AT_EPOCH_MS)
            val zoneId = bundle.getString(EXTRA_ZONE_ID) ?: return null
            val summary = bundle.getString(EXTRA_SUMMARY) ?: DirectReplyFilter.summaryTitle(pkg, "", "")
            val detail = bundle.getString(EXTRA_DETAIL).orEmpty()
            val outboxId = if (bundle.containsKey(EXTRA_OUTBOX_ID)) {
                bundle.getLong(EXTRA_OUTBOX_ID, -1L).takeIf { it > 0L }
            } else {
                null
            }
            return QuickNoteTarget(
                outboxId = outboxId,
                pkg = pkg,
                key = key,
                postedAtEpochMs = postedAtEpochMs,
                zoneId = zoneId,
                summary = summary,
                detail = detail,
            )
        }
    }
}

/**
 * Posts Heads-up Direct Reply prompts for ambiguous transactions so notes can be attached
 * from the notification shade or by tapping through to [MainActivity].
 */
class DirectReplyNotifier(private val context: Context) {
    private val notificationManager: NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Tanya catatan singkat untuk transaksi yang butuh konteks"
        }
        notificationManager.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    fun prompt(outboxId: Long, captured: CapturedNotification): Boolean {
        if (!hasPostPermission()) return false
        ensureChannel()

        val summary = DirectReplyFilter.summaryTitle(
            captured.pkg,
            captured.title,
            captured.text,
            captured.bigText,
        )
        val detail = captured.bigText?.takeIf { it.isNotBlank() } ?: captured.text
        val target = QuickNoteTarget(
            outboxId = outboxId,
            pkg = captured.pkg,
            key = captured.key,
            postedAtEpochMs = captured.postedAtEpochMs,
            zoneId = captured.zoneId,
            summary = summary,
            detail = detail,
        )
        val notifId = notificationId(captured.pkg, captured.key, captured.postedAtEpochMs)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_QUICK_NOTE
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            target.writeTo(this)
        }
        val tapPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val pickActions = listOf("spending" to "Pengeluaran", "income" to "Pemasukan", "transfer" to "Transfer")
            .mapIndexed { i, (kind, label) ->
                val intent = Intent(context, id.dwiki.pusatpribadi.quickcard.QuickPickActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    putExtra(id.dwiki.pusatpribadi.quickcard.QuickPickActivity.EXTRA_KIND, kind)
                    target.writeTo(this)
                }
                // request code per button, so the three PendingIntents don't overwrite each other's extras
                val pending = PendingIntent.getActivity(context, notifId * 3 + i, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                NotificationCompat.Action.Builder(R.drawable.ic_teras_notif, label, pending).build()
            }
        val notificationDetail = detail.takeIf { it.isNotBlank() } ?: "Ketuk atau balas untuk tambah catatan"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_teras_notif)
            .setColor(TERAS_ACCENT_ARGB)
            .setContentTitle(summary)
            .setContentText(notificationDetail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notificationDetail))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(tapPendingIntent)
            .apply { pickActions.forEach { addAction(it) } }
            .build()

        return try {
            notificationManager.notify(notifId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** Gmail-only transaction (spec §7): same channel and reply action, answered by [InboxReplyReceiver]. */
    @SuppressLint("MissingPermission")
    fun promptInbox(item: InboxItemDto): Boolean {
        if (item.kind == "hermes") return showHermes(item)
        if (!hasPostPermission()) return false
        val txId = item.transactionId ?: return false
        ensureChannel()
        val notifId = inboxNotificationId(item.id)
        val replyIntent = Intent(context, InboxReplyReceiver::class.java).apply {
            putExtra(EXTRA_TX_ID, txId)
            putExtra(EXTRA_INBOX_ID, item.id)
            putExtra(EXTRA_INBOX_SUMMARY, item.summaryLine)
        }
        val replyPending = PendingIntent.getBroadcast(
            context, notifId, replyIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val tapPending = PendingIntent.getActivity(
            context, notifId,
            Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissPending = PendingIntent.getBroadcast(
            context, notifId,
            Intent(context, InboxReplyReceiver::class.java).apply {
                action = ACTION_INBOX_DISMISS
                putExtra(EXTRA_TX_ID, txId)
                putExtra(EXTRA_INBOX_ID, item.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reply = NotificationCompat.Action.Builder(R.drawable.ic_teras_notif, "Catat", replyPending)
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY_NOTE).setLabel("Tulis catatan transaksi").build())
            .setAllowGeneratedReplies(false)
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_teras_notif)
            .setColor(TERAS_ACCENT_ARGB)
            .setContentTitle(item.summaryLine)
            .setContentText("Dari email · balas untuk tambah catatan")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(tapPending)
            .setDeleteIntent(dismissPending)
            .addAction(reply)
            .build()
        return try {
            notificationManager.notify(notifId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** Proactive Hermes briefing or reminder (spec §8): normal priority, opens the Hermes tab on tap. */
    @SuppressLint("MissingPermission")
    fun showHermes(item: InboxItemDto): Boolean {
        if (!hasPostPermission()) return false
        ensureHermesChannel()
        val notifId = hermesNotificationId(item.id)
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_HERMES
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val tapPending = PendingIntent.getActivity(
            context,
            notifId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val bodyText = item.body?.takeIf { it.isNotBlank() } ?: "Ketuk untuk buka Agent"
        val notification = NotificationCompat.Builder(context, CHANNEL_HERMES_ID)
            .setSmallIcon(R.drawable.ic_teras_notif)
            .setColor(TERAS_ACCENT_ARGB)
            .setContentTitle(item.summaryLine)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(tapPending)
            .apply { item.undoCategoryId?.let { addAction(undoAction(it, notifId)) } }
            .build()
        return try {
            notificationManager.notify(notifId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun undoAction(categoryId: Long, notifId: Int): NotificationCompat.Action {
        val pending = PendingIntent.getBroadcast(
            context, notifId,
            Intent(context, CategoryUndoReceiver::class.java).apply {
                action = ACTION_CATEGORY_UNDO
                putExtra(EXTRA_CATEGORY_ID, categoryId)
                putExtra(EXTRA_NOTIFICATION_ID, notifId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_teras_notif, "Batalkan", pending).build()
    }

    private fun ensureHermesChannel() {
        val channel = NotificationChannel(
            CHANNEL_HERMES_ID,
            CHANNEL_HERMES_NAME,
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Ringkasan dan pengingat dari Agent"
        }
        notificationManager.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    fun showFailed(notificationId: Int, summary: String) {
        if (!hasPostPermission()) return
        val failed = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_teras_notif)
            .setColor(TERAS_ACCENT_ARGB)
            .setContentTitle(summary)
            .setContentText("Catatan belum terkirim. Tambahkan dari Duit.")
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        try {
            notificationManager.notify(notificationId, failed)
        } catch (_: SecurityException) {
            notificationManager.cancel(notificationId)
        }
    }

    @SuppressLint("MissingPermission")
    fun showSavedConfirmation(notificationId: Int, summary: String) {
        if (!hasPostPermission()) {
            notificationManager.cancel(notificationId)
            return
        }
        ensureChannel()
        val confirmed = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_teras_notif)
            .setColor(TERAS_ACCENT_ARGB)
            .setContentTitle(summary)
            .setContentText("Catatan disimpan")
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(CONFIRMATION_TIMEOUT_MS)
            .build()
        try {
            notificationManager.notify(notificationId, confirmed)
        } catch (_: SecurityException) {
            notificationManager.cancel(notificationId)
        }
    }

    fun cancel(notificationId: Int) {
        notificationManager.cancel(notificationId)
    }

    private fun hasPostPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

    companion object {
        const val CHANNEL_ID = "tx_note_prompt"
        const val CHANNEL_NAME = "Transaksi Baru"
        const val CHANNEL_HERMES_ID = "hermes_events"
        const val CHANNEL_HERMES_NAME = "Agent"
        const val KEY_REPLY_NOTE = "reply_note"
        const val ACTION_QUICK_NOTE = "id.dwiki.pusatpribadi.action.QUICK_NOTE"
        const val ACTION_OPEN_HERMES = "id.dwiki.pusatpribadi.action.OPEN_HERMES"
        private const val ACTION_DIRECT_REPLY = "id.dwiki.pusatpribadi.action.DIRECT_REPLY"
        private const val CONFIRMATION_TIMEOUT_MS = 2_000L
        private const val TERAS_ACCENT_ARGB = 0xFFA6461A.toInt()

        const val ACTION_INBOX_DISMISS = "id.dwiki.pusatpribadi.action.INBOX_DISMISS"
        const val EXTRA_TX_ID = "id.dwiki.pusatpribadi.extra.TX_ID"
        const val EXTRA_INBOX_ID = "id.dwiki.pusatpribadi.extra.INBOX_ID"
        const val EXTRA_INBOX_SUMMARY = "id.dwiki.pusatpribadi.extra.INBOX_SUMMARY"
        const val ACTION_CATEGORY_UNDO = "id.dwiki.pusatpribadi.action.CATEGORY_UNDO"
        const val EXTRA_CATEGORY_ID = "id.dwiki.pusatpribadi.extra.CATEGORY_ID"
        const val EXTRA_NOTIFICATION_ID = "id.dwiki.pusatpribadi.extra.NOTIFICATION_ID"

        /** Negative ids never collide with [notificationId], which is always positive. */
        fun inboxNotificationId(inboxId: Long): Int = -((inboxId % 1_000_000_000L).toInt() + 1)

        /** Distinct negative range for Hermes proactive notifications. */
        fun hermesNotificationId(eventId: Long): Int = -1_000_000_000 - ((eventId % 1_000_000_000L).toInt() + 1)

        fun notificationId(pkg: String, key: String, postedAtEpochMs: Long): Int {
            var hash = 17
            hash = 31 * hash + pkg.hashCode()
            hash = 31 * hash + key.hashCode()
            hash = 31 * hash + postedAtEpochMs.hashCode()
            val nonNegative = hash and 0x7fffffff
            return if (nonNegative == 0) 1 else nonNegative
        }
    }
}
