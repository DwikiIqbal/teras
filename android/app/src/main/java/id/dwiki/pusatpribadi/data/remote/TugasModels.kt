package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TaskDto(
    val id: Long,
    @SerialName("source_id") val sourceId: Long = 0,
    val title: String,
    @SerialName("course_name") val courseName: String? = null,
    val type: String,
    /** ISO-8601 instant from the server (UTC), or null when there is no deadline. */
    @SerialName("due_at") val dueAt: String? = null,
    val status: String,
    val url: String? = null,
    val label: String,
    @SerialName("submission_status") val submissionStatus: String? = null,
    @SerialName("grade_text") val gradeText: String? = null,
    val description: String? = null,
)

@Serializable
data class TaskSourceDto(
    val id: Long,
    val kind: String,
    val name: String,
    @SerialName("base_url") val baseUrl: String? = null,
    @SerialName("last_sync_at") val lastSyncAt: String? = null,
    @SerialName("last_error") val lastError: String? = null,
    @SerialName("has_secret") val hasSecret: Boolean = false,
)

/** Sent once; the server stores [secret] encrypted and never returns it. */
@Serializable
data class TaskSourceIn(
    val kind: String,
    val name: String,
    @SerialName("base_url") val baseUrl: String,
    val secret: String,
)

/** Credentials sent once to mint and save an official Moodle mobile web service token. */
@Serializable
data class MoodleLoginIn(
    val name: String,
    @SerialName("base_url") val baseUrl: String,
    val username: String,
    val password: String,
)

@Serializable
data class TaskCreateIn(
    val text: String? = null,
    val title: String? = null,
    @SerialName("due_at") val dueAt: String? = null,
    val label: String? = null,
)

@Serializable
data class TaskPatchIn(val done: Boolean)

@Serializable
data class TaskTextIn(val text: String)

/** Server's parse of a quick-add line, shown in the confirm sheet before saving. */
@Serializable
data class TaskPreviewDto(
    val title: String,
    @SerialName("due_at") val dueAt: String? = null,
    val label: String,
)

@Serializable
data class ApiErrorBody(val detail: String? = null)
