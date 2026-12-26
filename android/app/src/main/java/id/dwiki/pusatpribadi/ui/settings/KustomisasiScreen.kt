package id.dwiki.pusatpribadi.ui.settings

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.remote.BudgetDto
import id.dwiki.pusatpribadi.data.remote.CategoryShare
import id.dwiki.pusatpribadi.data.remote.DateRange
import id.dwiki.pusatpribadi.data.remote.DayDto
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.GoalStatusDto
import id.dwiki.pusatpribadi.data.remote.PreviousRange
import id.dwiki.pusatpribadi.data.remote.ScanDto
import id.dwiki.pusatpribadi.data.remote.ScanSummaryDto
import id.dwiki.pusatpribadi.data.remote.SummaryDto
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.capture.Guess
import id.dwiki.pusatpribadi.capture.GuessKind
import id.dwiki.pusatpribadi.quickcard.CardItem
import id.dwiki.pusatpribadi.quickcard.QuickCardHost
import id.dwiki.pusatpribadi.quickcard.parseAmountInput
import id.dwiki.pusatpribadi.ui.server.ServerBentoPreview
import id.dwiki.pusatpribadi.ui.server.ServerRackPreview
import id.dwiki.pusatpribadi.ui.server.ServerRingsPreview
import id.dwiki.pusatpribadi.ui.server.previewStats
import id.dwiki.pusatpribadi.ui.akses.AksesCepat
import id.dwiki.pusatpribadi.ui.akses.AksesStyle
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.components.BarPair
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.PairedBars
import id.dwiki.pusatpribadi.ui.components.Segmented
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.duit.hero.DuitHero
import id.dwiki.pusatpribadi.ui.duit.hero.HeroStyle
import id.dwiki.pusatpribadi.ui.layout.LayoutEntry
import id.dwiki.pusatpribadi.ui.layout.Sections
import id.dwiki.pusatpribadi.ui.layout.moveSection
import id.dwiki.pusatpribadi.ui.layout.parseLayout
import id.dwiki.pusatpribadi.ui.layout.serializeLayout
import id.dwiki.pusatpribadi.ui.layout.toggleSection
import id.dwiki.pusatpribadi.ui.nav.BuiltInModule
import id.dwiki.pusatpribadi.ui.nav.NavConfig
import id.dwiki.pusatpribadi.ui.nav.NavSlot
import id.dwiki.pusatpribadi.ui.theme.ColorBoxPicker
import id.dwiki.pusatpribadi.ui.theme.CustomPaletteConfig
import id.dwiki.pusatpribadi.ui.theme.PresetCategory
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import id.dwiki.pusatpribadi.ui.theme.randomPalette
import id.dwiki.pusatpribadi.ui.theme.LocalCompactDensity
import id.dwiki.pusatpribadi.ui.theme.LocalPusatDark
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import id.dwiki.pusatpribadi.ui.theme.ThemeMode
import id.dwiki.pusatpribadi.ui.theme.ThemePreset
import id.dwiki.pusatpribadi.ui.theme.decodeCustomPaletteConfig
import id.dwiki.pusatpribadi.ui.theme.encodeCustomPaletteConfig
import id.dwiki.pusatpribadi.ui.theme.lowContrastWarnings
import id.dwiki.pusatpribadi.ui.theme.parseHexColor
import id.dwiki.pusatpribadi.ui.theme.presetConfig
import id.dwiki.pusatpribadi.ui.theme.presetPreviewDots
import kotlinx.coroutines.launch

/** Example month so every style previews with realistic data, even before real data loads. */
private val SAMPLE = SummaryDto(
    period = "month", range = DateRange("2026-12-01", "2026-12-12"), spent = 1_840_000, income = 2_500_000,
    spentThisWeek = 310_000, spentToday = 45_000, previous = PreviousRange("2026-11-01", "2026-11-30", 2_900_000),
    categories = listOf(
        CategoryShare("Makan", 820_000, 44.6), CategoryShare("Transport", 410_000, 22.3),
        CategoryShare("Kebutuhan", 380_000, 20.6), CategoryShare("Hiburan", 230_000, 12.5),
    ),
    budget = BudgetDto(amount = 3_000_000, usedPct = 61.3, elapsedPct = 38.7, pace = "kebablasan"),
    days = (1..12).map { DayDto("2026-12-%02d".format(it), listOf(220_000L, 90_000L, 0L, 310_000L)[it % 4]) },
    previousDays = (1..30).map { DayDto("2026-11-%02d".format(it), listOf(120_000L, 75_000L, 140_000L, 50_000L)[it % 4]) },
)

/** Sample limit goals so E and H render real previews in Kustomisasi. */
private val SAMPLE_GOALS = listOf(
    GoalDto(1, "limit", "Batas Makan", 1_000_000, "Makan", null, false, GoalStatusDto(820_000, 1_000_000, 82.0, "near")),
    GoalDto(2, "limit", "Batas Transport", 600_000, "Transport", null, false, GoalStatusDto(410_000, 600_000, 68.3, "ok")),
    GoalDto(3, "limit", "Batas Hiburan", 400_000, "Hiburan", null, false, GoalStatusDto(230_000, 400_000, 57.5, "ok")),
)

