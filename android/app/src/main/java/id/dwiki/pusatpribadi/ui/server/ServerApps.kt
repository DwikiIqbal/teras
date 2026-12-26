package id.dwiki.pusatpribadi.ui.server

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.ServerActionInfoDto
import id.dwiki.pusatpribadi.data.remote.ServerItemDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.components.AppIcon
import id.dwiki.pusatpribadi.ui.components.AppIconWell
import id.dwiki.pusatpribadi.ui.components.AppSilhouette
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.SmoothExpand
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.serverIconFor
import id.dwiki.pusatpribadi.ui.theme.PusatColors

data class ServerApp(
    val name: String,
    val mb: Long,
    val share: Float,
    val items: List<ServerItemDto>,
    val container: Boolean,
    val icon: AppIcon,
    val actions: List<ServerActionInfoDto>,
)

enum class AppCardVariant { Tile, Row }

/** Groups worth showing (>= 20 MB), biggest first; [ServerApp.share] is a fraction of all RAM. */
fun serverApps(stats: ServerStatsDto): List<ServerApp> {
    val total = stats.mem.totalMb.coerceAtLeast(1)
    return stats.groups.filter { it.mb >= 20 }.sortedByDescending { it.mb }.map { g ->
        ServerApp(
            name = g.name, mb = g.mb, share = (g.mb.toFloat() / total).coerceIn(0f, 1f),
            items = g.items, container = g.container, icon = serverIconFor(g.name),
            actions = actionsFor(g.name, stats.actions),
        )
    }
}

fun actionsFor(group: String, actions: List<ServerActionInfoDto>): List<ServerActionInfoDto> = actions.filter {
    when (group) {
        "Browser Hermes" -> it.id == "close_hermes_browser"
        "LibreOffice" -> it.id == "close_libreoffice"
        "Teras" -> it.id.startsWith("restart_teras_")
        else -> false
    }
}

/** Actions that belong to no on-screen group. */
fun orphanActions(groups: List<String>, actions: List<ServerActionInfoDto>): List<ServerActionInfoDto> {
    val attached = groups.flatMap { actionsFor(it, actions) }.map { it.id }.toSet()
    return actions.filter { it.id !in attached }
}

fun memFraction(stats: ServerStatsDto): Float =
    (stats.mem.usedMb.toFloat() / stats.mem.totalMb.coerceAtLeast(1)).coerceIn(0f, 1f)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerAppCard(
    app: ServerApp,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAction: (ServerActionInfoDto) -> Unit,
    variant: AppCardVariant,
    modifier: Modifier = Modifier,
    runningId: String? = null,
) {
    val expandable = app.items.isNotEmpty() || app.actions.isNotEmpty()
    val reduced = LocalReducedMotion.current
    val mb by animateIntAsState(
        targetValue = app.mb.toInt(),
        animationSpec = if (reduced) snap() else TerasMotion.gentleSpring(),
        label = "app-mb",
    )
    OneUiInfoCard(
        modifier = modifier,
        expanded = expanded && expandable,
        contentPadding = PaddingValues(0.dp),
        onClick = if (expandable) onToggle else null,
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (variant == AppCardVariant.Tile) {
                AppSilhouette(app.icon, Modifier.size(78.dp).align(Alignment.BottomEnd).offset(14.dp, 14.dp))
            } else {
                AppSilhouette(app.icon, Modifier.size(96.dp).align(Alignment.CenterEnd).offset(18.dp, 0.dp))
            }
            Column(
                Modifier.padding(if (variant == AppCardVariant.Tile) 14.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (variant == AppCardVariant.Tile) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AppIconWell(app.icon, size = 28.dp)
                        Spacer(Modifier.weight(1f))
                        if (expandable) {
                            RotatingChevron(expanded)
                        } else {
                            Box(Modifier.size(8.dp).background(PusatColors.statusOk, CircleShape))
                        }
                    }
                    Text(
                        app.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = PusatColors.textInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "$mb MB",
                        style = MaterialTheme.typography.titleLarge,
                        color = PusatColors.textInk,
                        maxLines = 1,
                    )
                    Meter(app.share, warn = false)
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppIconWell(app.icon, size = 26.dp)
                        Text(
                            app.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = PusatColors.textInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text("$mb MB", style = MaterialTheme.typography.bodyLarge, color = PusatColors.textInk, maxLines = 1)
                        if (expandable) {
                            RotatingChevron(expanded)
                        }
                    }
                    Meter(app.share, warn = false)
                }
                if (expandable) {
                    SmoothExpand(expanded) {
                        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (variant == AppCardVariant.Row && app.items.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    app.items.forEach {
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(PusatColors.bgSunken)
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                "${it.name} · ${it.mb} MB",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = PusatColors.textMuted,
                                            )
                                        }
                                    }
                                }
                            } else {
                                app.items.forEach { BodyText("${it.name} ${it.mb} MB") }
                            }
                            app.actions.forEach { a ->
                                SecondaryButton(
                                    if (runningId == a.id) "${a.label}…" else a.label,
                                    onClick = { onAction(a) },
                                    enabled = a.available && runningId == null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
