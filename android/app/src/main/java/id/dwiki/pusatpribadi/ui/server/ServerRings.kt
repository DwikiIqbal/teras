package id.dwiki.pusatpribadi.ui.server

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.ServerActionInfoDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.theme.PusatColors

private const val RINGS_HEADER = "Aplikasi · urut RAM terbesar"

/** Style B body as lazy items: one card with three rings (RAM, CPU, Disk), then full-width silhouette rows. */
fun LazyListScope.serverRingsItems(
    stats: ServerStatsDto,
    ui: ServerUi,
    expandedApp: String?,
    onToggle: (String) -> Unit,
    onConfirm: (ServerActionInfoDto) -> Unit,
) {
    item(key = "rings-card") { Anim { StaggerItem(0) { RingsCard(stats) } } }
    item(key = "rings-header") { Anim { CardTitle(RINGS_HEADER) } }
    serverApps(stats).forEachIndexed { idx, app ->
        item(key = "rings-app-$idx-${app.name}") {
            val card: @Composable () -> Unit = {
                ServerAppCard(
                    app, expanded = expandedApp == app.name, onToggle = { onToggle(app.name) },
                    onAction = onConfirm, variant = AppCardVariant.Row, runningId = ui.running,
                )
            }
            Anim { if (idx < 5) StaggerItem(1 + idx) { card() } else card() }
        }
    }
}

/** Static, non-lazy preview of style B (rings card + first two rows) for the Kustomisasi screen. */
@Composable
fun ServerRingsPreview(stats: ServerStatsDto, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RingsCard(stats)
        serverApps(stats).take(2).forEach {
            ServerAppCard(it, expanded = false, onToggle = {}, onAction = {}, variant = AppCardVariant.Row)
        }
    }
}

@Composable
internal fun RingsCard(stats: ServerStatsDto) {
    val ram = memFraction(stats)
    val cpu = (stats.cpuPercent.toFloat() / 100f).let { if (it.isNaN()) 0f else it }.coerceIn(0f, 1f)
    val disk = stats.disk?.let { (it.usedGb.toFloat() / it.totalGb.coerceAtLeast(1)).coerceIn(0f, 1f) }
    OneUiInfoCard(expanded = true) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            StatRing("RAM", ram, if (ram > 0.85f) PusatColors.statusAlert else PusatColors.orangeMain)
            StatRing("CPU", cpu, PusatColors.orangePeach)
            if (disk != null) StatRing("Disk", disk, PusatColors.graySand)
        }
        if (stats.mem.availableMb < 1024) {
            Text(
                "RAM hampir habis",
                color = PusatColors.statusAlert,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StatRing(label: String, target: Float, color: Color) {
    val reduced = LocalReducedMotion.current
    var entered by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) { entered = true }
    val fraction by animateFloatAsState(
        targetValue = if (entered) target else 0f,
        animationSpec = if (reduced) snap() else TerasMotion.gentleSpring(),
        label = "ring-$label",
    )
    val track = PusatColors.bgSunken
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(64.dp)) {
                val stroke = 8.dp.toPx()
                val d = size.width - stroke
                val tl = Offset(stroke / 2, stroke / 2)
                drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(stroke))
                if (fraction > 0f) {
                    drawArc(color, -90f, 360f * fraction, false, tl, Size(d, d),
                        style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
            Text("${Math.round(fraction * 100)}%", style = MaterialTheme.typography.labelLarge, color = PusatColors.textInk)
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
    }
}

@Composable
private fun LazyItemScope.Anim(content: @Composable () -> Unit) {
    Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) { content() }
}
