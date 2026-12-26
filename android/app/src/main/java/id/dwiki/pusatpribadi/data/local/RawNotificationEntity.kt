package id.dwiki.pusatpribadi.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import id.dwiki.pusatpribadi.capture.CapturedNotification

@Entity(
    tableName = "outbox",
    indices = [Index(value = ["pkg", "key", "postedAtEpochMs"], unique = true)],
)
data class RawNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val pkg: String,
    val title: String,
    val text: String,
    val bigText: String?,
    val postedAtEpochMs: Long,
    val zoneId: String,
    val sent: Boolean = false,
    val attempts: Int = 0,
    val userNote: String? = null,
    val sentAtEpochMs: Long? = null,
) {
    companion object {
        fun from(c: CapturedNotification) = RawNotificationEntity(
            key = c.key, pkg = c.pkg, title = c.title, text = c.text, bigText = c.bigText,
            postedAtEpochMs = c.postedAtEpochMs, zoneId = c.zoneId,
        )
    }
}
