package id.dwiki.pusatpribadi.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * Shared geometric Canvas silhouettes matching AksesCepat's visual language (Siluet Studio).
 * Drawn procedurally so they scale cleanly and adapt automatically to every Light/Dark palette.
 */

/** Open laptop silhouette with terminal cursor lines. */
@Composable
fun LaptopSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val screenW = w * 0.72f; val screenH = h * 0.48f
    val screenLeft = (w - screenW) / 2f; val screenTop = h * 0.16f
    drawRoundRect(color, Offset(screenLeft, screenTop), Size(screenW, screenH), CornerRadius(w * 0.06f))
    val innerShade = Color.Black.copy(alpha = 0.22f)
    drawRoundRect(
        innerShade,
        Offset(screenLeft + screenW * 0.09f, screenTop + screenH * 0.12f),
        Size(screenW * 0.82f, screenH * 0.76f),
        CornerRadius(w * 0.03f),
    )
    // Terminal prompt lines inside screen
    repeat(3) { i ->
        val y = screenTop + screenH * (0.30f + i * 0.19f)
        val endFactor = if (i == 2) 0.48f else 0.72f
        drawLine(
            color,
            Offset(screenLeft + screenW * 0.18f, y),
            Offset(screenLeft + screenW * endFactor, y),
            strokeWidth = h * 0.045f,
            cap = StrokeCap.Round,
        )
    }
    // Base deck
    val deckTop = screenTop + screenH + h * 0.04f
    val deckPath = Path().apply {
        moveTo(w * 0.08f, deckTop)
        lineTo(w * 0.92f, deckTop)
        lineTo(w * 0.98f, deckTop + h * 0.13f)
        lineTo(w * 0.02f, deckTop + h * 0.13f)
        close()
    }
    drawPath(deckPath, color)
}

/** Remote display silhouette with live window panes and pointer cursor. */
@Composable
fun RemoteScreenSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val monW = w * 0.78f; val monH = h * 0.54f
    val left = (w - monW) / 2f; val top = h * 0.14f
    drawRoundRect(color, Offset(left, top), Size(monW, monH), CornerRadius(w * 0.07f))
    val shade = Color.Black.copy(alpha = 0.20f)
    drawRoundRect(shade, Offset(left + monW * 0.09f, top + monH * 0.14f), Size(monW * 0.48f, monH * 0.70f), CornerRadius(w * 0.03f))
    drawRoundRect(shade, Offset(left + monW * 0.62f, top + monH * 0.14f), Size(monW * 0.29f, monH * 0.34f), CornerRadius(w * 0.03f))
    // Cursor arrow triangle
    val cursor = Path().apply {
        moveTo(left + monW * 0.66f, top + monH * 0.58f)
        lineTo(left + monW * 0.66f, top + monH * 0.84f)
        lineTo(left + monW * 0.74f, top + monH * 0.76f)
        lineTo(left + monW * 0.84f, top + monH * 0.76f)
        close()
    }
    drawPath(cursor, Color.White.copy(alpha = 0.75f))
    // Stand + base
    drawRoundRect(color, Offset(w * 0.44f, top + monH + h * 0.02f), Size(w * 0.12f, h * 0.11f), CornerRadius(w * 0.02f))
    drawRoundRect(color, Offset(w * 0.28f, top + monH + h * 0.12f), Size(w * 0.44f, h * 0.07f), CornerRadius(w * 0.03f))
}

/** Three-bay server rack silhouette with status LEDs. */
@Composable
fun ServerRackSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val rackW = w * 0.74f; val bayH = h * 0.22f
    val left = (w - rackW) / 2f
    repeat(3) { i ->
        val top = h * (0.12f + i * 0.28f)
        drawRoundRect(color, Offset(left, top), Size(rackW, bayH), CornerRadius(w * 0.05f))
        drawCircle(Color.Black.copy(alpha = 0.24f), radius = bayH * 0.18f, center = Offset(left + rackW * 0.16f, top + bayH * 0.5f))
        drawLine(
            Color.Black.copy(alpha = 0.22f),
            Offset(left + rackW * 0.34f, top + bayH * 0.5f),
            Offset(left + rackW * 0.82f, top + bayH * 0.5f),
            strokeWidth = bayH * 0.18f,
            cap = StrokeCap.Round,
        )
    }
}

