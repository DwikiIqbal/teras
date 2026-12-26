package id.dwiki.pusatpribadi.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class OutboxDao {
    /** Returns the new row id, or -1 if the same (pkg, key, postedAt) is already stored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertIgnore(e: RawNotificationEntity): Long

    /**
     * Like [insertIgnore], but also returns -1 for an Android re-post: same pkg + key + identical
     * text within [REPOST_WINDOW_MS] of a stored row (an updated notification gets a new postTime).
     */
    @Transaction
    open suspend fun insertCaptured(e: RawNotificationEntity): Long {
        val reposts = countSameContent(
            e.pkg, e.key, e.title, e.text, e.bigText,
            e.postedAtEpochMs - REPOST_WINDOW_MS, e.postedAtEpochMs + REPOST_WINDOW_MS,
        )
        return if (reposts > 0) -1L else insertIgnore(e)
    }

    @Query(
        """SELECT COUNT(*) FROM outbox WHERE pkg = :pkg AND `key` = :key AND title = :title
           AND text = :text AND bigText IS :bigText AND postedAtEpochMs BETWEEN :from AND :to""",
    )
    protected abstract suspend fun countSameContent(
        pkg: String, key: String, title: String, text: String, bigText: String?, from: Long, to: Long,
    ): Int

    @Query("SELECT * FROM outbox WHERE sent = 0 ORDER BY postedAtEpochMs ASC, id ASC LIMIT :limit")
    abstract suspend fun pending(limit: Int = 200): List<RawNotificationEntity>

    @Query("UPDATE outbox SET sent = 1, sentAtEpochMs = :sentAtEpochMs WHERE id IN (:ids)")
    abstract suspend fun markSent(ids: List<Long>, sentAtEpochMs: Long)

    open suspend fun markSent(ids: List<Long>) = markSent(ids, System.currentTimeMillis())

    @Query("SELECT * FROM outbox WHERE id IN (:ids)")
    protected abstract suspend fun findByIds(ids: List<Long>): List<RawNotificationEntity>

    /**
     * Atomically compares each uploaded row's [RawNotificationEntity.userNote] against what was
     * just sent to the server:
     * - When [pendingNotes] is supplied, any row whose note was edited mid-flight is queued into
     *   `pending_note` in the same transaction before marking the batch sent.
     * - When [pendingNotes] is null, edited rows remain `sent = 0` so the next batch re-uploads them.
     */
    @Transaction
    open suspend fun markSentAndQueueEditedNotes(
        uploadedNotes: Map<Long, String?>,
        sentAtEpochMs: Long,
        pendingNotes: PendingNoteDao? = null,
    ): Int {
        if (uploadedNotes.isEmpty()) return 0
        val currentRows = findByIds(uploadedNotes.keys.toList())
        if (pendingNotes != null) {
            for (row in currentRows) {
                val uploadedUserNote = uploadedNotes[row.id]
                val currentNote = row.userNote
                if (currentNote != null && currentNote != uploadedUserNote) {
                    pendingNotes.upsert(
                        PendingNoteEntity(
                            pkg = row.pkg,
                            key = row.key,
                            postedAtEpochMs = row.postedAtEpochMs,
                            zoneId = row.zoneId,
                            userNote = currentNote,
                            createdAtEpochMs = sentAtEpochMs,
                        ),
                    )
                }
            }
            markSent(uploadedNotes.keys.toList(), sentAtEpochMs)
            return currentRows.size
        }
        val unchangedIds = currentRows
            .filter { it.userNote == uploadedNotes[it.id] }
            .map { it.id }
        if (unchangedIds.isNotEmpty()) {
            markSent(unchangedIds, sentAtEpochMs)
        }
        return unchangedIds.size
    }

    @Query("UPDATE outbox SET userNote = :note WHERE id = :outboxId AND sent = 0")
    abstract suspend fun updateUserNoteIfPending(outboxId: Long, note: String): Int

    @Query("DELETE FROM outbox WHERE sent = 1 AND sentAtEpochMs IS NOT NULL AND sentAtEpochMs < :cutoffEpochMs")
    abstract suspend fun pruneSentOlderThan(cutoffEpochMs: Long): Int

    @Query("UPDATE outbox SET attempts = attempts + 1 WHERE id IN (:ids)")
    abstract suspend fun bumpAttempts(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM outbox WHERE sent = 0")
    abstract fun countPending(): Flow<Int>

    @Query("SELECT * FROM outbox ORDER BY postedAtEpochMs ASC, id ASC")
    abstract suspend fun allForExport(): List<RawNotificationEntity>

    companion object {
        /** Same window as the server (spec §6.7). */
        const val REPOST_WINDOW_MS = 3 * 60 * 1000L
    }
}
