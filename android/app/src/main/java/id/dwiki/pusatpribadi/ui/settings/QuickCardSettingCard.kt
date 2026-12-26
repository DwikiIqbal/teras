package id.dwiki.pusatpribadi.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.launch

/** "Kartu cepat": overlay permission status and the on/off switch (spec 2026-12-12 §5). */
@Composable
fun QuickCardSettingCard(settings: SettingsStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enabled by settings.quickCardEnabled.collectAsState(initial = true)
    var granted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        granted = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    PusatCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Tampilkan kartu cepat")
            Spacer(Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { on -> scope.launch { settings.setQuickCardEnabled(on) } })
        }
        BodyText("Kartu cepat — izinkan tampil di atas app lain")
        if (granted) {
            Text("Izin sudah diberikan", color = PusatColors.statusOk)
        } else {
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Beri izin", color = PusatColors.orangeDeep) }
        }
    }
}
