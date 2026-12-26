package id.dwiki.pusatpribadi.capture

import id.dwiki.pusatpribadi.data.local.OutboxDao
import id.dwiki.pusatpribadi.data.local.PendingNoteDao
import id.dwiki.pusatpribadi.data.local.PendingNoteEntity

/**
 * Persists a user note directly on an unsent outbox row when still pending, or queues a
 * [PendingNoteEntity] once the raw notification has already been sent or pruned.
 */
class NoteRepository(
    private val outbox: OutboxDao,
    private val pendingNotes: PendingNoteDao,
    private val enqueueSync: () -> Unit,
) {
    suspend fun saveNote(
        outboxId: Long?,
        pkg: String,
        key: String,
        postedAtEpochMs: Long,
        zoneId: String,
        rawNote: String,
    ): Boolean {
        val clean = rawNote.trim()
        if (clean.isEmpty()) return false

        if (outboxId != null && outbox.updateUserNoteIfPending(outboxId, clean) > 0) {
            enqueueSync()
            return true
        }

        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = pkg,
                key = key,
                postedAtEpochMs = postedAtEpochMs,
                zoneId = zoneId,
                userNote = clean,
                createdAtEpochMs = System.currentTimeMillis(),
            ),
        )
        enqueueSync()
        return true
    }
}
