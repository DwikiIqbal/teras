package id.dwiki.pusatpribadi.ui.investasi

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.Loadable
import id.dwiki.pusatpribadi.data.remote.InvestmentsDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.components.PortfolioSilhouette
import id.dwiki.pusatpribadi.ui.components.RollingRupiah
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.sharedCardBounds
import id.dwiki.pusatpribadi.ui.detail.INVESTMENT_CHOICES
import id.dwiki.pusatpribadi.ui.detail.dateLabel
import id.dwiki.pusatpribadi.ui.entry.EntryTab
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        BodyText(label, muted = false)
        Spacer(Modifier.weight(1f))
        BodyText(value)
    }
}

@Composable
private fun AssetHeader(title: String, subtitle: String?, icon: ImageVector, tint: Color, bg: Color, isSiluet: Boolean) {
    if (!isSiluet) {
        CardTitle(title)
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(38.dp).background(bg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            CardTitle(title)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted) }
        }
    }
}

/** Bibit and the reptile business: balances entered by hand plus tagged wallet movements. */
@Composable
fun InvestasiScreen(repo: DuitRepository, reloadKey: Int, onRecord: (EntryTab) -> Unit) {
    val state by produceState(Loadable<InvestmentsDto>(null, true, null), reloadKey) { repo.investments().collect { value = it } }
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.error?.let { e -> item { Text(e, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) } }
        val inv = state.data
        if (inv == null) {
            item { BodyText(if (state.loading) "Memuat…" else "Belum ada data.") }
            return@LazyColumn
        }
        if (isSiluet) {
            val totalPortfolio = (inv.bibit.balanceIdr ?: inv.bibit.netIn) +
                inv.stockbit.netIn +
                inv.emas.netIn +
                (inv.reptile.stockValue ?: inv.reptile.capitalIn)
            item(key = "inv-hero") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .sharedCardBounds("hero-assets")
                        .clip(RoundedCornerShape(28.dp))
                        .background(PusatColors.bgHero),
                ) {
                    PortfolioSilhouette(
                        color = PusatColors.orangePeach.copy(alpha = 0.22f),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 6.dp).size(92.dp),
                    )
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Estimasi total portofolio", style = MaterialTheme.typography.labelLarge, color = PusatColors.textOnHeroMuted)
                        RollingRupiah(
                            value = totalPortfolio,
                            style = MaterialTheme.typography.displaySmall,
                            color = PusatColors.textOnHero,
                            format = ::formatRupiah,
                        )
                        Text(
                            "Bibit · Stockbit · EmasDigi · Reptil",
                            style = MaterialTheme.typography.bodySmall,
                            color = PusatColors.textOnHeroMuted,
                        )
                    }
                }
            }
        }
        item {
            PusatCard(modifier = if (isSiluet) Modifier else Modifier.sharedCardBounds("hero-assets")) {
                AssetHeader("Bibit", "Reksa dana & tabungan", Icons.Outlined.Savings, PusatColors.statusOk, PusatColors.statusOkTint, isSiluet)
                Line("Saldo", inv.bibit.balanceIdr?.let(::formatRupiah) ?: "belum dicatat")
                inv.bibit.asOf?.let { Line("Per tanggal", it) }
                Line("Setor bersih", formatRupiah(inv.bibit.netIn))
                SecondaryButton("Catat saldo Bibit", onClick = { onRecord(EntryTab.Bibit) })
            }
        }
        item {
            PusatCard {
                AssetHeader("Stockbit", "Saham", Icons.AutoMirrored.Outlined.ShowChart, PusatColors.orangeDeep, PusatColors.orangeTint, isSiluet)
                Line("Setor bersih", formatRupiah(inv.stockbit.netIn))
            }
        }
        item {
            PusatCard {
                AssetHeader("EmasDigi", "Emas digital", Icons.Outlined.WorkspacePremium, PusatColors.orangeDeep, PusatColors.orangeTint, isSiluet)
                Line("Setor bersih", formatRupiah(inv.emas.netIn))
            }
        }
        item {
            PusatCard {
                AssetHeader("Reptil", "Usaha & stok", Icons.Outlined.Pets, PusatColors.textInk, PusatColors.bgSunken, isSiluet)
                Line("Modal masuk", formatRupiah(inv.reptile.capitalIn))
                Line("Bagi hasil diterima", formatRupiah(inv.reptile.profitReceived))
                Line("Nilai stok", inv.reptile.stockValue?.let(::formatRupiah) ?: "belum dicatat")
                SecondaryButton("Catat reptil", onClick = { onRecord(EntryTab.Reptil) })
            }
        }
        item {
            PusatCard {
                CardTitle("Pergerakan")
                if (inv.movements.isEmpty()) BodyText("Belum ada transaksi bertanda investasi.")
                inv.movements.forEachIndexed { idx, m ->
                    if (isSiluet && idx > 0) HorizontalDivider(color = PusatColors.lineSoft)
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                INVESTMENT_CHOICES.firstOrNull { it.first == m.investmentType }?.second ?: (m.counterparty ?: "Investasi"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = PusatColors.textInk,
                            )
                            Text(dateLabel(m.occurredAt), style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
                        }
                        Text(
                            formatRupiah(m.amountIdr),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = PusatColors.textInk,
                        )
                    }
                }
            }
        }
    }
}
