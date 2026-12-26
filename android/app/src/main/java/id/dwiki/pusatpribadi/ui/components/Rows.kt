package id.dwiki.pusatpribadi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import java.time.Instant
import java.time.ZoneId

private val WIB: ZoneId = ZoneId.of("Asia/Jakarta")

/** Small rounded label (shared by Tugas and Duit). */
@Composable
fun Chip(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Box(modifier.background(bg, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) {
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = PusatColors.orangeDeep,
                modifier = Modifier.clickable(onClick = onAction).padding(4.dp))
        }
    }
}

fun timeLabel(iso: String): String = runCatching {
    val t = Instant.parse(iso).atZone(WIB)
    "%02d.%02d".format(t.hour, t.minute)
}.getOrDefault("")

/** Figma "Baris transaksi v2": dot, name, detail line, signed amount. */
@Composable
fun TransactionRow(tx: TransactionDto, onClick: () -> Unit) {
    val time = timeLabel(tx.occurredAt)
    val (amountText, amountColor, dot) = when (tx.kind) {
        "income" -> Triple("+" + formatRupiah(tx.amountIdr), PusatColors.statusOk, PusatColors.statusOk)
        "transfer" -> Triple(formatRupiah(tx.amountIdr), PusatColors.textMuted, PusatColors.grayStone)
        "investment" -> Triple((if (tx.direction == "in") "+" else "") + formatRupiah(if (tx.direction == "in") tx.amountIdr else -tx.amountIdr),
            PusatColors.textInk, PusatColors.orangeDeep)
        else -> Triple(formatRupiah(-tx.amountIdr), PusatColors.textInk, PusatColors.orangeMain)
    }
    val detail = when (tx.kind) {
        "transfer" -> tx.toWallet?.let { to ->
            val fee = tx.toAmountIdr?.let { tx.amountIdr - it }?.takeIf { it > 0 }
            "${tx.wallet} → $to" + (fee?.let { " · biaya ${formatRupiah(it)}" } ?: "")
        } ?: "${tx.wallet} · pindah dompet"
        else -> listOfNotNull(tx.category, tx.wallet).joinToString(" · ")
    }
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    Row(
        Modifier
            .fillMaxWidth()
            .sharedCardBounds("tx-card-${tx.id}")
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isSiluet) {
            val (icon, wellBg, wellTint) = when (tx.kind) {
                "income" -> Triple(Icons.Outlined.ArrowDownward, PusatColors.statusOkTint, PusatColors.statusOk)
                "transfer" -> Triple(Icons.Outlined.SwapHoriz, PusatColors.bgSunken, PusatColors.textMuted)
                "investment" -> Triple(Icons.AutoMirrored.Outlined.TrendingUp, PusatColors.orangeTint, PusatColors.orangeDeep)
                else -> Triple(Icons.Outlined.ArrowUpward, PusatColors.orangeTint, PusatColors.orangeDeep)
            }
            Box(
                modifier = Modifier.size(38.dp).background(wellBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = wellTint, modifier = Modifier.size(18.dp))
            }
        } else {
            Box(Modifier.size(10.dp).background(dot, CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (tx.kind == "transfer" && tx.toWallet != null) (tx.note ?: "Transfer") else tx.counterparty ?: tx.category ?: tx.wallet, style = MaterialTheme.typography.bodyLarge,
                color = PusatColors.textInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(amountText, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = amountColor)
            if (time.isNotEmpty()) Text(time, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
        }
    }
}
