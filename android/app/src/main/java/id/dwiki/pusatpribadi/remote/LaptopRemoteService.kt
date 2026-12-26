package id.dwiki.pusatpribadi.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import id.dwiki.pusatpribadi.MainActivity
import id.dwiki.pusatpribadi.R

/**
 * Foreground Service keeping the Tailscale noVNC session alive when leaving Teras.
 * Runs until the user explicitly taps "Matikan" in the persistent notification or UI.
 */
class LaptopRemoteService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                RemoteSessionHolder.disconnectAndDestroy()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val wsUrl = intent.getStringExtra(EXTRA_WS_URL).orEmpty()
                val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
                val hostname = intent.getStringExtra(EXTRA_HOSTNAME) ?: "Laptop"
                if (wsUrl.isNotBlank() && token.isNotBlank()) {
                    ensureChannel()
                    val notif = buildNotification(hostname)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    } else {
                        startForeground(NOTIF_ID, notif)
                    }
                    RemoteSessionHolder.connect(applicationContext, wsUrl, token, hostname)
                }
            }
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Remote Laptop", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Menjaga koneksi Remote Desktop laptop tetap aktif di latar belakang"
                },
            )
        }
    }

    private fun buildNotification(hostname: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_REMOTE
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 1001, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, LaptopRemoteService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this, 1002, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Remote Laptop Aktif")
            .setContentText("Terhubung ke $hostname · Tap untuk membuka")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Matikan", stopPi)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "teras_remote_laptop"
        const val NOTIF_ID = 4901
        const val ACTION_START = "id.dwiki.pusatpribadi.remote.START"
        const val ACTION_STOP = "id.dwiki.pusatpribadi.remote.STOP"
        const val ACTION_OPEN_REMOTE = "id.dwiki.pusatpribadi.remote.OPEN"
        private const val EXTRA_WS_URL = "ws_url"
        private const val EXTRA_TOKEN = "token"
        private const val EXTRA_HOSTNAME = "hostname"

        fun start(context: Context, wsUrl: String, token: String, hostname: String) {
            val intent = Intent(context, LaptopRemoteService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_WS_URL, wsUrl)
                putExtra(EXTRA_TOKEN, token)
                putExtra(EXTRA_HOSTNAME, hostname)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LaptopRemoteService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}
