package id.dwiki.pusatpribadi.ui.settings

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.launch

const val SOURCES_HELP = "Pilih Login otomatis agar Teras langsung menerbitkan Security Key resmi Moodle, " +
    "atau Tempel kunci dari Preferences → Security keys. Link kalender hanya membaca tanggal tenggat."

@Composable
fun TugasSourcesScreen(vm: TugasSourcesViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var ssoFor by remember { mutableStateOf<String?>(null) }
    ssoFor?.let { site ->
        MoodleSsoDialog(site, TUGAS_SITES.getValue(site),
            onToken = { token -> ssoFor = null; scope.launch { vm.saveSsoToken(site, token) } },
            onCancel = { ssoFor = null })
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹ Pengaturan") }
            }
            Text("Sumber tugas", style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
        }
        TUGAS_SITES.keys.forEach { name ->
            item(key = name) {
                val form = ui.sites.getValue(name)
                PusatCard {
                    CardTitle(name)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BodyText("Pakai link kalender", muted = false)
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        Switch(
                            checked = form.useIcal,
                            onCheckedChange = { vm.onUseIcalChange(name, it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = PusatColors.orangeDeep),
                        )
                    }
                    if (!form.useIcal) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !form.manualKey,
                                onClick = { vm.onManualKeyChange(name, false) },
                                label = { Text("Login otomatis") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PusatColors.orangeTint),
                            )
                            FilterChip(
                                selected = form.manualKey,
                                onClick = { vm.onManualKeyChange(name, true) },
                                label = { Text("Tempel kunci") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PusatColors.orangeTint),
                            )
                        }
                    }

                    if (!form.useIcal && !form.manualKey) {
                        PrimaryButton(
                            text = if (form.saving) "Menyimpan…" else if (name == "V-Class") "Login lewat Microsoft" else "Login lewat halaman $name",
                            enabled = !form.saving,
                            onClick = { ssoFor = name },
                        )
                        BodyText(
                            if (name == "V-Class") "Akun mahasiswa V-Class masuk lewat Microsoft (@student.gunadarma.ac.id). " +
                                "Teras cuma menerima token resmi Moodle; password lu diketik di halaman Microsoft, bukan di Teras."
                            else "Atau isi username & password di bawah.",
                        )
                        if (name == "V-Class") BodyText("Username & password di bawah hanya untuk akun non-Microsoft.")
                        PusatTextField(
                            value = form.username,
                            onValueChange = { vm.onUsernameChange(name, it) },
                            label = "Username",
                            enabled = !form.saving,
                        )
                        PusatTextField(
                            value = form.password,
                            onValueChange = { vm.onPasswordChange(name, it) },
                            label = "Password",
                            secret = true,
                            enabled = !form.saving,
                        )
                        BodyText("Password hanya dipakai sekali untuk meminta Security Key resmi Moodle dan tidak pernah disimpan di HP maupun server.")
                        form.error?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
                        form.savedMessage?.let { Text(it, color = PusatColors.statusOk, style = MaterialTheme.typography.bodySmall) }
                        PrimaryButton(
                            text = if (form.saving) "Mengambil token…" else "Ambil token & simpan",
                            enabled = !form.saving,
                            onClick = { scope.launch { vm.loginAndSave(name) } },
                        )
                    } else {
                        PusatTextField(
                            value = form.secret,
                            onValueChange = { vm.onSecretChange(name, it) },
                            label = if (form.useIcal) "Link kalender" else "Kunci akses (Security keys)",
                            secret = true,
                            enabled = !form.saving,
                        )
                        BodyText(SOURCES_HELP)
                        if (form.useIcal) BodyText("Dengan link kalender hanya tenggat yang terbaca, bukan status dikumpulkan.")
                        form.error?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
                        form.savedMessage?.let { Text(it, color = PusatColors.statusOk, style = MaterialTheme.typography.bodySmall) }
                        PrimaryButton(
                            text = if (form.saving) "Menyimpan…" else "Simpan",
                            enabled = !form.saving,
                            onClick = { scope.launch { vm.save(name) } },
                        )
                    }
                }
            }
        }
    }
}
