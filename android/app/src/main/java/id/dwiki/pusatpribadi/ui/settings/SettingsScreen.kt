package id.dwiki.pusatpribadi.ui.settings

import androidx.compose.foundation.clickable
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import id.dwiki.pusatpribadi.MainActivity
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.capture.AllowedApps
import id.dwiki.pusatpribadi.capture.PermissionChecks
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.debug.SampleExporter
import id.dwiki.pusatpribadi.remote.LaptopRemoteService
import id.dwiki.pusatpribadi.sync.SyncScheduler
import id.dwiki.pusatpribadi.ui.agent.GEMINI_STUDIO_URL
import id.dwiki.pusatpribadi.ui.agent.TERAS_GEMINI_GUIDE_URL
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.common.SystemIntents
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val jakarta: ZoneId = ZoneId.of("Asia/Jakarta")
private val seenFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.forLanguageTag("id-ID"))

fun formatLastSeen(epochMs: Long?): String =
    if (epochMs == null) "belum pernah" else seenFormat.format(Instant.ofEpochMilli(epochMs).atZone(jakarta))

fun connectionLabel(c: Connection): String = when (c) {
    Connection.Unknown -> "Belum dicek"
    Connection.Checking -> "Mengecek…"
    is Connection.Ok -> "Tersambung (${c.version})"
    is Connection.Error -> c.msg
}

@Composable
internal fun StatusBadge(ok: Boolean, okLabel: String, missingLabel: String) {
    val bg = if (ok) PusatColors.statusOkTint else PusatColors.orangeTint
    val fg = if (ok) PusatColors.statusOk else PusatColors.statusAlert
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = if (ok) okLabel else missingLabel,
            color = fg,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun RestrictedSettingsSection(context: Context) {
    BodyText(
        "Android 15+/17: jika akses notifikasi terkunci atau notifikasi transaksi/OTP terblokir, " +
            "buka Info Aplikasi → ketuk ⋮ di kanan atas → pilih Izinkan setelan terbatas (Allow restricted settings).",
    )
    SecondaryButton(
        text = "Buka Info Aplikasi (izin terbatas)",
        onClick = { SystemIntents.openAppInfo(context) },
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
internal fun PostNotificationSection(granted: Boolean, onRefresh: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (!isGranted) {
            val activity = context.findActivity()
            if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)) {
                SystemIntents.openNotificationSettings(context)
            }
        }
        onRefresh()
    }
    StatusBadge(
        ok = granted,
        okLabel = "Diizinkan",
        missingLabel = "Belum diizinkan",
    )
    BodyText(
        "Izinkan notifikasi pengingat tugas dan catatan cepat: Teras memunculkan pengingat deadline serta notifikasi Direct Reply untuk mencatat konteks transaksi.",
    )
    if (!granted) {
        SecondaryButton(
            text = "Izinkan notifikasi Teras",
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onRefresh()
                }
            },
        )
    }
}

@Composable
internal fun BatteryUnrestrictedSection(
    context: Context,
    unrestricted: Boolean,
    bodyText: String = "Buka Pengaturan → Baterai → Batas penggunaan latar belakang → Aplikasi yang tidak pernah tidur, lalu tambahkan Teras.",
    muted: Boolean = true,
) {
    StatusBadge(
        ok = unrestricted,
        okLabel = "Tidak dibatasi (Unrestricted)",
        missingLabel = "Belum diatur tanpa batas",
    )
    BodyText(bodyText, muted = muted)
    SecondaryButton(
        text = "Buka pengaturan baterai",
        onClick = { SystemIntents.openBatterySettings(context) },
    )
}

@Composable
internal fun ScreenshotDetectSettingCard(settings: SettingsStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enabled by settings.screenshotAutoDetect.collectAsState(initial = false)
    var granted by remember { mutableStateOf(PermissionChecks.hasReadMediaImages(context)) }
    val permission = remember { PermissionChecks.mediaImagesPermission() }

    LifecycleResumeEffect(Unit) {
        granted = PermissionChecks.hasReadMediaImages(context)
        onPauseOrDispose { }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        granted = isGranted || PermissionChecks.hasReadMediaImages(context)
        if (granted) {
            scope.launch { settings.setScreenshotAutoDetect(true) }
        } else {
            val activity = context.findActivity()
            if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) {
                SystemIntents.openAppInfo(context)
            }
        }
    }

    PusatCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Deteksi otomatis screenshot struk")
            Spacer(Modifier.weight(1f))
            Switch(
                checked = enabled && granted,
                onCheckedChange = { turnOn ->
                    if (turnOn) {
                        if (PermissionChecks.hasReadMediaImages(context)) {
                            granted = true
                            scope.launch { settings.setScreenshotAutoDetect(true) }
                        } else {
                            launcher.launch(permission)
                        }
                    } else {
                        scope.launch { settings.setScreenshotAutoDetect(false) }
                    }
                },
            )
        }
        StatusBadge(
            ok = granted,
            okLabel = "Izin foto aktif",
            missingLabel = "Butuh izin baca foto",
        )
        BodyText(
            "Saat kamu screenshot struk pembayaran (mis. QRIS ShopeePay), Teras membaca struk dan menampilkan kartu konfirmasi 1-tap. Kamu juga bisa pakai Bagikan → Catat Struk ke Teras kapan saja.",
        )
        if (!granted) {
            SecondaryButton(
                text = "Izinkan baca foto & aktifkan",
                onClick = { launcher.launch(permission) },
            )
        }
    }
}

