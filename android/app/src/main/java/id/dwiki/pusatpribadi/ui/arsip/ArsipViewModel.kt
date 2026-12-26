package id.dwiki.pusatpribadi.ui.arsip

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.local.PendingScanDao
import id.dwiki.pusatpribadi.data.local.PendingScanEntity
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.remote.ScanDto
import id.dwiki.pusatpribadi.data.remote.ScanFolderCreate
import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import id.dwiki.pusatpribadi.data.remote.ScanFolderPatch
import id.dwiki.pusatpribadi.data.remote.ScanPatch
import id.dwiki.pusatpribadi.data.remote.ScanSummaryDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.io.File

internal const val MAX_THUMB_CACHE_ENTRIES = 24

/** Bounded in-memory thumbnail cache backed by [LruCache]. */
internal class ThumbCache(maxEntries: Int = MAX_THUMB_CACHE_ENTRIES) {
    private val lru = LruCache<Long, Bitmap>(maxEntries)

    val size: Int
        get() = lru.size()

    val maxSize: Int
        get() = lru.maxSize()

    operator fun get(id: Long): Bitmap? = lru.get(id)

    operator fun set(id: Long, bitmap: Bitmap) {
        lru.put(id, bitmap)
    }

    fun remove(id: Long): Bitmap? = lru.remove(id)

    fun clear() {
        lru.evictAll()
    }

    fun evictAll() {
        lru.evictAll()
    }
}

