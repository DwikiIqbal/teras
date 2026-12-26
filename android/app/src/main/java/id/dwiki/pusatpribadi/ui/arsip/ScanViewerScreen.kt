package id.dwiki.pusatpribadi.ui.arsip

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PostAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.ScanDto
import id.dwiki.pusatpribadi.scan.ScanFolder
import id.dwiki.pusatpribadi.scan.rememberRawScanLauncher
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal const val MAX_PDF_PAGE_CACHE_ENTRIES = 3

/** One open PDF; pages are rendered on demand (one at a time) and the last few kept. */
private class PdfPages(file: File, private val widthPx: Int) : java.io.Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(fd)
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val cache = android.util.LruCache<Int, Bitmap>(MAX_PDF_PAGE_CACHE_ENTRIES)
    val count: Int = renderer.pageCount
    private val ratios = (0 until count).map { i -> renderer.openPage(i).use { it.height.toFloat() / it.width } }

    fun ratio(i: Int) = ratios[i]

    suspend fun page(i: Int): Bitmap? = cache.get(i) ?: lock.withLock {
        cache.get(i) ?: withContext(Dispatchers.IO) {
            runCatching {
                renderer.openPage(i).use { p ->
                    Bitmap.createBitmap(widthPx, (widthPx * p.height / p.width).coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(AColor.WHITE)
                        p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }.getOrNull()?.also { cache.put(i, it) }
        }
    }

    override fun close() {
        cache.evictAll()
        runCatching { renderer.close() }
        runCatching { fd.close() }
    }
}

/** PDF viewer with Tambah halaman / Kirim / Rangkum / Ganti nama / Pindah / Hapus. */
@Composable
fun ScanViewerScreen(
    vm: ArsipViewModel,
    id: Long,
    onDeleted: () -> Unit,
    onAskAgent: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var doc by remember { mutableStateOf<ScanDto?>(vm.find(id)) }
    var file by remember { mutableStateOf<File?>(null) }
    var pages by remember { mutableStateOf<PdfPages?>(null) }
    var failed by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var appending by remember { mutableStateOf(false) }
    val scanCacheDir = remember(context) { File(context.cacheDir, "scans") }

    val launchAppendScan = rememberRawScanLauncher { pdfUri, _, _ ->
        scope.launch {
            appending = true
            val res = vm.appendPages(id, pdfUri, context, scanCacheDir)
            appending = false
            res.onSuccess { updated ->
                doc = updated
                pages = null
                reloadTick++
                Toast.makeText(context, "Ditambahkan — total ${updated.pages} halaman", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Gagal menambah halaman", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(id, reloadTick) {
        if (ui.folders.isEmpty()) vm.loadFolders()
        if (doc == null || reloadTick > 0) doc = vm.fetch(id)
        val f = vm.download(id, scanCacheDir, forceRefresh = reloadTick > 0)
        file = f
        pages = f?.let { runCatching { PdfPages(it, context.resources.displayMetrics.widthPixels.coerceAtMost(1080)) }.getOrNull() }
        failed = pages == null
    }
    LaunchedEffect(ui.items) { ui.items.firstOrNull { it.id == id }?.let { doc = it } }
    DisposableEffect(pages) { val open = pages; onDispose { open?.close() } }

    fun share() {
        val f = file ?: return
        val title = doc?.title ?: "Scan"
        val named = File(f.parentFile, title.replace(Regex("[^A-Za-z0-9 ._-]"), "_").take(80) + ".pdf")
        scope.launch {
            withContext(Dispatchers.IO) { f.copyTo(named, overwrite = true) }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", named)
            val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Kirim $title"))
        }
    }

    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    Column(Modifier.fillMaxSize().background(PusatColors.bgCream)) {
        doc?.let { d ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(d.title, style = MaterialTheme.typography.titleLarge, color = PusatColors.textInk)
                Text("${folderDisplayLabel(d.folder, ui.folders)} · ${d.pages} halaman · ${sizeText(d.sizeBytes)} · ${scanDate(d.createdAt)}",
                    style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
            }
        }
        if (appending) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = PusatColors.orangeDeep,
                trackColor = PusatColors.orangeTint,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val p = pages
            when {
                p != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(p.count) { i ->
                        val bmp by produceState<Bitmap?>(null, p, i) { value = p.page(i) }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f / p.ratio(i))
                                .clip(RoundedCornerShape(if (isSiluet) 12.dp else 8.dp))
                                .background(androidx.compose.ui.graphics.Color.White)
                                .then(if (isSiluet) Modifier.border(1.dp, PusatColors.lineSoft, RoundedCornerShape(12.dp)) else Modifier),
                        ) {
                            bmp?.let { Image(it.asImageBitmap(), "Halaman ${i + 1}", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
                failed -> Text("PDF tidak bisa dibuka. Cek koneksi ke server.", color = PusatColors.textMuted)
                else -> CircularProgressIndicator(color = PusatColors.orangeDeep)
            }
        }
        Surface(
            color = PusatColors.bgSurface,
            border = if (isSiluet) BorderStroke(1.dp, PusatColors.lineSoft) else null,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Action(Icons.Outlined.PostAdd, "Tambah", enabled = !appending && file != null) { launchAppendScan() }
                if (onAskAgent != null) {
                    Action(Icons.Outlined.AutoAwesome, "Rangkum", enabled = doc != null) {
                        val d = doc ?: return@Action
                        val folderLabel = folderDisplayLabel(d.folder, ui.folders)
                        onAskAgent(
                            "Bantu rangkum dan ekstrak poin penting dari dokumen arsip scan #${d.id}: " +
                                "\"${d.title}\" (folder: $folderLabel, ${d.pages} halaman).",
                        )
                    }
                }
                Action(Icons.Outlined.Share, "Kirim", enabled = file != null) { share() }
                Action(Icons.Outlined.Edit, "Nama") { dialog = "rename" }
                Action(Icons.AutoMirrored.Outlined.DriveFileMove, "Pindah") { dialog = "move" }
                Action(Icons.Outlined.Delete, "Hapus") { dialog = "delete" }
            }
        }
    }

    when (dialog) {
        "rename" -> {
            var name by remember { mutableStateOf(doc?.title ?: "") }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("Ganti nama") },
                text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        val trimmed = name.trim()
                        if (trimmed.isNotBlank()) {
                            vm.rename(id, trimmed)
                            doc = doc?.copy(title = trimmed)
                        }
                        dialog = null
                    }) { Text("Simpan") }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Batal") } })
        }
        "move" -> FolderPickerDialog(
            title = "Pindah ke folder",
            folders = ui.folders,
            currentFolderPath = doc?.folder,
            onSelect = { destPath ->
                vm.move(id, destPath)
                doc = doc?.copy(folder = destPath)
                dialog = null
            },
            onCreateFolder = { name, parentPath ->
                vm.createFolderResult(name = name, parentPath = parentPath)
            },
            onDismiss = { dialog = null },
        )
        "delete" -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text("Hapus scan?") },
            text = { Text("\"${doc?.title ?: ""}\" dihapus dari server. Tidak bisa dibatalkan.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    file?.delete()
                    vm.delete(id, onDone = onDeleted)
                }) { Text("Hapus", color = PusatColors.statusAlert) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Batal") } })
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = if (enabled) PusatColors.orangeDeep else PusatColors.grayStone)
            Text(label, style = MaterialTheme.typography.labelSmall, color = PusatColors.textInk)
        }
    }
}