private val SAMPLE_SCANS = ScanSummaryDto(
    counts = mapOf("tugas" to 6, "berkas" to 4, "pribadi" to 3, "lainnya" to 1),
    latest = ScanDto(1, "tugas", "Tugas Basis Data", 3, 420_000, java.time.Instant.now().minusSeconds(7200).toString()),
)

/** The four collapsible sections of Kustomisasi; only one is open at a time. */
enum class KustomGroup(val title: String) {
    Tampilan("Tampilan"),
    Navigasi("Navigasi"),
    Susunan("Susunan layar"),
    Gaya("Gaya komponen"),
}

@Composable
private fun KustomGroupHeader(group: KustomGroup, expanded: Boolean, onToggle: () -> Unit) {
    PusatCard(
        Modifier
            .testTag("group-${group.name}")
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onToggle),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                group.title,
                style = MaterialTheme.typography.titleMedium,
                color = PusatColors.textInk,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = if (expanded) "Tutup ${group.title}" else "Buka ${group.title}",
                tint = PusatColors.textMuted,
            )
        }
    }
}

/** Pick the top of Duit (spec 2026-12-12 §7). Default C. */
@Composable
fun KustomisasiScreen(
    settings: SettingsStore,
    onBack: () -> Unit,
    random: kotlin.random.Random = kotlin.random.Random.Default, // tests pass a seeded one
) {
    val scope = rememberCoroutineScope()
    val current by settings.heroStyle.collectAsStateWithLifecycle(initialValue = "C")
    val akses by settings.aksesStyle.collectAsStateWithLifecycle(initialValue = "B")
    val quickStyle by settings.quickCardStyle.collectAsStateWithLifecycle(initialValue = "pil")
    val serverStyle by settings.serverStyle.collectAsStateWithLifecycle(initialValue = "A")
    var replayKey by remember { mutableStateOf(0) }
    var open by rememberSaveable { mutableStateOf<KustomGroup?>(KustomGroup.Tampilan) }
    val themeId by settings.themeMode.collectAsStateWithLifecycle(initialValue = "system")
    val customThemeJson by settings.customThemeJson.collectAsStateWithLifecycle(initialValue = null)
    val uiStyleId by settings.uiStyle.collectAsStateWithLifecycle(initialValue = UiStyle.Siluet.id)
    val compactDensity by settings.compactDensity.collectAsStateWithLifecycle(initialValue = false)
    val effectiveCompact = LocalCompactDensity.current || compactDensity
    val itemSpacing = if (effectiveCompact) 10.dp else 16.dp

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = if (effectiveCompact) 18.dp else 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(itemSpacing),
    ) {
        item {
            TextButton(onClick = onBack) { Text("‹ Pengaturan") }
            Text("Kustomisasi", style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
            BodyText("Atur tema tampilan, palet warna kustom, kepadatan layar, serta gaya kartu.")
        }
        item(key = "group-header-Tampilan") { KustomGroupHeader(KustomGroup.Tampilan, open == KustomGroup.Tampilan) { open = if (open == KustomGroup.Tampilan) null else KustomGroup.Tampilan } }
        if (open == KustomGroup.Tampilan) {
            item {
                PusatCard {
                    CardTitle("Tema tampilan")
                    BodyText("Semua combo warna & Color Box otomatis menyesuaikan mode Terang maupun Gelap.")
                    Segmented(
                        options = ThemeMode.entries.map { it to it.label },
                        selected = ThemeMode.fromId(themeId),
                        onSelect = { mode ->
                            scope.launch {
                                val currentCfg = decodeCustomPaletteConfig(customThemeJson)
                                when (currentCfg?.let { ThemePreset.fromId(it.presetId) }) {
                                    ThemePreset.GelapCharcoal -> settings.setCustomThemeJson(encodeCustomPaletteConfig(presetConfig(ThemePreset.KremElegan)))
                                    ThemePreset.BiruMalam -> settings.setCustomThemeJson(encodeCustomPaletteConfig(presetConfig(ThemePreset.SlateKobalt)))
                                    ThemePreset.Kustom -> settings.setCustomThemeJson(null)
                                    else -> Unit
                                }
                                settings.setThemeMode(mode.id)
                            }
                        },
                    )
                    BodyText("Gaya antarmuka: Siluet Studio (v3) atau Klasik (v2).")
                    Segmented(
                        options = UiStyle.entries.map { it to it.label },
                        selected = UiStyle.fromId(uiStyleId),
                        onSelect = { style -> scope.launch { settings.setUiStyle(style.id) } },
                    )
                }
            }
            item {
                CustomThemeCard(
                    customThemeJson = customThemeJson,
                    compactDensity = effectiveCompact,
                    onSaveConfig = { cfg -> scope.launch { settings.setCustomThemeJson(encodeCustomPaletteConfig(cfg)) } },
                    onResetKrem = {
                        scope.launch {
                            settings.setCustomThemeJson(null)
                            settings.setThemeMode(ThemeMode.Light.id)
                        }
                    },
                    random = random,
                )
            }
            item {
                PusatCard {
                    CardTitle("Kepadatan tampilan")
                    BodyText("Pilih ruang yang lega untuk kenyamanan baca atau padat agar lebih banyak info muat di layar.")
                    Segmented(
                        options = listOf(false to "Lega", true to "Padat"),
                        selected = compactDensity,
                        onSelect = { compact -> scope.launch { settings.setCompactDensity(compact) } },
                    )
                }
            }
        }
        item(key = "group-header-Navigasi") { KustomGroupHeader(KustomGroup.Navigasi, open == KustomGroup.Navigasi) { open = if (open == KustomGroup.Navigasi) null else KustomGroup.Navigasi } }
        if (open == KustomGroup.Navigasi) {
            item { NavBarEditorCard(settings) }
        }
        item(key = "group-header-Susunan") { KustomGroupHeader(KustomGroup.Susunan, open == KustomGroup.Susunan) { open = if (open == KustomGroup.Susunan) null else KustomGroup.Susunan } }
        if (open == KustomGroup.Susunan) {
            item { LayoutEditor("Susun Ringkasan", "ringkasan", Sections.RINGKASAN, settings) }
            item { LayoutEditor("Susun Duit", "duit", Sections.DUIT, settings) }
        }
        item(key = "group-header-Gaya") { KustomGroupHeader(KustomGroup.Gaya, open == KustomGroup.Gaya) { open = if (open == KustomGroup.Gaya) null else KustomGroup.Gaya } }
        if (open == KustomGroup.Gaya) {
            item {
                Text("Gaya akses cepat", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                BodyText("Kartu Scan & Arsip di Ringkasan. Contoh pakai data contoh; bisa diketuk buat dicoba.")
            }
            items(AksesStyle.entries, key = { "akses-${it.id}" }) { style ->
                val pick = { scope.launch { settings.setAksesStyle(style.id) }; Unit }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().clickable(onClick = pick), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = akses == style.id, onClick = pick)
                        Text("${style.id} · ${style.label}", style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    }
                    AksesCepat(style, SAMPLE_SCANS, onScan = pick, onOpenFolder = { pick() })
                }
            }
            item {
                Text("Gaya kartu notifikasi", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                BodyText("Kartu pembayaran yang muncul di atas layar. Contoh bisa diketuk; \"Putar ulang\" mengulang animasinya.")
                TextButton(onClick = { replayKey++ }) { Text("Putar ulang") }
            }
            items(QuickCardStyle.entries, key = { "qc-${it.id}" }) { style ->
                val pick = { scope.launch { settings.setQuickCardStyle(style.id) }; Unit }
                val selected = QuickCardStyle.fromId(quickStyle) == style
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = pick),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = pick)
                        Text(style.label, style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    }
                    PreviewFrame(selected) {
                        key(replayKey) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight()
                                    .heightIn(min = 96.dp)
                                    .animateContentSize()
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(PusatColors.bgSunken)
                                    .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(24.dp))
                                    .padding(8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                QuickCardHost(
                                    item = SAMPLE_CARD, extra = 0, style = style,
                                    onSave = { _, _ -> }, onDismiss = {}, onExited = {},
                                    timeoutMs = null, swipeEnabled = false,
                                )
                            }
                        }
                    }
                }
            }
            item {
                Text("Gaya halaman Server", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                BodyText("Tampilan statistik server. Contoh pakai data contoh.")
            }
            items(ServerStyle.entries, key = { "server-${it.id}" }) { style ->
                val pick = { scope.launch { settings.setServerStyle(style.id) }; Unit }
                val selected = ServerStyle.fromId(serverStyle) == style
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = pick),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = pick)
                        Text("${style.id} · ${style.label}", style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    }
                    PreviewFrame(selected) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(PusatColors.bgSunken)
                                .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(30.dp))
                                .clickable(onClick = pick)
                                .padding(12.dp),
                        ) {
                            val stats = remember { previewStats() }
                            when (style) {
                                ServerStyle.A -> ServerBentoPreview(stats)
                                ServerStyle.B -> ServerRingsPreview(stats)
                                ServerStyle.C -> ServerRackPreview(stats)
                            }
                        }
                    }
                }
            }
            item {
                Text("Gaya kartu pengeluaran", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
                BodyText("Dipakai di Ringkasan dan Duit. Contoh pakai data contoh.")
            }
            items(HeroStyle.entries, key = { "hero-${it.id}" }) { style ->
                val pick = { scope.launch { settings.setHeroStyle(style.id) }; Unit }
                val selected = current == style.id
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = pick),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = pick)
                        Text("${style.id} · ${style.label}", style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    }
                    if (style.needsLimitGoal) {
                        BodyText("Butuh target batas belanja di menu Target; jika belum ada, tampil sebagai Busur budget.")
                    }
                    val frameModifier = if (selected) {
                        Modifier.border(2.dp, PusatColors.orangeMain, RoundedCornerShape(30.dp)).padding(3.dp)
                    } else {
                        Modifier
                    }
                    Box(frameModifier) {
                        if (style == HeroStyle.J) {
                            FlowPreviewCard(onClick = pick)
                        } else {
                            DuitHero(style, SAMPLE, SAMPLE_GOALS, onOpen = pick, flowCard = {})
                        }
                    }
                }
            }
        }
        item { PreferencesSyncCard(settings) }
    }
}

