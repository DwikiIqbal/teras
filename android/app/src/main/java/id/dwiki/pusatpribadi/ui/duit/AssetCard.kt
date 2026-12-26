package id.dwiki.pusatpribadi.ui.duit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.remote.AssetItemDto
import id.dwiki.pusatpribadi.data.remote.AssetsDto
import id.dwiki.pusatpribadi.quickcard.parseAmountInput
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.RollingRupiah
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.SmoothExpand
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.formatShort
import id.dwiki.pusatpribadi.ui.theme.PusatColors

private fun change(v: Long) = (if (v < 0) "▼" else "▲") + formatShort(kotlin.math.abs(v))

fun assetCollapsedLine(a: AssetsDto): String = "Aset ${formatShort(a.totalIdr)} · ${change(a.changeTodayIdr)} hari ini"

/** Live balances (spec 2026-12-12 §6); collapses smoothly to one line, tap a wallet to correct its balance. */
@Composable
fun AssetCard(a: AssetsDto, collapsed: Boolean, onToggle: () -> Unit, onSetBalance: (String, Long) -> Unit) {
    var editing by remember { mutableStateOf<AssetItemDto?>(null) }
    val reducedMotion = LocalReducedMotion.current
    OneUiInfoCard(
        expanded = !collapsed,
        onClick = onToggle,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                targetState = collapsed,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn(TerasMotion.SnappySpring) togetherWith fadeOut(TerasMotion.SnappySpring)
                },
                label = "assetHeader",
            ) { isCollapsed ->
                if (isCollapsed) {
                    Text(assetCollapsedLine(a), style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                } else {
                    CardTitle("Aset")
                }
            }
            RotatingChevron(
                expanded = !collapsed,
                contentDescription = if (collapsed) "Perbesar aset" else "Perkecil aset",
            )
        }
        SmoothExpand(expanded = !collapsed) {
            Column(Modifier.fillMaxWidth()) {
                RollingRupiah(
                    value = a.totalIdr,
                    style = MaterialTheme.typography.headlineSmall,
                    color = PusatColors.textInk,
                    format = ::formatRupiah,
                )
                BodyText("${change(a.changeTodayIdr)} hari ini")
                Spacer(Modifier.height(6.dp))
                a.items.filter { it.balanceIdr != 0L || it.needsOpening }.forEach { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { editing = item }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BodyText(item.name, muted = false)
                        if (item.needsOpening) {
                            Spacer(Modifier.width(6.dp))
                            Text("Isi saldo", style = MaterialTheme.typography.labelSmall, color = PusatColors.orangeDeep)
                        }
                        Spacer(Modifier.weight(1f))
                        if (item.changeTodayIdr != 0L) {
                            Text(
                                change(item.changeTodayIdr),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.changeTodayIdr > 0) PusatColors.statusOk else PusatColors.textMuted,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            formatRupiah(item.balanceIdr),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (item.balanceIdr < 0) PusatColors.statusAlert else PusatColors.textMuted,
                        )
                    }
                }
            }
        }
    }
    editing?.let { item -> WalletBalanceDialog(item, onDismiss = { editing = null }) { onSetBalance(item.name, it); editing = null } }
}

@Composable
private fun WalletBalanceDialog(item: AssetItemDto, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var text by remember { mutableStateOf("") }
    val v = parseAmountInput(text) ?: text.trim().takeIf { it == "0" }?.let { 0L }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.name) },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, label = { Text("Saldo sekarang") }, singleLine = true)
                BodyText("Selisihnya dicatat sebagai penyesuaian, bukan pengeluaran.")
            }
        },
        confirmButton = { TextButton(onClick = { v?.let(onSave) }, enabled = v != null) { Text("Simpan") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
