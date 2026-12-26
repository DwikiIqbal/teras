package id.dwiki.pusatpribadi.scan

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.data.remote.ScanFolderCreate
import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import id.dwiki.pusatpribadi.ui.arsip.ScanSaveSheet
import id.dwiki.pusatpribadi.ui.arsip.defaultSystemFolders
import id.dwiki.pusatpribadi.ui.arsip.folderDisplayLabel
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import java.time.ZonedDateTime

private data class Scanned(val pdf: Uri, val firstPage: Uri?, val pages: Int)

/** Folder chips + name; blank name falls back to the default. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SaveScanForm(defaultName: String, pages: Int, onSave: (ScanFolder, String) -> Unit, onCancel: () -> Unit,
                 initialFolder: ScanFolder = ScanFolder.Tugas) {
    var folder by remember { mutableStateOf(initialFolder) }
    var name by remember { mutableStateOf(defaultName) }
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Simpan scan", style = MaterialTheme.typography.titleLarge, color = PusatColors.textInk)
        Text("$pages halaman · PDF", style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
        OutlinedTextField(name, { name = it.take(MAX_TITLE) }, label = { Text("Nama") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("scan-name"))
        Text("Folder", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScanFolder.entries.forEach { f ->
                FilterChip(selected = folder == f, onClick = { folder = f }, label = { Text(f.label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PusatColors.orangeTint))
            }
        }
        Row {
            TextButton(onClick = onCancel) { Text("Batal", color = PusatColors.textMuted) }
            Spacer(Modifier.weight(1f))
            Button(onClick = { onSave(folder, name.trim().ifBlank { defaultName }) },
                colors = ButtonDefaults.buttonColors(containerColor = PusatColors.orangeDeep)) { Text("Simpan") }
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Launches the Google ML Kit Document Scanner and returns `(pdfUri, firstPageUri, pageCount)`. */
@Composable
fun rememberRawScanLauncher(
    onScanned: (pdf: Uri, firstPage: Uri?, pages: Int) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val res = GmsDocumentScanningResult.fromActivityResultIntent(r.data) ?: return@rememberLauncherForActivityResult
        val pdf = res.pdf ?: return@rememberLauncherForActivityResult
        onScanned(pdf.uri, res.pages?.firstOrNull()?.imageUri, pdf.pageCount)
    }
    return remember(context) {
        {
            val activity = context.activity()
            if (activity == null) {
                Toast.makeText(context, "Scanner tidak bisa dibuka", Toast.LENGTH_SHORT).show()
            } else {
                val options = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(30)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()
                GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                    .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
                    .addOnFailureListener {
                        Toast.makeText(context, "Scanner Google belum siap: ${it.message}", Toast.LENGTH_LONG).show()
                    }
            }
        }
    }
}

/**
 * Returns a function that opens the Google document scanner; after a scan the save sheet appears and the PDF is
 * queued for upload. [onSaved] runs after the scan is stored on the phone.
 */
@Composable
fun rememberScanFlow(initialFolder: ScanFolder, onSaved: () -> Unit = {}): () -> Unit =
    rememberScanFlow(initialFolderPath = initialFolder.id, onSaved = onSaved)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberScanFlow(initialFolderPath: String = ScanFolder.Tugas.id, onSaved: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    var scanned by remember { mutableStateOf<Scanned?>(null) }
    var serverFolders by remember { mutableStateOf<List<ScanFolderDto>>(emptyList()) }
    val launchRaw = rememberRawScanLauncher { pdf, firstPage, pages ->
        scanned = Scanned(pdf, firstPage, pages)
    }
    LaunchedEffect(scanned) {
        if (scanned != null) {
            val app = context.applicationContext as? PusatApp
            val loaded = runCatching { app?.container?.api()?.scanFolders() }.getOrNull()
            if (!loaded.isNullOrEmpty()) serverFolders = loaded
        }
    }
    scanned?.let { s ->
        val app = context.applicationContext as? PusatApp
        ModalBottomSheet(onDismissRequest = { scanned = null }, containerColor = PusatColors.bgSurface) {
            ScanSaveSheet(
                defaultName = defaultScanName(ZonedDateTime.now()),
                pages = s.pages,
                folders = serverFolders.ifEmpty { defaultSystemFolders() },
                initialFolderPath = initialFolderPath,
                onCreateFolder = if (app != null) {
                    { name, parentPath ->
                        runCatching {
                            val client = app.container.api() ?: error("Server belum diatur")
                            val created = client.createScanFolder(
                                ScanFolderCreate(name = name, parentPath = parentPath),
                            )
                            val refreshed = runCatching { client.scanFolders() }.getOrNull()
                            serverFolders = refreshed ?: (serverFolders.filterNot { it.id == created.id } + created)
                            created
                        }
                    }
                } else {
                    null
                },
                onCancel = { scanned = null },
                onSave = { folderPath, title ->
                    scanned = null
                    val label = folderDisplayLabel(folderPath, serverFolders)
                    app?.container?.scans?.saveInBackground(s.pdf, s.firstPage, s.pages, folderPath, title) { r ->
                        if (r.isSuccess) {
                            Toast.makeText(app, "Tersimpan di $label", Toast.LENGTH_SHORT).show()
                            onSaved()
                        } else {
                            Toast.makeText(app, "Gagal menyimpan scan: ${r.exceptionOrNull()?.message ?: ""}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
            )
        }
    }
    return launchRaw
}
