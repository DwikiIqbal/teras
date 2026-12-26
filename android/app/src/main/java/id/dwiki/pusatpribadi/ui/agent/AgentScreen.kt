package id.dwiki.pusatpribadi.ui.agent

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.AgentSessionDto
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.components.SparkOrbitSilhouette
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import kotlinx.coroutines.launch

private enum class SessionFilter(val label: String) {
    All("Semua"),
    Pinned("Disematkan"),
    Approval("Butuh Izin"),
}

private val STARTER_PROMPTS = listOf(
    "Cek status git & perubahan terbaru di /workspace",
    "Ringkas deadline tugas kampus minggu ini",
    "Bantu susun ide konten & rencana kerja hari ini",
)

private val STANDALONE_STARTER_PROMPTS = listOf(
    "Rangkum pengeluaran bulan ini & kasih saran hemat",
    "Bantu prioritaskan daftar tugas aktifku hari ini",
    "Susun rencana kerja & target mingguan yang realistis",
)

const val GEMINI_STUDIO_URL = "https://aistudio.google.com/apikey"
const val TERAS_GEMINI_GUIDE_URL = "https://dwikiiqbal.github.io/teras/#gemini-key"

/**
 * Antigravity-App-familiar layout (left session/cron drawer, streaming Markdown chat canvas,
 * inline approval cards, model/mode composer, and auxiliary bottom sheet) styled in Teras v3.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentScreen(
    vm: AgentViewModel,
    openLaptopSheetTick: Int = 0,
    remoteConnected: Boolean = false,
    onOpenRemoteLaptop: (wsUrl: String, token: String, hostname: String) -> Unit = { _, _, _ -> },
    onDisconnectRemoteLaptop: () -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
    isStandalone: Boolean = false,
    hasGeminiKey: Boolean = true,
    onSaveGeminiKey: ((String) -> Unit)? = null,
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet

    var showAux by remember { mutableStateOf(false) }
    var showNewCron by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showLaptopSheet by remember { mutableStateOf(false) }
    var sessionFilter by rememberSaveable { mutableStateOf(SessionFilter.All) }
    var menuForSession by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<AgentSessionDto?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var geminiKeyDraft by remember { mutableStateOf("") }
    var geminiKeyError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { vm.refreshAll() }
    LaunchedEffect(openLaptopSheetTick) {
        if (openLaptopSheetTick > 0) {
            vm.refreshLaptop()
            showLaptopSheet = true
        }
    }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = PusatColors.bgSurface, modifier = Modifier.width(308.dp)) {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Antigravity", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                        TextButton(onClick = { vm.newSession(); scope.launch { drawerState.close() } }) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New Chat")
                        }
                    }

                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = vm::updateSearch,
                        placeholder = { Text("Cari sesi...") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        SessionFilter.entries.forEach { f ->
                            val selected = sessionFilter == f
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) PusatColors.orangeTint else PusatColors.bgSunken)
                                    .clickable { sessionFilter = f }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    f.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) PusatColors.orangeDeep else PusatColors.textMuted,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }

                    val filtered = state.sessions
                        .filter {
                            (state.searchQuery.isBlank() || it.title.contains(state.searchQuery, ignoreCase = true)) &&
                                when (sessionFilter) {
                                    SessionFilter.All -> true
                                    SessionFilter.Pinned -> it.pinned
                                    SessionFilter.Approval -> it.status == "waiting_approval"
                                }
                        }
                        .sortedByDescending { it.pinned }

                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(filtered, key = { it.id }) { s ->
                            val selected = s.id == state.activeSessionId
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) PusatColors.orangeTint else PusatColors.bgSurface,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    vm.selectSession(s.id)
                                    scope.launch { drawerState.close() }
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val dotColor = when (s.status) {
                                        "waiting_approval" -> PusatColors.orangeMain
                                        "running" -> PusatColors.statusOk
                                        "error" -> PusatColors.statusAlert
                                        else -> PusatColors.graySand
                                    }
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                                    if (s.pinned) {
                                        Icon(
                                            Icons.Outlined.PushPin,
                                            contentDescription = "Disematkan",
                                            tint = PusatColors.orangeDeep,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    Text(
                                        s.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (selected) PusatColors.orangeDeep else PusatColors.textInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box {
                                        IconButton(
                                            onClick = { menuForSession = s.id },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.MoreVert,
                                                contentDescription = "Opsi sesi",
                                                tint = PusatColors.textMuted,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuForSession == s.id,
                                            onDismissRequest = { menuForSession = null },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(if (s.pinned) "Lepas sematan" else "Sematkan") },
                                                onClick = {
                                                    menuForSession = null
                                                    vm.togglePinSession(s)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Ganti nama") },
                                                onClick = {
                                                    menuForSession = null
                                                    renameTarget = s
                                                    renameDraft = s.title
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Hapus", color = PusatColors.statusAlert) },
                                                onClick = {
                                                    menuForSession = null
                                                    vm.deleteSession(s.id)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (!isStandalone) {
                            item {
                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(color = PusatColors.lineSoft)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Outlined.Schedule, contentDescription = null, tint = PusatColors.textMuted, modifier = Modifier.size(16.dp))
                                        Text("Jadwal (Cron)", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                                    }
                                    IconButton(onClick = { showNewCron = true }) {
                                        Icon(Icons.Outlined.Add, contentDescription = "Tambah Cron", tint = PusatColors.orangeDeep)
                                    }
                                }
                            }

                            items(state.crons, key = { it.id }) { cron ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(cron.name, style = MaterialTheme.typography.bodySmall, color = PusatColors.textInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(cron.cronExpr, style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                                    }
                                    IconButton(onClick = { vm.runCronNow(cron.id) }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = "Run now", tint = PusatColors.orangeDeep, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { vm.deleteCron(cron.id) }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Hapus cron", tint = PusatColors.textMuted, modifier = Modifier.size(16.dp))
                                    }
                                    Switch(checked = cron.enabled, onCheckedChange = { vm.toggleCron(cron) })
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = PusatColors.lineSoft)
                    Surface(shape = RoundedCornerShape(14.dp), color = PusatColors.bgSunken, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            val healthLabel = when {
                                isStandalone -> if (hasGeminiKey) "Mode Lokal · Gemini BYOK" else "Mode Lokal · Key belum dipasang"
                                state.status.authState == "auth_required" -> "Perlu Re-login di Server"
                                state.status.daemonConfigured -> "Server Online · 24/7"
                                else -> "Runner belum diset"
                            }
                            Text(healthLabel, style = MaterialTheme.typography.labelMedium, color = PusatColors.textInk)
                            state.status.quotaMessage?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = PusatColors.statusAlert, maxLines = 2)
                            }
                        }
                    }
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PusatColors.bgCream)
                .then(if (onOpenSettings != null) Modifier.statusBarsPadding() else Modifier),
        ) {
            // Unified Agent header (replaces duplicate TopAppBar when onOpenSettings is passed)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                    Icon(Icons.Outlined.Menu, contentDescription = "Sesi & Cron", tint = PusatColors.textInk)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        state.activeSession?.title ?: "Antigravity Agent",
                        style = MaterialTheme.typography.titleMedium,
                        color = PusatColors.textInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        state.isRunning -> PusatColors.statusOk
                                        state.status.daemonConfigured -> PusatColors.orangeMain
                                        else -> PusatColors.graySand
                                    },
                                ),
                        )
                        Text(
                            if (isStandalone) {
                                "${state.modelDisplayName(state.activeSession?.model ?: id.dwiki.pusatpribadi.data.local.LocalPusatApi.DEFAULT_BYOK_MODEL)} · BYOK"
                            } else {
                                "${state.modelDisplayName(state.activeSession?.model)} · ${state.activeSession?.mode ?: "hybrid"}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = PusatColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!isStandalone) {
                    IconButton(onClick = { vm.refreshLaptop(); showLaptopSheet = true }) {
                        Box {
                            Icon(Icons.Outlined.Computer, contentDescription = "Pantau & Remote Laptop", tint = PusatColors.textInk)
                            if (state.laptop.online || remoteConnected) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .align(Alignment.TopEnd)
                                        .clip(CircleShape)
                                        .background(if (remoteConnected) PusatColors.orangeMain else PusatColors.statusOk),
                                )
                            }
                        }
                    }
                    IconButton(onClick = { showAux = true }) {
                        Icon(Icons.AutoMirrored.Outlined.ViewSidebar, contentDescription = "Files & Cron Runs", tint = PusatColors.textInk)
                    }
                }
                if (onOpenSettings != null) {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Pengaturan", tint = PusatColors.textMuted)
                    }
                }
            }

            state.error?.let { err ->
                Surface(
                    color = PusatColors.statusAlert.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            err,
                            color = PusatColors.statusAlert,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { vm.refreshAll() }) {
                            Text("Coba lagi", style = MaterialTheme.typography.labelSmall, color = PusatColors.statusAlert)
                        }
                        IconButton(onClick = vm::dismissError, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup error", tint = PusatColors.statusAlert, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            state.bannerMessage?.let { msg ->
                Surface(
                    color = PusatColors.orangeTint,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(msg, color = PusatColors.orangeDeep, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = vm::dismissBanner, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup info", tint = PusatColors.orangeDeep, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Streaming chat canvas
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                if (state.messages.isEmpty()) {
                    if (isStandalone && !hasGeminiKey && onSaveGeminiKey != null) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = PusatColors.bgSurface,
                                border = BorderStroke(1.dp, PusatColors.lineSoft),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        "Aktifkan Agent AI (Gratis · Tanpa Server)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PusatColors.textInk,
                                    )
                                    Text(
                                        "Di Mode Tanpa Server, Agent langsung menghubungi Google Gemini menggunakan API Key gratis milikmu sendiri. Key dienkripsi di Android Keystore HP-mu.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PusatColors.textMuted,
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = PusatColors.bgSunken,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text("1. Buka Google AI Studio & login akun Google.", style = MaterialTheme.typography.bodySmall, color = PusatColors.textInk)
                                            Text("2. Ketuk 'Create API key', lalu salin key (AIza...).", style = MaterialTheme.typography.bodySmall, color = PusatColors.textInk)
                                            Text("3. Tempel key di kolom bawah lalu ketuk Simpan.", style = MaterialTheme.typography.bodySmall, color = PusatColors.textInk)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        SecondaryButton(
                                            text = "Buka AI Studio",
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GEMINI_STUDIO_URL)))
                                                }
                                            },
                                        )
                                        SecondaryButton(
                                            text = "Panduan Visual",
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TERAS_GEMINI_GUIDE_URL)))
                                                }
                                            },
                                        )
                                    }
                                    OutlinedTextField(
                                        value = geminiKeyDraft,
                                        onValueChange = { geminiKeyDraft = it; geminiKeyError = null },
                                        label = { Text("Gemini API Key") },
                                        placeholder = { Text("AIzaSy...") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    geminiKeyError?.let { msg ->
                                        Text(msg, style = MaterialTheme.typography.bodySmall, color = PusatColors.statusAlert)
                                    }
                                    PrimaryButton(
                                        text = "Simpan & Aktifkan Agent",
                                        enabled = geminiKeyDraft.trim().length >= 16,
                                        onClick = {
                                            val clean = geminiKeyDraft.trim()
                                            if (clean.length < 16) {
                                                geminiKeyError = "API key tidak valid — pastikan menyalin seluruh key."
                                            } else {
                                                onSaveGeminiKey(clean)
                                                geminiKeyDraft = ""
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = PusatColors.bgSurface,
                                border = if (isSiluet) BorderStroke(1.dp, PusatColors.lineSoft) else null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (isSiluet) {
                                        SparkOrbitSilhouette(
                                            color = PusatColors.orangeMain.copy(alpha = 0.16f),
                                            modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).size(76.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            if (isStandalone) "Agent Lokal siap." else "Antigravity 24/7 siap.",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = PusatColors.textInk,
                                        )
                                        Text(
                                            if (isStandalone) {
                                                "Tanya analisis pengeluaran, prioritaskan tugas aktif, atau olah catatan langsung lewat Gemini API Key milikmu."
                                            } else {
                                                "Tanya riset web, kerjakan repo di /workspace, bikin konten, atau jadwalkan cron otomatis."
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = PusatColors.textMuted,
                                        )
                                        if (isSiluet) {
                                            val starters = if (isStandalone) STANDALONE_STARTER_PROMPTS else STARTER_PROMPTS
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                starters.forEach { starter ->
                                                    Surface(
                                                        shape = RoundedCornerShape(14.dp),
                                                        color = PusatColors.bgSunken,
                                                        modifier = Modifier.clickable { vm.sendMessage(starter) },
                                                    ) {
                                                        Text(
                                                            starter,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = PusatColors.textInk,
                                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                items(state.messages, key = { it.id }) { msg ->
                    if (msg.role == "user") {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = PusatColors.bgHero,
                                modifier = Modifier.fillMaxWidth(0.84f),
                            ) {
                                Text(msg.content, color = PusatColors.textOnHero, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            ThinkingBlock(msg.thoughts, msg.streaming)
                            msg.toolCalls.forEach { ToolCallCard(it) }
                            if (msg.content.isNotBlank() || msg.streaming) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = PusatColors.bgSurface,
                                    border = if (isSiluet) BorderStroke(1.dp, PusatColors.lineSoft) else null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    AgentMarkdown(
                                        text = msg.content.ifBlank { "…" },
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                items(state.activeSessionApprovals, key = { it.id }) { appr ->
                    InlineApprovalCard(approval = appr, onResolve = { act -> vm.resolveApproval(appr.id, act) })
                }
            }

            // Bottom composer (Model chip, Hybrid/Auto toggle, rounded input + filled Send/Stop)
            Surface(
                color = PusatColors.bgSurface,
                border = if (isSiluet) BorderStroke(1.dp, PusatColors.lineSoft) else null,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val defaultModel = if (isStandalone) {
                            id.dwiki.pusatpribadi.data.local.LocalPusatApi.DEFAULT_BYOK_MODEL
                        } else {
                            "gemini-4-neon-high"
                        }
                        val currentModel = state.activeSession?.model ?: defaultModel
                        FilterChip(
                            selected = false,
                            onClick = { showModelPicker = true },
                            label = {
                                Text(
                                    state.modelDisplayName(currentModel),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                        if (!isStandalone) {
                            val mode = state.activeSession?.mode ?: "hybrid"
                            FilterChip(
                                selected = mode == "auto",
                                onClick = vm::toggleSessionMode,
                                label = { Text(if (mode == "auto") "Auto" else "Hybrid") },
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.draftText,
                            onValueChange = vm::updateDraft,
                            placeholder = { Text("Perintah ke Antigravity...") },
                            shape = RoundedCornerShape(22.dp),
                            maxLines = 4,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.isRunning) {
                            IconButton(
                                onClick = vm::cancelActiveTurn,
                                modifier = Modifier.size(48.dp).clip(CircleShape).background(PusatColors.statusAlert.copy(alpha = 0.14f)),
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = PusatColors.statusAlert)
                            }
                        } else {
                            IconButton(
                                onClick = { vm.sendMessage() },
                                enabled = state.draftText.isNotBlank(),
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (state.draftText.isNotBlank()) PusatColors.orangeMain else PusatColors.bgSunken),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Send,
                                    contentDescription = "Kirim",
                                    tint = if (state.draftText.isNotBlank()) MaterialTheme.colorScheme.onSecondary else PusatColors.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Ganti nama sesi") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("Judul sesi") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.renameSession(target.id, renameDraft)
                        renameTarget = null
                    },
                    enabled = renameDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PusatColors.orangeMain,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                ) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Batal") } },
        )
    }

    if (showAux) {
        AuxPaneSheet(
            summary = state.summaryItems,
            cronSessions = state.cronSessions,
            onSelectCronSession = vm::selectSession,
            onPreviewFile = vm::previewFile,
            onDismiss = { showAux = false },
        )
    }
    state.filePreview?.let { preview ->
        FilePreviewDialog(preview = preview, onDismiss = vm::dismissFilePreview)
    }
    if (showNewCron) {
        NewCronDialog(onDismiss = { showNewCron = false }, onCreate = vm::createCron)
    }
    if (showModelPicker) {
        val defaultModel = if (isStandalone) {
            id.dwiki.pusatpribadi.data.local.LocalPusatApi.DEFAULT_BYOK_MODEL
        } else {
            "gemini-4-neon-high"
        }
        ModelPickerSheet(
            models = state.models,
            selectedModelId = state.activeSession?.model ?: defaultModel,
            onSelect = vm::setSessionModel,
            onDismiss = { showModelPicker = false },
        )
    }
    if (showLaptopSheet) {
        LaptopMonitorSheet(
            laptop = state.laptop,
            laptopError = state.laptopError,
            remoteConnected = remoteConnected,
            onRefresh = vm::refreshLaptop,
            onOpenRemote = onOpenRemoteLaptop,
            onDisconnectRemote = onDisconnectRemoteLaptop,
            onIntervene = vm::interveneLaptop,
            onDismiss = { showLaptopSheet = false },
        )
    }
}