private val SAMPLE_CARD = CardItem(
    "com.shopee.id", "preview", 0L, "Asia/Jakarta", "ShopeePay",
    Guess(25_000, GuessKind.INCOME, null, "Kamu menerima Rp25.000"),
)

/** Selected previews get the same orange frame as the hero previews. */
@Composable
private fun PreviewFrame(selected: Boolean, content: @Composable () -> Unit) {
    val frame = if (selected) {
        Modifier.border(2.dp, PusatColors.orangeMain, RoundedCornerShape(30.dp)).padding(3.dp)
    } else {
        Modifier
    }
    Box(frame.clip(RoundedCornerShape(30.dp))) { content() }
}

@Composable
private fun CustomThemeCard(
    customThemeJson: String?,
    compactDensity: Boolean,
    onSaveConfig: (CustomPaletteConfig) -> Unit,
    onResetKrem: () -> Unit,
    random: kotlin.random.Random,
) {
    val reducedMotion = LocalReducedMotion.current
    val currentDark = LocalPusatDark.current
    val storedConfig = remember(customThemeJson) { decodeCustomPaletteConfig(customThemeJson) }
    val activePreset = remember(storedConfig) {
        val raw = storedConfig?.let { ThemePreset.fromId(it.presetId) } ?: ThemePreset.KremElegan
        when (raw) {
            ThemePreset.GelapCharcoal -> ThemePreset.KremElegan
            ThemePreset.BiruMalam -> ThemePreset.SlateKobalt
            else -> raw
        }
    }
    var selectedCategory by rememberSaveable {
        mutableStateOf(activePreset.category ?: PresetCategory.Editorial)
    }

    var bgInput by remember(storedConfig?.presetId) { mutableStateOf(storedConfig?.bgHex ?: "#F5EFE6") }
    var surfaceInput by remember(storedConfig?.presetId) { mutableStateOf(storedConfig?.surfaceHex ?: "#FFFFFF") }
    var heroInput by remember(storedConfig?.presetId) { mutableStateOf(storedConfig?.heroHex ?: "#2E2925") }
    var accentInput by remember(storedConfig?.presetId) { mutableStateOf(storedConfig?.accentHex ?: "#E8743B") }

    var preview by remember(storedConfig?.presetId) { mutableStateOf<CustomPaletteConfig?>(null) }

    val draftConfig = when (activePreset) {
        ThemePreset.Kustom -> CustomPaletteConfig(
            presetId = ThemePreset.Kustom.id,
            bgHex = bgInput,
            surfaceHex = surfaceInput,
            heroHex = heroInput,
            accentHex = accentInput,
        )
        ThemePreset.AksenBebas -> CustomPaletteConfig(
            presetId = ThemePreset.AksenBebas.id,
            accentHex = accentInput,
        )
        else -> presetConfig(activePreset, dark = currentDark)
    }
    val warnings = remember(draftConfig) { lowContrastWarnings(draftConfig) }
    val cardModifier = if (reducedMotion) Modifier else Modifier.animateContentSize()

    PusatCard(cardModifier) {
        CardTitle("Palet warna")
        BodyText("13 combo warna Light & Dark, atau bebas pilih aksen di Color Box 2D (kontras teks otomatis WCAG ≥ 4.5:1).")

        Segmented(
            options = PresetCategory.entries.map { it to it.label },
            selected = selectedCategory,
            onSelect = { selectedCategory = it },
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ThemePreset.byCategory(selectedCategory).forEach { preset ->
                val selected = activePreset == preset
                val pick = {
                    val cfg = presetConfig(preset, dark = currentDark)
                    bgInput = cfg.bgHex
                    surfaceInput = cfg.surfaceHex
                    heroInput = cfg.heroHex
                    accentInput = cfg.accentHex
                    onSaveConfig(cfg)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) PusatColors.bgSunken else Color.Transparent)
                        .clickable(onClick = pick)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        RadioButton(selected = selected, onClick = pick)
                        Text(preset.label, style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        presetPreviewDots(preset).forEach { color -> ColorSwatchDot(color) }
                    }
                }
            }

            // Custom modes: Color Box (single-accent dual mode) & Kustom (4-slot manual)
            listOf(ThemePreset.AksenBebas, ThemePreset.Kustom).forEach { preset ->
                val selected = activePreset == preset
                val pick = {
                    if (preset == ThemePreset.AksenBebas) {
                        val seedAccent = storedConfig?.accentHex ?: presetConfig(activePreset, currentDark).accentHex
                        accentInput = seedAccent
                        onSaveConfig(CustomPaletteConfig(presetId = ThemePreset.AksenBebas.id, accentHex = seedAccent))
                    } else {
                        val seed = storedConfig ?: presetConfig(activePreset, currentDark)
                        bgInput = seed.bgHex
                        surfaceInput = seed.surfaceHex
                        heroInput = seed.heroHex
                        accentInput = seed.accentHex
                        onSaveConfig(seed.copy(presetId = ThemePreset.Kustom.id))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) PusatColors.bgSunken else Color.Transparent)
                        .clickable(onClick = pick)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        RadioButton(selected = selected, onClick = pick)
                        Text(preset.label, style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    }
                    if (preset == ThemePreset.AksenBebas) {
                        ColorSwatchDot(parseHexColor(accentInput) ?: PusatColors.orangeMain)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(bgInput, surfaceInput, heroInput, accentInput).forEach { hex ->
                                ColorSwatchDot(parseHexColor(hex) ?: PusatColors.graySand)
                            }
                        }
                    }
                }
            }
        }

        if (activePreset == ThemePreset.AksenBebas) {
            ColorBoxPicker(
                selectedHex = accentInput,
                onHexChanged = { hex ->
                    accentInput = hex
                    onSaveConfig(CustomPaletteConfig(presetId = ThemePreset.AksenBebas.id, accentHex = hex))
                },
                surfaceForContrast = PusatColors.bgSurface,
            )
        }

        if (activePreset == ThemePreset.Kustom) {
            fun commitIfValid(bg: String, surface: String, hero: String, accent: String) {
                val next = CustomPaletteConfig(
                    presetId = ThemePreset.Kustom.id,
                    bgHex = bg.trim(),
                    surfaceHex = surface.trim(),
                    heroHex = hero.trim(),
                    accentHex = accent.trim(),
                )
                if (parseHexColor(bg) != null && parseHexColor(surface) != null &&
                    parseHexColor(hero) != null && parseHexColor(accent) != null
                ) {
                    onSaveConfig(next)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HexColorInput("Latar (bg)", bgInput) { v ->
                    bgInput = v
                    commitIfValid(v, surfaceInput, heroInput, accentInput)
                }
                HexColorInput("Kartu (surface)", surfaceInput) { v ->
                    surfaceInput = v
                    commitIfValid(bgInput, v, heroInput, accentInput)
                }
                HexColorInput("Hero", heroInput) { v ->
                    heroInput = v
                    commitIfValid(bgInput, surfaceInput, v, accentInput)
                }
                HexColorInput("Aksen", accentInput) { v ->
                    accentInput = v
                    commitIfValid(bgInput, surfaceInput, heroInput, v)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = {
                        val krem = presetConfig(ThemePreset.KremElegan)
                        bgInput = krem.bgHex
                        surfaceInput = krem.surfaceHex
                        heroInput = krem.heroHex
                        accentInput = krem.accentHex
                        commitIfValid(krem.bgHex, krem.surfaceHex, krem.heroHex, krem.accentHex)
                    },
                    modifier = Modifier.testTag("default-warna"),
                ) { Text("Default") }
                OutlinedButton(
                    onClick = { preview = randomPalette(random) },
                    modifier = Modifier.testTag("acak"),
                ) { Text("Acak") }
            }

            preview?.let { p ->
                AcakPreviewCard(p)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            bgInput = p.bgHex
                            surfaceInput = p.surfaceHex
                            heroInput = p.heroHex
                            accentInput = p.accentHex
                            onSaveConfig(p)
                            preview = null
                        },
                        modifier = Modifier.testTag("terapkan"),
                    ) { Text("Terapkan") }
                    OutlinedButton(
                        onClick = { preview = randomPalette(random) },
                        modifier = Modifier.testTag("acak-lagi"),
                    ) { Text("Acak lagi") }
                    TextButton(
                        onClick = { preview = null },
                        modifier = Modifier.testTag("batal-acak"),
                    ) { Text("Batal") }
                }
            }

            warnings.forEach { warning ->
                Text(
                    text = "⚠ $warning",
                    style = MaterialTheme.typography.bodySmall,
                    color = PusatColors.statusAlert,
                )
            }
        }

        ThemeLivePreview(config = draftConfig, compactDensity = compactDensity)

        OutlinedButton(
            onClick = {
                val krem = presetConfig(ThemePreset.KremElegan)
                bgInput = krem.bgHex
                surfaceInput = krem.surfaceHex
                heroInput = krem.heroHex
                accentInput = krem.accentHex
                onResetKrem()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Reset ke Krem Elegan")
        }
    }
}

