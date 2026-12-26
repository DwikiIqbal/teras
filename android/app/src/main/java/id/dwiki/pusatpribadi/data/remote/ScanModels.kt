package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ScanDto(
    val id: Long,
    val folder: String,
    val title: String,
    val pages: Int = 1,
    @SerialName("size_bytes") val sizeBytes: Long = 0,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class ScanSummaryDto(
    val counts: Map<String, Int> = emptyMap(),
    val latest: ScanDto? = null,
)

@Serializable
data class ScanPatch(val title: String? = null, val folder: String? = null)

@Serializable
data class ScanFolderDto(
    val id: Long,
    val name: String,
    val slug: String,
    @SerialName("parent_id") val parentId: Long? = null,
    val path: String,
    @SerialName("is_system") val isSystem: Boolean = false,
    @SerialName("doc_count") val docCount: Int = 0,
    @SerialName("child_count") val childCount: Int = 0,
)

@Serializable
data class ScanFolderCreate(
    val name: String,
    @SerialName("parent_id") val parentId: Long? = null,
    @SerialName("parent_path") val parentPath: String? = null,
)

@Serializable
data class ScanFolderPatch(
    val name: String? = null,
    @SerialName("parent_id") val parentId: Long? = null,
    @SerialName("move_to_root") val moveToRoot: Boolean = false,
)
