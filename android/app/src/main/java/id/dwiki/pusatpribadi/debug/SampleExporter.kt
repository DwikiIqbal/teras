package id.dwiki.pusatpribadi.debug

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import id.dwiki.pusatpribadi.data.remote.formatPostedAt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Exports captured notifications as JSON Lines so Plan 2 can turn them into parser fixtures. */
object SampleExporter {

    @Serializable
    private data class Line(
        val pkg: String,
        val key: String,
        val title: String,
        val text: String,
        @SerialName("big_text") val bigText: String?,
        @SerialName("posted_at") val postedAt: String,
        @SerialName("user_note") val userNote: String? = null,
    )

    fun export(rows: List<RawNotificationEntity>): String = buildString {
        rows.forEach { r ->
            append(
                Json.encodeToString(
                    Line(
                        r.pkg,
                        r.key,
                        r.title,
                        r.text,
                        r.bigText,
                        formatPostedAt(r.postedAtEpochMs, r.zoneId),
                        r.userNote,
                    ),
                ),
            )
            append('\n')
        }
    }

    /** Writes the export to cacheDir/exports/samples.jsonl and returns a share-sheet intent for it. */
    fun shareIntent(context: Context, rows: List<RawNotificationEntity>): Intent {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "samples.jsonl").apply { writeText(export(rows)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Ekspor sampel notifikasi")
    }
}
