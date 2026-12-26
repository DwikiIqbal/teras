package id.dwiki.pusatpribadi.ui.ringkasan

import id.dwiki.pusatpribadi.data.remote.ScanSummaryDto
import id.dwiki.pusatpribadi.ui.akses.AksesStyle
import id.dwiki.pusatpribadi.ui.akses.AksesCepat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import id.dwiki.pusatpribadi.ui.duit.hero.DuitHero
import id.dwiki.pusatpribadi.ui.duit.hero.HeroStyle
import id.dwiki.pusatpribadi.ui.duit.hero.SwipeHero
import id.dwiki.pusatpribadi.ui.layout.Sections
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.ui.draw.clip
import id.dwiki.pusatpribadi.data.remote.LaptopStatusDto
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.SummaryDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.components.ARC_COLORS
import id.dwiki.pusatpribadi.ui.components.ArcGauge
import id.dwiki.pusatpribadi.ui.components.ArcSegment
import id.dwiki.pusatpribadi.ui.components.Chip
import id.dwiki.pusatpribadi.ui.components.LaptopSilhouette
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.RemoteScreenSilhouette
import id.dwiki.pusatpribadi.ui.components.RollingRupiah
import id.dwiki.pusatpribadi.ui.components.SectionHeader
import id.dwiki.pusatpribadi.ui.components.ServerRackSilhouette
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TransactionRow
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.formatShort
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import id.dwiki.pusatpribadi.ui.tugas.JAKARTA
import java.time.ZonedDateTime

const val OFFLINE_TEXT = "Belum tersambung ke server, data tersimpan di HP"

