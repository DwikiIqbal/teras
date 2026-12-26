package id.dwiki.pusatpribadi.data.remote

import id.dwiki.pusatpribadi.data.local.PendingNoteEntity
import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId

@Serializable
data class RawIn(
    @SerialName("notification_key") val notificationKey: String,
    @SerialName("package") val pkg: String,
    val title: String,
    val text: String,
    @SerialName("big_text") val bigText: String?,
    /** ISO-8601 with the phone's offset, e.g. 2026-12-11T12:40:05+07:00 */
    @SerialName("posted_at") val postedAt: String,
    @SerialName("user_note") val userNote: String? = null,
)

@Serializable
data class RawBatchIn(val items: List<RawIn>)

@Serializable
data class RawBatchOut(val accepted: Int, val duplicates: Int)

@Serializable
data class RawNoteIn(
    @SerialName("package") val pkg: String,
    @SerialName("notification_key") val notificationKey: String,
    @SerialName("posted_at") val postedAt: String,
    @SerialName("user_note") val userNote: String,
)

@Serializable
data class RawNoteOut(
    val updated: Boolean,
    @SerialName("raw_id") val rawId: Int,
)

@Serializable
data class Health(val status: String, val version: String)

fun formatPostedAt(epochMs: Long, zoneId: String): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.of(zoneId)).toOffsetDateTime().toString()

fun RawNotificationEntity.toRawIn() = RawIn(
    notificationKey = key,
    pkg = pkg,
    title = title,
    text = text,
    bigText = bigText,
    postedAt = formatPostedAt(postedAtEpochMs, zoneId),
    userNote = userNote,
)

fun id.dwiki.pusatpribadi.data.local.PendingChoiceEntity.toChoiceIn() = ChoiceIn(
    pkg = pkg,
    notificationKey = key,
    postedAt = formatPostedAt(postedAtEpochMs, zoneId),
    kind = kind,
    note = note,
    category = category,
    targetWallet = targetWallet,
    amountIdr = amountIdr,
)

fun PendingNoteEntity.toRawNoteIn() = RawNoteIn(
    pkg = pkg,
    notificationKey = key,
    postedAt = formatPostedAt(postedAtEpochMs, zoneId),
    userNote = userNote,
)
