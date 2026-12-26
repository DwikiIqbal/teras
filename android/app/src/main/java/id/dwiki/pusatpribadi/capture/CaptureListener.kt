package id.dwiki.pusatpribadi.capture

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.receipt.ScreenshotWatcher
import kotlinx.coroutines.launch

/**
 * Reads notifications from [AllowedApps] only and writes them to the local outbox.
 * Nothing is ever sent to, opened in, or done to the banking apps themselves.
 *
 * Also hosts the lightweight B1 [ScreenshotWatcher] while bound, avoiding any extra
 * foreground service or `AccessibilityService`.
 *
 * Work runs on the application scope, not a service scope: Samsung often destroys and rebinds
 * listeners, and cancelling on destroy could drop a write that was already queued.
 */
class CaptureListener : NotificationListenerService() {

    private var screenshotWatcher: ScreenshotWatcher? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        val container = (application as PusatApp).container
        val watcher = screenshotWatcher ?: ScreenshotWatcher(
            context = applicationContext,
            scope = container.appScope,
            settings = container.settings,
            apiProvider = container::api,
        ).also { screenshotWatcher = it }
        watcher.register()
    }

    override fun onListenerDisconnected() {
        screenshotWatcher?.unregister()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        screenshotWatcher?.unregister()
        screenshotWatcher = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (!AllowedApps.isAllowed(pkg)) return
        val container = (application as PusatApp).container
        val captured = NotificationMapper.map(pkg, sbn.key, sbn.postTime, sbn.notification.extras)
        val now = System.currentTimeMillis()
        container.appScope.launch {
            try {
                container.captureHandler.handle(pkg, captured, now)
            } catch (e: Exception) {
                Log.e(TAG, "failed to store notification from $pkg", e)
            }
        }
    }

    private companion object {
        const val TAG = "CaptureListener"
    }
}
