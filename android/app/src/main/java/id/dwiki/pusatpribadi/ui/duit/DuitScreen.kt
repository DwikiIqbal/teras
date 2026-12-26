package id.dwiki.pusatpribadi.ui.duit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.Period
import id.dwiki.pusatpribadi.data.remote.CategoryShare
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.InvestmentsDto
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.components.ARC_COLORS
import id.dwiki.pusatpribadi.ui.components.ChoiceChip
import id.dwiki.pusatpribadi.ui.components.GoalRings
import id.dwiki.pusatpribadi.ui.components.InboxCheckSilhouette
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.OneUiInfoCard
import id.dwiki.pusatpribadi.ui.components.PortfolioSilhouette
import id.dwiki.pusatpribadi.ui.components.RollingRupiah
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.SectionHeader
import id.dwiki.pusatpribadi.ui.components.Segmented
import id.dwiki.pusatpribadi.ui.components.SmoothExpand
import id.dwiki.pusatpribadi.ui.components.StackedBar
import id.dwiki.pusatpribadi.ui.components.StaggerItem
import id.dwiki.pusatpribadi.ui.components.TargetRingsSilhouette
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.TransactionRow
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.formatShort
import id.dwiki.pusatpribadi.ui.components.pressScale
import id.dwiki.pusatpribadi.ui.duit.hero.DuitHero
import id.dwiki.pusatpribadi.ui.duit.hero.HeroStyle
import id.dwiki.pusatpribadi.ui.duit.hero.SwipeHero
import id.dwiki.pusatpribadi.ui.layout.Sections
import id.dwiki.pusatpribadi.ui.ringkasan.OFFLINE_TEXT
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import java.time.LocalDate