@Composable
private fun ColorSwatchDot(color: Color) {
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, PusatColors.lineSoft, CircleShape),
    )
}

@Composable
private fun HexColorInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    val parsed = parseHexColor(value)
    var showPicker by remember { mutableStateOf(false) }
    if (showPicker) {
        ColorPickerDialog(
            label = label,
            current = parsed,
            onPick = { hex ->
                onValueChange(hex)
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(parsed ?: PusatColors.bgSunken)
                .border(1.dp, if (parsed == null) PusatColors.statusAlert else PusatColors.lineSoft, RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = "Pilih warna $label") { showPicker = true }
                .semantics { contentDescription = "Pilih warna $label" },
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = { Text("#F5EFE6") },
            singleLine = true,
            isError = parsed == null,
            supportingText = if (parsed == null) {
                { Text("Gunakan format #RRGGBB") }
            } else {
                null
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ColorPickerDialog(
    label: String,
    current: Color?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialHex = remember(current) {
        current?.let { c ->
            fun ch(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
            String.format(java.util.Locale.US, "#%02X%02X%02X", ch(c.red), ch(c.green), ch(c.blue))
        } ?: "#E8743B"
    }
    var pickedHex by remember(initialHex) { mutableStateOf(initialHex) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Color Box · $label") },
        text = {
            ColorBoxPicker(
                selectedHex = pickedHex,
                onHexChanged = { pickedHex = it },
                surfaceForContrast = PusatColors.bgSurface,
                showHexField = false,
            )
        },
        confirmButton = {
            TextButton(onClick = { onPick(pickedHex) }) { Text("Pakai warna ini") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun AcakPreviewCard(config: CustomPaletteConfig) {
    val bg = parseHexColor(config.bgHex) ?: Color.White
    val surface = parseHexColor(config.surfaceHex) ?: Color.White
    val hero = parseHexColor(config.heroHex) ?: Color.DarkGray
    val accent = parseHexColor(config.accentHex) ?: Color.Gray
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(16.dp))
            .padding(12.dp)
            .semantics { contentDescription = "Pratinjau palet acak" }
            .testTag("acak-preview"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(10.dp)).background(hero))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(surface).padding(10.dp)) {
                Box(
                    Modifier
                        .width(96.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(accent),
                )
            }
        }
    }
}

@Composable
private fun ThemeLivePreview(config: CustomPaletteConfig, compactDensity: Boolean) {
    val isDark = LocalPusatDark.current
    PusatTheme(darkTheme = isDark, customConfig = config, compactDensity = compactDensity) {
        val pad = if (LocalCompactDensity.current) 10.dp else 14.dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(PusatColors.bgCream)
                .border(1.dp, PusatColors.lineSoft, RoundedCornerShape(20.dp))
                .padding(pad),
            verticalArrangement = Arrangement.spacedBy(if (LocalCompactDensity.current) 6.dp else 10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(PusatColors.bgHero)
                    .padding(pad),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Pratinjau langsung", style = MaterialTheme.typography.labelMedium, color = PusatColors.textOnHeroMuted)
                    Text(formatRupiah(1_840_000), style = MaterialTheme.typography.titleMedium, color = PusatColors.textOnHero)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(PusatColors.bgSurface)
                    .padding(pad),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Kartu contoh", style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    Text("Kepadatan ${if (LocalCompactDensity.current) "Padat" else "Lega"}", style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(PusatColors.orangeTint)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Aksen", style = MaterialTheme.typography.labelMedium, color = PusatColors.orangeDeep)
                }
            }
        }
    }
}

@Composable
private fun FlowPreviewCard(onClick: () -> Unit) {
    PusatCard(Modifier.clip(RoundedCornerShape(28.dp)).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Pengeluaran" to true, "Pemasukan" to false, "Selisih" to false).forEach { (label, active) ->
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) PusatColors.bgSunken else PusatColors.bgSurface)
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) PusatColors.textInk else PusatColors.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
        Text(formatRupiah(1_840_000), style = MaterialTheme.typography.headlineSmall, color = PusatColors.textInk)
        PairedBars(
            listOf(
                BarPair("Mg 1", 420_000, 350_000),
                BarPair("Mg 2", 610_000, 480_000),
                BarPair("Mg 3", 500_000, 520_000),
                BarPair("Mg 4", 310_000, 410_000),
            ),
        )
    }
}

