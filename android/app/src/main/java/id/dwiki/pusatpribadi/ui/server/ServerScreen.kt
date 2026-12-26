package id.dwiki.pusatpribadi.ui.server

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.ServerRepository
import id.dwiki.pusatpribadi.data.remote.ServerActionInfoDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.ServerRackSilhouette
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.settings.ServerStyle
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

data class ServerUi(
    val stats: ServerStatsDto? = null,
    val loading: Boolean = false,
    val running: String? = null,
    val message: String? = null,
)

class ServerViewModel(private val repo: ServerRepository, private val autoRefreshMs: Long? = 10_000) : ViewModel() {
    private val _ui = MutableStateFlow(ServerUi())
    val ui: StateFlow<ServerUi> = _ui.asStateFlow()
    private var ticker: Job? = null

    fun refresh() {
        _ui.update { it.copy(loading = true) }
        viewModelScope.launch {
            repo.stats()
                .onSuccess { s -> _ui.update { it.copy(stats = s, loading = false) } }
                .onFailure { e -> _ui.update { it.copy(loading = false, message = e.message) } }
        }
    }

    /** Refreshes every [autoRefreshMs] while the page is on screen. */
    fun start() {
        val every = autoRefreshMs ?: return refresh()
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(every)
            }
        }
    }

    fun stop() {
        ticker?.cancel()
        ticker = null
    }

    fun run(id: String) {
        if (_ui.value.running != null) return
        _ui.update { it.copy(running = id, message = null) }
        viewModelScope.launch {
            repo.action(id)
                .onSuccess { r -> _ui.update { it.copy(running = null, message = r.message) } }
                .onFailure { e -> _ui.update { it.copy(running = null, message = e.message) } }
            refresh()
        }
    }
}

@Composable
fun ServerScreen(vm: ServerViewModel, style: ServerStyle = ServerStyle.A) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    DisposableEffect(vm) {
        vm.start()
        onDispose { vm.stop() }
    }
    ServerContent(ui, onRefresh = vm::refresh, onAction = vm::run, style = style)
}

internal fun gb(mb: Long): String = String.format(Locale("id", "ID"), "%.1f", mb / 1024.0)

@Composable
fun ServerContent(
    ui: ServerUi,
    onRefresh: () -> Unit,
    onAction: (String) -> Unit,
    style: ServerStyle = ServerStyle.A,
) {
    var expandedApp by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<ServerActionInfoDto?>(null) }
    val reducedMotion = LocalReducedMotion.current
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    val s = ui.stats
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (isSiluet) {
            item(key = "server-toolbar") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(PusatColors.bgSurface)
                        .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(20.dp)),
                ) {
                    ServerRackSilhouette(
                        color = PusatColors.orangeDeep.copy(alpha = 0.14f),
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 96.dp).size(44.dp),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (s != null) "Server aktif" else if (ui.loading) "Menyambung…" else "Status server",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (s != null) PusatColors.statusOk else PusatColors.textInk,
                            )
                            Text("Auto-refresh tiap 10 dtk", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
                        }
                        TextButton(onClick = onRefresh, enabled = !ui.loading) {
                            if (ui.loading) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = PusatColors.orangeDeep)
                            } else {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, tint = PusatColors.orangeDeep, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text("Segarkan", color = PusatColors.orangeDeep)
                        }
                    }
                }
            }
        }
        ui.message?.let { m ->
            item(key = "server-msg") {
                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                    OneUiInfoCard(expanded = false) { BodyText(m, muted = false) }
                }
            }
        }
        if (s == null) {
            item(key = "server-empty") {
                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                    OneUiInfoCard(expanded = false) { BodyText(if (ui.loading) "Memuat…" else "Belum ada data") }
                }
            }
        } else {
            when (style) {
                ServerStyle.A -> serverBentoItems(
                    s, ui, expandedApp,
                    onToggle = { expandedApp = if (expandedApp == it) null else it },
                    onConfirm = { confirm = it },
                )
                ServerStyle.B -> serverRingsItems(
                    s, ui, expandedApp,
                    onToggle = { expandedApp = if (expandedApp == it) null else it },
                    onConfirm = { confirm = it },
                )
                ServerStyle.C -> serverRackItems(
                    s, ui, expandedApp,
                    onToggle = { expandedApp = if (expandedApp == it) null else it },
                    onConfirm = { confirm = it },
                )
            }
            if (s.teras.isNotEmpty()) {
                item(key = "server-teras") {
                    Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                        OneUiInfoCard(expanded = true) {
                            CardTitle("Layanan Teras")
                            s.teras.forEach { t ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(8.dp).height(8.dp).background(
                                        if (t.state == "running") PusatColors.statusOk else PusatColors.statusAlert,
                                        RoundedCornerShape(4.dp)))
                                    Spacer(Modifier.width(8.dp))
                                    Text(t.service, color = PusatColors.textInk, modifier = Modifier.weight(1f))
                                    Text(t.status, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
                                }
                            }
                        }
                    }
                }
            }
            item(key = "server-actions") {
                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                    OneUiInfoCard(expanded = true) {
                        CardTitle("Aksi")
                        orphanActions(serverApps(s).map { it.name }, s.actions).forEach { a ->
                            SecondaryButton(if (ui.running == a.id) "${a.label}…" else a.label,
                                onClick = { confirm = a }, enabled = a.available && ui.running == null)
                        }
                        SecondaryButton("Muat ulang", onClick = onRefresh, enabled = !ui.loading)
                    }
                }
            }
        }
    }
    confirm?.let { a ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(a.label) },
            text = { Text("Jalankan di server sekarang?") },
            confirmButton = { TextButton(onClick = { confirm = null; onAction(a.id) }) { Text("Ya, jalankan") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Batal") } },
        )
    }
}

@Composable
internal fun Meter(fraction: Float, warn: Boolean = true) {
    val f = fraction.coerceIn(0f, 1f)
    val animated = if (LocalReducedMotion.current) {
        f
    } else {
        animateFloatAsState(targetValue = f, animationSpec = TerasMotion.GentleSpring, label = "server-meter").value
    }
    val color = when {
        warn && f > 0.85f -> PusatColors.statusAlert
        else -> PusatColors.orangeMain
    }
    Box(Modifier.fillMaxWidth().height(8.dp).padding(vertical = 1.dp)
        .background(PusatColors.bgSunken, RoundedCornerShape(4.dp))) {
        Box(Modifier.fillMaxWidth(animated).fillMaxHeight().background(color, RoundedCornerShape(4.dp)))
    }
}
