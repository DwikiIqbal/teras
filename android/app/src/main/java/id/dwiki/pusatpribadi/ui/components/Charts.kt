package id.dwiki.pusatpribadi.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlin.math.roundToInt

data class ArcSegment(val label: String, val share: Float, val color: Color)

private const val GAP_RAD = 0.035f
private const val INNER_RATIO = 0.84f

/** Upper half-ring; each segment is one category's share of spending (Figma "half-sun"). */
@Composable
fun ArcGauge(segments: List<ArcSegment>, modifier: Modifier = Modifier, center: @Composable () -> Unit) {
    val description = segments.joinToString(", ") { "${it.label} ${it.share.roundToInt()} persen" }
    val trackColor = PusatColors.textOnHero.copy(alpha = 0.08f)
    // Capped so the half-sun stays a gauge in landscape or on tablets instead of filling the screen.
    Box(modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(2f).semantics { contentDescription = description },
        contentAlignment = Alignment.BottomCenter) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(2f)) {
            val outer = size.width / 2f
            val stroke = outer * (1 - INNER_RATIO)
            val r = outer - stroke / 2
            val topLeft = Offset(size.width / 2 - r, size.height - r)
            val arcSize = Size(r * 2, r * 2)
            drawArc(trackColor, 180f, 180f, false, topLeft, arcSize,
                style = Stroke(stroke))
            val total = segments.sumOf { it.share.toDouble() }.toFloat().takeIf { it > 0 } ?: return@Canvas
            val gapDeg = Math.toDegrees(GAP_RAD.toDouble()).toFloat()
            var start = 180f
            segments.forEach { s ->
                val sweep = 180f * s.share / total
                drawArc(s.color, start + gapDeg / 2, (sweep - gapDeg).coerceAtLeast(0.5f), false, topLeft, arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Butt))
                start += sweep
            }
        }
        Box(Modifier.padding(bottom = 4.dp)) { center() }
    }
}

/** One 12dp bar split into parts (share, colour) with 3dp gaps. */
@Composable
fun StackedBar(parts: List<Pair<Float, Color>>, modifier: Modifier = Modifier) {
    val total = parts.sumOf { it.first.toDouble() }.toFloat().takeIf { it > 0 } ?: 1f
    Row(modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        parts.filter { it.first > 0 }.forEach { (share, color) ->
            Box(Modifier.weight(share / total).height(12.dp).clip(RoundedCornerShape(6.dp)).background(color))
        }
    }
}

data class BarPair(val label: String, val current: Long, val previous: Long)

/** Week-by-week pairs: previous in sand, current in orange (Figma "PairedBars"). */
@Composable
fun PairedBars(weeks: List<BarPair>, modifier: Modifier = Modifier) {
    val max = weeks.maxOfOrNull { maxOf(it.current, it.previous) }?.takeIf { it > 0 } ?: 1L
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
        weeks.forEach { w ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.height(96.dp), verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Bar(w.previous, max, PusatColors.graySand)
                    Bar(w.current, max, PusatColors.orangeMain)
                }
                Spacer(Modifier.height(6.dp))
                Text(w.label, style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
            }
        }
    }
}

@Composable
private fun Bar(value: Long, max: Long, color: Color) {
    val h = (96f * value / max).coerceAtLeast(if (value > 0) 4f else 2f)
    Box(Modifier.width(16.dp).height(h.dp).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
        .background(if (value > 0) color else color.copy(alpha = 0.3f)))
}

/** Two concentric progress rings (goals): 112dp outer, 82dp inner. Fractions 0..1+, capped at a full turn. */
@Composable
fun GoalRings(outer: Float, inner: Float, outerColor: Color, innerColor: Color, modifier: Modifier = Modifier) {
    val trackColor = PusatColors.bgSunken
    Canvas(modifier.size(112.dp)) {
        val stroke = 10.dp.toPx()
        fun ring(diameter: Float, fraction: Float, color: Color) {
            val r = diameter / 2 - stroke / 2
            val tl = Offset(center.x - r, center.y - r)
            val sz = Size(r * 2, r * 2)
            drawArc(trackColor, 0f, 360f, false, tl, sz, style = Stroke(stroke))
            drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        ring(size.minDimension, outer, outerColor)
        ring(82.dp.toPx(), inner, innerColor)
    }
}