/** "Budget bulanan": accepts "3jt" / "3.000.000"; 0 clears it. */
@Composable
fun BudgetSettingCard(repo: DuitRepository) {
    val scope = rememberCoroutineScope()
    var llm by remember { mutableStateOf<Boolean?>(null) }
    var saved by remember { mutableStateOf<Long?>(null) }
    var text by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(repo) {
        repo.appSettings().onSuccess { llm = it.llmEnabled; saved = it.budgetMonthlyIdr }.onFailure { message = it.message }
    }
    val value = parseAmountInput(text) ?: text.trim().takeIf { it == "0" }?.let { 0L }
    PusatCard {
        CardTitle("Budget bulanan")
        BodyText(saved?.takeIf { it > 0 }?.let { "Sekarang ${formatRupiah(it)}" } ?: "Belum diatur")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, label = { Text("mis. 3jt") }, singleLine = true,
                modifier = Modifier.weight(1f))
            TextButton(
                enabled = value != null && llm != null,
                onClick = {
                    scope.launch {
                        repo.setBudget(llm!!, value!!)
                            .onSuccess { saved = it.budgetMonthlyIdr; text = ""; message = null }
                            .onFailure { message = it.message }
                    }
                },
            ) { Text("Simpan") }
        }
        message?.let { Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall) }
    }
}