/** Figma "Duit v2". Navigation targets (detail, category, review, goals, quick entry) are passed in. */
@Composable
fun DuitScreen(
    vm: DuitViewModel,
    onAdd: () -> Unit = {},
    onOpenTx: (TransactionDto) -> Unit = {},
    onOpenCategory: (String) -> Unit = {},
    onOpenReview: () -> Unit = {},
    onOpenGoals: () -> Unit = {},
    onOpenInvestasi: () -> Unit = {},
    heroStyle: HeroStyle = HeroStyle.J,
    assetCollapsed: Boolean = false,
    onToggleAssets: () -> Unit = {},
    heroCollapsed: Boolean = false,
    onToggleHero: (() -> Unit)? = null,
    onAskAgent: ((String) -> Unit)? = null,
    layout: List<String> = Sections.DUIT.map { it.first },
) {
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    var kindFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val searching = ui.query.isNotBlank()
    val rawTx = if (searching) ui.searchResults.orEmpty() else ui.transactions
    val filteredTx = remember(rawTx, kindFilter, isSiluet) {
        if (!isSiluet || kindFilter == null) rawTx else rawTx.filter { it.kind == kindFilter }
    }
    val days = groupByDay(filteredTx, vm.nowTime())
    val multiMonth = remember(days) { days.map { it.monthKey }.distinct().size > 1 }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("duit-list"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Segmented(
                    options = listOf(Period.WEEK to "Minggu", Period.MONTH to "Bulan", Period.YEAR to "Tahun"),
                    selected = ui.period,
                    onSelect = vm::setPeriod,
                )
            }
            item {
                PeriodNavigator(
                    label = periodLabel(ui.period, ui.anchor),
                    isCurrent = ui.isCurrent,
                    onPrev = vm::prevPeriod,
                    onNext = vm::nextPeriod,
                    onToday = vm::goToday,
                )
            }
            if (ui.offline) {
                item {
                    Text(OFFLINE_TEXT, style = MaterialTheme.typography.bodySmall, color = PusatColors.orangeDeep,
                        modifier = Modifier.fillMaxWidth().background(PusatColors.orangeTint, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            if (isSiluet && onAskAgent != null && ui.summary.data != null) {
                item(key = "duit-ask-agent") {
                    val s = ui.summary.data!!
                    val pLabel = periodLabel(ui.period, ui.anchor)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(PusatColors.bgSurface)
                            .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(16.dp))
                            .clickable {
                                val topCats = s.categories.take(4).joinToString(", ") { c ->
                                    "${c.name} ${formatRupiah(c.amount)} (${c.share.toInt()}%)"
                                }
                                val prompt = buildString {
                                    append("Analisis kondisi keuangan saya untuk periode $pLabel:\n")
                                    append("- Pengeluaran: ${formatRupiah(s.spent)}, Pemasukan: ${formatRupiah(s.income)}, Selisih: ${formatRupiah(s.net)}.\n")
                                    if (topCats.isNotBlank()) append("- Kategori teratas: $topCats.\n")
                                    s.budget?.let { b ->
                                        val amt = b.amount?.let(::formatRupiah)
                                        val pct = b.usedPct?.toInt()
                                        if (amt != null && pct != null) {
                                            append("- Budget: $amt, terpakai $pct% (pace: ${b.pace}).\n")
                                        }
                                    }
                                    append("Soroti pos paling boros dan berikan 2-3 saran praktis yang realistis.")
                                }
                                onAskAgent(prompt)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = PusatColors.orangeDeep, modifier = Modifier.size(18.dp))
                        Text(
                            "Analisis periode ini di Agent",
                            style = MaterialTheme.typography.labelLarge,
                            color = PusatColors.textInk,
                            modifier = Modifier.weight(1f),
                        )
                        Text("Tanya ›", style = MaterialTheme.typography.labelMedium, color = PusatColors.orangeDeep)
                    }
                }
            }
            if (ui.reviewCount > 0) {
                item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(PusatColors.orangeTint)
                            .then(if (isSiluet) Modifier.border(1.dp, PusatColors.orangePeach.copy(alpha = 0.6f), RoundedCornerShape(18.dp)) else Modifier)
                            .clickable(onClick = onOpenReview),
                    ) {
                        if (isSiluet) {
                            InboxCheckSilhouette(
                                color = PusatColors.orangeDeep.copy(alpha = 0.16f),
                                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 52.dp).size(40.dp),
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Perlu dicek (${ui.reviewCount})", style = MaterialTheme.typography.labelLarge,
                                color = PusatColors.orangeDeep, modifier = Modifier.weight(1f))
                            Text("Buka", style = MaterialTheme.typography.labelLarge, color = PusatColors.orangeDeep)
                        }
                    }
                }
            }
            layout.forEachIndexed { idx, id ->
                when (id) {
                    "hero" -> {
                        item(key = "sec-hero") {
                            val s = ui.summary.data
                            val modeTitle = when (ui.mode) {
                                FlowMode.Keluar -> "Pengeluaran"
                                FlowMode.Masuk -> "Pemasukan"
                                FlowMode.Selisih -> "Selisih"
                            }
                            val collapsedSummary = s?.let {
                                val amt = when (ui.mode) {
                                    FlowMode.Keluar -> formatRupiah(it.spent)
                                    FlowMode.Masuk -> "+" + formatRupiah(it.income)
                                    FlowMode.Selisih -> bigAmount(FlowMode.Selisih, it.net)
                                }
                                "$amt · ${periodLabel(ui.period, ui.anchor)}"
                            } ?: if (ui.summary.loading) "Memuat…" else "—"
                            val lightCard = s == null || heroStyle == HeroStyle.J
                            Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                                StaggerItem(idx) {
                                    SwipeHero(
                                        assets = ui.assets,
                                        onOpenAssets = onToggleAssets,
                                        collapsed = heroCollapsed,
                                        onToggleCollapse = onToggleHero,
                                        spendingCollapsedTitle = modeTitle,
                                        spendingCollapsedSummary = collapsedSummary,
                                        lightSpendingCard = lightCard,
                                    ) {
                                        Crossfade(
                                            targetState = lightCard,
                                            animationSpec = tween(if (reducedMotion) 0 else 250),
                                            label = "hero",
                                        ) { flow ->
                                            if (flow || s == null) FlowCard(ui, vm, onOpenTx)
                                            else DuitHero(heroStyle, s, ui.goals, onOpen = onOpenGoals) { FlowCard(ui, vm, onOpenTx) }
                                        }
                                    }
                                }
                            }
                        }
                        if (ui.period == Period.YEAR && ui.summary.data?.weeks?.isNotEmpty() == true) {
                            item(key = "sec-year-months") {
                                Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                                    StaggerItem(idx + 1) {
                                        YearlyMonthsCard(
                                            ui = ui,
                                            showChart = heroStyle != HeroStyle.J || heroCollapsed,
                                            onSelectBucket = { idxBucket, start, end -> vm.selectBucket(idxBucket, start, end) },
                                            onOpenTx = onOpenTx,
                                            onOpenMonth = vm::openMonth,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    "kategori" -> ui.summary.data?.let { s ->
                        when (ui.mode) {
                            FlowMode.Keluar -> s.categories
                            FlowMode.Masuk -> s.incomeCategories
                            FlowMode.Selisih -> emptyList()
                        }
                    }?.takeIf { it.isNotEmpty() }?.let { cats ->
                        item(key = "sec-kategori") {
                            Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                                StaggerItem(idx) {
                                    CategoryCard(cats, ui, vm::toggleCategory, onOpenCategory, onOpenTx)
                                }
                            }
                        }
                    }
                    "target" -> item(key = "sec-target") {
                        Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                            StaggerItem(idx) {
                                if (ui.goals.isNotEmpty()) GoalCard(ui.goals, onOpenGoals)
                                else OneUiInfoCard(expanded = false, onClick = onOpenGoals) {
                                    CardTitle("Target")
                                    BodyText("Belum ada target. Ketuk untuk menambah.")
                                }
                            }
                        }
                    }
                    "investasi" -> ui.investments?.let { inv ->
                        item(key = "sec-investasi") {
                            Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                                StaggerItem(idx) { InvestasiCard(inv, onOpenInvestasi) }
                            }
                        }
                    }
                    "aset" -> ui.assets?.takeIf { it.items.isNotEmpty() }?.let { a ->
                        item(key = "sec-aset") {
                            Box(if (reducedMotion) Modifier else Modifier.animateItem()) {
                                StaggerItem(idx) {
                                    AssetCard(a, assetCollapsed, onToggle = onToggleAssets, onSetBalance = vm::setAssetBalance)
                                }
                            }
                        }
                    }
                    "transaksi" -> {
                        item(key = "sec-transaksi") { Box(if (reducedMotion) Modifier else Modifier.animateItem()) { SectionHeader("Transaksi") } }
                        item(key = "tx-search") {
                            OutlinedTextField(
                                value = ui.query,
                                onValueChange = vm::search,
                                modifier = Modifier.fillMaxWidth().testTag("tx-search"),
                                shape = if (isSiluet) RoundedCornerShape(16.dp) else RoundedCornerShape(4.dp),
                                singleLine = true,
                                placeholder = { Text("Cari transaksi") },
                                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searching) IconButton(onClick = { vm.search("") }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Hapus pencarian")
                                    }
                                },
                            )
                        }
                        if (isSiluet) {
                            item(key = "tx-kind-filter") {
                                val filters = listOf(
                                    null to "Semua",
                                    "spending" to "Keluar",
                                    "income" to "Masuk",
                                    "transfer" to "Transfer",
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(filters) { (kind, label) ->
                                        val active = kindFilter == kind
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(if (active) PusatColors.orangeTint else PusatColors.bgSurface)
                                                .border(1.dp, if (active) PusatColors.orangeMain else PusatColors.lineSoft, RoundedCornerShape(14.dp))
                                                .clickable { kindFilter = kind }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text(
                                                label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (active) PusatColors.orangeDeep else PusatColors.textMuted,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (days.isEmpty()) item(key = "tx-empty") {
                            OneUiInfoCard(expanded = false) {
                                BodyText(if (searching) (if (ui.searchResults == null) "Mencari…" else "Tidak ada yang cocok.") else "Belum ada transaksi.")
                            }
                        }
                        var prevMonthKey: String? = null
                        days.forEach { g ->
                            if (multiMonth && g.monthKey.isNotEmpty() && g.monthKey != prevMonthKey) {
                                prevMonthKey = g.monthKey
                                item(key = "month-${g.monthKey}") {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp, bottom = 2.dp)
                                            .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                                    ) {
                                        Text(
                                            text = g.monthKey,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = PusatColors.orangeDeep,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(PusatColors.orangeTint)
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            } else if (prevMonthKey == null && g.monthKey.isNotEmpty()) {
                                prevMonthKey = g.monthKey
                            }
                            item(key = "day-${g.monthKey}-${g.label}") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                        .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        g.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = PusatColors.textMuted,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (g.income > 0) {
                                            Text(
                                                "+${formatRupiah(g.income)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = PusatColors.statusOk,
                                            )
                                        }
                                        if (g.total > 0) {
                                            Text(
                                                formatRupiah(-g.total),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = PusatColors.textMuted,
                                            )
                                        }
                                    }
                                }
                            }
                            items(g.items, key = { "tx-${it.id}" }) { tx ->
                                Box(if (reducedMotion) Modifier else Modifier.animateItem()) { TransactionRow(tx) { onOpenTx(tx) } }
                            }
                        }
                        if (ui.canLoadMore && !searching) {
                            item(key = "tx-more") {
                                TextButton(onClick = vm::loadMore, enabled = !ui.loadingMore) {
                                    Text(if (ui.loadingMore) "Memuat…" else "Muat lebih banyak")
                                }
                            }
                        }
                    }
                }
            }
            ui.message?.let { m -> item { Text(m, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) } }
        }
        FloatingActionButton(
            onClick = onAdd,
            containerColor = PusatColors.orangeDeep,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Outlined.Add, contentDescription = "Catat transaksi") }
    }
}

