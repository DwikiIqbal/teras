package id.dwiki.pusatpribadi.ui.akses

import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.ScanSummaryDto
import id.dwiki.pusatpribadi.scan.ScanFolder
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Quick-access card styles on Ringkasan (spec 2026-12-12 scan dokumen). Default B. */
enum class AksesStyle(val id: String, val label: String) {
    A("A", "Dua ubin"),
    B("B", "Kartu gelap + folder"),
    C("C", "Deret ubin kecil"),
    D("D", "Bento + scan terakhir"),
    E("E", "Meja kerja");

    companion object {
        fun fromId(id: String?): AksesStyle = entries.firstOrNull { it.id == id } ?: B
    }
}

private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("id-ID"))

/** "2 jam lalu", "baru saja", "3 hari lalu", else "12 Des". */
fun agoText(iso: String, now: Instant): String = runCatching {
    val t = OffsetDateTime.parse(iso).toInstant()
    val m = Duration.between(t, now).toMinutes()
    when {
        m < 1 -> "baru saja"
        m < 60 -> "$m menit lalu"
        m < 24 * 60 -> "${m / 60} jam lalu"
        m < 7 * 24 * 60 -> "${m / (24 * 60)} hari lalu"
        else -> t.atZone(ZoneId.of("Asia/Jakarta")).format(SHORT)
    }
}.getOrDefault("")

private fun total(s: ScanSummaryDto?) = s?.counts?.values?.sum() ?: 0
private fun docsText(s: ScanSummaryDto?) = total(s).let { if (it == 0) "Belum ada dokumen" else "$it dokumen" }

// ---- silhouettes (drawn, so they scale with the tile) ----

/** Phone-style document scanner: page with text lines, corner brackets and a scan beam. */
@Composable
fun ScannerSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val page = Size(w * 0.56f, h * 0.7f)
    val tl = Offset((w - page.width) / 2, (h - page.height) / 2)
    drawRoundRect(color, tl, page, CornerRadius(w * 0.04f))
    repeat(4) { i ->
        val y = tl.y + page.height * (0.22f + i * 0.16f)
        drawLine(Color.Black.copy(alpha = 0.18f), Offset(tl.x + page.width * 0.15f, y),
            Offset(tl.x + page.width * (if (i == 3) 0.55f else 0.85f), y), strokeWidth = h * 0.035f, cap = StrokeCap.Round)
    }
    val stroke = Stroke(width = w * 0.05f, cap = StrokeCap.Round)
    val k = w * 0.13f; val pad = w * 0.06f
    val l = tl.x - pad; val r = tl.x + page.width + pad; val t = tl.y - pad; val b = tl.y + page.height + pad
    fun corner(x: Float, y: Float, dx: Float, dy: Float) {
        drawPath(Path().apply { moveTo(x, y + dy * k); lineTo(x, y); lineTo(x + dx * k, y) }, color, style = stroke)
    }
    corner(l, t, 1f, 1f); corner(r, t, -1f, 1f); corner(l, b, 1f, -1f); corner(r, b, -1f, -1f)
    drawLine(color, Offset(l - pad * 0.5f, h * 0.5f), Offset(r + pad * 0.5f, h * 0.5f), strokeWidth = h * 0.04f, cap = StrokeCap.Round)
}

/** Filing cabinet with three drawers. */
@Composable
fun CabinetSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val body = Size(w * 0.6f, h * 0.8f)
    val tl = Offset((w - body.width) / 2, (h - body.height) / 2)
    drawRoundRect(color, tl, body, CornerRadius(w * 0.05f))
    repeat(3) { i ->
        val dh = body.height / 3
        val top = tl.y + dh * i + dh * 0.14f
        drawRoundRect(Color.Black.copy(alpha = 0.16f), Offset(tl.x + body.width * 0.1f, top),
            Size(body.width * 0.8f, dh * 0.72f), CornerRadius(w * 0.03f), style = Stroke(width = w * 0.025f))
        drawRoundRect(Color.Black.copy(alpha = 0.22f), Offset(tl.x + body.width * 0.38f, top + dh * 0.28f),
            Size(body.width * 0.24f, dh * 0.12f), CornerRadius(w * 0.02f))
    }
}