@Composable
internal fun ReduceMotionSettingCard(settings: SettingsStore) {
    val scope = rememberCoroutineScope()
    val enabled by settings.reduceMotion.collectAsStateWithLifecycle(initialValue = false)
    PusatCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Kurangi animasi")
            Spacer(Modifier.weight(1f))
            Switch(
                checked = enabled,
                onCheckedChange = { on -> scope.launch { settings.setReduceMotion(on) } },
            )
        }
        BodyText("Matikan efek pegas, angka bergulir, dan transisi antar layar agar lebih tenang dan hemat daya.")
    }
}

@Composable
fun SettingsScreen(vm: SettingsViewModel, onOpenServer: () -> Unit = {}) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable(ui.serverUrl) { mutableStateOf(ui.serverUrl) }
    var token by remember { mutableStateOf("") }
    var geminiKeyDraft by remember { mutableStateOf("") }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var showKustomisasi by rememberSaveable { mutableStateOf(false) }

    if (showKustomisasi) {
        BackHandler { showKustomisasi = false }
        KustomisasiScreen((context.applicationContext as PusatApp).container.settings, onBack = { showKustomisasi = false })
        return
    }

    if (showSources) {
        val app = context.applicationContext as PusatApp
        val sourcesVm: TugasSourcesViewModel = viewModel(
            factory = viewModelFactory { initializer { TugasSourcesViewModel(app.container.tugas) } },
        )
        BackHandler { showSources = false }
        TugasSourcesScreen(sourcesVm, onBack = { showSources = false })
        return
    }

    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (isSiluet) {
            item {
                Text("TAMPILAN & PERSONALISASI", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
            }
            item {
                PusatCard(Modifier.clickable { showKustomisasi = true }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).background(PusatColors.orangeTint, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Palette, contentDescription = null, tint = PusatColors.orangeDeep)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            CardTitle("Kustomisasi & Color Box")
                            BodyText("13 combo warna Light/Dark, Color Box 2D, gaya Siluet/Klasik")
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = PusatColors.textMuted)
                    }
                }
            }
            item {
                val settingsStore = (context.applicationContext as PusatApp).container.settings
                val storedName by settingsStore.displayName.collectAsStateWithLifecycle(initialValue = "")
                var nameDraft by rememberSaveable(storedName) { mutableStateOf(storedName) }
                PusatCard {
                    CardTitle("Nama sapaan")
                    BodyText("Dipakai di beranda Ringkasan. Kosongkan untuk sapaan umum tanpa nama.")
                    PusatTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = "Nama",
                        placeholder = "Contoh: Nama kamu",
                    )
                    SecondaryButton(
                        text = "Simpan nama",
                        enabled = nameDraft.trim() != storedName,
                        onClick = { scope.launch { settingsStore.setDisplayName(nameDraft) } },
                    )
                }
            }
            item {
                Text("KONEKSI & SERVER", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
            }
        }
        item {
            PusatCard {
                CardTitle("Mode aplikasi")
                StatusBadge(
                    ok = true,
                    okLabel = if (ui.standaloneMode) "Mode Lokal · Tanpa Server" else "Server Pribadi (Self-Hosted)",
                    missingLabel = "",
                )
                BodyText(
                    if (ui.standaloneMode) {
                        "Duit, Tugas, Catatan, Scan PDF, dan Agent BYOK berjalan langsung di HP. Kamu bisa sambungkan server pribadi kapan saja."
                    } else {
                        "Tersambung ke server pribadi untuk sinkronisasi penuh, LMS kampus, Cron 24/7, dan Remote Desktop."
                    },
                )
                SecondaryButton(
                    text = if (ui.standaloneMode) "Pindah ke Mode Server Pribadi" else "Pindah ke Mode Tanpa Server",
                    onClick = {
                        scope.launch {
                            if (ui.standaloneMode) vm.disableStandaloneMode() else vm.enableStandaloneMode()
                        }
                    },
                )
            }
        }
        if (ui.standaloneMode) {
            item {
                PusatCard {
                    CardTitle("Gemini API Key (Agent Tanpa Server)")
                    StatusBadge(
                        ok = ui.hasGeminiKey,
                        okLabel = "API Key tersimpan (Keystore)",
                        missingLabel = "Belum dipasang",
                    )
                    BodyText(
                        "Dipakai oleh Agent saat Mode Tanpa Server. Key dienkripsi di Android Keystore HP-mu dan hanya dikirim langsung ke Google Gemini API.",
                    )
                    PusatTextField(
                        value = geminiKeyDraft,
                        onValueChange = { geminiKeyDraft = it; vm.clearError() },
                        label = "Gemini API Key",
                        placeholder = if (ui.hasGeminiKey) "tersimpan — isi untuk mengganti" else "AIzaSy...",
                        secret = true,
                    )
                    ui.error?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
                    PrimaryButton(
                        text = "Simpan API Key",
                        enabled = geminiKeyDraft.isNotBlank(),
                        onClick = {
                            scope.launch {
                                if (vm.saveGeminiKey(geminiKeyDraft)) {
                                    geminiKeyDraft = ""
                                }
                            }
                        },
                    )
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
                    if (ui.hasGeminiKey) {
                        SecondaryButton(
                            text = "Hapus API Key",
                            onClick = { scope.launch { vm.clearGeminiKey() } },
                        )
                    }
                }
            }
        }
        if (ui.standaloneMode) {
            item {
                val app = context.applicationContext as PusatApp
                val savedRemoteUrl by app.container.settings.remoteLaptopUrl.collectAsStateWithLifecycle(initialValue = null)
                var remoteUrlDraft by rememberSaveable(savedRemoteUrl) { mutableStateOf(savedRemoteUrl.orEmpty()) }
                var remoteTokenDraft by remember { mutableStateOf("") }
                var hasSavedRemoteToken by remember { mutableStateOf(false) }
                var remoteError by remember { mutableStateOf<String?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    hasSavedRemoteToken = !app.container.secrets.getRemoteToken().isNullOrBlank()
                }
                PusatCard {
                    CardTitle("Remote Desktop Laptop (Langsung)")
                    BodyText(
                        "Kendalikan laptop Windows langsung via Tailscale atau Wi-Fi lokal tanpa perlu server Docker. Jalankan laptop-agent di Windows, lalu masukkan URL WebSocket dan VNC Token di sini.",
                    )
                    PusatTextField(
                        value = remoteUrlDraft,
                        onValueChange = { remoteUrlDraft = it; remoteError = null },
                        label = "URL WebSocket Laptop",
                        placeholder = "wss://laptop-kamu.tailnet.ts.net:8790/vnc",
                        keyboardType = KeyboardType.Uri,
                    )
                    PusatTextField(
                        value = remoteTokenDraft,
                        onValueChange = { remoteTokenDraft = it; remoteError = null },
                        label = "VNC Token",
                        placeholder = if (hasSavedRemoteToken) "tersimpan — isi untuk mengganti" else "Token dari .env laptop-agent",
                        secret = true,
                    )
                    remoteError?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
                    PrimaryButton(
                        text = "Buka Remote Desktop",
                        onClick = {
                            scope.launch {
                                val cleanUrl = remoteUrlDraft.trim()
                                if (!cleanUrl.startsWith("wss://") && !cleanUrl.startsWith("ws://")) {
                                    remoteError = "URL harus diawali wss:// atau ws://"
                                    return@launch
                                }
                                val tokenToUse = remoteTokenDraft.trim().ifBlank {
                                    app.container.secrets.getRemoteToken().orEmpty()
                                }
                                if (tokenToUse.isBlank()) {
                                    remoteError = "VNC Token belum diisi"
                                    return@launch
                                }
                                app.container.settings.setRemoteLaptopUrl(cleanUrl)
                                if (remoteTokenDraft.isNotBlank()) {
                                    app.container.secrets.putRemoteToken(tokenToUse)
                                    hasSavedRemoteToken = true
                                    remoteTokenDraft = ""
                                }
                                val host = runCatching { Uri.parse(cleanUrl).host }.getOrNull()?.ifBlank { null } ?: "Laptop"
                                LaptopRemoteService.start(context, cleanUrl, tokenToUse, host)
                                context.startActivity(
                                    Intent(context, MainActivity::class.java).apply {
                                        action = LaptopRemoteService.ACTION_OPEN_REMOTE
                                        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    },
                                )
                            }
                        },
                    )
                    SecondaryButton(
                        text = "Panduan Setup Remote Desktop",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://dwikiiqbal.github.io/teras/#remote-desktop")),
                                )
                            }
                        },
                    )
                }
            }
        }
        item {
            PusatCard {
                CardTitle("Server")
                PusatTextField(url, { url = it; vm.clearError() }, "Alamat server", "https://nama-server.tailnet.ts.net", keyboardType = KeyboardType.Uri)
                PusatTextField(token, { token = it; vm.clearError() }, "Token", if (ui.hasToken) "tersimpan — isi untuk mengganti" else "", secret = true)
                ui.error?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
                PrimaryButton("Simpan", onClick = {
                    scope.launch {
                        if (vm.save(url, token)) {
                            token = ""
                            SyncScheduler.enqueueSoon(context)
                        }
                    }
                })
                SecondaryButton("Tes koneksi", onClick = { scope.launch { vm.testConnection() } }, enabled = ui.connection != Connection.Checking)
                val status = ui.connection
                Text(
                    connectionLabel(status),
                    style = MaterialTheme.typography.bodyLarge,
                    color = when (status) {
                        is Connection.Ok -> PusatColors.statusOk
                        is Connection.Error -> PusatColors.statusAlert
                        else -> PusatColors.textMuted
                    },
                )
                HorizontalDivider(color = PusatColors.lineSoft)
                SecondaryButton("Status server", onClick = onOpenServer)
            }
        }
        if (isSiluet) {
            item {
                Text("MODUL & PRODUKTIVITAS", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
            }
        }
        item {
            PusatCard {
                CardTitle("Tugas")
                BodyText("Kunci IFLab dan V-Class untuk menarik tugas otomatis.")
                SecondaryButton("Sumber tugas", onClick = { showSources = true })
            }
        }
        item {
            val app = context.applicationContext as PusatApp
            AiSettingCard(viewModel(factory = viewModelFactory { initializer { AiSettingViewModel(app.container.duit) } }))
        }
        item {
            val app = context.applicationContext as PusatApp
            BudgetSettingCard(app.container.duit)
        }
        if (!isSiluet) {
            item {
                PusatCard(Modifier.clickable { showKustomisasi = true }) {
                    CardTitle("Kustomisasi")
                    BodyText("Tema gelap/terang, susunan layar, dan gaya kartu")
                }
            }
        }
        item {
            ReduceMotionSettingCard((context.applicationContext as PusatApp).container.settings)
        }
        item {
            QuickCardSettingCard((context.applicationContext as PusatApp).container.settings)
        }
        item {
            ScreenshotDetectSettingCard((context.applicationContext as PusatApp).container.settings)
        }
        item {
            AppLockSettingCard((context.applicationContext as PusatApp).container.settings)
        }
        if (isSiluet) {
            item {
                Text("IZIN & SISTEM", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
            }
        }
        item {
            PusatCard {
                CardTitle("Antrian kirim")
                BodyText(
                    when {
                        ui.standaloneMode && ui.pending == 0 -> "Mode Lokal aktif — semua data tersimpan langsung di HP"
                        ui.pending == 0 -> "Semua notifikasi sudah terkirim"
                        else -> "${ui.pending} notifikasi menunggu diproses"
                    },
                )
                if (!ui.standaloneMode && ui.pending > 0 && ui.connection !is Connection.Ok) BodyText(OFFLINE_LABEL)
            }
        }
        item {
            PusatCard {
                CardTitle("Izin baca notifikasi")
                StatusBadge(
                    ok = ui.listenerGranted,
                    okLabel = "Diizinkan",
                    missingLabel = "Belum diizinkan",
                )
                SecondaryButton("Buka pengaturan notifikasi", onClick = { SystemIntents.openNotificationAccess(context) })
                HorizontalDivider(color = PusatColors.lineSoft)
                RestrictedSettingsSection(context)
            }
        }
        item {
            PusatCard {
                CardTitle("Notifikasi pengingat & catatan")
                PostNotificationSection(
                    granted = ui.postNotifGranted,
                    onRefresh = { vm.refreshListenerState() },
                )
            }
        }
        item {
            PusatCard {
                CardTitle("Baterai latar belakang")
                BatteryUnrestrictedSection(
                    context = context,
                    unrestricted = ui.batteryUnrestricted,
                )
            }
        }
        item {
            PusatCard {
                CardTitle("Aplikasi yang dibaca")
                BodyText("Teras membaca notifikasi dari ${AllowedApps.labels.size} aplikasi keuangan terdaftar.")
                ui.apps.forEachIndexed { i, app ->
                    if (i > 0) HorizontalDivider(color = PusatColors.lineSoft)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        BodyText(app.label, muted = false)
                        BodyText("terakhir: ${formatLastSeen(app.lastSeenEpochMs)}")
                    }
                }
            }
        }
        item {
            PusatCard {
                CardTitle("Debug")
                BodyText("Ekspor semua notifikasi yang tertangkap (JSON Lines) untuk bahan parser.")
                SecondaryButton("Ekspor sampel notifikasi", onClick = {
                    scope.launch {
                        val dao = (context.applicationContext as PusatApp).container.database.outboxDao()
                        context.startActivity(SampleExporter.shareIntent(context, dao.allForExport()))
                    }
                })
            }
        }
    }
}