/** Show/hide and move the sections of one screen; changes apply right away. */
@Composable
private fun LayoutEditor(title: String, screen: String, sections: List<Pair<String, String>>, settings: SettingsStore) {
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    val stored by settings.layout(screen).collectAsStateWithLifecycle(initialValue = null)
    val entries = parseLayout(stored, sections.map { it.first })
    val labels = sections.toMap()
    fun save(l: List<LayoutEntry>) { scope.launch { settings.setLayout(screen, serializeLayout(l)) } }
    PusatCard(if (reducedMotion) Modifier else Modifier.animateContentSize()) {
        CardTitle(title)
        entries.forEachIndexed { i, e ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = e.visible, onCheckedChange = { save(toggleSection(entries, e.id)) })
                Text(labels[e.id] ?: e.id, style = MaterialTheme.typography.bodyMedium,
                    color = if (e.visible) PusatColors.textInk else PusatColors.textMuted,
                    modifier = Modifier.weight(1f).padding(start = 10.dp))
                IconButton(onClick = { save(moveSection(entries, e.id, -1)) }, enabled = i > 0) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Naikkan ${labels[e.id]}")
                }
                IconButton(onClick = { save(moveSection(entries, e.id, 1)) }, enabled = i < entries.lastIndex) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Turunkan ${labels[e.id]}")
                }
            }
        }
    }
}