/** A folder with a tab. */
@Composable
fun FolderSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) { folder(color) }

/** A notepad / Keep sticky note with lines and a folded corner. */
@Composable
fun NoteSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val padX = w * 0.16f; val padY = h * 0.14f
    val right = w - padX; val bottom = h - padY
    val fold = w * 0.2f
    drawPath(Path().apply {
        moveTo(padX, padY)
        lineTo(right, padY)
        lineTo(right, bottom - fold)
        lineTo(right - fold, bottom)
        lineTo(padX, bottom)
        close()
    }, color)
    drawPath(Path().apply {
        moveTo(right - fold, bottom - fold)
        lineTo(right, bottom - fold)
        lineTo(right - fold, bottom)
        close()
    }, Color.Black.copy(alpha = 0.18f))
    val lineColor = Color.Black.copy(alpha = 0.18f)
    repeat(3) { i ->
        val y = padY + (bottom - padY) * (0.28f + i * 0.2f)
        val endX = padX + (right - padX) * (if (i == 2) 0.56f else 0.8f)
        drawLine(lineColor, Offset(padX + (right - padX) * 0.18f, y), Offset(endX, y),
            strokeWidth = h * 0.04f, cap = StrokeCap.Round)
    }
}

private fun DrawScope.folder(color: Color) {
    val w = size.width; val h = size.height
    val top = h * 0.25f
    drawPath(Path().apply {
        moveTo(w * 0.1f, top); lineTo(w * 0.38f, top); lineTo(w * 0.46f, top + h * 0.09f); lineTo(w * 0.9f, top + h * 0.09f)
        lineTo(w * 0.9f, h * 0.82f); lineTo(w * 0.1f, h * 0.82f); close()
    }, color)
    drawRect(Color.Black.copy(alpha = 0.12f), Offset(w * 0.1f, top + h * 0.17f), Size(w * 0.8f, h * 0.025f))
}

/** The desk mockup's scanner: a phone with screen, viewfinder corners, scan beam and home button (viewBox 120). */
@Composable
fun PhoneScannerSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val u = size.minDimension / 120f
    fun r(x: Float, y: Float, w: Float, h: Float, rad: Float, c: Color) =
        drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(rad * u))
    val shade = Color.Black.copy(alpha = 0.35f)
    r(28f, 10f, 64f, 100f, 12f, color)
    r(36f, 24f, 48f, 62f, 3f, shade)
    val stroke = Stroke(width = 4f * u)
    listOf(
        listOf(34f to 30f, 34f to 22f, 42f to 22f), listOf(86f to 30f, 86f to 22f, 78f to 22f),
        listOf(34f to 80f, 34f to 88f, 42f to 88f), listOf(86f to 80f, 86f to 88f, 78f to 88f),
    ).forEach { pts ->
        drawPath(Path().apply {
            moveTo(pts[0].first * u, pts[0].second * u)
            pts.drop(1).forEach { (x, y) -> lineTo(x * u, y * u) }
        }, color, style = stroke)
    }
    r(22f, 52f, 76f, 5f, 2.5f, color)
    drawCircle(shade, 5f * u, Offset(60f * u, 98f * u))
}

/** The desk mockup's filing cabinet: three drawers with handles (viewBox 120). */
@Composable
fun FilingCabinetSilhouette(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val u = size.minDimension / 120f
    fun r(x: Float, y: Float, w: Float, h: Float, rad: Float, c: Color) =
        drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(rad * u))
    val shade = Color.Black.copy(alpha = 0.3f)
    r(18f, 14f, 84f, 96f, 8f, color)
    r(26f, 22f, 68f, 24f, 4f, shade)
    r(26f, 52f, 68f, 24f, 4f, shade)
    r(26f, 82f, 68f, 22f, 4f, shade)
    r(50f, 31f, 20f, 5f, 2.5f, color)
    r(50f, 61f, 20f, 5f, 2.5f, color)
    r(50f, 90f, 20f, 5f, 2.5f, color)
}