/** Four-point Agent spark inside orbital ring (Agent empty state & header accent). */
@Composable
fun SparkOrbitSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val cx = w / 2f; val cy = h / 2f
    val r = minOf(w, h) * 0.40f
    drawCircle(color.copy(alpha = 0.28f), radius = r, center = Offset(cx, cy), style = Stroke(width = w * 0.03f))
    drawCircle(color.copy(alpha = 0.7f), radius = w * 0.045f, center = Offset(cx + r * 0.78f, cy - r * 0.62f))
    val s = r * 0.68f
    val c = r * 0.20f
    val star = Path().apply {
        moveTo(cx, cy - s)
        quadraticTo(cx + c * 0.4f, cy - c * 0.4f, cx + s, cy)
        quadraticTo(cx + c * 0.4f, cy + c * 0.4f, cx, cy + s)
        quadraticTo(cx - c * 0.4f, cy + c * 0.4f, cx - s, cy)
        quadraticTo(cx - c * 0.4f, cy - c * 0.4f, cx, cy - s)
        close()
    }
    drawPath(star, color)
}

/** Approval shield silhouette with inner check stroke. */
@Composable
fun ShieldSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val shield = Path().apply {
        moveTo(w * 0.50f, h * 0.08f)
        lineTo(w * 0.86f, h * 0.22f)
        lineTo(w * 0.86f, h * 0.50f)
        quadraticTo(w * 0.86f, h * 0.78f, w * 0.50f, h * 0.92f)
        quadraticTo(w * 0.14f, h * 0.78f, w * 0.14f, h * 0.50f)
        lineTo(w * 0.14f, h * 0.22f)
        close()
    }
    drawPath(shield, color)
    val check = Path().apply {
        moveTo(w * 0.34f, h * 0.52f)
        lineTo(w * 0.46f, h * 0.64f)
        lineTo(w * 0.68f, h * 0.38f)
    }
    drawPath(check, Color.Black.copy(alpha = 0.26f), style = Stroke(width = w * 0.075f, cap = StrokeCap.Round))
}

/** Rising portfolio bar chart with smooth trend arc (Investasi hero & Duit Investasi card). */
@Composable
fun PortfolioSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val barW = w * 0.16f
    val heights = listOf(0.28f, 0.44f, 0.38f, 0.64f)
    heights.forEachIndexed { idx, frac ->
        val left = w * (0.10f + idx * 0.21f)
        val bh = h * frac
        drawRoundRect(
            color = color.copy(alpha = if (idx == 3) color.alpha else color.alpha * 0.7f),
            topLeft = Offset(left, h * 0.88f - bh),
            size = Size(barW, bh),
            cornerRadius = CornerRadius(w * 0.04f),
        )
    }
    val trend = Path().apply {
        moveTo(w * 0.14f, h * 0.54f)
        quadraticTo(w * 0.46f, h * 0.40f, w * 0.82f, h * 0.16f)
    }
    drawPath(trend, color, style = Stroke(width = w * 0.055f, cap = StrokeCap.Round))
    drawCircle(color, radius = w * 0.055f, center = Offset(w * 0.82f, h * 0.16f))
}

/** Concentric target rings with crisp bullseye (Target / Goals cards). */
@Composable
fun TargetRingsSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val c = Offset(w * 0.5f, h * 0.5f)
    val r = minOf(w, h) * 0.42f
    drawCircle(color.copy(alpha = color.alpha * 0.55f), radius = r, center = c, style = Stroke(width = w * 0.06f))
    drawCircle(color.copy(alpha = color.alpha * 0.78f), radius = r * 0.64f, center = c, style = Stroke(width = w * 0.06f))
    drawCircle(color, radius = r * 0.28f, center = c)
}

/** Receipt slip with review check mark (Perlu dicek / Review). */
@Composable
fun InboxCheckSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    drawRoundRect(color, Offset(w * 0.18f, h * 0.10f), Size(w * 0.64f, h * 0.80f), CornerRadius(w * 0.08f))
    val shade = Color.Black.copy(alpha = 0.22f)
    drawLine(shade, Offset(w * 0.30f, h * 0.32f), Offset(w * 0.70f, h * 0.32f), strokeWidth = h * 0.05f, cap = StrokeCap.Round)
    drawLine(shade, Offset(w * 0.30f, h * 0.48f), Offset(w * 0.58f, h * 0.48f), strokeWidth = h * 0.05f, cap = StrokeCap.Round)
    val check = Path().apply {
        moveTo(w * 0.36f, h * 0.67f)
        lineTo(w * 0.48f, h * 0.76f)
        lineTo(w * 0.66f, h * 0.58f)
    }
    drawPath(check, shade, style = Stroke(width = w * 0.065f, cap = StrokeCap.Round))
}