private data class LaunchableAppItem(val packageName: String, val label: String)

private fun queryAllowedLaunchableApps(context: Context): List<LaunchableAppItem> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val activities = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
    return activities
        .mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (!NavConfig.isAllowedExternalApp(pkg)) return@mapNotNull null
            val label = runCatching { info.loadLabel(pm).toString().trim() }.getOrNull().orEmpty().ifEmpty { pkg }
            LaunchableAppItem(packageName = pkg, label = label)
        }
        .distinctBy { it.packageName.lowercase() }
        .sortedBy { it.label.lowercase() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NavBarEditorCard(settings: SettingsStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    val storedRaw by settings.navConfigJson.collectAsStateWithLifecycle(initialValue = null)
    val slots = remember(storedRaw) { NavConfig.decode(storedRaw) }
    val activeBuiltInIds = remember(slots) {
        slots.mapNotNull { (it as? NavSlot.BuiltIn)?.moduleId }.toSet()
    }
    val inactiveBuiltIns = remember(activeBuiltInIds) {
        BuiltInModule.entries.filter { it.id !in activeBuiltInIds }
    }
    val builtInCount = remember(slots) { slots.count { it is NavSlot.BuiltIn } }

    var showAppPicker by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }

    fun persist(next: List<NavSlot>) {
        scope.launch { settings.setNavConfigJson(NavConfig.encode(next)) }
    }

    PusatCard(if (reducedMotion) Modifier else Modifier.animateContentSize()) {
        CardTitle("Bilah navigasi & pintasan")
        BodyText(
            "Susun 3–5 menu utama di bilah bawah. Jika lebih dari 5 aktif, slot ke-5 otomatis menjadi \"Lainnya\". " +
                "Aplikasi bank & dompet digital diblokir agar Teras tetap 100% read-only.",
        )

        slots.forEachIndexed { idx, slot ->
            val canRemove = slots.size > NavConfig.MIN_BAR_SLOTS &&
                (slot !is NavSlot.BuiltIn || builtInCount > 1)
            val kindLabel = when (slot) {
                is NavSlot.BuiltIn -> "Menu bawaan"
                is NavSlot.ExternalApp -> "Aplikasi · ${slot.packageName}"
                is NavSlot.ExternalUrl -> "Tautan · ${slot.url}"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(slot.label, style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                    Text(kindLabel, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted, maxLines = 1)
                }
                IconButton(
                    enabled = idx > 0,
                    onClick = {
                        val copy = slots.toMutableList()
                        val item = copy.removeAt(idx)
                        copy.add(idx - 1, item)
                        persist(copy)
                    },
                ) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Naikkan ${slot.label}")
                }
                IconButton(
                    enabled = idx < slots.lastIndex,
                    onClick = {
                        val copy = slots.toMutableList()
                        val item = copy.removeAt(idx)
                        copy.add(idx + 1, item)
                        persist(copy)
                    },
                ) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Turunkan ${slot.label}")
                }
                IconButton(
                    enabled = canRemove,
                    onClick = {
                        val copy = slots.toMutableList()
                        copy.removeAt(idx)
                        persist(copy)
                    },
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Hapus ${slot.label}")
                }
            }
        }

        if (inactiveBuiltIns.isNotEmpty()) {
            Text("Tambah menu bawaan", style = MaterialTheme.typography.labelLarge, color = PusatColors.textInk)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                inactiveBuiltIns.forEach { mod ->
                    OutlinedButton(
                        onClick = { persist(slots + NavSlot.BuiltIn(mod.id, mod.label)) },
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" ${mod.label}")
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { showAppPicker = true },
                modifier = Modifier.weight(1f),
            ) {
                Text("Tambah aplikasi")
            }
            OutlinedButton(
                onClick = { showUrlDialog = true },
                modifier = Modifier.weight(1f),
            ) {
                Text("Tambah tautan")
            }
        }

        TextButton(
            onClick = { scope.launch { settings.setNavConfigJson(null) } },
            modifier = Modifier.align(Alignment.End),
        ) {
            Text("Reset bilah bawaan")
        }
    }

    if (showAppPicker) {
        val apps = remember { queryAllowedLaunchableApps(context) }
        var query by remember { mutableStateOf("") }
        val filtered = remember(apps, query) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) apps else apps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        AlertDialog(
            onDismissRequest = { showAppPicker = false },
            title = { Text("Pilih aplikasi (non-keuangan)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Cari aplikasi") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (filtered.isEmpty()) {
                        BodyText("Tidak ada aplikasi yang cocok.")
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                            items(filtered, key = { it.packageName }) { appItem ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (NavConfig.isAllowedExternalApp(appItem.packageName)) {
                                                persist(slots + NavSlot.ExternalApp(appItem.packageName, appItem.label))
                                            }
                                            showAppPicker = false
                                        }
                                        .padding(vertical = 8.dp),
                                ) {
                                    Text(appItem.label, style = MaterialTheme.typography.titleSmall, color = PusatColors.textInk)
                                    Text(appItem.packageName, style = MaterialTheme.typography.bodySmall, color = PusatColors.textMuted)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppPicker = false }) { Text("Tutup") }
            },
        )
    }

    if (showUrlDialog) {
        var labelInput by remember { mutableStateOf("") }
        var urlInput by remember { mutableStateOf("https://") }
        val validUrl = NavConfig.isValidExternalUrl(urlInput)
        val validLabel = labelInput.trim().isNotEmpty()
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Tambah pintasan tautan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("Nama tombol") },
                        placeholder = { Text("mis. Kalender") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("URL") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        isError = urlInput.isNotBlank() && !validUrl,
                        supportingText = if (urlInput.isNotBlank() && !validUrl) {
                            { Text("Harus diawali https:// atau http://") }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = validLabel && validUrl,
                    onClick = {
                        persist(slots + NavSlot.ExternalUrl(urlInput.trim(), labelInput.trim()))
                        showUrlDialog = false
                    },
                ) {
                    Text("Tambah")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun PreferencesSyncCard(settings: SettingsStore) {
    val context = LocalContext.current
    val app = context.applicationContext as? PusatApp
    val scope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    PusatCard {
        CardTitle("Sinkronisasi preferensi")
        BodyText("Simpan tema, kepadatan, susunan layar, dan bilah navigasi ke server agar tetap terjaga saat ganti perangkat.")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                enabled = !syncing && app != null,
                onClick = {
                    val container = app?.container ?: return@Button
                    scope.launch {
                        syncing = true
                        statusMessage = null
                        val api = runCatching { container.api() }.getOrNull()
                        if (api == null) {
                            isError = true
                            statusMessage = "Server belum dikonfigurasi."
                        } else {
                            settings.pushPreferencesToServer(api)
                                .onSuccess {
                                    isError = false
                                    statusMessage = "Preferensi tersimpan di server."
                                }
                                .onFailure { err ->
                                    isError = true
                                    statusMessage = err.message ?: "Gagal menyinkronkan ke server."
                                }
                        }
                        syncing = false
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(if (syncing) "Menyinkronkan…" else "Sinkronkan ke server")
            }
            OutlinedButton(
                enabled = !syncing && app != null,
                onClick = {
                    val container = app?.container ?: return@OutlinedButton
                    scope.launch {
                        syncing = true
                        statusMessage = null
                        val api = runCatching { container.api() }.getOrNull()
                        if (api == null) {
                            isError = true
                            statusMessage = "Server belum dikonfigurasi."
                        } else {
                            settings.pullPreferencesFromServer(api)
                                .onSuccess { applied ->
                                    isError = false
                                    statusMessage = if (applied) {
                                        "Preferensi diterapkan dari server."
                                    } else {
                                        "Belum ada preferensi tersimpan di server."
                                    }
                                }
                                .onFailure { err ->
                                    isError = true
                                    statusMessage = err.message ?: "Gagal mengambil dari server."
                                }
                        }
                        syncing = false
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Ambil dari server")
            }
        }
        statusMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) PusatColors.statusAlert else PusatColors.statusOk,
            )
        }
    }
}
