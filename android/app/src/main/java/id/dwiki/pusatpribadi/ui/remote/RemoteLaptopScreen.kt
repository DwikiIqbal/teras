package id.dwiki.pusatpribadi.ui.remote

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import id.dwiki.pusatpribadi.remote.LaptopRemoteService
import id.dwiki.pusatpribadi.remote.RemoteDirListing
import id.dwiki.pusatpribadi.remote.RemoteFileEntry
import id.dwiki.pusatpribadi.remote.RemoteLaptopClient
import id.dwiki.pusatpribadi.remote.RemoteQuality
import id.dwiki.pusatpribadi.remote.RemoteSessionHolder
import id.dwiki.pusatpribadi.remote.RemoteSessionState
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class ActiveRemoteSheet { NONE, MENU, CLIPBOARD, FILES }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Opsi B — Immersive AnyDesk Pro Room (Bottom Nav & TopAppBar hidden).
 * Portrait: status pill + 4 quick action cards above, centered 16:9 desktop card,
 * single-row Esc + arrow keys + sticky modifiers and full gesture touchpad + floating orb below.
 * Landscape: immersive fullscreen desktop with collapsible floating pill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteLaptopScreen(onClosed: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val remote by RemoteSessionHolder.state.collectAsState()
    val container = remember { FrameLayout(context) }
    val client = remember { RemoteLaptopClient() }
    val scope = rememberCoroutineScope()

    val isLandscape = remote.landscape
    var showTextBar by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }
    var pillExpanded by remember { mutableStateOf(true) }
    var activeSheet by remember { mutableStateOf(ActiveRemoteSheet.NONE) }
    var showLockConfirm by remember { mutableStateOf(false) }

    // Sticky modifiers
    var modCtrl by remember { mutableStateOf(false) }
    var modAlt by remember { mutableStateOf(false) }
    var modShift by remember { mutableStateOf(false) }
    var modWin by remember { mutableStateOf(false) }

    // Clipboard & File transfer state
    var laptopClipPreview by remember { mutableStateOf("") }
    var clipLoading by remember { mutableStateOf(false) }
    var dirListing by remember { mutableStateOf(RemoteDirListing()) }
    var filesLoading by remember { mutableStateOf(false) }
    var filesError by remember { mutableStateOf<String?>(null) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun sendWithSticky(keysym: Int, code: String? = null) {
        if (modCtrl || modAlt || modShift || modWin) {
            RemoteSessionHolder.sendKeyCombo(keysym, code, modCtrl, modAlt, modShift, modWin)
            modCtrl = false; modAlt = false; modShift = false; modWin = false
        } else {
            RemoteSessionHolder.sendKey(keysym, code)
        }
    }

    fun captureScreenshot() {
        RemoteSessionHolder.requestScreenshot { b64 ->
            if (b64 == null) {
                toast("Layar belum siap di-screenshot")
                return@requestScreenshot
            }
            scope.launch {
                val saved = RemoteLaptopClient.saveScreenshotToGallery(context, b64)
                toast(if (saved != null) "Screenshot disimpan ke Pictures/TerasRemote" else "Gagal simpan screenshot")
            }
        }
    }

    fun loadDirectory(relPath: String) {
        if (remote.httpBaseUrl.isBlank() || remote.token.isBlank()) {
            filesError = "Koneksi laptop belum aktif."
            return
        }
        scope.launch {
            filesLoading = true
            filesError = null
            runCatching { client.listFiles(remote.httpBaseUrl, remote.token, relPath) }
                .onSuccess { dirListing = it }
                .onFailure { filesError = it.message ?: "Gagal membuka folder" }
            filesLoading = false
        }
    }

    fun loadLaptopClipboard() {
        if (remote.httpBaseUrl.isBlank() || remote.token.isBlank()) return
        scope.launch {
            clipLoading = true
            runCatching { client.getClipboard(remote.httpBaseUrl, remote.token) }
                .onSuccess { laptopClipPreview = it }
                .onFailure { toast(it.message ?: "Gagal membaca clipboard laptop") }
            clipLoading = false
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (remote.httpBaseUrl.isBlank() || remote.token.isBlank()) {
            toast("Laptop belum terhubung")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            filesLoading = true
            runCatching {
                val (name, size) = queryDisplayNameAndSize(context, uri)
                val stream = context.contentResolver.openInputStream(uri)
                    ?: error("Tidak bisa membuka file yang dipilih")
                stream.use {
                    client.uploadFile(remote.httpBaseUrl, remote.token, name, it, size)
                }
            }.onSuccess { out ->
                toast("Terkirim ke ${out.savedPath}")
                loadDirectory(dirListing.path)
            }.onFailure { e ->
                toast(e.message ?: "Gagal kirim file")
            }
            filesLoading = false
        }
    }

    // Attach / detach retained WebView without dropping Foreground Service
    DisposableEffect(container) {
        RemoteSessionHolder.attachTo(container)
        onDispose { RemoteSessionHolder.detachFrom(container) }
    }

    // Manage landscape orientation & immersive system bars; always restore on dispose
    DisposableEffect(isLandscape, activity) {
        if (activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            if (isLandscape) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (activity != null && !activity.isChangingConfigurations) {
                RemoteSessionHolder.setLandscape(false)
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(activeSheet) {
        when (activeSheet) {
            ActiveRemoteSheet.CLIPBOARD -> loadLaptopClipboard()
            ActiveRemoteSheet.FILES -> loadDirectory(dirListing.path)
            else -> Unit
        }
    }

    if (isLandscape) {
        // LANDSCAPE IMMERSIVE FULLSCREEN
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF100E0D))) {
            AndroidView(factory = { container }, modifier = Modifier.fillMaxSize())
            StatusOverlay(remote, Modifier.align(Alignment.Center))

            if (showTextBar) {
                GboardTextSendBar(
                    draft = textDraft,
                    onDraftChange = { textDraft = it },
                    onSend = {
                        if (textDraft.isNotBlank()) {
                            RemoteSessionHolder.typeText(textDraft)
                            textDraft = ""
                        }
                    },
                    modifier = Modifier.align(Alignment.TopCenter).padding(10.dp),
                )
            }

            // Collapsible Floating Control Pill
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xE6181412),
                border = BorderStroke(1.dp, Color(0x28FFFFFF)),
                modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    IconButton(onClick = { pillExpanded = !pillExpanded }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Tune, contentDescription = "Kontrol", tint = PusatColors.orangeMain, modifier = Modifier.size(18.dp))
                    }
                    if (pillExpanded) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x28FFFFFF),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { sendWithSticky(0x0020, "Space") },
                        ) {
                            Text(
                                "Space",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                        IconButton(onClick = { RemoteSessionHolder.setLandscape(false) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.ScreenRotation, contentDescription = "Portrait", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { showTextBar = !showTextBar }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Keyboard, contentDescription = "Teks", tint = if (showTextBar) PusatColors.orangeMain else Color.White, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { activeSheet = ActiveRemoteSheet.CLIPBOARD }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = "Clipboard", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { activeSheet = ActiveRemoteSheet.FILES }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Folder, contentDescription = "File", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { activeSheet = ActiveRemoteSheet.MENU }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Tune, contentDescription = "Menu", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                LaptopRemoteService.stop(context)
                                onClosed()
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(Icons.Outlined.PowerSettingsNew, contentDescription = "Matikan", tint = PusatColors.statusAlert, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    } else {
        // PORTRAIT — Compact 1-row top bar + edge-to-edge 16:9 desktop + generous gesture mousepad
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PusatColors.bgCream)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Single compact 48dp top bar (saves ~74dp over separate action cards)
            Surface(
                color = PusatColors.bgSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 4.dp),
                ) {
                    IconButton(onClick = onClosed, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali",
                            tint = PusatColors.textInk,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (remote.status == "connected") PusatColors.statusOk else PusatColors.orangeMain),
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            remote.hostname,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = PusatColors.textInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val zoomLabel = if (remote.zoom > 1.02f) " · %.1f×".format(remote.zoom) else ""
                        val modeLabel = if (remote.viewOnly) " · View" else if (remote.directTouch) " · Sentuh" else ""
                        Text(
                            "${remote.quality.label}$zoomLabel$modeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = PusatColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    CompactBarAction(
                        icon = Icons.Outlined.Keyboard,
                        contentDescription = "Kirim Teks",
                        active = showTextBar,
                        onClick = { showTextBar = !showTextBar },
                    )
                    CompactBarAction(
                        icon = Icons.Outlined.ContentPaste,
                        contentDescription = "Clipboard",
                        active = activeSheet == ActiveRemoteSheet.CLIPBOARD,
                        onClick = { activeSheet = ActiveRemoteSheet.CLIPBOARD },
                    )
                    CompactBarAction(
                        icon = Icons.Outlined.Folder,
                        contentDescription = "Transfer File",
                        active = activeSheet == ActiveRemoteSheet.FILES,
                        onClick = { activeSheet = ActiveRemoteSheet.FILES },
                    )
                    CompactBarAction(
                        icon = Icons.Outlined.CameraAlt,
                        contentDescription = "Screenshot",
                        active = false,
                        onClick = ::captureScreenshot,
                    )
                    CompactBarAction(
                        icon = Icons.Outlined.ScreenRotation,
                        contentDescription = "Landscape",
                        active = false,
                        onClick = { RemoteSessionHolder.setLandscape(true) },
                    )
                    IconButton(
                        onClick = {
                            LaptopRemoteService.stop(context)
                            onClosed()
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Outlined.PowerSettingsNew,
                            contentDescription = "Matikan Remote",
                            tint = PusatColors.statusAlert,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = PusatColors.lineSoft, thickness = 0.75.dp)

            if (showTextBar) {
                GboardTextSendBar(
                    draft = textDraft,
                    onDraftChange = { textDraft = it },
                    onSend = {
                        if (textDraft.isNotBlank()) {
                            RemoteSessionHolder.typeText(textDraft)
                            textDraft = ""
                        }
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            // Full-width edge-to-edge 16:9 Desktop Viewport (zero overlays blocking screen)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color(0xFF100E0D)),
            ) {
                AndroidView(factory = { container }, modifier = Modifier.fillMaxSize())
                StatusOverlay(remote, Modifier.align(Alignment.Center))
            }

            // BOTTOM ZONE: Esc + Arrow Keys + Sticky Modifiers + Tactile Gesture Touchpad + Floating Orb
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Single-row Esc + Up/Down/Left/Right + Sticky Modifiers + Shortcuts
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    KeyChip("Esc") { sendWithSticky(0xFF1B, "Escape") }
                    KeyChip("↑", accent = true) { sendWithSticky(0xFF52, "ArrowUp") }
                    KeyChip("↓", accent = true) { sendWithSticky(0xFF54, "ArrowDown") }
                    KeyChip("←", accent = true) { sendWithSticky(0xFF51, "ArrowLeft") }
                    KeyChip("→", accent = true) { sendWithSticky(0xFF53, "ArrowRight") }
                    KeyChip("Space") { sendWithSticky(0x0020, "Space") }
                    KeyChip("Tab") { sendWithSticky(0xFF09, "Tab") }
                    KeyChip("Enter") { sendWithSticky(0xFF0D, "Enter") }
                    KeyChip("⌫") { sendWithSticky(0xFF08, "Backspace") }
                    KeyChip("Ctrl", stickyOn = modCtrl) { modCtrl = !modCtrl }
                    KeyChip("Alt", stickyOn = modAlt) { modAlt = !modAlt }
                    KeyChip("Shift", stickyOn = modShift) { modShift = !modShift }
                    KeyChip("Win", stickyOn = modWin) { modWin = !modWin }
                    KeyChip("Copy") { RemoteSessionHolder.sendKeyCombo(0x0063, "KeyC", ctrl = true) }
                    KeyChip("Paste") { RemoteSessionHolder.sendKeyCombo(0x0076, "KeyV", ctrl = true) }
                    KeyChip("Undo") { RemoteSessionHolder.sendKeyCombo(0x007A, "KeyZ", ctrl = true) }
                    KeyChip("Alt+Tab") { RemoteSessionHolder.sendKeyCombo(0xFF09, "Tab", alt = true) }
                    KeyChip("CAD") { RemoteSessionHolder.sendCtrlAltDel() }
                }

                // Full-width Gesture Touchpad + Tahan Drag chip + Floating Orange AnyDesk Orb
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    GestureTouchpad(
                        viewOnly = remote.viewOnly,
                        dragLock = remote.dragLock,
                        onResetZoom = {
                            if (remote.zoom > 1.02f) {
                                RemoteSessionHolder.setZoom(1.0f)
                                toast("Zoom reset 1.0×")
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Bottom-left Tahan Drag toggle chip
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (remote.dragLock) PusatColors.orangeMain else Color(0xCC2A2420),
                        border = BorderStroke(1.dp, if (remote.dragLock) PusatColors.orangeMain else Color(0x33FFFFFF)),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp)
                            .clickable(enabled = !remote.viewOnly) { RemoteSessionHolder.toggleDragLock() },
                    ) {
                        Text(
                            if (remote.dragLock) "Tahan Drag: ON" else "Tahan Drag",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (remote.dragLock) MaterialTheme.colorScheme.onSecondary else Color(0xFFFFF8F0),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }

                    // Bottom-right Floating Orange AnyDesk Orb
                    Surface(
                        shape = CircleShape,
                        color = PusatColors.orangeMain,
                        shadowElevation = 6.dp,
                        border = BorderStroke(1.5.dp, Color(0x40FFFFFF)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .size(48.dp)
                            .clickable { activeSheet = ActiveRemoteSheet.MENU },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.Tune,
                                contentDescription = "Menu AnyDesk",
                                tint = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    // --- SHEETS & DIALOGS ---
    if (activeSheet == ActiveRemoteSheet.MENU) {
        ModalBottomSheet(onDismissRequest = { activeSheet = ActiveRemoteSheet.NONE }, containerColor = PusatColors.bgSurface) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Kontrol AnyDesk · ${remote.hostname}", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)

                // Quality Presets
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Kualitas Gambar", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        RemoteQuality.entries.forEach { q ->
                            val selected = remote.quality == q
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) PusatColors.orangeMain else PusatColors.bgSunken,
                                modifier = Modifier.weight(1f).clickable { RemoteSessionHolder.setQuality(q) },
                            ) {
                                Text(
                                    q.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onSecondary else PusatColors.textInk,
                                    modifier = Modifier.padding(vertical = 10.dp).fillMaxWidth(),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }

                // Cursor Speed Slider
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Kecepatan Kursor", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                        Text("%.1f×".format(remote.cursorSpeed), style = MaterialTheme.typography.labelLarge, color = PusatColors.orangeDeep)
                    }
                    Slider(
                        value = remote.cursorSpeed,
                        onValueChange = { RemoteSessionHolder.setCursorSpeed(it) },
                        valueRange = 0.6f..3.0f,
                        colors = SliderDefaults.colors(thumbColor = PusatColors.orangeMain, activeTrackColor = PusatColors.orangeMain),
                    )
                }

                // Direct Touch & View-Only Toggles + Reset Zoom
                Surface(shape = RoundedCornerShape(14.dp), color = PusatColors.bgSunken, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Sentuh Langsung di Layar", style = MaterialTheme.typography.bodyMedium, color = PusatColors.textInk)
                            Text("Aktifkan kalau mau tap langsung di layar laptop", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                        }
                        Switch(checked = remote.directTouch, onCheckedChange = { RemoteSessionHolder.setDirectTouch(it) })
                    }
                }

                if (remote.zoom > 1.02f) {
                    OutlinedButton(
                        onClick = { RemoteSessionHolder.setZoom(1.0f) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Reset Zoom (%.1f× → 1.0×)".format(remote.zoom)) }
                }

                Surface(shape = RoundedCornerShape(14.dp), color = PusatColors.bgSunken, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Mode Lihat Saja (View-Only)", style = MaterialTheme.typography.bodyMedium, color = PusatColors.textInk)
                            Text("Kunci semua input mouse & keyboard", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                        }
                        Switch(checked = remote.viewOnly, onCheckedChange = { RemoteSessionHolder.setViewOnly(it) })
                    }
                }

                // Screenshot & Lock Windows
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            activeSheet = ActiveRemoteSheet.NONE
                            captureScreenshot()
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Screenshot")
                    }
                    OutlinedButton(
                        onClick = {
                            activeSheet = ActiveRemoteSheet.NONE
                            showLockConfirm = true
                        },
                        border = BorderStroke(1.dp, PusatColors.statusAlert),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = PusatColors.statusAlert, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Kunci Layar", color = PusatColors.statusAlert)
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (activeSheet == ActiveRemoteSheet.CLIPBOARD) {
        ModalBottomSheet(onDismissRequest = { activeSheet = ActiveRemoteSheet.NONE }, containerColor = PusatColors.bgSurface) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Clipboard 2 Arah (UTF-8)", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                Surface(shape = RoundedCornerShape(14.dp), color = PusatColors.bgSunken, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Clipboard Laptop saat ini:", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                        Text(
                            when {
                                clipLoading -> "Memuat..."
                                laptopClipPreview.isBlank() -> "(kosong)"
                                else -> laptopClipPreview.take(400)
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = PusatColors.textInk,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Button(
                    onClick = {
                        scope.launch {
                            runCatching { client.getClipboard(remote.httpBaseUrl, remote.token) }
                                .onSuccess { txt ->
                                    laptopClipPreview = txt
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Teras Laptop", txt))
                                    toast("Clipboard laptop disalin ke HP")
                                    activeSheet = ActiveRemoteSheet.NONE
                                }
                                .onFailure { toast(it.message ?: "Gagal ambil clipboard") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PusatColors.orangeMain,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Ambil Clipboard Laptop → HP") }

                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val txt = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (txt.isEmpty()) {
                            toast("Clipboard HP sedang kosong")
                            return@OutlinedButton
                        }
                        scope.launch {
                            runCatching { client.setClipboard(remote.httpBaseUrl, remote.token, txt) }
                                .onSuccess {
                                    laptopClipPreview = txt
                                    toast("Clipboard HP dikirim ke laptop")
                                    activeSheet = ActiveRemoteSheet.NONE
                                }
                                .onFailure { toast(it.message ?: "Gagal kirim clipboard") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Kirim Clipboard HP → Laptop") }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (activeSheet == ActiveRemoteSheet.FILES) {
        ModalBottomSheet(onDismissRequest = { activeSheet = ActiveRemoteSheet.NONE }, containerColor = PusatColors.bgSurface) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Transfer File HP ↔ Laptop", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                        Text(
                            if (dirListing.path.isBlank()) "Home folder laptop (read-only · ≤100 MB)" else "~/${dirListing.path}",
                            style = MaterialTheme.typography.labelSmall,
                            color = PusatColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (filesLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = PusatColors.orangeMain)
                    }
                }

                Button(
                    onClick = { uploadPicker.launch(arrayOf("*/*")) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PusatColors.orangeMain,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Kirim File dari HP → Downloads\\TerasTransfer")
                }

                filesError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = PusatColors.statusAlert)
                }

                HorizontalDivider(color = PusatColors.lineSoft)

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    dirListing.parent?.let { parentPath ->
                        item(key = "__parent__") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { loadDirectory(parentPath) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Outlined.Folder, contentDescription = null, tint = PusatColors.orangeDeep, modifier = Modifier.size(20.dp))
                                Text(".. (Folder atas)", style = MaterialTheme.typography.bodyMedium, color = PusatColors.orangeDeep)
                            }
                            HorizontalDivider(color = PusatColors.lineSoft)
                        }
                    }

                    items(dirListing.entries, key = { it.path }) { entry: RemoteFileEntry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (entry.isDir) {
                                        loadDirectory(entry.path)
                                    } else {
                                        scope.launch {
                                            filesLoading = true
                                            runCatching {
                                                RemoteLaptopClient.saveDownloadToPublicDownloads(context, entry.name) { out ->
                                                    client.downloadFile(remote.httpBaseUrl, remote.token, entry.path, out)
                                                }
                                            }.onSuccess { saved ->
                                                toast("Disimpan: $saved")
                                            }.onFailure { e ->
                                                toast(e.message ?: "Gagal unduh file")
                                            }
                                            filesLoading = false
                                        }
                                    }
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                if (entry.isDir) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                                contentDescription = null,
                                tint = if (entry.isDir) PusatColors.orangeDeep else PusatColors.textMuted,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PusatColors.textInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!entry.isDir) {
                                    Text(formatBytes(entry.size), style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                                }
                            }
                            Text(
                                if (entry.isDir) "Buka ›" else "Unduh",
                                style = MaterialTheme.typography.labelMedium,
                                color = PusatColors.orangeDeep,
                            )
                        }
                        HorizontalDivider(color = PusatColors.lineSoft)
                    }
                }
            }
        }
    }

    if (showLockConfirm) {
        AlertDialog(
            onDismissRequest = { showLockConfirm = false },
            title = { Text("Kunci layar ${remote.hostname}?") },
            text = { Text("Windows akan langsung masuk Lock Screen (Win+L). Koneksi Remote tetap bisa menyala.") },
            confirmButton = {
                Button(
                    onClick = {
                        showLockConfirm = false
                        scope.launch {
                            runCatching { client.lockWorkstation(remote.httpBaseUrl, remote.token) }
                                .onSuccess { toast("Layar ${remote.hostname} dikunci") }
                                .onFailure { toast(it.message ?: "Gagal kunci layar") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PusatColors.statusAlert),
                ) { Text("Kunci Sekarang") }
            },
            dismissButton = { TextButton(onClick = { showLockConfirm = false }) { Text("Batal") } },
        )
    }
}

/**
 * Native Compose Gesture Touchpad:
 * - 1-finger drag: moves laptop cursor smoothly
 * - Quick tap: Left Click
 * - Long press (>=380 ms without moving): Right Click with animated green progress ring + haptic feedback
 * - 2-finger vertical drag: Scroll wheel
 */
@Composable
private fun GestureTouchpad(
    viewOnly: Boolean,
    dragLock: Boolean,
    onResetZoom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var holdOrigin by remember { mutableStateOf<Offset?>(null) }
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var lastTwoFingerTapMs by remember { mutableStateOf(0L) }

    val padBg = PusatColors.bgHero
    val borderColor = if (dragLock) PusatColors.orangeMain else PusatColors.lineSoft.copy(alpha = 0.35f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(padBg)
            .border(if (dragLock) 2.dp else 1.dp, borderColor, RoundedCornerShape(20.dp))
            .pointerInput(viewOnly) {
                if (viewOnly) return@pointerInput
                val touchSlopPx = viewConfiguration.touchSlop.coerceAtLeast(18f)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val gestureStartMs = System.currentTimeMillis()
                    var movedTotal = 0f
                    var isTwoFinger = false
                    var twoFingerMode = 0 // 0 = undecided, 1 = scroll, 2 = pinch-zoom
                    var startTwoDist = 0f
                    var prevTwoDist = 0f
                    var startTwoMidY = 0f
                    var scrollAccum = 0f
                    var rightClickFired = false
                    var holdCancelled = false

                    val holdJob = scope.launch {
                        val startPos = down.position
                        holdOrigin = startPos
                        val steps = 16
                        val stepDelay = 380L / steps
                        for (i in 1..steps) {
                            delay(stepDelay)
                            if (holdCancelled) return@launch
                            holdProgress = i / steps.toFloat()
                        }
                        if (!holdCancelled && !isTwoFinger && movedTotal < touchSlopPx) {
                            rightClickFired = true
                            holdOrigin = null
                            holdProgress = 0f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            RemoteSessionHolder.click("right")
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.filter { it.pressed }
                            if (active.isEmpty()) break

                            if (active.size >= 2) {
                                val p0 = active[0].position
                                val p1 = active[1].position
                                val curDist = hypot(p0.x - p1.x, p0.y - p1.y).coerceAtLeast(1f)
                                val curMidY = (p0.y + p1.y) / 2f

                                if (!isTwoFinger) {
                                    isTwoFinger = true
                                    twoFingerMode = 0
                                    startTwoDist = curDist
                                    prevTwoDist = curDist
                                    startTwoMidY = curMidY
                                    holdCancelled = true
                                    holdJob.cancel()
                                    holdOrigin = null
                                    holdProgress = 0f
                                } else {
                                    if (twoFingerMode == 0) {
                                        val distDelta = kotlin.math.abs(curDist - startTwoDist)
                                        val midDelta = kotlin.math.abs(curMidY - startTwoMidY)
                                        if (distDelta >= 22f || midDelta >= 22f) {
                                            twoFingerMode = if (distDelta > midDelta * 0.85f) 2 else 1
                                        }
                                    }
                                    if (twoFingerMode == 2 && prevTwoDist > 1f) {
                                        val factor = curDist / prevTwoDist
                                        if (kotlin.math.abs(factor - 1f) > 0.008f) {
                                            RemoteSessionHolder.multiplyZoom(factor)
                                        }
                                    } else if (twoFingerMode == 1) {
                                        val avgDy = active.map { it.positionChange().y }.average().toFloat()
                                        scrollAccum += avgDy
                                        if (kotlin.math.abs(scrollAccum) >= 32f) {
                                            val scrollSteps = (scrollAccum / 32f).roundToInt()
                                            if (scrollSteps != 0) {
                                                RemoteSessionHolder.scroll(-scrollSteps)
                                                scrollAccum -= scrollSteps * 32f
                                            }
                                        }
                                    }
                                    prevTwoDist = curDist
                                }
                                active.forEach { it.consume() }
                            } else {
                                if (isTwoFinger) {
                                    // Avoid cursor jump when lifting one of two fingers
                                    active.first().consume()
                                    continue
                                }
                                val ch = active.first()
                                val delta = ch.positionChange()
                                val stepDist = hypot(delta.x, delta.y)
                                movedTotal += stepDist
                                if (movedTotal >= touchSlopPx && !holdCancelled) {
                                    holdCancelled = true
                                    holdJob.cancel()
                                    holdOrigin = null
                                    holdProgress = 0f
                                }
                                if (movedTotal >= touchSlopPx && !rightClickFired && stepDist > 0.2f) {
                                    RemoteSessionHolder.moveCursor(delta.x, delta.y)
                                }
                                ch.consume()
                            }
                        }
                    } finally {
                        holdCancelled = true
                        holdJob.cancel()
                        holdOrigin = null
                        holdProgress = 0f
                    }

                    val elapsed = System.currentTimeMillis() - gestureStartMs
                    if (isTwoFinger && twoFingerMode == 0 && elapsed < 280L) {
                        val now = System.currentTimeMillis()
                        if (now - lastTwoFingerTapMs < 360L) {
                            lastTwoFingerTapMs = 0L
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onResetZoom()
                        } else {
                            lastTwoFingerTapMs = now
                        }
                    } else if (!isTwoFinger && !rightClickFired && movedTotal < touchSlopPx) {
                        RemoteSessionHolder.click("left")
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Subtle tactile dot grid + quiet gesture caption
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dotColor = Color(0x18FFF8F0)
            val step = 28.dp.toPx()
            var x = step
            while (x < size.width - step * 0.5f) {
                var y = step
                while (y < size.height - step * 0.5f) {
                    drawCircle(color = dotColor, radius = 1.2.dp.toPx(), center = Offset(x, y))
                    y += step
                }
                x += step
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 24.dp)) {
            Text(
                if (viewOnly) "Mode Lihat Saja" else "Touchpad",
                style = MaterialTheme.typography.labelLarge,
                color = PusatColors.textOnHero.copy(alpha = 0.65f),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                if (viewOnly) "Matikan View-Only di menu pojok kanan bawah"
                else "Tap Kiri · Tahan Kanan · 2 Jari Cubit Zoom / Geser Scroll · 2× Tap 2 Jari Reset",
                style = MaterialTheme.typography.labelSmall,
                color = PusatColors.textOnHeroMuted.copy(alpha = 0.6f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }

        // Animated green radial progress ring while holding for Right Click
        val origin = holdOrigin
        if (origin != null && holdProgress > 0.08f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = 34.dp.toPx()
                drawArc(
                    color = Color(0xFF6FA37E),
                    startAngle = -90f,
                    sweepAngle = 360f * holdProgress,
                    useCenter = false,
                    topLeft = Offset(origin.x - radius, origin.y - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
private fun CompactBarAction(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) PusatColors.orangeTint else Color.Transparent,
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = if (active) PusatColors.orangeDeep else PusatColors.textInk,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun KeyChip(
    label: String,
    accent: Boolean = false,
    stickyOn: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        stickyOn -> PusatColors.orangeMain
        accent -> PusatColors.orangeTint
        else -> PusatColors.bgSurface
    }
    val fg = when {
        stickyOn -> MaterialTheme.colorScheme.onSecondary
        accent -> PusatColors.orangeDeep
        else -> PusatColors.textInk
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, if (stickyOn) PusatColors.orangeMain else PusatColors.lineSoft),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun GboardTextSendBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = PusatColors.bgSurface,
        border = BorderStroke(1.dp, PusatColors.lineSoft),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                placeholder = { Text("Ketik pakai Gboard / voice typing...", maxLines = 1) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onSend) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Kirim teks", tint = PusatColors.orangeMain)
            }
        }
    }
}

@Composable
private fun StatusOverlay(remote: RemoteSessionState, modifier: Modifier = Modifier) {
    if (remote.status != "connected" && (remote.detail.isNotBlank() || remote.status == "connecting" || remote.status == "reconnecting")) {
        Surface(
            color = Color(0xDC171412),
            shape = RoundedCornerShape(12.dp),
            modifier = modifier.padding(16.dp),
        ) {
            Text(
                if (remote.detail.isNotBlank()) "${remote.status}: ${remote.detail}" else "Menyambung ke ${remote.hostname}...",
                color = Color(0xFFFFF8F0),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
    var name = "upload_${System.currentTimeMillis()}.bin"
    var size = -1L
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
            if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
            if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
        }
    }
    return name to size
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
