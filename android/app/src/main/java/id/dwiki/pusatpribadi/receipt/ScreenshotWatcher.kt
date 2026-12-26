package id.dwiki.pusatpribadi.receipt

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.capture.DirectReplyNotifier
import id.dwiki.pusatpribadi.capture.PermissionChecks
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.remote.ReceiptParseOut
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Bounded in-memory deduplicator for MediaStore item IDs so one screenshot is never parsed twice. */
class ScreenshotDeduplicator(private val maxEntries: Int = 128) {
    private val seen = LinkedHashSet<Long>()

    @Synchronized
    fun claim(mediaId: Long): Boolean {
        if (mediaId <= 0L) return false
        if (!seen.add(mediaId)) return false
        while (seen.size > maxEntries) {
            val first = seen.iterator().next()
            seen.remove(first)
        }
        return true
    }
}

/**
 * Lightweight B1 screenshot observer piggybacking on [id.dwiki.pusatpribadi.capture.CaptureListener]
 * (spec §5.1). Never uses `AccessibilityService`, writes zero temp files, and silently drops
 * requests when the server is offline or times out (>8s).
 */
class ScreenshotWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val apiProvider: suspend () -> PusatApi?,
    private val onReceiptDetected: (ReceiptParseOut) -> Unit = { presentReceiptConfirmation(context, it) },
    private val deduplicator: ScreenshotDeduplicator = ScreenshotDeduplicator(),
) {
    private var observer: ContentObserver? = null

    @Synchronized
    fun register() {
        if (observer != null) return
        val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                handleMediaChange(uri)
            }
        }
        try {
            context.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                contentObserver,
            )
            observer = contentObserver
        } catch (e: SecurityException) {
            Log.w(TAG, "cannot register screenshot observer", e)
        }
    }

    @Synchronized
    fun unregister() {
        val current = observer ?: return
        observer = null
        try {
            context.contentResolver.unregisterContentObserver(current)
        } catch (_: Exception) {
            // Already unregistered or process tearing down.
        }
    }

    private fun handleMediaChange(uri: Uri?) {
        scope.launch(Dispatchers.IO) {
            try {
                if (!settings.screenshotAutoDetect.first()) return@launch
                if (!PermissionChecks.hasReadMediaImages(context)) return@launch

                delay(DEBOUNCE_MS)

                val candidate = queryLatestCandidate(uri) ?: return@launch
                if (candidate.isPending != 0) return@launch

                val nowSec = System.currentTimeMillis() / 1000L
                if (!isCandidateScreenshot(candidate.relativePath, candidate.displayName, candidate.dateAddedSec, nowSec)) {
                    return@launch
                }
                if (!deduplicator.claim(candidate.id)) return@launch

                val jpeg = ReceiptDownscaler.downscaleToJpeg(context.contentResolver, candidate.uri) ?: return@launch
                val api = apiProvider() ?: return@launch

                val parsed = withTimeoutOrNull(PARSE_TIMEOUT_MS) {
                    try {
                        api.parseReceipt(ReceiptDownscaler.toMultipartPart(jpeg))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Stateless B1: silently drop when server is offline or returns error.
                        null
                    }
                } ?: return@launch

                if (!parsed.isReceipt) return@launch
                onReceiptDetected(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never crash the notification listener service on unexpected MediaStore/network issues.
            }
        }
    }

    private data class MediaCandidate(
        val id: Long,
        val uri: Uri,
        val relativePath: String?,
        val displayName: String?,
        val dateAddedSec: Long,
        val isPending: Int,
    )

    private fun queryLatestCandidate(changedUri: Uri?): MediaCandidate? {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.IS_PENDING,
        )

        if (changedUri != null && hasNumericId(changedUri)) {
            querySingle(changedUri, projection)?.let { return it }
        }

        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        return try {
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                readCandidate(cursor)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun querySingle(uri: Uri, projection: Array<String>): MediaCandidate? = try {
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            readCandidate(cursor)
        }
    } catch (_: Exception) {
        null
    }

    private fun readCandidate(cursor: android.database.Cursor): MediaCandidate {
        val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
        val relPath = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH).takeIf { it >= 0 }?.let { cursor.getString(it) }
        val displayName = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME).takeIf { it >= 0 }?.let { cursor.getString(it) }
        val dateAdded = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED).takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L
        val isPending = cursor.getColumnIndex(MediaStore.Images.Media.IS_PENDING).takeIf { it >= 0 }?.let { cursor.getInt(it) } ?: 0
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        return MediaCandidate(id, uri, relPath, displayName, dateAdded, isPending)
    }

    private fun hasNumericId(uri: Uri): Boolean = try {
        ContentUris.parseId(uri) > 0L
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val TAG = "ScreenshotWatcher"
        const val MAX_AGE_SECONDS = 30L
        const val DEBOUNCE_MS = 1_500L
        const val PARSE_TIMEOUT_MS = 15_000L
        private const val RECEIPT_NOTIF_BASE_ID = 900_000
        private const val TERAS_ACCENT_ARGB = 0xFFA6461A.toInt()

        /**
         * Pure local filter run before any image decoding or network call:
         * accepts files under a `Screenshots` folder or named `Screenshot_*` added within 30s.
         */
        fun isCandidateScreenshot(
            relativePath: String?,
            displayName: String?,
            dateAddedSec: Long,
            nowSec: Long,
        ): Boolean {
            if (dateAddedSec <= 0L) return false
            val ageSec = nowSec - dateAddedSec
            if (ageSec < -5L || ageSec > MAX_AGE_SECONDS) return false
            val inScreenshotsFolder = relativePath?.contains("Screenshots", ignoreCase = true) == true
            val hasScreenshotPrefix = displayName?.startsWith("Screenshot_", ignoreCase = true) == true
            return inScreenshotsFolder || hasScreenshotPrefix
        }

        @SuppressLint("MissingPermission")
        fun presentReceiptConfirmation(context: Context, parsed: ReceiptParseOut) {
            val intent = ReceiptConfirmActivity.intentForParsed(context, parsed).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // On Android 14-17 (One UI 9), background startActivity() from NotificationListenerService
            // is silently dropped by BAL restrictions even when canDrawOverlays() is true. Always post
            // the high-priority heads-up notification so 1 tap reliably opens ReceiptConfirmActivity.
            if (!PermissionChecks.hasPostNotifications(context)) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    DirectReplyNotifier.CHANNEL_ID,
                    DirectReplyNotifier.CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
            val notifId = RECEIPT_NOTIF_BASE_ID + ((System.currentTimeMillis() % 10_000L).toInt())
            val pending = PendingIntent.getActivity(
                context,
                notifId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val titleParts = buildList {
                parsed.wallet?.let { add(it) }
                parsed.amountIdr?.let { add(formatRupiah(it)) }
            }
            val title = if (titleParts.isNotEmpty()) {
                "Struk terdeteksi · ${titleParts.joinToString(" · ")}"
            } else {
                "Struk transaksi terdeteksi"
            }
            val detail = parsed.counterparty?.takeIf { it.isNotBlank() }
                ?.let { "$it — ketuk untuk konfirmasi & simpan" }
                ?: "Ketuk untuk konfirmasi & simpan transaksi"

            val notification = NotificationCompat.Builder(context, DirectReplyNotifier.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_teras_notif)
                .setColor(TERAS_ACCENT_ARGB)
                .setContentTitle(title)
                .setContentText(detail)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()

            try {
                nm.notify(notifId, notification)
            } catch (_: SecurityException) {
                // Notification permission revoked between check and notify.
            }
        }
    }
}
