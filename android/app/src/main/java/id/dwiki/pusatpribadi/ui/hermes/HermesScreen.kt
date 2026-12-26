package id.dwiki.pusatpribadi.ui.hermes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.data.remote.HermesMessageDto
import id.dwiki.pusatpribadi.data.remote.HermesSessionDto
import id.dwiki.pusatpribadi.data.remote.ScanDto
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val QUICK_CHIPS = listOf(
    "Cek pengeluaran minggu ini",
    "Deadline & status tugas",
    "Lihat materi kuliah",
    "Cari dokumen di Arsip",
    "Ringkas hari ini",
)

private const val MAX_PICKER_BYTES = 20 * 1024 * 1024
private const val MAX_SESSION_TITLE_LEN = 120

private fun isReducedMotion(context: Context): Boolean = try {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
} catch (_: Exception) {
    false
}

private fun formatSessionTime(iso: String): String {
    if (iso.isBlank()) return ""
    return try {
        val instant = runCatching { OffsetDateTime.parse(iso).toInstant() }
            .getOrElse { Instant.parse(iso) }
        val zoned = instant.atZone(ZoneId.systemDefault())
        val now = Instant.now().atZone(ZoneId.systemDefault())
        val fmt = if (zoned.toLocalDate() == now.toLocalDate()) {
            DateTimeFormatter.ofPattern("HH:mm", Locale("id", "ID"))
        } else {
            DateTimeFormatter.ofPattern("d MMM", Locale("id", "ID"))
        }
        zoned.format(fmt)
    } catch (_: Exception) {
        ""
    }
}