@Composable
private fun PeriodNavigator(
    label: String,
    isCurrent: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PusatColors.bgSurface)
            .then(if (isSiluet) Modifier.border(1.dp, PusatColors.lineSoft, RoundedCornerShape(16.dp)) else Modifier)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrev) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Periode sebelumnya", tint = PusatColors.textInk)
        }
        AnimatedContent(
            targetState = label,
            modifier = Modifier.weight(1f),
            label = "periodNav",
            transitionSpec = {
                if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                else fadeIn(TerasMotion.SnappySpring) togetherWith fadeOut(TerasMotion.SnappySpring)
            },
        ) { shownLabel ->
            Text(
                text = shownLabel,
                style = MaterialTheme.typography.titleMedium,
                color = PusatColors.textInk,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!isCurrent) ChoiceChip("Hari ini", false, onToday)
        IconButton(onClick = onNext, enabled = !isCurrent) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Periode berikutnya",
                tint = if (isCurrent) PusatColors.graySand else PusatColors.textInk,
            )
        }
    }
}

@Composable
private fun YearlyMonthsCard(
    ui: DuitUi,
    showChart: Boolean,
    onSelectBucket: (Int, String, String) -> Unit,
    onOpenTx: (TransactionDto) -> Unit,
    onOpenMonth: (Int, Int) -> Unit,
) {
    val weeks = ui.summary.data?.weeks.orEmpty()
    val nonEmpty = weeks.filter { it.current > 0 || it.income > 0 }.reversed()
    OneUiInfoCard(expanded = ui.selectedBucket != null) {
        CardTitle("Ringkasan per bulan")
        if (showChart && weeks.isNotEmpty() && !bucketEmpty(weeks, ui.mode)) {
            FlowChart(weeks, ui.mode, ui.selectedBucket, { i -> onSelectBucket(i, weeks[i].start, weeks[i].end) })
            SmoothExpand(expanded = ui.selectedBucket != null) {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when {
                        ui.bucketTx.loading -> BodyText("Memuat…")
                        ui.bucketTx.error != null -> Text(ui.bucketTx.error, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall)
                        ui.bucketTx.data.isNullOrEmpty() -> BodyText("Tidak ada transaksi di bulan ini.")
                        else -> ui.bucketTx.data.forEach { tx -> TransactionRow(tx) { onOpenTx(tx) } }
                    }
                }
            }
        }
        if (nonEmpty.isEmpty()) {
            BodyText("Belum ada transaksi tahun ini.")
        } else {
            nonEmpty.forEachIndexed { idx, w ->
                if (idx > 0) HorizontalDivider(color = PusatColors.lineSoft)
                val parsed = runCatching { LocalDate.parse(w.start) }.getOrNull()
                val title = parsed?.let { MONTH_NAMES[it.monthValue - 1] } ?: w.label
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = parsed != null) {
                            parsed?.let { onOpenMonth(it.year, it.monthValue) }
                        }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = PusatColors.textInk,
                        modifier = Modifier.weight(1f),
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        if (w.income > 0) {
                            Text(
                                text = "+${formatRupiah(w.income)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = PusatColors.statusOk,
                            )
                        }
                        if (w.current > 0) {
                            Text(
                                text = formatRupiah(-w.current),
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
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = PusatColors.textMuted)
    }
}

private fun bigAmount(mode: FlowMode, v: Long): String = when {
    mode == FlowMode.Masuk -> "+" + formatRupiah(v)
    mode == FlowMode.Selisih && v > 0 -> "+" + formatRupiah(v)
    else -> formatRupiah(v)
}

/** Flow switcher, swipeable period card, animated total and the tappable chart. */
@Composable
private fun FlowCard(ui: DuitUi, vm: DuitViewModel, onOpenTx: (TransactionDto) -> Unit) {
    val s = ui.summary.data
    var drag by remember { mutableFloatStateOf(0f) }
    OneUiInfoCard(
        expanded = true,
        modifier = Modifier.pointerInput(ui.period) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (drag > SWIPE) vm.prevPeriod() else if (drag < -SWIPE) vm.nextPeriod()
                    drag = 0f
                },
                onDragCancel = { drag = 0f },
            ) { _, dx -> drag += dx }
        },
    ) {
        Segmented(FlowMode.entries.map { it to it.label }, ui.mode, vm::setMode)
        Spacer(Modifier.height(4.dp))
        val span = when (ui.period) {
            Period.WEEK -> "minggu ini"
            Period.MONTH -> "bulan ini"
            Period.YEAR -> "tahun ini"
        }
        BodyText(when (ui.mode) {
            FlowMode.Keluar -> "Pengeluaran"
            FlowMode.Masuk -> "Pemasukan"
            FlowMode.Selisih -> "Masuk dikurangi keluar"
        } + if (ui.isCurrent) " $span" else "")
        if (s == null) {
            Text(if (ui.summary.loading) "…" else "—", style = MaterialTheme.typography.displaySmall, color = PusatColors.textInk)
            ui.summary.error?.takeIf { !ui.summary.loading }?.let {
                Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall)
            }
            return@OneUiInfoCard
        }
        val value = when (ui.mode) {
            FlowMode.Keluar -> s.spent
            FlowMode.Masuk -> s.income
            FlowMode.Selisih -> s.net
        }
        val color = when {
            ui.mode == FlowMode.Masuk -> PusatColors.statusOk
            ui.mode == FlowMode.Selisih && value > 0 -> PusatColors.orangeDeep
            else -> PusatColors.textInk
        }
        RollingRupiah(value, MaterialTheme.typography.displaySmall, color) { bigAmount(ui.mode, it) }
        when (ui.mode) {
            FlowMode.Keluar -> ChangePill(changeLine(s.changePct, s.previous.start, ui.period), upIsGood = false, pct = s.changePct)
            FlowMode.Masuk -> ChangePill(changeLine(s.incomeChangePct, s.previous.start, ui.period), upIsGood = true, pct = s.incomeChangePct)
            FlowMode.Selisih -> BodyText("Masuk +${formatRupiah(s.income)} · keluar ${formatRupiah(s.spent)}")
        }
        if (s.weeks.isNotEmpty() && bucketEmpty(s.weeks, ui.mode)) {
            BodyText(when (ui.mode) {
                FlowMode.Keluar -> "Belum ada pengeluaran di periode ini."
                FlowMode.Masuk -> "Belum ada pemasukan di periode ini."
                FlowMode.Selisih -> "Belum ada transaksi di periode ini."
            })
        } else if (s.weeks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowChart(s.weeks, ui.mode, ui.selectedBucket, { i -> vm.selectBucket(i, s.weeks[i].start, s.weeks[i].end) })
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                when (ui.mode) {
                    FlowMode.Selisih -> {
                        Legend(PusatColors.statusOk, "Masuk")
                        Legend(PusatColors.orangeMain, "Keluar")
                    }
                    else -> {
                        val activeColor = if (ui.mode == FlowMode.Masuk) PusatColors.statusOk else PusatColors.orangeMain
                        val curLabel = when (ui.period) {
                            Period.WEEK -> "Minggu ini"
                            Period.MONTH -> "Bulan ini"
                            Period.YEAR -> "Tahun ini"
                        }
                        val prevLabel = when (ui.period) {
                            Period.WEEK -> "Minggu sebelumnya"
                            Period.MONTH -> "Bulan sebelumnya"
                            Period.YEAR -> "Tahun lalu"
                        }
                        Legend(activeColor, curLabel)
                        Legend(PusatColors.graySand, prevLabel)
                    }
                }
            }
        }
        SmoothExpand(expanded = ui.selectedBucket != null) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    ui.bucketTx.loading -> BodyText("Memuat…")
                    ui.bucketTx.error != null -> Text(ui.bucketTx.error, color = PusatColors.statusAlert,
                        style = MaterialTheme.typography.bodySmall)
                    ui.bucketTx.data.isNullOrEmpty() -> BodyText("Tidak ada transaksi di sini.")
                    else -> ui.bucketTx.data.forEach { tx -> TransactionRow(tx) { onOpenTx(tx) } }
                }
            }
        }
    }
}

