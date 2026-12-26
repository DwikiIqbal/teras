package id.dwiki.pusatpribadi.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import id.dwiki.pusatpribadi.data.local.PendingScanDao
import id.dwiki.pusatpribadi.data.local.PendingScanEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

enum class ScanFolder(val id: String, val label: String) {
    Tugas("tugas", "Tugas"),
    Berkas("berkas", "Berkas"),
    Pribadi("pribadi", "Pribadi"),
    Lainnya("lainnya", "Lainnya");

    companion object {
        fun fromId(id: String?): ScanFolder? = entries.firstOrNull { it.id == id }
    }
}

const val MAX_TITLE = 200

private val SHORT_MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")

/** "Scan 12 Des 14.05" in Jakarta time. */
fun defaultScanName(now: ZonedDateTime): String {
    val t = now.withZoneSameInstant(ZoneId.of("Asia/Jakarta"))
    return "Scan ${t.dayOfMonth} ${SHORT_MONTHS[t.monthValue - 1]} %02d.%02d".format(t.hour, t.minute)
}

/** Keeps a finished scan on the phone (filesDir/scans) and queues it for upload. */
class ScanRepository(
    private val context: Context,
    private val dao: PendingScanDao,
    private val enqueueSync: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    /** Outlives the screen, so leaving it right after Simpan does not cancel the save. */
    private val scope: kotlinx.coroutines.CoroutineScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO),
) {
    /** [save] on the app-wide scope; [onResult] runs on the main thread, failures are reported, never thrown. */
    fun saveInBackground(pdf: Uri, firstPage: Uri?, pages: Int, folder: ScanFolder, title: String,
                         onResult: (Result<PendingScanEntity>) -> Unit) =
        saveInBackground(pdf, firstPage, pages, folder.id, title, onResult)

    /** Path-based overload supporting nested server folder paths (e.g. "tugas/akuntansi-lanjut-a"). */
    fun saveInBackground(pdf: Uri, firstPage: Uri?, pages: Int, folderPath: String, title: String,
                         onResult: (Result<PendingScanEntity>) -> Unit) {
        scope.launch {
            val r = try {
                Result.success(save(pdf, firstPage, pages, folderPath, title))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            withContext(Dispatchers.Main) { onResult(r) }
        }
    }

    suspend fun save(pdf: Uri, firstPage: Uri?, pages: Int, folder: ScanFolder, title: String): PendingScanEntity =
        save(pdf, firstPage, pages, folder.id, title)

    suspend fun save(pdf: Uri, firstPage: Uri?, pages: Int, folderPath: String, title: String): PendingScanEntity =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "scans").apply { mkdirs() }
            val clientId = UUID.randomUUID().toString()
            val pdfFile = File(dir, "$clientId.pdf")
            (context.contentResolver.openInputStream(pdf) ?: throw java.io.FileNotFoundException(pdf.toString())).use { input -> pdfFile.outputStream().use { input.copyTo(it) } }
            val thumb = firstPage?.let { runCatching { thumbnail(it, File(dir, "$clientId.jpg")) }.getOrNull() }
            val normalizedPath = folderPath.trim().trim('/').lowercase().ifBlank { ScanFolder.Lainnya.id }
            val row = PendingScanEntity(clientId = clientId, folder = normalizedPath, title = title.trim().take(MAX_TITLE).ifBlank { "Scan" },
                pages = pages.coerceAtLeast(1), pdfPath = pdfFile.path, thumbPath = thumb?.path,
                createdAtEpochMs = now())
            val id = dao.insert(row)
            enqueueSync()
            row.copy(id = id)
        }

    /** First page as a JPEG at most 480 px wide. */
    private fun thumbnail(src: Uri, out: File): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(src)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 480) sample *= 2
        val bmp = context.contentResolver.openInputStream(src)?.use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                },
            )
        } ?: return null
        var scaled: Bitmap? = null
        try {
            scaled = if (bmp.width > 480) {
                Bitmap.createScaledBitmap(bmp, 480, (bmp.height * 480 / bmp.width).coerceAtLeast(1), true)
            } else {
                bmp
            }
            out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            return out
        } finally {
            if (scaled != null && scaled !== bmp && !scaled.isRecycled) {
                scaled.recycle()
            }
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }
}
