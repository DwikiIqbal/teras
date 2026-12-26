package id.dwiki.pusatpribadi.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** A scan saved on the phone, waiting to be uploaded (spec 2026-12-12 scan dokumen). Files live in filesDir/scans. */
@Entity(tableName = "pending_scan", indices = [Index(value = ["clientId"], unique = true)])
data class PendingScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: String,
    /** tugas | berkas | pribadi | lainnya */
    val folder: String,
    val title: String,
    val pages: Int,
    val pdfPath: String,
    val thumbPath: String?,
    val createdAtEpochMs: Long,
    val attempts: Int = 0,
)

@Dao
interface PendingScanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(scan: PendingScanEntity): Long

    @Query("SELECT * FROM pending_scan ORDER BY createdAtEpochMs ASC, id ASC LIMIT :limit")
    suspend fun pending(limit: Int = 20): List<PendingScanEntity>

    @Query("SELECT * FROM pending_scan ORDER BY createdAtEpochMs DESC")
    fun all(): Flow<List<PendingScanEntity>>

    @Query("DELETE FROM pending_scan WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE pending_scan SET attempts = attempts + 1 WHERE id IN (:ids)")
    suspend fun bumpAttempts(ids: List<Long>)
}
