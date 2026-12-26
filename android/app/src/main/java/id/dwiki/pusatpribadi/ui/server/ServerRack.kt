package id.dwiki.pusatpribadi.ui.server

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.ServerActionInfoDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.components.AppIconWell
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.SmoothExpand
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.theme.PusatColors

/** Style C body as lazy items: a dark rack header, one dark slot per app, then Disk and Swap tiles. */
fun LazyListScope.serverRackItems(
    stats: ServerStatsDto,
    ui: ServerUi,
    expandedApp: String?,
    onToggle: (String) -> Unit,
    onConfirm: (ServerActionInfoDto) -> Unit,
) {
    item(key = "rack-header") { Anim { StaggerItem(0) { RackHeader(stats) } } }
    serverApps(stats).forEachIndexed { idx, app ->
        item(key = "rack-app-$idx-${app.name}") {
            val slot: @Composable () -> Unit = {
                RackSlot(app, expanded = expandedApp == app.name, onToggle = { onToggle(app.name) },
                    onAction = onConfirm, runningId = ui.running)
            }
            Anim { if (idx < 5) StaggerItem(1 + idx) { slot() } else slot() }
        }
    }
    item(key = "rack-tiles") { Anim { RackTiles(stats) } }
}

/** Static, non-lazy preview of style C (rack header + first two slots) for the Kustomisasi screen. */
@Composable
fun ServerRackPreview(stats: ServerStatsDto, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RackHeader(stats)
        serverApps(stats).take(2).forEach {
            RackSlot(it, expanded = false, onToggle = {}, onAction = {}, runningId = null)
        }
    }
}

@Composable
internal fun RackHeader(stats: ServerStatsDto) {
    val low = stats.mem.availableMb < 1024
    val hot = memFraction(stats) > 0.85f
    OneUiInfoCard(expanded = true, containerColor = PusatColors.bgHero) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Led(if (low || hot) PusatColors.statusAlert else PusatColors.statusOk)
            Text("${gb(stats.mem.usedMb)} / ${gb(stats.mem.totalMb)} GB",
                style = MaterialTheme.typography.headlineSmall, color = PusatColors.textOnHero)
        }
        Text("Menyala ${stats.uptimeS / 86_400} hari ${(stats.uptimeS % 86_400) / 3600} jam",
            style = MaterialTheme.typography.bodySmall, color = PusatColors.textOnHeroMuted)
        Text("CPU ${stats.cpuPercent.toInt()}%" + (stats.tempC?.let { " · ${it.toInt()}°C" } ?: ""),
            style = MaterialTheme.typography.bodyMedium, color = PusatColors.textOnHero)
        if (low) Text("RAM hampir habis", color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RackSlot(
    app: ServerApp,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAction: (ServerActionInfoDto) -> Unit,
    runningId: String?,
) {
    val expandable = app.items.isNotEmpty() || app.actions.isNotEmpty()
    val reduced = LocalReducedMotion.current
    val share = app.share.let { if (it.isNaN()) 0f else it }.coerceIn(0f, 1f)
    val fill by animateFloatAsState(
        targetValue = share,
        animationSpec = if (reduced) snap() else TerasMotion.gentleSpring(),
        label = "rack-fill",
    )
    val mb by animateIntAsState(
        targetValue = app.mb.toInt(),
        animationSpec = if (reduced) snap() else TerasMotion.gentleSpring(),
        label = "rack-mb",
    )
    OneUiInfoCard(
        expanded = expanded && expandable,
        containerColor = PusatColors.bgHero,
        contentPadding = PaddingValues(0.dp),
        onClick = if (expandable) onToggle else null,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(PusatColors.orangeMain.copy(alpha = 0.22f)))
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppIconWell(app.icon, size = 26.dp, background = PusatColors.textOnHero.copy(alpha = 0.10f),
                        tint = PusatColors.textOnHero)
                    Text(
                        app.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = PusatColors.textOnHero,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Led(PusatColors.statusOk)
                        Led(if (share > 0.15f) PusatColors.orangeMain else PusatColors.textOnHeroMuted)
                    }
                    Text("$mb MB", style = MaterialTheme.typography.bodyLarge, color = PusatColors.textOnHero, maxLines = 1)
                    if (expandable) {
                        RotatingChevron(expanded, tint = PusatColors.textOnHeroMuted)
                    }
                }
                if (expandable) {
                    SmoothExpand(expanded) {
                        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            app.items.forEach {
                                Text("${it.name} ${it.mb} MB", style = MaterialTheme.typography.bodySmall,
                                    color = PusatColors.textOnHeroMuted)
                            }
                            app.actions.forEach { a ->
                                OutlinedButton(
                                    onClick = { onAction(a) },
                                    enabled = a.available && runningId == null,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PusatColors.orangePeach),
                                    border = BorderStroke(1.dp, PusatColors.textOnHero.copy(alpha = 0.28f)),
                                ) {
                                    Text(if (runningId == a.id) "${a.label}…" else a.label)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Led(color: Color) {
    Box(Modifier.size(8.dp).background(color, CircleShape))
}

@Composable
internal fun RackTiles(stats: ServerStatsDto) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OneUiInfoCard(Modifier.weight(1f).fillMaxHeight()) {
            CardTitle("Disk")
            val d = stats.disk
            Text(if (d != null) "${d.usedGb} / ${d.totalGb} GB" else "-",
                style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
            Meter(d?.let { it.usedGb.toFloat() / it.totalGb.coerceAtLeast(1) } ?: 0f)
        }
        OneUiInfoCard(Modifier.weight(1f).fillMaxHeight()) {
            CardTitle("Swap")
            Text("${gb(stats.mem.swapUsedMb)} / ${gb(stats.mem.swapTotalMb)} GB",
                style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
            Meter(stats.mem.swapUsedMb.toFloat() / stats.mem.swapTotalMb.coerceAtLeast(1))
        }
    }
}

@Composable
private fun LazyItemScope.Anim(content: @Composable () -> Unit) {
    Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) { content() }
}
