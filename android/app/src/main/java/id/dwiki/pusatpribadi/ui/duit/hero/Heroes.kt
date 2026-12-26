package id.dwiki.pusatpribadi.ui.duit.hero

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.dwiki.pusatpribadi.data.remote.CategoryShare
import id.dwiki.pusatpribadi.data.remote.DayDto
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.SummaryDto
import id.dwiki.pusatpribadi.ui.components.ArcSegment
import id.dwiki.pusatpribadi.ui.components.BudgetArc
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.colorForToken
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.formatShort
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.PusatLightPalette
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
private fun seriesColors(): List<Color> = listOf(
    PusatColors.orangeMain, PusatColors.orangePeach, PusatColors.graySand,
    PusatColors.grayStone, PusatColors.grayCharcoal,
)

@Composable
private fun top(cats: List<CategoryShare>): List<Pair<CategoryShare, Color>> {
    val series = seriesColors()
    return cats.take(4).mapIndexed { i, c -> c to (series.getOrNull(i) ?: colorForToken(c.colourToken)) }
}

@Composable
private fun Hero(onOpen: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(PusatColors.bgHero)
            .clickable(onClick = onOpen)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun Muted(t: String, modifier: Modifier = Modifier) =
    Text(t, style = MaterialTheme.typography.labelMedium, color = PusatColors.textOnHeroMuted, modifier = modifier)

@Composable
private fun Big(v: Long) =
    Text(formatRupiah(v), style = MaterialTheme.typography.headlineMedium, color = PusatColors.textOnHero)

@Composable
private fun Legend(cats: List<CategoryShare>) {
    top(cats).forEach { (c, color) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                c.name,
                color = PusatColors.textOnHero,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${formatShort(c.amount)} · ${c.share.roundToInt()}%",
                color = PusatColors.textOnHeroMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun MiniLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = PusatColors.textOnHeroMuted)
    }
}

/** The top of Duit in the chosen style; [flowCard] is the existing Keluar/Masuk card (style J). */
@Composable
fun DuitHero(style: HeroStyle, s: SummaryDto, goals: List<GoalDto>, onOpen: () -> Unit, flowCard: @Composable () -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    Crossfade(
        effectiveStyle(style, goals),
        animationSpec = tween(if (reducedMotion) 0 else 350),
        label = "heroStyle",
    ) { st ->
        when (st) {
            HeroStyle.A -> HeroA(s, onOpen)
            HeroStyle.B -> HeroB(s, onOpen)
            HeroStyle.C -> HeroC(s, onOpen)
            HeroStyle.D -> HeroD(s, onOpen)
            HeroStyle.E -> HeroE(s, goals, onOpen)
            HeroStyle.F -> HeroF(s, onOpen)
            HeroStyle.G -> HeroG(s, onOpen)
            HeroStyle.H -> HeroH(s, goals, onOpen)
            HeroStyle.I -> HeroI(s, onOpen)
            HeroStyle.J -> flowCard()
        }
    }
}

