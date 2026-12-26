package id.dwiki.pusatpribadi.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

fun budgetArcDescription(usedPct: Double?, elapsedPct: Double): String =
    if (usedPct == null) "Belum ada budget"
    else "Terpakai ${usedPct.roundToInt()} persen dari budget, waktu ${elapsedPct.roundToInt()} persen"

/**
 * Half circle = the budget (spec 2026-12-12 §7). Segments fill [usedPct] of the arc in their shares; a white tick
 * marks how much of the period has gone. Without a budget the segments span the whole arc (category shares).
 */
@Composable
fun BudgetArc(
    segments: List<ArcSegment>,
    usedPct: Double?,
    elapsedPct: Double,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 264.dp,
    center: @Composable () -> Unit,
) {
    val onHero = PusatColors.textOnHero
    Box(
        modifier.widthIn(max = maxWidth).fillMaxWidth().aspectRatio(2f)
            .semantics { contentDescription = budgetArcDescription(usedPct, elapsedPct) },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(2f)) {
            val outer = size.width / 2f
            val stroke = outer * 0.14f
            val r = outer - stroke / 2
            val topLeft = Offset(size.width / 2 - r, size.height - r)
            val arcSize = Size(r * 2, r * 2)
            drawArc(onHero.copy(alpha = 0.10f), 180f, 180f, false, topLeft, arcSize, style = Stroke(stroke))
            val total = segments.sumOf { it.share.toDouble() }.toFloat()
            val span = 180f * ((usedPct ?: 100.0).coerceIn(0.0, 100.0) / 100.0).toFloat()
            if (total > 0f && span > 0f) {
                var start = 180f
                segments.forEach { s ->
                    val sweep = span * s.share / total
                    drawArc(s.color, start, (sweep - 1f).coerceAtLeast(0.5f), false, topLeft, arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Butt))
                    start += sweep
                }
            }
            if (usedPct != null) {
                val a = Math.toRadians(180.0 + 180.0 * elapsedPct.coerceIn(0.0, 100.0) / 100.0)
                val c = Offset(size.width / 2, size.height)
                val inner = r - stroke * 0.8f
                val outerR = r + stroke * 0.8f
                drawLine(onHero, c + Offset((inner * cos(a)).toFloat(), (inner * sin(a)).toFloat()),
                    c + Offset((outerR * cos(a)).toFloat(), (outerR * sin(a)).toFloat()), strokeWidth = 3.dp.toPx())
            }
        }
        Box(Modifier.padding(bottom = 4.dp)) { center() }
    }
}