/** Figma "Ringkasan v2": greeting, hero with the month's half-sun, "Hari ini" panel, last transactions. */
@Composable
fun RingkasanScreen(
    vm: RingkasanViewModel,
    onOpenDuit: () -> Unit = {},
    heroStyle: HeroStyle = HeroStyle.J,
    layout: List<String> = Sections.RINGKASAN.map { it.first },
    aksesStyle: AksesStyle = AksesStyle.B,
    scanSummary: ScanSummaryDto? = null,
    onScan: () -> Unit = {},
    onOpenArsip: (String?) -> Unit = {},
    onOpenKeep: () -> Unit = {},
    laptopStatus: LaptopStatusDto = LaptopStatusDto(),
    remoteConnected: Boolean = false,
    onRefreshLaptop: () -> Unit = {},
    onOpenLaptopMonitor: () -> Unit = {},
    onOpenRemoteLaptop: () -> Unit = {},
    heroCollapsed: Boolean = false,
    onToggleHero: (() -> Unit)? = null,
    onOpenServer: () -> Unit = {},
    displayName: String = "Dwiki",
    onAskAgent: ((String) -> Unit)? = null,
    onOpenTugas: () -> Unit,
) {
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onRefreshLaptop()
        onPauseOrDispose { }
    }
    val tugas by vm.tugas.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    val now = ZonedDateTime.now(JAKARTA)
    val shownGreeting = if (displayName.isBlank() || displayName == "Dwiki") ui.greeting else greetingFor(now.hour, displayName)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(shownGreeting, style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
                    Text(ui.dateLabel, style = MaterialTheme.typography.bodyMedium, color = PusatColors.textMuted)
                }
                if (isSiluet && onAskAgent != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(PusatColors.orangeTint)
                            .border(1.dp, PusatColors.orangePeach.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                            .clickable {
                                val s = ui.summary.data
                                val t = tugas
                                val prompt = buildString {
                                    append("Buat briefing singkat hari ini (${ui.dateLabel}) berdasarkan kondisi Teras berikut:\n")
                                    s?.let {
                                        append("- Pengeluaran bulan ini: ${formatRupiah(it.spent)}")
                                        it.budget?.let { b ->
                                            val pct = b.usedPct?.toInt()
                                            val amt = b.amount?.let(::formatRupiah)
                                            if (pct != null && amt != null) append(" ($pct% dari budget $amt)")
                                        }
                                        append(", minggu ini: ${formatRupiah(it.spentThisWeek)}.\n")
                                    }
                                    t?.let {
                                        append("- Tugas terbuka: ${it.openCount}")
                                        if (it.nearest.isNotEmpty()) {
                                            append(" (terdekat: ${it.nearest.joinToString("; ") { n -> n.title }})")
                                        }
                                        append(".\n")
                                    }
                                    append("- Laptop: ${if (laptopStatus.online) "online (${laptopStatus.sessions.size} sesi)" else "offline"}.\n")
                                    append("Berikan 3 prioritas aksi paling penting hari ini.")
                                }
                                onAskAgent(prompt)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = PusatColors.orangeDeep, modifier = Modifier.size(15.dp))
                        Text("Briefing", style = MaterialTheme.typography.labelMedium, color = PusatColors.orangeDeep)
                    }
                } else if (!isSiluet) {
                    Icon(Icons.Outlined.Notifications, contentDescription = "Notifikasi", tint = PusatColors.textMuted)
                }
            }
        }
        if (ui.offline) {
            item {
                Text(OFFLINE_TEXT, style = MaterialTheme.typography.bodySmall, color = PusatColors.orangeDeep,
                    modifier = Modifier.fillMaxWidth().background(PusatColors.orangeTint, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
        layout.forEachIndexed { idx, id ->
            when (id) {
                "hero" -> item(key = "sec-hero") {
                    val s = ui.summary.data
                    val heroSummary = s?.let {
                        val budgetPct = it.budget?.usedPct?.let { pct -> " · ${pct.toInt()}% budget" }.orEmpty()
                        formatRupiah(it.spent) + budgetPct
                    } ?: if (ui.summary.loading) "Memuat…" else "—"
                    Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                        StaggerItem(idx) {
                            SwipeHero(
                                assets = ui.assets,
                                onOpenAssets = onOpenDuit,
                                collapsed = heroCollapsed,
                                onToggleCollapse = onToggleHero,
                                spendingCollapsedTitle = "Pengeluaran bulan ini",
                                spendingCollapsedSummary = heroSummary,
                            ) {
                                Crossfade(
                                    targetState = s == null || heroStyle == HeroStyle.J,
                                    animationSpec = tween(if (reducedMotion) 0 else 350),
                                    label = "hero",
                                ) { old ->
                                    if (old || s == null) Hero(s, ui.summary.loading, ui.summary.error)
                                    else DuitHero(heroStyle, s, ui.goals, onOpen = onOpenDuit) {
                                        Hero(s, ui.summary.loading, ui.summary.error)
                                    }
                                }
                            }
                        }
                    }
                }
                "akses" -> item(key = "sec-akses") {
                    Column(
                        if (reducedMotion) Modifier else Modifier.animateItem(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StaggerItem(idx) {
                            Crossfade(
                                targetState = aksesStyle,
                                animationSpec = tween(if (reducedMotion) 0 else 350),
                                label = "akses",
                            ) { st ->
                                AksesCepat(st, scanSummary, onScan = onScan, onOpenFolder = onOpenArsip, onOpenKeep = onOpenKeep)
                            }
                        }
                        StaggerItem(idx) {
                            LaptopShortcutRow(
                                laptop = laptopStatus,
                                remoteConnected = remoteConnected,
                                onOpenMonitor = onOpenLaptopMonitor,
                                onOpenRemote = onOpenRemoteLaptop,
                            )
                        }
                    }
                }
                "tugas" -> item(key = "sec-tugas") {
                    Column(
                        if (reducedMotion) Modifier else Modifier.animateItem(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Hari ini", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                        StaggerItem(idx) {
                            OneUiInfoCard(
                                expanded = !tugas?.nearest.isNullOrEmpty(),
                                onClick = onOpenTugas,
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    CardTitle("Tugas")
                                    Spacer(Modifier.weight(1f))
                                    val s = tugas
                                    BodyText(if (s == null) "…" else "${s.openCount} belum beres")
                                }
                                val s = tugas
                                when {
                                    s == null || (!s.loadedOnce && s.loading) -> BodyText("Memuat…")
                                    s.nearest.isEmpty() -> BodyText(s.error ?: "Semua tugas beres.")
                                    else -> s.nearest.forEach { t ->
                                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(t.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                                                color = PusatColors.textInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Spacer(Modifier.width(8.dp))
                                            val chip = dueChip(t.dueAt, now)
                                            if (chip.urgent) Chip(chip.text, PusatColors.orangeTint, PusatColors.orangeDeep)
                                            else Chip(chip.text, PusatColors.bgSunken, PusatColors.textMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                "target" -> item(key = "sec-target") {
                    Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                        StaggerItem(idx) {
                            val g = ui.topGoal
                            OneUiInfoCard(expanded = g != null, onClick = onOpenDuit) {
                                if (g != null) GoalRow(g)
                                else {
                                    CardTitle("Target")
                                    BodyText("Belum ada target. Bisa disembunyikan di Kustomisasi.")
                                }
                            }
                        }
                    }
                }
                "server" -> item(key = "sec-server") {
                    Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                        StaggerItem(idx) {
                            if (isSiluet) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(PusatColors.bgSurface)
                                        .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(22.dp))
                                        .clickable(onClick = onOpenServer),
                                ) {
                                    ServerRackSilhouette(
                                        color = PusatColors.orangeDeep.copy(alpha = 0.16f),
                                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).size(56.dp),
                                    )
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Server", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                                            BodyText("Pantau status, CPU & layanan rumah")
                                        }
                                        Chip("Buka", PusatColors.orangeTint, PusatColors.orangeDeep)
                                    }
                                }
                            } else {
                                OneUiInfoCard(expanded = false, onClick = onOpenServer) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        BodyText("Server", muted = false)
                                        Spacer(Modifier.weight(1f))
                                        BodyText("segera hadir")
                                    }
                                }
                            }
                        }
                    }
                }
                "transaksi" -> item(key = "sec-transaksi") {
                    Column(
                        if (reducedMotion) Modifier else Modifier.animateItem(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SectionHeader("Transaksi terakhir", "Lihat semua", onOpenDuit)
                        StaggerItem(idx) {
                            OneUiInfoCard(expanded = ui.recent.isNotEmpty()) {
                                if (ui.recent.isEmpty()) BodyText("Belum ada transaksi.")
                                ui.recent.forEach { tx -> TransactionRow(tx) { onOpenDuit() } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(s: SummaryDto?, loading: Boolean, error: String?) {
    Column(
        Modifier.fillMaxWidth().background(PusatColors.bgHero, RoundedCornerShape(28.dp)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Pengeluaran bulan ini", style = MaterialTheme.typography.labelLarge, color = PusatColors.textOnHeroMuted,
            modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        val segments = s?.arc.orEmpty().mapIndexed { i, a ->
            ArcSegment(a.name, a.share.toFloat(), ARC_COLORS[i.coerceAtMost(ARC_COLORS.lastIndex)])
        }
        ArcGauge(segments) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (s != null) {
                    RollingRupiah(
                        value = s.spent,
                        style = MaterialTheme.typography.displaySmall,
                        color = PusatColors.textOnHero,
                        format = ::formatRupiah,
                    )
                } else {
                    Text(
                        if (loading) "…" else "—",
                        style = MaterialTheme.typography.displaySmall,
                        color = PusatColors.textOnHero,
                    )
                }
                if (s != null) {
                    Text("Minggu ini ${formatShort(s.spentThisWeek)}", style = MaterialTheme.typography.bodyMedium,
                        color = PusatColors.textOnHeroMuted)
                }
            }
        }
        if (s != null) {
            changeChipText(s.changePct, s.previous.start)?.let { text ->
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.background(PusatColors.textOnHero.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val up = (s.changePct ?: 0.0) >= 0
                    Icon(if (up) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (up) "naik" else "turun",
                        tint = if (up) PusatColors.orangePeach else PusatColors.statusOkTint, modifier = Modifier.size(16.dp))
                    Text(text, style = MaterialTheme.typography.labelMedium, color = PusatColors.textOnHero)
                }
            }
        } else if (error != null && !loading) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = PusatColors.orangePeach)
        }
    }
}

@Composable
private fun GoalRow(g: GoalDto) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BodyText(g.name, muted = false)
        Spacer(Modifier.weight(1f))
        BodyText("${g.status.pct.toInt()}% · ${formatShort(g.status.progressIdr)} / ${formatShort(g.targetIdr)}")
    }
}

@Composable
private fun LaptopShortcutRow(
    laptop: LaptopStatusDto,
    remoteConnected: Boolean,
    onOpenMonitor: () -> Unit,
    onOpenRemote: () -> Unit,
) {
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(PusatColors.bgSurface)
                .then(if (isSiluet) Modifier.border(1.dp, PusatColors.lineSoft, RoundedCornerShape(18.dp)) else Modifier)
                .clickable(onClick = onOpenMonitor),
        ) {
            if (isSiluet) {
                LaptopSilhouette(
                    color = PusatColors.orangeDeep.copy(alpha = 0.14f),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 2.dp).size(48.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.Computer, contentDescription = null, tint = PusatColors.orangeDeep, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("Pantau Laptop", style = MaterialTheme.typography.labelLarge, color = PusatColors.textInk, maxLines = 1)
                    val sub = if (laptop.online) "${laptop.sessions.size} sesi · online" else "Agent 24/7"
                    Text(sub, style = MaterialTheme.typography.labelSmall, color = if (laptop.online) PusatColors.statusOk else PusatColors.textMuted, maxLines = 1)
                }
                if (laptop.online) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(PusatColors.statusOk))
                }
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(if (remoteConnected) PusatColors.bgHero else PusatColors.orangeTint)
                .clickable(onClick = onOpenRemote),
        ) {
            if (isSiluet) {
                RemoteScreenSilhouette(
                    color = (if (remoteConnected) PusatColors.orangePeach else PusatColors.orangeDeep).copy(alpha = 0.18f),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 2.dp).size(48.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Outlined.DesktopWindows,
                    contentDescription = null,
                    tint = if (remoteConnected) PusatColors.orangeMain else PusatColors.orangeDeep,
                    modifier = Modifier.size(20.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        "Remote Layar",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (remoteConnected) PusatColors.textOnHero else PusatColors.orangeDeep,
                        maxLines = 1,
                    )
                    Text(
                        when {
                            remoteConnected -> "Terhubung · buka"
                            laptop.vncReady -> "Siap konek"
                            else -> "Laptop offline"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (remoteConnected) PusatColors.orangePeach else PusatColors.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
