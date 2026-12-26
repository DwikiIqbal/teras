package id.dwiki.pusatpribadi.capture

import android.app.Notification
import android.os.Bundle
import java.time.ZoneId

data class CapturedNotification(
    val key: String,
    val pkg: String,
    val title: String,
    val text: String,
    val bigText: String?,
    val postedAtEpochMs: Long,
    val zoneId: String,
)

object NotificationMapper {
    /** Returns null for apps outside [AllowedApps] or notifications with no text at all. */
    fun map(
        pkg: String,
        key: String,
        postTime: Long,
        extras: Bundle,
        zoneId: String = ZoneId.systemDefault().id,
    ): CapturedNotification? {
        if (!AllowedApps.isAllowed(pkg)) return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        if (title.isBlank() && text.isBlank() && bigText.isNullOrBlank()) return null
        return CapturedNotification(key, pkg, title, text, bigText, postTime, zoneId)
    }
}
