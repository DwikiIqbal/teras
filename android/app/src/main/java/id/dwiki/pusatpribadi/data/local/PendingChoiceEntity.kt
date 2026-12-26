package id.dwiki.pusatpribadi.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** A quick-card pick waiting to reach the server (spec 2026-12-12 §5). The latest pick per notification wins. */
@Entity(
    tableName = "pending_choice",
    indices = [Index(value = ["pkg", "key", "postedAtEpochMs"], unique = true)],
)
data class PendingChoiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pkg: String,
    val key: String,
    val postedAtEpochMs: Long,
    val zoneId: String,
    /** income | spending | transfer */
    val kind: String,
    val note: String?,
    val category: String?,
    val targetWallet: String?,
    val amountIdr: Long?,
    val createdAtEpochMs: Long,
    val attempts: Int = 0,
)

@Dao
interface PendingChoiceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(choice: PendingChoiceEntity)

    @Query("SELECT * FROM pending_choice ORDER BY createdAtEpochMs ASC, id ASC LIMIT :limit")
    suspend fun pending(limit: Int = 100): List<PendingChoiceEntity>

    @Query("DELETE FROM pending_choice WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE pending_choice SET attempts = attempts + 1 WHERE id IN (:ids)")
    suspend fun bumpAttempts(ids: List<Long>)
}