@Composable
private fun CompactHero(onOpen: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(PusatColors.bgHero)
            .clickable(onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
private fun HeroC(s: SummaryDto, onOpen: () -> Unit) = CompactHero(onOpen) {
    val b = s.budget
    val segs = top(s.categories).map { (c, color) -> ArcSegment(c.name, c.share.toFloat(), color) }
    val paceColor = when (b?.pace) {
        "kebablasan" -> PusatColors.statusAlert
        "agak_ngebut" -> PusatColors.orangePeach
        "aman" -> PusatColors.statusOk
        else -> PusatColors.textOnHeroMuted
    }
    BudgetArc(segs, b?.usedPct, b?.elapsedPct ?: 0.0, Modifier.align(Alignment.CenterHorizontally)) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                formatShort(s.spent),
                style = MaterialTheme.typography.headlineSmall,
                color = PusatColors.textOnHero,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = b?.amount?.let { "dari ${formatShort(it)} · ${b.usedPct?.roundToInt()}%" } ?: "bulan ini",
                style = MaterialTheme.typography.labelMedium,
                color = PusatColors.textOnHeroMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                text = paceCompactText(b?.pace, b?.usedPct, b?.elapsedPct ?: 0.0),
                style = MaterialTheme.typography.labelSmall,
                color = paceColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
    val topCats = top(s.categories)
    if (topCats.isNotEmpty()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            topCats.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (c, color) ->
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).background(color, CircleShape))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                c.name,
                                color = PusatColors.textOnHero,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "${c.share.roundToInt()}% · ${formatShort(c.amount)}",
                                color = PusatColors.textOnHeroMuted,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HeroA(s: SummaryDto, onOpen: () -> Unit) = Hero(onOpen) {
    Muted("Pengeluaran")
    Big(s.spent)
    Row(
        Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(PusatColors.grayCharcoal),
    ) {
        top(s.categories).forEach { (c, color) ->
            Box(Modifier.weight(c.share.toFloat().coerceAtLeast(0.01f)).fillMaxHeight().background(color))
        }
    }
    Spacer(Modifier.height(2.dp))
    Legend(s.categories)
    s.budget?.amount?.let { amt ->
        val left = (amt - s.spent).coerceAtLeast(0)
        val daysLeft = (s.days.size.takeIf { it > 0 }?.let { LocalDate.parse(s.days.last().date).lengthOfMonth() - it + 1 }) ?: 1
        Muted("Sisa budget ${formatRupiah(left)} · ${formatShort(left / daysLeft)}/hari")
    }
}

@Composable
private fun HeroB(s: SummaryDto, onOpen: () -> Unit) = Hero(onOpen) {
    val stats = calendarStats(s.days)
    var picked by remember(s.days) { mutableStateOf(s.days.lastOrNull()) }
    Muted("Kalender pengeluaran")
    Big(s.spent)
    val maxDay = max(1L, stats.busiest?.spent ?: 1L)
    val first = s.days.firstOrNull()?.let { LocalDate.parse(it.date) } ?: LocalDate.now()
    val today = s.days.lastOrNull()?.date
    val cells = List(first.dayOfWeek.value - 1) { null } + s.days
    Row(Modifier.fillMaxWidth()) {
        listOf("S", "S", "R", "K", "J", "S", "M").forEach {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = PusatColors.textOnHeroMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
    cells.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEach { d ->
                if (d == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    val sz = if (d.spent == 0L) 4.dp else (7 + 13 * d.spent / maxDay).toInt().dp
                    val color = when {
                        d.spent == 0L -> PusatColors.grayCharcoal
                        d.spent * 2 > maxDay -> PusatColors.orangeMain
                        else -> PusatColors.orangePeach
                    }
                    val active = d == picked || d.date == today
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { picked = d }
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(sz).background(color, CircleShape))
                            if (active) {
                                Box(
                                    Modifier.size(24.dp).border(
                                        1.dp,
                                        if (d == picked) PusatColors.textOnHero else PusatColors.orangePeach,
                                        CircleShape,
                                    ),
                                )
                            }
                        }
                        Text(
                            d.date.takeLast(2).trimStart('0'),
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            color = if (d == picked) PusatColors.textOnHero else PusatColors.textOnHeroMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    picked?.let { d ->
        val date = LocalDate.parse(d.date)
        Text(
            "${date.dayOfMonth} ${SHORT_MONTH[date.monthValue - 1]} · " +
                (if (d.spent == 0L) "tanpa pengeluaran" else formatRupiah(d.spent)),
            style = MaterialTheme.typography.titleSmall,
            color = PusatColors.textOnHero,
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat("Rata/hari", formatShort(stats.averagePerDay), Modifier.weight(1f))
        Stat("Tanpa belanja", "${stats.noSpendDays} hr", Modifier.weight(1f))
        Stat(
            "Terboros",
            stats.busiest?.takeIf { it.spent > 0 }
                ?.let { "${it.date.takeLast(2).trimStart('0')} · ${formatShort(it.spent)}" } ?: "-",
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) =
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(PusatColors.grayCharcoal.copy(alpha = 0.35f))
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Text(value, style = MaterialTheme.typography.labelLarge, color = PusatColors.textOnHero, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelSmall, color = PusatColors.textOnHeroMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

private val SHORT_MONTH = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")

data class CalendarStats(val total: Long, val averagePerDay: Long, val noSpendDays: Int, val busiest: DayDto?)

fun calendarStats(days: List<DayDto>): CalendarStats {
    val total = days.sumOf { it.spent }
    return CalendarStats(total, if (days.isEmpty()) 0 else total / days.size, days.count { it.spent == 0L },
        days.maxByOrNull { it.spent })
}

@Composable
private fun HeroD(s: SummaryDto, onOpen: () -> Unit) = Hero(onOpen) {
    Muted("Pengeluaran menumpuk")
    Big(s.spent)
    val n = s.days.firstOrNull()?.let { LocalDate.parse(it.date).lengthOfMonth() } ?: 30
    val cur = s.days.runningFold(0L) { a, d -> a + d.spent }.drop(1)
    val prev = s.previousDays.runningFold(0L) { a, d -> a + d.spent }.drop(1)
    val proj = projection(s.days, n)
    val top = max(1L, maxOf(proj, prev.lastOrNull() ?: 0L, cur.lastOrNull() ?: 0L))
    val prevLineColor = PusatColors.grayStone
    val curLineColor = PusatColors.orangeMain
    val projLineColor = PusatColors.orangePeach
    val baselineColor = PusatColors.grayCharcoal
    Canvas(Modifier.fillMaxWidth().height(112.dp)) {
        val padX = 8.dp.toPx()
        val padY = 10.dp.toPx()
        val w = (size.width - padX * 2).coerceAtLeast(1f)
        val h = (size.height - padY * 2).coerceAtLeast(1f)
        val baseY = padY + h
        drawLine(baselineColor.copy(alpha = 0.6f), Offset(padX, baseY), Offset(padX + w, baseY), strokeWidth = 1.dp.toPx())
        fun pt(i: Int, v: Long, len: Int) = Offset(padX + w * (i + 1) / len, baseY - h * (v.toFloat() / top))
        fun line(values: List<Long>, len: Int, color: Color, strokePx: Float) {
            if (values.isEmpty()) return
            val p = Path().apply {
                moveTo(padX, baseY)
                values.forEachIndexed { i, v -> val o = pt(i, v, len); lineTo(o.x, o.y) }
            }
            drawPath(p, color, style = Stroke(strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        line(prev, max(prev.size, 1), prevLineColor, 2.dp.toPx())
        line(cur, n, curLineColor, 3.dp.toPx())
        cur.lastOrNull()?.let { last ->
            val startPt = pt(cur.size - 1, last, n)
            val endPt = Offset(padX + w, baseY - h * (proj.toFloat() / top))
            drawLine(
                projLineColor,
                startPt,
                endPt,
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
            )
            drawCircle(curLineColor, 4.5.dp.toPx(), startPt)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        MiniLegendDot(curLineColor, "Bulan ini")
        MiniLegendDot(projLineColor, "Perkiraan")
        MiniLegendDot(prevLineColor, "Bulan lalu")
    }
    Muted("Perkiraan akhir bulan ${formatShort(proj)} · bulan lalu ${formatShort(prev.lastOrNull() ?: 0)}")
}

@Composable
private fun HeroE(s: SummaryDto, goals: List<GoalDto>, onOpen: () -> Unit) = Hero(onOpen) {
    val limits = goals.filter { it.type == "limit" && !it.archived }.take(3)
    val series = seriesColors()
    val trackColor = PusatColors.grayCharcoal
    Muted("Batas bulan ini")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(116.dp)) {
            limits.forEachIndexed { i, g ->
                val inset = i * 16.dp.toPx() + 6.dp.toPx()
                val sz = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(trackColor, 0f, 360f, false, Offset(inset, inset), sz, style = Stroke(9.dp.toPx()))
                drawArc(
                    series[i],
                    -90f,
                    360f * (g.status.pct / 100).toFloat().coerceIn(0f, 1f),
                    false,
                    Offset(inset, inset),
                    sz,
                    style = Stroke(9.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            limits.forEachIndexed { i, g ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(series[i], CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            g.category ?: g.name,
                            color = PusatColors.textOnHero,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${g.status.pct.roundToInt()}% · ${formatShort(g.status.progressIdr)}/${formatShort(g.targetIdr)}",
                            color = PusatColors.textOnHeroMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroF(s: SummaryDto, onOpen: () -> Unit) = Hero(onOpen) {
    Muted("Ubin kategori · ${formatRupiah(s.spent)}")
    val t = top(s.categories)
    if (t.isEmpty()) {
        Muted("Belum ada pengeluaran")
    } else {
        Row(
            Modifier.fillMaxWidth().height(156.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val first = t[0]
            Tile(first.first, first.second, Modifier.weight(1.05f).fillMaxHeight(), large = true)
            if (t.size > 1) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val second = t[1]
                    Tile(second.first, second.second, Modifier.fillMaxWidth().weight(1f))
                    val tail = t.drop(2)
                    if (tail.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            tail.forEach { (c, color) ->
                                Tile(c, color, Modifier.weight(1f).fillMaxHeight(), compact = tail.size > 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tile(c: CategoryShare, color: Color, modifier: Modifier, large: Boolean = false, compact: Boolean = false) =
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(color)
            .padding(if (compact) 8.dp else 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            "${c.share.roundToInt()}%",
            style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = PusatLightPalette.textInk,
        )
        Column {
            Text(
                c.name,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = PusatLightPalette.textInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!compact) {
                Text(
                    formatShort(c.amount),
                    style = MaterialTheme.typography.labelSmall,
                    color = PusatLightPalette.textInk.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
    }

@Composable
private fun HeroG(s: SummaryDto, onOpen: () -> Unit) = Hero(onOpen) {
    Muted("Minggu ini")
    Big(s.spentThisWeek)
    val today = s.days.lastOrNull()?.let { LocalDate.parse(it.date) } ?: LocalDate.now()
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val byDate = (s.previousDays + s.days).associate { it.date to it.spent }
    val week = (0..6).map { monday.plusDays(it.toLong()) }
    val maxV = max(1L, week.maxOf { byDate[it.toString()] ?: 0L })
    val weekAvg = week.sumOf { byDate[it.toString()] ?: 0L } / 7
    Row(
        Modifier.fillMaxWidth().height(104.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        week.forEachIndexed { i, d ->
            val v = byDate[d.toString()] ?: 0L
            val barColor = when {
                d == today -> PusatColors.orangeMain
                v > 0L -> PusatColors.orangePeach
                else -> PusatColors.grayCharcoal
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((6 + 68 * v / maxV).toInt().dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(barColor),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    listOf("S", "S", "R", "K", "J", "S", "M")[i],
                    style = MaterialTheme.typography.labelSmall,
                    color = if (d == today) PusatColors.textOnHero else PusatColors.textOnHeroMuted,
                )
            }
        }
    }
    Muted("Hari ini ${formatShort(s.spentToday)} · rata-rata ${formatShort(weekAvg)}/hari")
}

@Composable
private fun HeroH(s: SummaryDto, goals: List<GoalDto>, onOpen: () -> Unit) = Hero(onOpen) {
    val amt = s.budget?.amount
    if (amt != null) {
        Muted("Sisa budget bulan ini")
        Big((amt - s.spent).coerceAtLeast(0))
        Muted("dari total ${formatRupiah(amt)}")
    } else {
        Muted("Pengeluaran bulan ini")
        Big(s.spent)
    }
    Spacer(Modifier.height(2.dp))
    goals.filter { it.type == "limit" && !it.archived }.forEach { g ->
        val left = (g.status.targetIdr - g.status.progressIdr).coerceAtLeast(0)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    g.category ?: g.name,
                    color = PusatColors.textOnHero,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Muted("${formatShort(left)} lagi")
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(PusatColors.grayCharcoal),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((g.status.pct / 100).toFloat().coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (g.status.pct >= 80) PusatColors.statusAlert else PusatColors.orangeMain),
                )
            }
        }
    }
}

@Composable
private fun HeroI(s: SummaryDto, onOpen: () -> Unit) = Hero(onOpen) {
    Muted("Teras & matahari · bulan ini")
    Big(s.spent)
    val elapsed = ((s.budget?.elapsedPct ?: 0.0) / 100.0).coerceIn(0.0, 1.0)
    val weeks = s.days.chunked(7).map { w -> w.sumOf { it.spent } }.let { it + List((4 - it.size).coerceAtLeast(0)) { 0L } }
    val maxW = max(1L, weeks.maxOrNull() ?: 1L)
    val series = seriesColors()
    val arcTrackColor = PusatColors.grayCharcoal
    val sunColor = PusatColors.orangeMain
    val floorColor = PusatColors.orangePeach
    Canvas(Modifier.fillMaxWidth().height(128.dp)) {
        val floor = size.height - 8.dp.toPx()
        val r = minOf(size.width * 0.40f, floor - 20.dp.toPx()).coerceAtLeast(24f)
        val c = Offset(size.width / 2f, floor)
        drawArc(
            arcTrackColor,
            180f,
            180f,
            false,
            Offset(c.x - r, c.y - r),
            Size(r * 2, r * 2),
            style = Stroke(2.dp.toPx(), cap = StrokeCap.Round),
        )
        val a = Math.toRadians(180.0 + 180.0 * elapsed)
        val sun = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
        drawCircle(sunColor.copy(alpha = 0.25f), 15.dp.toPx(), sun)
        drawCircle(sunColor, 9.dp.toPx(), sun)
        val areaLeft = c.x - r * 0.72f
        val areaWidth = r * 1.44f
        val slotW = areaWidth / weeks.size
        val barPad = 4.dp.toPx()
        val barMaxH = r * 0.62f
        weeks.forEachIndexed { i, v ->
            val barH = (barMaxH * v / maxW).coerceAtLeast(if (v > 0L) 6.dp.toPx() else 2.dp.toPx())
            drawRoundRect(
                color = series.getOrElse(i) { arcTrackColor },
                topLeft = Offset(areaLeft + i * slotW + barPad, floor - barH),
                size = Size((slotW - barPad * 2).coerceAtLeast(4f), barH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
        }
        drawLine(floorColor, Offset(c.x - r - 6.dp.toPx(), floor), Offset(c.x + r + 6.dp.toPx(), floor), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        weeks.forEachIndexed { i, v ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Mg ${i + 1}", style = MaterialTheme.typography.labelSmall, color = PusatColors.textOnHeroMuted)
                Text(
                    formatShort(v),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PusatColors.textOnHero,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