// ---- building blocks ----

@Composable
private fun Tile(bg: Color, onClick: () -> Unit, modifier: Modifier = Modifier, silhouette: @Composable BoxScope.() -> Unit,
                 content: @Composable () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(22.dp)).background(bg).clickable(onClick = onClick)) {
        silhouette()
        Column(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
private fun TileText(title: String, sub: String?, color: Color) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = color)
    sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = color.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

private fun Modifier.corner(size: Dp) = this.size(size)

@Composable
private fun BoxScope.Sil(kind: Int, color: Color, size: Dp, alpha: Float = 0.22f) {
    val m = Modifier.align(Alignment.BottomEnd).padding(end = 0.dp).corner(size)
    val c = color.copy(alpha = alpha)
    when (kind) {
        0 -> ScannerSilhouette(c, m)
        1 -> CabinetSilhouette(c, m)
        2 -> FolderSilhouette(c, m)
        else -> NoteSilhouette(c, m)
    }
}

/**
 * The quick-access card: open the scanner, the archive (null) / one folder, or Google Keep notes.
 * [now] is injectable for the "2 jam lalu" text.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AksesCepat(style: AksesStyle, summary: ScanSummaryDto?, onScan: () -> Unit, onOpenFolder: (String?) -> Unit,
               onOpenKeep: () -> Unit = {}, now: Instant = Instant.now(), modifier: Modifier = Modifier) {
    val ink = PusatColors.textInk
    val onDark = PusatColors.textOnHero
    val onAccent = MaterialTheme.colorScheme.onSecondary
    val deskDash = PusatColors.textOnHeroMuted.copy(alpha = 0.35f)
    when (style) {
        AksesStyle.A -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(PusatColors.orangeMain, onScan, Modifier.weight(1f).height(104.dp), { Sil(0, onAccent, 76.dp, 0.3f) }) {
                TileText("Scan", "foto dokumen", onAccent)
            }
            Tile(PusatColors.bgSurface, { onOpenFolder(null) }, Modifier.weight(1f).height(104.dp), { Sil(1, PusatColors.orangeDeep, 76.dp) }) {
                TileText("Arsip", docsText(summary), ink)
            }
            Tile(PusatColors.orangeTint, onOpenKeep, Modifier.weight(1f).height(104.dp), { Sil(3, PusatColors.orangeDeep, 72.dp, 0.24f) }) {
                TileText("Catatan", "Teks & daftar", PusatColors.orangeDeep)
            }
        }

        AksesStyle.B -> Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(PusatColors.bgHero).clickable(onClick = onScan)) {
                Sil(0, PusatColors.orangePeach, 120.dp, 0.25f)
                Column(Modifier.padding(16.dp)) {
                    TileText("Scan dokumen", "Tugas, berkas kirim, apa aja", onDark)
                    Spacer(Modifier.height(12.dp))
                    Text("Mulai scan", color = onAccent, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(PusatColors.orangeMain)
                            .clickable(onClick = onScan).padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(PusatColors.orangeTint).clickable(onClick = onOpenKeep)
                    .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    NoteSilhouette(PusatColors.orangeDeep, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Catatan", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = PusatColors.orangeDeep)
                }
                ScanFolder.entries.forEach { f ->
                    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(PusatColors.bgSurface).clickable { onOpenFolder(f.id) }
                        .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        FolderSilhouette(PusatColors.orangeMain, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${f.label} · ${summary?.counts?.get(f.id) ?: 0}", style = MaterialTheme.typography.labelMedium, color = ink)
                    }
                }
            }
        }

        AksesStyle.C -> LazyRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Tile(PusatColors.orangeMain, onScan, Modifier.size(84.dp, 96.dp), { Sil(0, onAccent, 60.dp, 0.32f) }) {
                    Text("Scan", color = onAccent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            item {
                Tile(PusatColors.bgHero, onOpenKeep, Modifier.size(84.dp, 96.dp), { Sil(3, PusatColors.orangePeach, 56.dp, 0.28f) }) {
                    Text("Catatan", color = onDark, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text("Keep", color = PusatColors.textOnHeroMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(ScanFolder.entries) { f ->
                Tile(PusatColors.orangeTint, { onOpenFolder(f.id) }, Modifier.size(84.dp, 96.dp), { Sil(2, PusatColors.orangeDeep, 60.dp, 0.25f) }) {
                    Text(f.label, color = PusatColors.orangeDeep, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text("${summary?.counts?.get(f.id) ?: 0}", color = PusatColors.orangeDeep, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Tile(PusatColors.bgSurface, { onOpenFolder(null) }, Modifier.size(84.dp, 96.dp), { Sil(1, PusatColors.orangeDeep, 60.dp) }) {
                    Text("Arsip", color = ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text("${total(summary)}", color = PusatColors.textMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        AksesStyle.D -> Row(modifier.fillMaxWidth().height(184.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(PusatColors.orangeMain, onScan, Modifier.fillMaxWidth().weight(1.25f), { Sil(0, onAccent, 80.dp, 0.3f) }) {
                    TileText("Scan", "foto & simpan", onAccent)
                }
                Tile(PusatColors.bgHero, onOpenKeep, Modifier.fillMaxWidth().weight(0.95f), { Sil(3, PusatColors.orangePeach, 52.dp, 0.26f) }) {
                    TileText("Catatan", "Teks & daftar", onDark)
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(PusatColors.bgSurface, { onOpenFolder(null) }, Modifier.fillMaxWidth().weight(1f), { Sil(1, PusatColors.orangeDeep, 64.dp) }) {
                    TileText("Arsip", docsText(summary), ink)
                }
                val last = summary?.latest
                Tile(PusatColors.orangeTint, { onOpenFolder(last?.folder) }, Modifier.fillMaxWidth().weight(1f), { Sil(2, PusatColors.orangeDeep, 56.dp, 0.18f) }) {
                    Text("Terakhir", style = MaterialTheme.typography.labelSmall, color = PusatColors.orangeDeep)
                    Text(last?.title ?: "Belum ada scan", style = MaterialTheme.typography.titleSmall, color = ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    last?.let {
                        Text("${ScanFolder.fromId(it.folder)?.label ?: it.folder} · ${agoText(it.createdAt, now)}",
                            style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted, maxLines = 1)
                    }
                }
            }
        }

        AksesStyle.E -> Column(modifier.fillMaxWidth()) {
            // one dark "desk" card: phone scanner left, filing cabinet middle, Keep notes right, peach desk edge under it
            Row(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(22.dp)).background(PusatColors.bgHero)) {
                Box(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onScan).drawBehind {
                    drawLine(deskDash, Offset(size.width, 0f), Offset(size.width, size.height),
                        strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                }) {
                    Column(Modifier.padding(12.dp)) { TileText("Scan", "kamera", onDark) }
                    PhoneScannerSilhouette(PusatColors.orangeMain.copy(alpha = 0.9f),
                        Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 6.dp).size(68.dp))
                }
                Box(Modifier.weight(1f).fillMaxHeight().clickable { onOpenFolder(null) }.drawBehind {
                    drawLine(deskDash, Offset(size.width, 0f), Offset(size.width, size.height),
                        strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                }) {
                    Column(Modifier.padding(12.dp)) { TileText("Simpan", "${ScanFolder.entries.size} folder", onDark) }
                    FilingCabinetSilhouette(PusatColors.graySand.copy(alpha = 0.85f),
                        Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 6.dp).size(68.dp))
                }
                Box(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onOpenKeep)) {
                    Column(Modifier.padding(12.dp)) { TileText("Catatan", "Keep", onDark) }
                    NoteSilhouette(PusatColors.orangePeach.copy(alpha = 0.9f),
                        Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 6.dp).size(64.dp))
                }
            }
            Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(6.dp)
                .background(PusatColors.orangePeach, RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp)))
        }
    }
}
