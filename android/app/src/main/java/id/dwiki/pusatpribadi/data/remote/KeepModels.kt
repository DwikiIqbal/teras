package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

@Serializable
data class ChecklistItemDto(
    val text: String,
    val checked: Boolean = false,
)

@Serializable
data class KeepNoteDto(
    val id: Long,
    @SerialName("keep_id") val keepId: String? = null,
    val title: String = "",
    val body: String = "",
    @SerialName("list_items") val listItems: List<ChecklistItemDto>? = null,
    val color: String = "DEFAULT",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val labels: List<String> = emptyList(),
    @SerialName("has_attachments") val hasAttachments: Boolean = false,
    @SerialName("updated_at") val updatedAt: String = "",
    val dirty: Boolean = false,
)

@Serializable
data class KeepNoteCreateIn(
    val title: String = "",
    val body: String = "",
    @SerialName("list_items") val listItems: List<ChecklistItemDto>? = null,
    val color: String = "DEFAULT",
    val pinned: Boolean = false,
    val labels: List<String> = emptyList(),
)

/**
 * Partial update for a Keep note. Built to [JsonObject] by hand because the server distinguishes
 * omitted fields from an explicit `"list_items": null` (checklist -> text conversion) via `model_fields_set`.
 */
data class KeepNotePatchIn(
    val title: String? = null,
    val body: String? = null,
    val listItems: List<ChecklistItemDto>? = null,
    val clearListItems: Boolean = false,
    val color: String? = null,
    val pinned: Boolean? = null,
    val archived: Boolean? = null,
    val labels: List<String>? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        title?.let { put("title", JsonPrimitive(it)) }
        body?.let { put("body", JsonPrimitive(it)) }
        when {
            clearListItems -> put("list_items", JsonNull)
            listItems != null -> put(
                "list_items",
                buildJsonArray {
                    listItems.forEach { item ->
                        add(
                            buildJsonObject {
                                put("text", JsonPrimitive(item.text))
                                put("checked", JsonPrimitive(item.checked))
                            },
                        )
                    }
                },
            )
        }
        color?.let { put("color", JsonPrimitive(it)) }
        pinned?.let { put("pinned", JsonPrimitive(it)) }
        archived?.let { put("archived", JsonPrimitive(it)) }
        labels?.let { list ->
            put(
                "labels",
                buildJsonArray {
                    list.forEach { add(JsonPrimitive(it)) }
                },
            )
        }
    }
}

@Serializable
data class KeepStatusDto(
    val configured: Boolean = false,
    @SerialName("last_ok_at") val lastOkAt: String? = null,
    @SerialName("last_error_at") val lastErrorAt: String? = null,
    @SerialName("last_error") val lastError: String? = null,
)

@Serializable
data class KeepSyncDto(
    val ok: Boolean,
    val pulled: Int = 0,
    val pushed: Int = 0,
    val error: String? = null,
)
