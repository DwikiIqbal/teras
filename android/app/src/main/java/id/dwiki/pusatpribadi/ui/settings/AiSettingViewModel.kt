package id.dwiki.pusatpribadi.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AiSettingUi(val enabled: Boolean? = null, val message: String? = null)

/** "Kategori otomatis pakai AI" switch, stored on the server (/v1/settings). */
class AiSettingViewModel(private val repo: DuitRepository) : ViewModel() {
    private val _ui = MutableStateFlow(AiSettingUi())
    val ui: StateFlow<AiSettingUi> = _ui.asStateFlow()

    fun load() {
        viewModelScope.launch {
            repo.appSettings()
                .onSuccess { s -> _ui.update { it.copy(enabled = s.llmEnabled, message = null) } }
                .onFailure { e -> _ui.update { it.copy(message = e.message) } }
        }
    }

    fun setEnabled(on: Boolean) {
        viewModelScope.launch {
            repo.setLlmEnabled(on)
                .onSuccess { s -> _ui.update { it.copy(enabled = s.llmEnabled, message = null) } }
                .onFailure { e -> _ui.update { it.copy(message = e.message) } }
        }
    }
}

@Composable
fun AiSettingCard(vm: AiSettingViewModel) {
    LaunchedEffect(vm) { vm.load() }
    val ui by vm.ui.collectAsStateWithLifecycle()
    PusatCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Kategori otomatis pakai AI")
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Switch(checked = ui.enabled == true, onCheckedChange = vm::setEnabled, enabled = ui.enabled != null)
        }
        BodyText("Kirim nama merchant dan nominal ke Gemini kalau merchant belum dikenal")
        ui.message?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
    }
}
