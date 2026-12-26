package id.dwiki.pusatpribadi.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.capture.AllowedApps
import id.dwiki.pusatpribadi.sync.SyncScheduler
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.common.SystemIntents
import id.dwiki.pusatpribadi.ui.common.TerasLogo
import id.dwiki.pusatpribadi.ui.settings.BatteryUnrestrictedSection
import id.dwiki.pusatpribadi.ui.settings.PostNotificationSection
import id.dwiki.pusatpribadi.ui.settings.RestrictedSettingsSection
import id.dwiki.pusatpribadi.ui.settings.SettingsViewModel
import id.dwiki.pusatpribadi.ui.settings.StatusBadge
import id.dwiki.pusatpribadi.ui.theme.Bricolage
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import kotlinx.coroutines.launch

const val STEP1_TITLE = "Izinkan baca notifikasi"
val STEP1_BODY = "Teras hanya membaca notifikasi dari ${AllowedApps.labels.size} aplikasi keuangan " +
    "(${AllowedApps.labels.values.joinToString(", ")}) untuk mencatat transaksi. " +
    "Teras tidak bisa membayar atau memindahkan uang."
const val STEP2_TITLE = "Biar nggak dimatikan sistem"
const val STEP2_BODY = "Buka Pengaturan → Baterai → Batas penggunaan latar belakang → Aplikasi yang tidak pernah tidur, lalu tambahkan Teras."
const val STEP3_TITLE = "Sambungkan ke server"

/**
 * Step 0 lets new users pick Standalone Mode (no server needed) or Self-Hosted Server Mode (steps 1–3).
 */
@Composable
fun OnboardingScreen(vm: SettingsViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var url by rememberSaveable { mutableStateOf(ui.serverUrl) }
    var token by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TerasLogo(Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "teras",
                fontFamily = Bricolage,
                fontWeight = FontWeight.SemiBold,
                fontSize = 22.sp,
                color = PusatColors.textInk,
            )
        }
        if (step > 0) {
            Text("Langkah $step dari 3", style = MaterialTheme.typography.labelSmall, color = PusatColors.orangeDeep)
            if (LocalUiStyle.current == UiStyle.Siluet) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..3).forEach { i ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(6.dp)
                                .background(
                                    if (i <= step) PusatColors.orangeMain else PusatColors.bgSunken,
                                    RoundedCornerShape(999.dp),
                                ),
                        )
                    }
                }
            }
        }
        when (step) {
            0 -> {
                Text(
                    "Pilih cara pakai Teras",
                    style = MaterialTheme.typography.headlineSmall,
                    color = PusatColors.textInk,
                )
                BodyText("Semua fitur inti bisa langsung jalan di HP tanpa setup server. Kamu bisa pindah mode kapan saja di Pengaturan.")
                PusatCard {
                    StatusBadge(
                        ok = true,
                        okLabel = "Langsung pakai · Direkomendasikan",
                        missingLabel = "",
                    )
                    CardTitle("Pakai di HP Saja (Tanpa Server)")
                    BodyText(
                        "Catat Duit (manual & auto-capture notifikasi opsional), Tugas, Catatan ala Keep, Scan PDF, Color Box, serta Agent AI dengan Gemini API Key gratis milikmu sendiri. Data tersimpan lokal dan privat di HP.",
                        muted = false,
                    )
                    PrimaryButton("Mulai Tanpa Server", onClick = {
                        scope.launch { vm.enableStandaloneMode() }
                    })
                }
                PusatCard {
                    CardTitle("Sambungkan Server Pribadi")
                    BodyText(
                        "Untuk pengguna self-hosted Docker + Tailscale: sinkronisasi server, LMS kampus otomatis, jadwal Cron 24/7, dan Pantau/Remote Desktop laptop.",
                    )
                    SecondaryButton("Atur Server Pribadi", onClick = {
                        step = if (ui.listenerGranted) 2 else 1
                    })
                }
            }
            1 -> {
                Text(STEP1_TITLE, style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
                PusatCard {
                    BodyText(STEP1_BODY, muted = false)
                    StatusBadge(
                        ok = ui.listenerGranted,
                        okLabel = "Sudah diizinkan",
                        missingLabel = "Belum diizinkan",
                    )
                    SecondaryButton("Buka pengaturan notifikasi", onClick = { SystemIntents.openNotificationAccess(context) })
                    HorizontalDivider(color = PusatColors.lineSoft)
                    RestrictedSettingsSection(context)
                }
                PrimaryButton("Lanjut", onClick = { step = 2 }, enabled = ui.listenerGranted)
                SecondaryButton("Kembali ke pilihan mode", onClick = { step = 0 })
            }
            2 -> {
                Text(STEP2_TITLE, style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
                PusatCard {
                    CardTitle("Baterai tanpa batas")
                    BatteryUnrestrictedSection(
                        context = context,
                        unrestricted = ui.batteryUnrestricted,
                        bodyText = STEP2_BODY,
                        muted = false,
                    )
                }
                PusatCard {
                    CardTitle("Notifikasi catatan cepat")
                    PostNotificationSection(
                        granted = ui.postNotifGranted,
                        onRefresh = { vm.refreshListenerState() },
                    )
                }
                PrimaryButton("Lanjut", onClick = { step = 3 })
                SecondaryButton("Kembali", onClick = { step = 1 })
            }
            else -> {
                Text(STEP3_TITLE, style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
                PusatCard {
                    PusatTextField(url, { url = it; vm.clearError() }, "Alamat server", "https://nama-server.tailnet.ts.net", keyboardType = KeyboardType.Uri)
                    PusatTextField(token, { token = it; vm.clearError() }, "Token", secret = true)
                    ui.error?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
                }
                PrimaryButton("Simpan", onClick = {
                    scope.launch {
                        if (vm.save(url, token)) {
                            SyncScheduler.enqueueSoon(context)
                            vm.testConnection()
                        }
                    }
                })
                SecondaryButton("Kembali", onClick = { step = 2 })
                if (!ui.listenerGranted) BodyText("Izin baca notifikasi belum diberikan — kembali ke langkah 1.")
            }
        }
    }
}
