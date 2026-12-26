package id.dwiki.pusatpribadi.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingNoteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: PendingNoteEntity)

    @Query("SELECT * FROM pending_note ORDER BY createdAtEpochMs ASC, id ASC LIMIT :limit")
    suspend fun pending(limit: Int = 100): List<PendingNoteEntity>

    @Query(
        """SELECT * FROM pending_note
           WHERE createdAtEpochMs > :afterCreatedAt
              OR (createdAtEpochMs = :afterCreatedAt AND id > :afterId)
           ORDER BY createdAtEpochMs ASC, id ASC
           LIMIT :limit""",
    )
    suspend fun pendingAfter(
        afterCreatedAt: Long,
        afterId: Long,
        limit: Int = 100,
    ): List<PendingNoteEntity>

    @Query("DELETE FROM pending_note WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE pending_note SET attempts = attempts + 1 WHERE id IN (:ids)")
    suspend fun bumpAttempts(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM pending_note")
    fun countPending(): Flow<Int>
}
