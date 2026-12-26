package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ConfirmationDto(
    val id: Long,
    val summary: String,
    val status: String,
)

@Serializable
data class AttachmentBriefDto(
    val id: Long,
    val filename: String,
    @SerialName("content_type") val contentType: String,
    @SerialName("size_bytes") val sizeBytes: Long,
)

@Serializable
data class AttachmentDto(
    val id: Long,
    val filename: String,
    @SerialName("content_type") val contentType: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("text_preview") val textPreview: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class HermesSessionDto(
    val id: Long,
    val title: String,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("last_message_preview") val lastMessagePreview: String? = null,
)

@Serializable
data class HermesSessionCreateIn(
    val title: String? = null,
)

@Serializable
data class HermesSessionPatchIn(
    val title: String,
)

@Serializable
data class HermesMessageDto(
    val id: Long,
    val role: String,
    val kind: String,
    val content: String,
    val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("session_id") val sessionId: Long? = null,
    val confirmation: ConfirmationDto? = null,
    val attachment: AttachmentBriefDto? = null,
)

@Serializable
data class HermesChatIn(
    val text: String,
    @SerialName("attachment_id") val attachmentId: Long? = null,
    @SerialName("scan_id") val scanId: Long? = null,
    @SerialName("session_id") val sessionId: Long? = null,
)

@Serializable
data class HermesDecisionDto(
    val id: Long,
    val status: String,
    val result: String? = null,
)

@Serializable
data class HermesStatusDto(val reachable: Boolean)
