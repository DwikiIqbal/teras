package id.dwiki.pusatpribadi.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * Interactive 2D HSV Color Box (Saturation × Value Canvas + Hue slider + 12 swatches + HEX input
 * + live WCAG contrast badge). Zero third-party dependencies.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorBoxPicker(
    selectedHex: String,
    onHexChanged: (String) -> Unit,
    surfaceForContrast: Color = PusatColors.bgSurface,
    showHexField: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val parsed = parseHexColor(selectedHex)
    val initialHsv = remember(selectedHex) { parsed?.let { colorToHsv(it) } ?: Triple(20f, 0.75f, 0.91f) }
    var hue by remember { mutableFloatStateOf(initialHsv.first) }
    var sat by remember { mutableFloatStateOf(initialHsv.second) }
    var value by remember { mutableFloatStateOf(initialHsv.third) }
    var hexDraft by remember(selectedHex) { mutableStateOf(selectedHex.uppercase(Locale.US)) }

    LaunchedEffect(selectedHex) {
        parseHexColor(selectedHex)?.let { c ->
            val (h, s, v) = colorToHsv(c)
            if (s > 0.02f) hue = h
            sat = s
            value = v
        }
    }

    fun emitHsv(h: Float, s: Float, v: Float) {
        hue = h.coerceIn(0f, 360f)
        sat = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        val hex = hsvToHex(hue, sat, value)
        hexDraft = hex
        onHexChanged(hex)
    }

    val pureHueColor = remember(hue) { parseHexColor(hsvToHex(hue, 1f, 1f)) ?: Color(0xFFE8743B) }
    val currentColor = parseHexColor(hexDraft) ?: pureHueColor
    val ratio = contrastRatio(currentColor, surfaceForContrast)
    val wcagLabel = when {
        ratio >= 7.0 -> "AAA ${String.format(Locale.US, "%.1f", ratio)}:1"
        ratio >= 4.5 -> "AA ${String.format(Locale.US, "%.1f", ratio)}:1"
        else -> "Auto-adjust ${String.format(Locale.US, "%.1f", ratio)}:1"
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 2D Saturation (X) × Value (Y) draggable color box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(16.dp))
                .semantics { contentDescription = "Kotak warna 2D (saturasi dan kecerahan)" }
                .testTag("color-box-sv")
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val s = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (1f - pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        emitHsv(hue, s, v)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val s = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (1f - change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        emitHsv(hue, s, v)
                    }
                },
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor)))
                drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val cx = (sat * size.width).coerceIn(0f, size.width)
                val cy = ((1f - value) * size.height).coerceIn(0f, size.height)
                drawCircle(color = Color.Black.copy(alpha = 0.45f), radius = 11.dp.toPx(), center = Offset(cx, cy), style = Stroke(3.dp.toPx()))
                drawCircle(color = Color.White, radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.5.dp.toPx()))
            }
        }

        // Hue rainbow strip + slider
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Rona (Hue)", style = MaterialTheme.typography.labelMedium, color = PusatColors.textMuted)
                Text("${hue.toInt()}°", style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
                                Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
                            ),
                        ),
                    ),
            )
            Slider(
                value = hue,
                onValueChange = { emitHsv(it, sat, value) },
                valueRange = 0f..360f,
                colors = SliderDefaults.colors(
                    thumbColor = pureHueColor,
                    activeTrackColor = pureHueColor,
                    inactiveTrackColor = PusatColors.bgSunken,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Rona warna" },
            )
        }

        // 12 curated quick swatches (40dp tactile circles)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PICKER_SWATCHES.forEach { hex ->
                val isSelected = hexDraft.equals(hex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(parseHexColor(hex) ?: Color.Gray)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) PusatColors.textInk else PusatColors.lineSoft,
                            shape = CircleShape,
                        )
                        .clickable(role = Role.Button, onClickLabel = "Pilih $hex") {
                            parseHexColor(hex)?.let { c ->
                                val (h, s, v) = colorToHsv(c)
                                emitHsv(h, s, v)
                            }
                        }
                        .semantics { contentDescription = "Warna $hex" }
                        .testTag("swatch-$hex"),
                )
            }
        }

        // Preview + HEX input + WCAG contrast badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(currentColor)
                    .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(10.dp)),
            )
            if (showHexField) {
                OutlinedTextField(
                    value = hexDraft,
                    onValueChange = { input ->
                        hexDraft = input.uppercase(Locale.US)
                        parseHexColor(input)?.let { c ->
                            val (h, s, v) = colorToHsv(c)
                            hue = h; sat = s; value = v
                            onHexChanged(hsvToHex(h, s, v))
                        }
                    },
                    label = { Text("HEX") },
                    singleLine = true,
                    isError = parseHexColor(hexDraft) == null,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    hexDraft,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = PusatColors.textInk,
                    modifier = Modifier.weight(1f),
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (ratio >= 4.5) PusatColors.statusOkTint else PusatColors.orangeTint)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    wcagLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ratio >= 4.5) PusatColors.statusOk else PusatColors.orangeDeep,
                )
            }
        }
    }
}
