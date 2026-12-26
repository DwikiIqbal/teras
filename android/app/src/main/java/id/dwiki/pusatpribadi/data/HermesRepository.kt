package id.dwiki.pusatpribadi.data

import id.dwiki.pusatpribadi.data.remote.AttachmentDto
import id.dwiki.pusatpribadi.data.remote.HermesChatIn
import id.dwiki.pusatpribadi.data.remote.HermesDecisionDto
import id.dwiki.pusatpribadi.data.remote.HermesMessageDto
import id.dwiki.pusatpribadi.data.remote.HermesSessionCreateIn
import id.dwiki.pusatpribadi.data.remote.HermesSessionDto
import id.dwiki.pusatpribadi.data.remote.HermesSessionPatchIn
import id.dwiki.pusatpribadi.data.remote.HermesStatusDto
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.remote.ScanDto
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class HermesRepository(private val api: suspend () -> PusatApi?) {
    private suspend fun client(): PusatApi =
        api() ?: throw IllegalStateException("Server belum diatur")

    suspend fun sessions(): List<HermesSessionDto> =
        client().hermesSessions()

    suspend fun createSession(title: String? = null): HermesSessionDto =
        client().createHermesSession(HermesSessionCreateIn(title = title))

    suspend fun renameSession(id: Long, title: String): HermesSessionDto =
        client().renameHermesSession(id, HermesSessionPatchIn(title = title))

    suspend fun deleteSession(id: Long) {
        val resp = client().deleteHermesSession(id)
        if (!resp.isSuccessful) {
            throw IllegalStateException("Gagal menghapus sesi (${resp.code()})")
        }
    }

    suspend fun messages(
        sessionId: Long? = null,
        afterId: Long = 0,
        limit: Int = 50,
    ): List<HermesMessageDto> =
        client().hermesMessages(sessionId = sessionId, afterId = afterId, limit = limit)

    suspend fun send(
        text: String,
        attachmentId: Long? = null,
        scanId: Long? = null,
        sessionId: Long? = null,
    ): List<HermesMessageDto> =
        client().hermesChat(
            HermesChatIn(
                text = text,
                attachmentId = attachmentId,
                scanId = scanId,
                sessionId = sessionId,
            ),
        )

    suspend fun uploadAttachment(filename: String, mimeType: String, bytes: ByteArray): AttachmentDto {
        val media = (mimeType.ifBlank { "application/octet-stream" }).toMediaTypeOrNull()
        val part = MultipartBody.Part.createFormData("file", filename, bytes.toRequestBody(media))
        return client().uploadHermesAttachment(part)
    }

    suspend fun scans(): List<ScanDto> = client().scans(folder = null)

    suspend fun approve(id: Long): HermesDecisionDto =
        client().hermesApprove(id)

    suspend fun reject(id: Long): HermesDecisionDto =
        client().hermesReject(id)

    suspend fun status(): HermesStatusDto =
        client().hermesStatus()
}