data class ArsipUi(
    val summary: ScanSummaryDto? = null,
    val folders: List<ScanFolderDto> = emptyList(),
    val folder: String? = null,
    val items: List<ScanDto> = emptyList(),
    val pending: List<PendingScanEntity> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** Archive of scans and nested folders on the server plus scans still waiting on the phone. */
class ArsipViewModel(
    private val api: suspend () -> PusatApi?,
    private val pendingDao: PendingScanDao,
) : ViewModel() {
    private val _ui = MutableStateFlow(ArsipUi())
    val ui: StateFlow<ArsipUi> = _ui.asStateFlow()
    internal val thumbs = ThumbCache(MAX_THUMB_CACHE_ENTRIES)

    init {
        viewModelScope.launch { pendingDao.all().collect { p -> _ui.update { it.copy(pending = p) } } }
    }

    private fun errorMessage(e: Exception, fallback: String = "Server tidak terjangkau"): String {
        if (e is HttpException) {
            return when (e.code()) {
                409 -> "Folder sudah ada atau masih berisi dokumen"
                422 -> "Nama atau kedalaman folder tidak valid"
                400 -> "Folder sistem tidak bisa diubah"
                404 -> "Folder atau dokumen tidak ditemukan"
                else -> fallback
            }
        }
        return fallback
    }

    private suspend fun <T> call(fallbackError: String = "Server tidak terjangkau", block: suspend (PusatApi) -> T): T? {
        val client = api() ?: run { _ui.update { it.copy(error = "Server belum diatur") }; return null }
        return try {
            block(client)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(error = errorMessage(e, fallbackError)) }
            null
        }
    }

    fun clearError() {
        _ui.update { it.copy(error = null) }
    }

    fun loadSummary() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            val s = call { it.scanSummary() }
            val f = runCatching { api()?.scanFolders() }.getOrNull()
            _ui.update {
                it.copy(
                    summary = s ?: it.summary,
                    folders = if (!f.isNullOrEmpty()) f else it.folders,
                    loading = false,
                )
            }
        }
    }

    fun loadFolders() {
        viewModelScope.launch {
            val f = call { it.scanFolders() }
            if (f != null) {
                _ui.update { it.copy(folders = f) }
            }
        }
    }

    fun loadFolder(folder: String) {
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    folder = folder,
                    loading = true,
                    error = null,
                    items = if (it.folder == folder) it.items else emptyList(),
                )
            }
            val list = call { it.scans(folder) }
            val f = runCatching { api()?.scanFolders() }.getOrNull()
            _ui.update {
                it.copy(
                    items = list ?: it.items,
                    folders = if (!f.isNullOrEmpty()) f else it.folders,
                    loading = false,
                )
            }
        }
    }

    suspend fun createFolderResult(
        name: String,
        parentId: Long? = null,
        parentPath: String? = null,
    ): Result<ScanFolderDto> {
        val clean = name.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Nama folder wajib diisi"))
        val client = api() ?: return Result.failure(IllegalStateException("Server belum diatur"))
        return try {
            val validParentId = parentId?.takeIf { it > 0L }
            val created = client.createScanFolder(
                ScanFolderCreate(
                    name = clean,
                    parentId = validParentId,
                    parentPath = if (validParentId == null) parentPath?.takeIf { it.isNotBlank() } else null,
                ),
            )
            val refreshed = runCatching { client.scanFolders() }.getOrNull()
            _ui.update { s ->
                val nextFolders = refreshed ?: (s.folders.filterNot { it.id == created.id } + created)
                s.copy(folders = nextFolders, error = null)
            }
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = errorMessage(e, "Gagal membuat folder")
            _ui.update { it.copy(error = msg) }
            Result.failure(IllegalStateException(msg, e))
        }
    }

    fun createFolder(
        name: String,
        parentId: Long? = null,
        parentPath: String? = null,
        onCreated: (ScanFolderDto) -> Unit = {},
    ) {
        viewModelScope.launch {
            createFolderResult(name, parentId, parentPath).onSuccess(onCreated)
        }
    }

    fun renameFolder(
        folderId: Long,
        newName: String,
        onRenamed: (ScanFolderDto) -> Unit = {},
    ) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val updated = call("Gagal mengubah nama folder") {
                it.patchScanFolder(folderId, ScanFolderPatch(name = clean))
            } ?: return@launch
            val refreshed = runCatching { api()?.scanFolders() }.getOrNull()
            val summary = runCatching { api()?.scanSummary() }.getOrNull()
            _ui.update { s ->
                s.copy(
                    folders = refreshed ?: s.folders.map { if (it.id == updated.id) updated else it },
                    summary = summary ?: s.summary,
                    error = null,
                )
            }
            onRenamed(updated)
        }
    }

    /**
     * Deletes a custom folder. System folders are never deleted.
     * Non-empty folders (with docs or subfolders) always pass `move_docs_to` (parent or `"lainnya"`)
     * so documents are never permanently deleted.
     */
    fun deleteFolder(
        folder: ScanFolderDto,
        moveDocsTo: String? = null,
        onDeleted: () -> Unit = {},
    ) {
        if (folder.isSystem) {
            _ui.update { it.copy(error = "Folder sistem tidak bisa dihapus") }
            return
        }
        viewModelScope.launch {
            val needsMove = folder.docCount > 0 || folder.childCount > 0
            val target = moveDocsTo?.takeIf { it.isNotBlank() }
                ?: if (needsMove) defaultMoveDocsTarget(folder, _ui.value.folders) else null
            val r = call("Gagal menghapus folder") { it.deleteScanFolder(folder.id, moveDocsTo = target) }
                ?: return@launch
            if (r.isSuccessful || r.code() == 404) {
                val refreshed = runCatching { api()?.scanFolders() }.getOrNull()
                val summary = runCatching { api()?.scanSummary() }.getOrNull()
                val curFolder = _ui.value.folder
                val curItems = if (curFolder != null && curFolder != folder.path && !curFolder.startsWith("${folder.path}/")) {
                    runCatching { api()?.scans(curFolder) }.getOrNull()
                } else {
                    null
                }
                _ui.update { s ->
                    s.copy(
                        folders = refreshed ?: s.folders.filterNot { it.id == folder.id || it.path.startsWith("${folder.path}/") },
                        summary = summary ?: s.summary,
                        items = curItems ?: s.items,
                        error = null,
                    )
                }
                onDeleted()
            } else {
                _ui.update { it.copy(error = "Gagal menghapus folder") }
            }
        }
    }

    fun find(id: Long): ScanDto? = _ui.value.items.firstOrNull { it.id == id } ?: _ui.value.summary?.latest?.takeIf { it.id == id }

    suspend fun fetch(id: Long): ScanDto? = find(id) ?: call { it.scans(null) }?.firstOrNull { it.id == id }

    suspend fun thumbnail(id: Long): Bitmap? = thumbs[id] ?: call { c ->
        withContext(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
            c.scanThumb(id).byteStream().use { BitmapFactory.decodeStream(it, null, opts) }
        }
    }?.also { thumbs[id] = it }

    /** Downloads the PDF into [dir] (cache) and returns the file. */
    suspend fun download(id: Long, dir: File, forceRefresh: Boolean = false): File? = call { c ->
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val out = File(dir, "$id.pdf")
            if (forceRefresh || !out.exists() || out.length() == 0L) {
                val tmp = File(dir, "$id.pdf.part")
                c.scanPdf(id).byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (!tmp.renameTo(out)) {
                    tmp.copyTo(out, overwrite = true)
                    tmp.delete()
                }
            }
            out
        }
    }

    /** Appends pages from [pdfBytes] to an existing server scan and invalidates its cached PDF. */
    suspend fun appendPdfBytes(id: Long, pdfBytes: ByteArray, cacheDir: File): Result<ScanDto> {
        val client = api() ?: return Result.failure(IllegalStateException("Server belum diatur"))
        return try {
            val part = MultipartBody.Part.createFormData(
                "pdf",
                "append.pdf",
                pdfBytes.toRequestBody("application/pdf".toMediaType()),
            )
            val updated = client.appendScanPages(id, part)
            withContext(Dispatchers.IO) {
                File(cacheDir, "$id.pdf").delete()
            }
            replace(updated)
            loadSummary()
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(error = "Gagal menambah halaman") }
            Result.failure(e)
        }
    }

    suspend fun appendPages(id: Long, pdfUri: Uri, context: Context, cacheDir: File): Result<ScanDto> {
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(pdfUri)?.use { it.readBytes() }
        } ?: return Result.failure(IllegalStateException("PDF scan tidak terbaca"))
        return appendPdfBytes(id, bytes, cacheDir)
    }

    private fun replace(doc: ScanDto) = _ui.update { s ->
        val inFolder = s.folder == null || s.folder == doc.folder
        s.copy(items = if (inFolder) s.items.map { if (it.id == doc.id) doc else it } else s.items.filterNot { it.id == doc.id })
    }

    fun rename(id: Long, title: String) {
        viewModelScope.launch { call { it.patchScan(id, ScanPatch(title = title)) }?.let(::replace) }
    }

    fun move(id: Long, folder: String) {
        viewModelScope.launch {
            call { it.patchScan(id, ScanPatch(folder = folder)) }?.let { replace(it); loadSummary() }
        }
    }

    fun delete(id: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val r = call { it.deleteScan(id) } ?: return@launch
            if (r.isSuccessful || r.code() == 404) {
                thumbs.remove(id)
                _ui.update { s -> s.copy(items = s.items.filterNot { it.id == id }) }
                loadFolders()
                onDone()
            } else {
                _ui.update { it.copy(error = "Gagal menghapus") }
            }
        }
    }

    /** Removes a scan that has not reached the server yet. */
    fun deletePending(p: PendingScanEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                File(p.pdfPath).delete()
                p.thumbPath?.let { File(it).delete() }
            }
            pendingDao.deleteByIds(listOf(p.id))
        }
    }

    override fun onCleared() {
        super.onCleared()
        thumbs.evictAll()
    }
}
