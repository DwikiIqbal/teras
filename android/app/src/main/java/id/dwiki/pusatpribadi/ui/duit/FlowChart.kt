package id.dwiki.pusatpribadi.ui.duit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.WeekPair
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.theme.PusatColors

private const val CHART_H = 112f

/** The main value of a bucket in a mode (Selisih: money in minus money out). */
fun bucketValue(w: WeekPair, mode: FlowMode): Long = when (mode) {
    FlowMode.Keluar -> w.current
    FlowMode.Masuk -> w.income
    FlowMode.Selisih -> w.income - w.current
}

fun bucketEmpty(weeks: List<WeekPair>, mode: FlowMode): Boolean = weeks.none {
    when (mode) {
        FlowMode.Keluar -> it.current > 0 || it.previous > 0
        FlowMode.Masuk -> it.income > 0 || it.previousIncome > 0
        FlowMode.Selisih -> it.current > 0 || it.income > 0
    }
}

/**
 * One tappable column per bucket. Keluar/Masuk: this period's bar in front of a faint bar for the same slot
 * last period. Selisih: money in (green) next to money out (orange). A tapped bar stays lit, the rest dim.
 */
@Composable
fun FlowChart(weeks: List<WeekPair>, mode: FlowMode, selected: Int?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val max = weeks.maxOfOrNull {
        when (mode) {
            FlowMode.Keluar -> maxOf(it.current, it.previous)
            FlowMode.Masuk -> maxOf(it.income, it.previousIncome)
            FlowMode.Selisih -> maxOf(it.current, it.income)
        }
    }?.takeIf { it > 0 } ?: 1L
    Column(modifier.fillMaxWidth()) {
        val tip = selected?.let { weeks.getOrNull(it) }
        Text(
            tip?.let { "${it.label} · ${tipAmount(bucketValue(it, mode), mode)}" } ?: "Ketuk batang untuk lihat transaksinya",
            style = MaterialTheme.typography.labelMedium,
            color = if (tip != null) PusatColors.orangeDeep else PusatColors.textMuted,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        val wide = weeks.size > 7
        val barWidth = if (wide) 10 else 14
        val rowMod = if (wide) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth()
        val arrange = if (wide) Arrangement.spacedBy(6.dp) else Arrangement.SpaceEvenly
        Row(rowMod, horizontalArrangement = arrange, verticalAlignment = Alignment.Bottom) {
            weeks.forEachIndexed { i, w ->
                val dim = selected != null && selected != i
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { onSelect(i) }.testTag("bar-$i")
                        .background(if (selected == i) PusatColors.orangeTint else Color.Transparent)
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .semantics { contentDescription = "${w.label} ${tipAmount(bucketValue(w, mode), mode)}" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(Modifier.height(CHART_H.dp), verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        when (mode) {
                            FlowMode.Keluar -> {
                                Bar(w.previous, max, PusatColors.graySand.copy(alpha = 0.6f), dim, barWidth)
                                Bar(w.current, max, PusatColors.orangeMain, dim, barWidth)
                            }
                            FlowMode.Masuk -> {
                                Bar(w.previousIncome, max, PusatColors.graySand.copy(alpha = 0.6f), dim, barWidth)
                                Bar(w.income, max, PusatColors.statusOk, dim, barWidth)
                            }
                            FlowMode.Selisih -> {
                                Bar(w.income, max, PusatColors.statusOk, dim, barWidth)
                                Bar(w.current, max, PusatColors.orangeMain, dim, barWidth)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(w.label, style = MaterialTheme.typography.labelSmall,
                        color = if (selected == i) PusatColors.orangeDeep else PusatColors.textMuted)
                }
            }
        }
    }
}

private fun tipAmount(v: Long, mode: FlowMode): String = when {
    mode == FlowMode.Masuk -> "+" + formatRupiah(v)
    mode == FlowMode.Selisih && v > 0 -> "+" + formatRupiah(v)
    else -> formatRupiah(v)
}

@Composable
private fun Bar(value: Long, max: Long, color: Color, dim: Boolean, barWidthDp: Int = 14) {
    val target = (CHART_H * value / max).coerceAtLeast(if (value > 0) 4f else 2f)
    val reducedMotion = LocalReducedMotion.current
    val h = if (reducedMotion) {
        target
    } else {
        animateFloatAsState(target, tween(300), label = "bar").value
    }
    val alpha = if (dim) 0.35f else 1f
    Box(Modifier.width(barWidthDp.dp).height(h.dp).clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
        .background((if (value > 0) color else color.copy(alpha = 0.3f)).let { it.copy(alpha = it.alpha * alpha) }))
}
