package id.dwiki.pusatpribadi.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "pending_note",
    indices = [Index(value = ["pkg", "key", "postedAtEpochMs"], unique = true)],
)
data class PendingNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pkg: String,
    val key: String,
    val postedAtEpochMs: Long,
    val zoneId: String,
    val userNote: String,
    val createdAtEpochMs: Long,
    val attempts: Int = 0,
)