private const val SWIPE = 120f

@Composable
private fun ChangePill(line: String?, upIsGood: Boolean, pct: Double?) {
    line ?: return
    val up = (pct ?: 0.0) > 0
    val good = up == upIsGood
    Text(
        line, style = MaterialTheme.typography.labelMedium,
        color = if (good) PusatColors.statusOk else PusatColors.orangeDeep,
        modifier = Modifier.background(if (good) PusatColors.statusOkTint else PusatColors.orangeTint, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

@Composable
private fun CategoryCard(
    cats: List<CategoryShare>,
    ui: DuitUi,
    onToggle: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenTx: (TransactionDto) -> Unit,
) {
    val top = cats.take(4)
    val reducedMotion = LocalReducedMotion.current
    OneUiInfoCard(expanded = ui.expandedCategory != null) {
        CardTitle(if (ui.mode == FlowMode.Masuk) "Paling banyak dari mana" else "Paling banyak ke mana")
        StackedBar(top.mapIndexed { i, c -> c.share.toFloat() to ARC_COLORS[i.coerceAtMost(ARC_COLORS.lastIndex)] } +
            listOfNotNull((100f - top.sumOf { it.share }.toFloat()).takeIf { it > 0.5f }?.let { it to PusatColors.bgSunken }))
        top.forEachIndexed { i, c ->
            val open = ui.expandedCategory == c.name
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (reducedMotion) Modifier else Modifier.animateContentSize(TerasMotion.gentleSpring())),
            ) {
                Row(Modifier.fillMaxWidth().pressScale { onToggle(c.name) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(ARC_COLORS[i.coerceAtMost(ARC_COLORS.lastIndex)], CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text(c.name, style = MaterialTheme.typography.bodyLarge, color = PusatColors.textInk, modifier = Modifier.weight(1f))
                    Text("${c.share.toInt()}%", style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
                    Spacer(Modifier.width(10.dp))
                    Text(formatRupiah(c.amount), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                        color = PusatColors.textInk)
                    RotatingChevron(expanded = open)
                }
                SmoothExpand(expanded = open) {
                    Column(Modifier.fillMaxWidth()) {
                        when {
                            ui.categoryTx.loading -> BodyText("Memuat…")
                            ui.categoryTx.data.isNullOrEmpty() -> BodyText("Tidak ada transaksi di periode ini.")
                            else -> ui.categoryTx.data.forEach { tx -> TransactionRow(tx) { onOpenTx(tx) } }
                        }
                        TextButton(onClick = { onOpenCategory(c.name) }) { Text("Lihat semua") }
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalCard(goals: List<GoalDto>, onOpen: () -> Unit) {
    val a = goals[0]
    val b = goals.getOrNull(1)
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    OneUiInfoCard(expanded = true, onClick = onOpen) {
        Box(Modifier.fillMaxWidth()) {
            if (isSiluet) {
                TargetRingsSilhouette(
                    color = PusatColors.orangeDeep.copy(alpha = 0.14f),
                    modifier = Modifier.align(Alignment.TopEnd).size(52.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CardTitle("Target")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GoalRings((a.status.pct / 100).toFloat(), ((b?.status?.pct ?: 0.0) / 100).toFloat(),
                        PusatColors.orangeMain, PusatColors.orangePeach)
                    Spacer(Modifier.width(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOfNotNull(a to PusatColors.orangeMain, b?.let { it to PusatColors.orangePeach }).forEach { (g, color) ->
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(8.dp).background(color, CircleShape))
                                    Spacer(Modifier.width(6.dp))
                                    Text(g.name, style = MaterialTheme.typography.bodyLarge, color = PusatColors.textInk)
                                }
                                BodyText("${formatShort(g.status.progressIdr)} dari ${formatShort(g.targetIdr)} · ${g.status.pct.toInt()}%")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InvestasiCard(inv: InvestmentsDto, onOpen: () -> Unit) {
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    OneUiInfoCard(expanded = true, onClick = onOpen) {
        Box(Modifier.fillMaxWidth()) {
            if (isSiluet) {
                PortfolioSilhouette(
                    color = PusatColors.orangeMain.copy(alpha = 0.14f),
                    modifier = Modifier.align(Alignment.TopEnd).size(52.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CardTitle("Investasi")
                Row(Modifier.fillMaxWidth()) {
                    BodyText("Bibit", muted = false)
                    Spacer(Modifier.weight(1f))
                    BodyText(inv.bibit.balanceIdr?.let(::formatRupiah) ?: "Masuk ${formatRupiah(inv.bibit.netIn)}")
                }
                listOf("Stockbit" to inv.stockbit.netIn, "EmasDigi" to inv.emas.netIn).filter { it.second != 0L }.forEach { (name, v) ->
                    Row(Modifier.fillMaxWidth()) {
                        BodyText(name, muted = false)
                        Spacer(Modifier.weight(1f))
                        BodyText("Masuk ${formatRupiah(v)}")
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    BodyText("Reptil", muted = false)
                    Spacer(Modifier.weight(1f))
                    BodyText("Modal ${formatRupiah(inv.reptile.capitalIn)} · untung ${formatRupiah(inv.reptile.profitReceived)}")
                }
            }
        }
    }
}

private val AS_OF_MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")

/** "11 Des" from the import time (WIB). */
fun asOfLabel(iso: String?): String? = iso?.let {
    runCatching {
        val d = java.time.Instant.parse(it).atZone(java.time.ZoneId.of("Asia/Jakarta")).toLocalDate()
        "${d.dayOfMonth} ${AS_OF_MONTHS[d.monthValue - 1]}"
    }.getOrNull()
}
