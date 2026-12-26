package id.dwiki.pusatpribadi.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.lock.canLock
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PusatCard
import kotlinx.coroutines.launch

/** "Kunci Teras": ask for fingerprint/face/PIN on opening the app. */
@Composable
fun AppLockSettingCard(settings: SettingsStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enabled by settings.appLockEnabled.collectAsState(initial = false)
    val available = remember { canLock(context) }
    PusatCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Kunci Teras")
            Spacer(Modifier.weight(1f))
            Switch(
                checked = enabled && available,
                enabled = available,
                onCheckedChange = { on -> scope.launch { settings.setAppLockEnabled(on) } },
            )
        }
        BodyText(
            if (available) "Minta sidik jari, wajah, atau PIN HP saat membuka Teras dan setelah 1 menit ditinggal."
            else "Pasang PIN atau sidik jari di pengaturan HP dulu supaya Teras bisa dikunci.",
        )
    }
}
