package id.dwiki.pusatpribadi.sync

import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.MediaType.Companion.toMediaType
import android.util.Log
import id.dwiki.pusatpribadi.data.local.OutboxDao
import id.dwiki.pusatpribadi.data.local.PendingChoiceDao
import id.dwiki.pusatpribadi.data.local.PendingNoteDao
import id.dwiki.pusatpribadi.data.local.PendingNoteEntity
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.remote.RawBatchIn
import id.dwiki.pusatpribadi.data.remote.toRawIn
import id.dwiki.pusatpribadi.data.remote.toChoiceIn
import id.dwiki.pusatpribadi.data.remote.toRawNoteIn
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

sealed interface SyncResult {
    data class Sent(val n: Int) : SyncResult
    data object NothingToSend : SyncResult
    data object NotConfigured : SyncResult
    data class Failed(val reason: String) : SyncResult
}

/** Sends pending outbox batches and queued user notes to the server, oldest first. */
class SyncRunner(
    private val dao: OutboxDao,
    private val pendingNotes: PendingNoteDao? = null,
    private val pendingChoices: PendingChoiceDao? = null,
    private val pendingScans: id.dwiki.pusatpribadi.data.local.PendingScanDao? = null,
    private val api: suspend () -> PusatApi?,
) {
    suspend fun runOnce(): SyncResult {
        var batch = dao.pending(BATCH)
        val hasPendingNotes = pendingNotes?.pending(1)?.isNotEmpty() == true
        val hasPendingChoices = pendingChoices?.pending(1)?.isNotEmpty() == true
        val hasPendingScans = pendingScans?.pending(1)?.isNotEmpty() == true
        if (batch.isEmpty() && !hasPendingNotes && !hasPendingChoices && !hasPendingScans) return SyncResult.NothingToSend
        val client = api() ?: return SyncResult.NotConfigured
        var noteFailure: String? = null

        var sent = 0
        while (batch.isNotEmpty()) {
            val ids = batch.map { it.id }
            val uploadedNotes = batch.associate { it.id to it.userNote }
            val failure = executeStep(onRetryableFailure = { dao.bumpAttempts(ids) }) {
                client.postRaw(RawBatchIn(batch.map { it.toRawIn() }))
            }
            if (failure != null) return failure
            sent += dao.markSentAndQueueEditedNotes(
                uploadedNotes = uploadedNotes,
                sentAtEpochMs = System.currentTimeMillis(),
                pendingNotes = pendingNotes,
            )
            batch = dao.pending(BATCH)
        }

        if (pendingNotes != null) {
            var afterCreatedAt = Long.MIN_VALUE
            var afterId = Long.MIN_VALUE
            var firstRetryableError: String? = null
            var batchNotes = pendingNotes.pendingAfter(afterCreatedAt, afterId, NOTE_BATCH)
            while (batchNotes.isNotEmpty()) {
                for (note in batchNotes) {
                    when (val outcome = executeNoteStep(client, note)) {
                        NoteOutcome.Sent -> {
                            pendingNotes.deleteByIds(listOf(note.id))
                            sent += 1
                        }
                        NoteOutcome.Unauthorized -> return SyncResult.Failed("unauthorized")
                        is NoteOutcome.RetryableOrDead -> {
                            val nextAttempts = note.attempts + 1
                            val shouldDrop = (outcome.httpCode == 422 && nextAttempts >= MAX_NOTE_422_ATTEMPTS) ||
                                (outcome.httpCode == 404 && nextAttempts >= MAX_NOTE_404_ATTEMPTS)
                            if (shouldDrop) {
                                Log.w(
                                    TAG,
                                    "dropping dead pending note id=${note.id} pkg=${note.pkg} after $nextAttempts attempts (${outcome.reason})",
                                )
                                pendingNotes.deleteByIds(listOf(note.id))
                            } else {
                                pendingNotes.bumpAttempts(listOf(note.id))
                                if (firstRetryableError == null) {
                                    firstRetryableError = outcome.reason
                                }
                            }
                        }
                    }
                }
                val last = batchNotes.last()
                afterCreatedAt = last.createdAtEpochMs
                afterId = last.id
                batchNotes = pendingNotes.pendingAfter(afterCreatedAt, afterId, NOTE_BATCH)
            }
            noteFailure = firstRetryableError
        }

        // Choices go out even when a note is stuck, then the note failure is reported.
        pendingChoices?.let { choices ->
            sendChoices(client, choices)?.let { return it }
        }
        pendingScans?.let { scans ->
            sendScans(client, scans)?.let { return it }
        }
        noteFailure?.let { return SyncResult.Failed(it) }

        return SyncResult.Sent(sent)
    }

    /** Scans go last (largest uploads); 2xx → row and local copy removed; 413/422 → dropped; else retried later. */
    private suspend fun sendScans(client: PusatApi, scans: id.dwiki.pusatpribadi.data.local.PendingScanDao): SyncResult.Failed? {
        for (s in scans.pending()) {
            val pdf = java.io.File(s.pdfPath)
            if (!pdf.exists()) {
                Log.w(TAG, "dropping scan ${s.clientId}: local file gone")
                scans.deleteByIds(listOf(s.id))
                continue
            }
            try {
                val text = "text/plain".toMediaType()
                val thumb = s.thumbPath?.let { java.io.File(it) }?.takeIf { it.exists() }?.let {
                    okhttp3.MultipartBody.Part.createFormData("thumb", it.name, it.asRequestBody("image/jpeg".toMediaType()))
                }
                client.uploadScan(
                    s.clientId.toRequestBody(text), s.folder.toRequestBody(text), s.title.toRequestBody(text),
                    s.pages.toString().toRequestBody(text),
                    okhttp3.MultipartBody.Part.createFormData("pdf", pdf.name, pdf.asRequestBody("application/pdf".toMediaType())),
                    thumb,
                )
                scans.deleteByIds(listOf(s.id))
                pdf.delete()
                s.thumbPath?.let { java.io.File(it).delete() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                when (e.code()) {
                    401 -> return SyncResult.Failed("unauthorized")
                    413, 422 -> {
                        Log.w(TAG, "dropping rejected scan ${s.clientId} (http ${e.code()})")
                        scans.deleteByIds(listOf(s.id))
                        pdf.delete()
                        s.thumbPath?.let { java.io.File(it).delete() }
                    }
                    else -> {
                        scans.bumpAttempts(listOf(s.id))
                        return SyncResult.Failed("scan upload http ${e.code()}")
                    }
                }
            } catch (e: Exception) {
                scans.bumpAttempts(listOf(s.id))
                return SyncResult.Failed(e.javaClass.simpleName + ": " + (e.message ?: ""))
            }
        }
        return null
    }

    /** Quick-card picks go after the raw rows (the server needs the row first); 404 = row not there yet, retry. */
    private suspend fun sendChoices(client: PusatApi, choices: PendingChoiceDao): SyncResult.Failed? {
        for (c in choices.pending(NOTE_BATCH)) {
            try {
                client.postChoice(c.toChoiceIn())
                choices.deleteByIds(listOf(c.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                when {
                    e.code() == 401 -> return SyncResult.Failed("unauthorized")
                    e.code() == 404 || e.code() >= 500 -> choices.bumpAttempts(listOf(c.id))
                    else -> {
                        Log.w(TAG, "dropping rejected choice id=${c.id} pkg=${c.pkg} (http ${e.code()})")
                        choices.deleteByIds(listOf(c.id))
                    }
                }
            } catch (e: Exception) {
                choices.bumpAttempts(listOf(c.id))
                return SyncResult.Failed(e.javaClass.simpleName + ": " + (e.message ?: ""))
            }
        }
        return null
    }

    private suspend fun executeNoteStep(client: PusatApi, note: PendingNoteEntity): NoteOutcome = try {
        client.postNote(note.toRawNoteIn())
        NoteOutcome.Sent
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        if (e.code() == 401) {
            NoteOutcome.Unauthorized
        } else {
            NoteOutcome.RetryableOrDead(httpCode = e.code(), reason = "http ${e.code()}")
        }
    } catch (e: Exception) {
        NoteOutcome.RetryableOrDead(
            httpCode = null,
            reason = e.javaClass.simpleName + ": " + (e.message ?: ""),
        )
    }

    private suspend inline fun executeStep(
        onRetryableFailure: () -> Unit,
        block: () -> Unit,
    ): SyncResult.Failed? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        if (e.code() == 401) {
            SyncResult.Failed("unauthorized")
        } else {
            onRetryableFailure()
            SyncResult.Failed("http ${e.code()}")
        }
    } catch (e: Exception) {
        onRetryableFailure()
        SyncResult.Failed(e.javaClass.simpleName + ": " + (e.message ?: ""))
    }

    private sealed interface NoteOutcome {
        data object Sent : NoteOutcome
        data object Unauthorized : NoteOutcome
        data class RetryableOrDead(val httpCode: Int?, val reason: String) : NoteOutcome
    }

    companion object {
        private const val TAG = "SyncRunner"
        const val BATCH = 200
        const val NOTE_BATCH = 100
        const val MAX_NOTE_422_ATTEMPTS = 5
        const val MAX_NOTE_404_ATTEMPTS = 24
    }
}