@Composable
fun HermesScreen(vm: HermesViewModel, modifier: Modifier = Modifier) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val cr = context.contentResolver
                val mime = cr.getType(uri) ?: "application/octet-stream"
                var name = "dokumen"
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) c.getString(idx)?.let { name = it }
                    }
                }
                val bytes = cr.openInputStream(uri)?.use { it.readBytes() }
                Triple(name, mime, bytes)
            }
            val (name, mime, bytes) = loaded
            when {
                bytes == null || bytes.isEmpty() -> vm.showError("File kosong atau tidak bisa dibaca")
                bytes.size > MAX_PICKER_BYTES -> vm.showError("Ukuran file melebihi batas 20 MB")
                else -> vm.uploadAttachment(name, mime, bytes)
            }
        }
    }

    LaunchedEffect(Unit) { vm.refresh() }
    HermesScreenContent(
        ui = ui,
        onSend = vm::send,
        onRetry = vm::retry,
        onApprove = vm::approve,
        onReject = vm::reject,
        onPickDeviceFile = { docPicker.launch(arrayOf("*/*")) },
        onOpenArsipPicker = vm::loadArsipDocs,
        onSelectScan = vm::selectScan,
        onClearAttachment = vm::clearPendingAttachment,
        onSelectSession = vm::selectSession,
        onCreateSession = { vm.createSession() },
        onRenameSession = vm::renameSession,
        onDeleteSession = vm::deleteSession,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HermesScreenContent(
    ui: HermesUi,
    onSend: (String) -> Unit,
    onRetry: (Long) -> Unit,
    onApprove: (Long) -> Unit,
    onReject: (Long) -> Unit,
    onPickDeviceFile: () -> Unit = {},
    onOpenArsipPicker: () -> Unit = {},
    onSelectScan: (ScanDto) -> Unit = {},
    onClearAttachment: () -> Unit = {},
    onSelectSession: (Long) -> Unit = {},
    onCreateSession: () -> Unit = {},
    onRenameSession: (Long, String) -> Unit = { _, _ -> },
    onDeleteSession: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current || remember(context) { isReducedMotion(context) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var draft by rememberSaveable { mutableStateOf("") }
    var showAttachSheet by rememberSaveable { mutableStateOf(false) }
    var showArsipList by rememberSaveable { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<HermesSessionDto?>(null) }
    var renameDraft by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<HermesSessionDto?>(null) }

    val activeSession = ui.sessions.firstOrNull { it.id == ui.activeSessionId }
    val busy = ui.sending || ui.messages.any { it.status == "pending" }
    val hasPendingDoc = ui.pendingAttachment != null || ui.pendingScan != null

    fun openDrawer() {
        scope.launch {
            if (reducedMotion) drawerState.snapTo(DrawerValue.Open) else drawerState.open()
        }
    }

    fun closeDrawer() {
        scope.launch {
            if (reducedMotion) drawerState.snapTo(DrawerValue.Closed) else drawerState.close()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = false,
        modifier = modifier.clipToBounds(),
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = PusatColors.bgSurface,
                drawerContentColor = PusatColors.textInk,
                modifier = Modifier.widthIn(max = 304.dp),
            ) {
                HermesSessionDrawerContent(
                    sessions = ui.sessions,
                    activeSessionId = ui.activeSessionId,
                    loading = ui.loadingSessions,
                    onClose = ::closeDrawer,
                    onCreateSession = {
                        onCreateSession()
                        closeDrawer()
                    },
                    onSelectSession = { id ->
                        onSelectSession(id)
                        closeDrawer()
                    },
                    onRequestRename = { session ->
                        renameTarget = session
                        renameDraft = session.title
                    },
                    onRequestDelete = { session ->
                        deleteTarget = session
                    },
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PusatColors.bgCream),
        ) {
            Surface(
                color = PusatColors.bgCream,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = ::openDrawer) {
                        Icon(
                            Icons.Outlined.Menu,
                            contentDescription = "Daftar sesi",
                            tint = PusatColors.textInk,
                        )
                    }
                    Text(
                        text = activeSession?.title ?: "Obrolan Utama",
                        style = MaterialTheme.typography.titleMedium,
                        color = PusatColors.textInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                    )
                    IconButton(onClick = onCreateSession) {
                        Icon(
                            Icons.Outlined.Add,
                            contentDescription = "Sesi baru",
                            tint = PusatColors.orangeDeep,
                        )
                    }
                }
            }
            HorizontalDivider(color = PusatColors.lineSoft, thickness = 1.dp)

            if (!ui.reachable) {
                Surface(
                    color = PusatColors.orangeTint,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Hermes sedang offline",
                        color = PusatColors.statusAlert,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            ui.message?.let { err ->
                Surface(
                    color = PusatColors.bgSunken,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        color = PusatColors.statusAlert,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            AnimatedContent(
                targetState = ui.activeSessionId,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                transitionSpec = {
                    val enterMs = if (reducedMotion) 0 else 160
                    val exitMs = if (reducedMotion) 0 else 100
                    fadeIn(tween(enterMs, easing = FastOutSlowInEasing)) togetherWith
                        fadeOut(tween(exitMs, easing = FastOutSlowInEasing))
                },
                label = "hermes-session-messages",
            ) { _ ->
                if (ui.messages.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource(R.drawable.hermes_avatar),
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Hai, ada yang bisa Hermes bantu hari ini?",
                                style = MaterialTheme.typography.titleMedium,
                                color = PusatColors.textInk,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tanya pengeluaran, upload dokumen, baca Arsip & materi kuliah, atau cek tugas.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PusatColors.textMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    val listState = rememberLazyListState()
                    LaunchedEffect(ui.messages.size) {
                        if (ui.messages.isNotEmpty()) {
                            if (reducedMotion) {
                                listState.scrollToItem(ui.messages.lastIndex)
                            } else {
                                listState.animateScrollToItem(ui.messages.lastIndex)
                            }
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(ui.messages, key = { it.id }) { msg ->
                            MessageRow(
                                msg = msg,
                                onRetry = onRetry,
                                onApprove = onApprove,
                                onReject = onReject,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QUICK_CHIPS.forEach { chip ->
                    FilterChip(
                        selected = false,
                        enabled = !busy,
                        onClick = { onSend(chip) },
                        label = { Text(chip, style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = PusatColors.bgSurface,
                            labelColor = PusatColors.textInk,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = !busy,
                            selected = false,
                            borderColor = PusatColors.lineSoft,
                        ),
                    )
                }
            }

            val pendingLabel = when {
                ui.uploadingAttachment -> "Mengunggah dokumen…"
                ui.pendingAttachment != null -> ui.pendingAttachment.filename
                ui.pendingScan != null -> "Arsip: ${ui.pendingScan.title}"
                else -> null
            }
            if (pendingLabel != null) {
                Surface(
                    color = PusatColors.orangeTint,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (ui.uploadingAttachment) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = PusatColors.orangeDeep,
                            )
                        } else {
                            Icon(
                                Icons.Outlined.Description,
                                contentDescription = null,
                                tint = PusatColors.orangeDeep,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = pendingLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = PusatColors.orangeDeep,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!ui.uploadingAttachment) {
                            IconButton(
                                onClick = onClearAttachment,
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Hapus lampiran",
                                    tint = PusatColors.orangeDeep,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                color = PusatColors.bgSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        enabled = !busy && !ui.uploadingAttachment,
                        onClick = { showArsipList = false; showAttachSheet = true },
                    ) {
                        Icon(
                            Icons.Outlined.AttachFile,
                            contentDescription = "Lampirkan file",
                            tint = if (!busy && !ui.uploadingAttachment) PusatColors.orangeDeep else PusatColors.textMuted,
                        )
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Tulis pesan untuk Hermes…", color = PusatColors.textMuted) },
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PusatColors.orangeMain,
                            unfocusedBorderColor = PusatColors.lineSoft,
                            focusedContainerColor = PusatColors.bgCream,
                            unfocusedContainerColor = PusatColors.bgCream,
                            focusedTextColor = PusatColors.textInk,
                            unfocusedTextColor = PusatColors.textInk,
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        enabled = !busy && !ui.uploadingAttachment && (draft.isNotBlank() || hasPendingDoc),
                        onClick = {
                            val toSend = draft
                            draft = ""
                            onSend(toSend)
                        },
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = PusatColors.orangeDeep,
                            contentColor = PusatColors.textOnHero,
                            disabledContainerColor = PusatColors.bgSunken,
                            disabledContentColor = PusatColors.textMuted,
                        ),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Kirim")
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = PusatColors.bgSurface,
            titleContentColor = PusatColors.textInk,
            textContentColor = PusatColors.textInk,
            title = { Text("Edit nama sesi") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { if (it.length <= MAX_SESSION_TITLE_LEN) renameDraft = it },
                    label = { Text("Nama sesi") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PusatColors.orangeMain,
                        unfocusedBorderColor = PusatColors.lineSoft,
                        focusedTextColor = PusatColors.textInk,
                        unfocusedTextColor = PusatColors.textInk,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameDraft.trim().isNotEmpty(),
                    onClick = {
                        onRenameSession(target.id, renameDraft.trim())
                        renameTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = PusatColors.orangeDeep,
                        disabledContentColor = PusatColors.textMuted,
                    ),
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Batal", color = PusatColors.textMuted)
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = PusatColors.bgSurface,
            titleContentColor = PusatColors.textInk,
            textContentColor = PusatColors.textInk,
            title = { Text("Hapus sesi?") },
            text = {
                Text("Sesi \"${target.title}\" beserta seluruh pesannya akan dihapus permanen.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteSession(target.id)
                        deleteTarget = null
                    },
                ) {
                    Text("Hapus", color = PusatColors.statusAlert)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Batal", color = PusatColors.textMuted)
                }
            },
        )
    }

    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            containerColor = PusatColors.bgSurface,
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                if (!showArsipList) {
                    Text(
                        "Lampirkan ke Hermes",
                        style = MaterialTheme.typography.titleMedium,
                        color = PusatColors.textInk,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    ListItem(
                        headlineContent = { Text("Unggah file dari HP") },
                        supportingContent = { Text("PDF, DOCX, PPTX, TXT, atau gambar (maks 20 MB)") },
                        leadingContent = { Icon(Icons.Outlined.UploadFile, null, tint = PusatColors.orangeDeep) },
                        modifier = Modifier.clickable {
                            showAttachSheet = false
                            onPickDeviceFile()
                        },
                    )
                    ListItem(
                        headlineContent = { Text("Pilih dari Arsip Teras") },
                        supportingContent = { Text("Dokumen hasil scan atau catatan tersimpan") },
                        leadingContent = { Icon(Icons.Outlined.Folder, null, tint = PusatColors.orangeDeep) },
                        modifier = Modifier.clickable {
                            showArsipList = true
                            onOpenArsipPicker()
                        },
                    )
                } else {
                    Text(
                        "Pilih dokumen Arsip",
                        style = MaterialTheme.typography.titleMedium,
                        color = PusatColors.textInk,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    if (ui.arsipDocs.isEmpty()) {
                        Text(
                            "Belum ada dokumen Arsip atau sedang memuat…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PusatColors.textMuted,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(280.dp),
                        ) {
                            items(ui.arsipDocs, key = { it.id }) { doc ->
                                ListItem(
                                    headlineContent = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text("${doc.folder} · ${doc.pages} halaman") },
                                    leadingContent = { Icon(Icons.Outlined.Description, null, tint = PusatColors.orangeDeep) },
                                    modifier = Modifier.clickable {
                                        onSelectScan(doc)
                                        showAttachSheet = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HermesSessionDrawerContent(
    sessions: List<HermesSessionDto>,
    activeSessionId: Long?,
    loading: Boolean,
    onClose: () -> Unit,
    onCreateSession: () -> Unit,
    onSelectSession: (Long) -> Unit,
    onRequestRename: (HermesSessionDto) -> Unit,
    onRequestDelete: (HermesSessionDto) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.hermes_avatar),
                contentDescription = null,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Sesi Hermes",
                style = MaterialTheme.typography.titleMedium,
                color = PusatColors.textInk,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = "Tutup daftar sesi",
                    tint = PusatColors.textMuted,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Button(
            onClick = onCreateSession,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PusatColors.orangeDeep,
                contentColor = PusatColors.textOnHero,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Text("+ Sesi baru", style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = PusatColors.lineSoft, thickness = 1.dp)

        if (loading && sessions.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    color = PusatColors.orangeDeep,
                )
            }
        } else if (sessions.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Belum ada sesi tersimpan.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PusatColors.textMuted,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(sessions, key = { it.id }) { session ->
                    SessionDrawerRow(
                        session = session,
                        active = session.id == activeSessionId,
                        onClick = { onSelectSession(session.id) },
                        onRename = { onRequestRename(session) },
                        onDelete = { onRequestDelete(session) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionDrawerRow(
    session: HermesSessionDto,
    active: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val timeLabel = remember(session.updatedAt) { formatSessionTime(session.updatedAt) }
    val subtitle = when {
        !session.lastMessagePreview.isNullOrBlank() && timeLabel.isNotEmpty() ->
            "${session.lastMessagePreview} · $timeLabel"
        !session.lastMessagePreview.isNullOrBlank() -> session.lastMessagePreview
        else -> timeLabel
    }

    Surface(
        color = if (active) PusatColors.orangeTint else Color.Transparent,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onClick)
                    .padding(vertical = 6.dp),
            ) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (active) PusatColors.orangeDeep else PusatColors.textInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = PusatColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = "Opsi sesi ${session.title}",
                        tint = if (active) PusatColors.orangeDeep else PusatColors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = PusatColors.bgSurface,
                ) {
                    DropdownMenuItem(
                        text = { Text("Edit nama", color = PusatColors.textInk) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Edit, contentDescription = null, tint = PusatColors.textInk)
                        },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus", color = PusatColors.statusAlert) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Delete, contentDescription = null, tint = PusatColors.statusAlert)
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageRow(
    msg: HermesMessageDto,
    onRetry: (Long) -> Unit,
    onApprove: (Long) -> Unit,
    onReject: (Long) -> Unit,
) {
    when {
        msg.role == "system" || msg.kind == "status" -> {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = msg.content,
                    style = MaterialTheme.typography.bodySmall,
                    color = PusatColors.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }

        msg.kind == "confirmation" -> {
            ConfirmationCard(msg = msg, onApprove = onApprove, onReject = onReject)
        }

        msg.role == "user" -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    color = PusatColors.orangeDeep,
                    shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
                    modifier = Modifier.widthIn(max = 290.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        msg.attachment?.let { att ->
                            Surface(
                                color = PusatColors.textOnHero.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.padding(bottom = 6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Outlined.Description,
                                        contentDescription = null,
                                        tint = PusatColors.textOnHero,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = att.filename,
                                        color = PusatColors.textOnHero,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Text(
                            text = msg.content,
                            color = PusatColors.textOnHero,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }

        else -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Image(
                    painter = painterResource(R.drawable.hermes_avatar),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                )
                Spacer(Modifier.width(10.dp))
                Surface(
                    color = PusatColors.bgSurface,
                    border = BorderStroke(1.dp, PusatColors.lineSoft),
                    shape = RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp),
                    modifier = Modifier.widthIn(max = 290.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        val text = when (msg.status) {
                            "pending" -> "Hermes sedang berpikir…"
                            else -> msg.content
                        }
                        Text(
                            text = text,
                            color = if (msg.status == "error") PusatColors.statusAlert else PusatColors.textInk,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (msg.status == "error") {
                            TextButton(
                                onClick = { onRetry(msg.id) },
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                            ) {
                                Text("Coba lagi", color = PusatColors.orangeDeep)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmationCard(
    msg: HermesMessageDto,
    onApprove: (Long) -> Unit,
    onReject: (Long) -> Unit,
) {
    val conf = msg.confirmation
    val status = conf?.status ?: "pending"
    Surface(
        color = PusatColors.bgSurface,
        border = BorderStroke(1.dp, PusatColors.lineSoft),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.hermes_avatar),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Butuh persetujuan",
                    style = MaterialTheme.typography.labelLarge,
                    color = PusatColors.orangeDeep,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = conf?.summary ?: msg.content,
                style = MaterialTheme.typography.bodyLarge,
                color = PusatColors.textInk,
            )
            Spacer(Modifier.height(12.dp))
            if (status == "pending" && conf != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onApprove(conf.id) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PusatColors.orangeDeep,
                            contentColor = PusatColors.textOnHero,
                        ),
                    ) {
                        Text("Setujui")
                    }
                    OutlinedButton(
                        onClick = { onReject(conf.id) },
                        border = BorderStroke(1.dp, PusatColors.lineSoft),
                    ) {
                        Text("Tolak", color = PusatColors.textInk)
                    }
                }
            } else {
                val (label, bg, fg) = when (status) {
                    "approved" -> Triple("Disetujui", PusatColors.statusOkTint, PusatColors.statusOk)
                    "rejected" -> Triple("Ditolak", PusatColors.bgSunken, PusatColors.textMuted)
                    else -> Triple("Gagal", PusatColors.orangeTint, PusatColors.statusAlert)
                }
                Surface(color = bg, shape = RoundedCornerShape(10.dp)) {
                    Text(
                        text = label,
                        color = fg,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
