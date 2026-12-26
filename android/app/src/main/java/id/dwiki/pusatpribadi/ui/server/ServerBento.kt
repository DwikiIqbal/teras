package id.dwiki.pusatpribadi.ui.server

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.dwiki.pusatpribadi.data.remote.ServerActionInfoDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.theme.Bricolage
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import java.util.Locale

/** Style A body as lazy items: hero RAM arc, CPU + Suhu/Disk tiles, then 2-column app tiles (rows of two). */
fun LazyListScope.serverBentoItems(
    stats: ServerStatsDto,
    ui: ServerUi,
    expandedApp: String?,
    onToggle: (String) -> Unit,
    onConfirm: (ServerActionInfoDto) -> Unit,
) {
    item(key = "bento-hero") { StaggerItem(0) { BentoHero(stats) } }
    item(key = "bento-stats") { StaggerItem(1) { BentoStatTiles(stats) } }
    item(key = "bento-header") { CardTitle("Aplikasi di server") }
    serverApps(stats).chunked(2).forEachIndexed { rowIdx, pair ->
        // Keyed by position: when two apps swap RAM order on the 10 s refresh the row stays mounted (its entrance
        // doesn't replay); each tile keeps its own state through key(app.name) below.
        item(key = "bento-row-$rowIdx") {
            val anyExpanded = pair.any { expandedApp == it.name }
            val row: @Composable () -> Unit = {
                val rowModifier = if (anyExpanded) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().height(IntrinsicSize.Max)
                Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val tileModifier = if (anyExpanded) Modifier.weight(1f) else Modifier.weight(1f).fillMaxHeight()
                    pair.forEach { app ->
                        key(app.name) {
                            ServerAppCard(
                                app, expanded = expandedApp == app.name, onToggle = { onToggle(app.name) },
                                onAction = onConfirm, variant = AppCardVariant.Tile,
                                modifier = tileModifier, runningId = ui.running,
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (rowIdx < 4) StaggerItem(2 + rowIdx) { row() } else row()
        }
    }
}

/** Static, non-lazy preview of style A (hero, stat tiles, first two app tiles) for the Kustomisasi screen. */
@Composable
fun ServerBentoPreview(stats: ServerStatsDto, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BentoHero(stats)
        BentoStatTiles(stats)
        val apps = serverApps(stats).take(2)
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            apps.forEach {
                ServerAppCard(
                    it, expanded = false, onToggle = {}, onAction = {}, variant = AppCardVariant.Tile,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            if (apps.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
internal fun BentoHero(stats: ServerStatsDto) {
    val target = memFraction(stats)
    val reduced = LocalReducedMotion.current
    val fraction by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduced) snap() else TerasMotion.gentleSpring(),
        label = "ram-arc",
    )
    val low = stats.mem.availableMb < 1024
    val trackColor = PusatColors.textOnHero.copy(alpha = 0.12f)
    val valueColor = if (target > 0.85f) PusatColors.statusAlert else PusatColors.orangeMain
    val ringColor = PusatColors.orangeMain.copy(alpha = 0.12f)
    val statusText = buildAnnotatedString {
        withStyle(SpanStyle(color = if (low) PusatColors.statusAlert else PusatColors.textOnHero)) {
            append(if (low) "RAM hampir habis" else "Sehat")
        }
        withStyle(SpanStyle(color = PusatColors.textOnHeroMuted)) {
            append(" · menyala ${stats.uptimeS / 86_400} hari ${(stats.uptimeS % 86_400) / 3600} jam")
        }
    }
    OneUiInfoCard(expanded = true, containerColor = PusatColors.bgHero) {
        Box(Modifier.fillMaxWidth()) {
            // decorative off-canvas ring (clipped by the card)
            Canvas(Modifier.matchParentSize()) {
                drawCircle(ringColor, radius = size.width * 0.38f,
                    center = Offset(size.width * 1.02f, -size.height * 0.05f), style = Stroke(width = 28.dp.toPx()))
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth(0.82f).aspectRatio(1.75f), contentAlignment = Alignment.BottomCenter) {
                    Canvas(Modifier.matchParentSize()) {
                        val stroke = 16.dp.toPx()
                        val d = size.width - stroke
                        val tl = Offset(stroke / 2, stroke / 2)
                        val arcSize = Size(d, d)
                        drawArc(trackColor, 180f, 180f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                        if (fraction > 0f) {
                            drawArc(valueColor, 180f, 180f * fraction, false, tl, arcSize,
                                style = Stroke(stroke, cap = StrokeCap.Round))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${gb(stats.mem.usedMb)} GB", fontFamily = Bricolage, fontSize = 34.sp,
                            color = PusatColors.textOnHero, textAlign = TextAlign.Center)
                        Text(
                            "RAM terpakai dari ${gb(stats.mem.totalMb)} GB",
                            style = MaterialTheme.typography.labelSmall,
                            color = PusatColors.textOnHeroMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PulseDot(if (low) PusatColors.statusAlert else PusatColors.statusOk, pulse = !low)
                    Spacer(Modifier.width(8.dp))
                    Text(statusText, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun PulseDot(color: Color, pulse: Boolean) {
    val a = if (pulse && !LocalReducedMotion.current) {
        rememberInfiniteTransition(label = "dot").animateFloat(
            1f, 0.35f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "dot-alpha").value
    } else 1f
    Box(Modifier.size(8.dp).alpha(a).background(color, CircleShape))
}

@Composable
internal fun BentoStatTiles(stats: ServerStatsDto) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val load = stats.load.joinToString(" · ") { String.format(Locale.US, "%.2f", it) }
        OneUiInfoCard(Modifier.weight(1f).fillMaxHeight()) {
            CardTitle("CPU")
            Text("${stats.cpuPercent.toInt()}%", style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
            Text("${stats.cores} inti" + if (load.isNotEmpty()) " · beban $load" else "",
                style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
        }
        OneUiInfoCard(Modifier.weight(1f).fillMaxHeight()) {
            CardTitle("Suhu · Disk")
            Text(stats.tempC?.let { "${it.toInt()}°C" } ?: "-", style = MaterialTheme.typography.headlineSmall,
                color = PusatColors.textInk)
            Text(stats.disk?.let { "Disk ${it.usedGb} / ${it.totalGb} GB" } ?: "Disk -",
                style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
        }
    }
}
