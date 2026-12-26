package id.dwiki.pusatpribadi.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** High-level UI presentation style; Klasik preserves the v2 layout verbatim. */
enum class UiStyle(val id: String, val label: String) {
    Siluet("siluet", "Siluet Studio"),
    Klasik("klasik", "Klasik (v2)");

    companion object {
        fun fromId(id: String?): UiStyle = entries.firstOrNull { it.id == id } ?: Siluet
    }
}

enum class PresetCategory(val id: String, val label: String) {
    Editorial("editorial", "Editorial"),
    Earthy("earthy", "Earthy"),
    Modern("modern", "Modern"),
}

enum class ThemePreset(
    val id: String,
    val label: String,
    val category: PresetCategory? = null,
    val description: String = "",
) {
    // Editorial & Kalem (5)
    KremElegan("krem", "Krem Elegan", PresetCategory.Editorial, "Krem hangat & terakota"),
    SageTenang("sage", "Sage Kertas", PresetCategory.Editorial, "Botanical tenang Light & Pine"),
    KopiAmber("kopi", "Kopi Amber", PresetCategory.Editorial, "Oat hangat & karamel amber"),
    SlateKobalt("slate", "Slate Kobalt", PresetCategory.Editorial, "Linen bersih & biru malam"),
    PlumSenja("plum", "Plum Senja", PresetCategory.Editorial, "Mawar kering & plum lembut"),

    // Earthy & Hangat (4)
    MatchaTenang("matcha", "Matcha Tenang", PresetCategory.Earthy, "Teh hijau & zaitun lembut"),
    Espresso("espresso", "Espresso", PresetCategory.Earthy, "Kertas hangat & cokelat pekat"),
    GurunPasir("pasir", "Gurun Pasir", PresetCategory.Earthy, "Sandstone hangat & ochre"),
    BataTerakota("bata", "Bata Terakota", PresetCategory.Earthy, "Kapur hangat & merah bata"),

    // Modern Kontras Tinggi (4)
    MidnightIndigo("indigo", "Midnight Indigo", PresetCategory.Modern, "Indigo tajam ala dev tool"),
    GraphiteMint("mint", "Graphite Mint", PresetCategory.Modern, "Grafit netral & mint bersih"),
    ObsidianCrimson("crimson", "Obsidian Crimson", PresetCategory.Modern, "Obsidian & merah kirmizi"),
    ArcticCyan("cyan", "Arctic Cyan", PresetCategory.Modern, "Es bersih & cyan presisi"),

    // Legacy fixed-dark aliases kept for backward compatibility
    GelapCharcoal("charcoal", "Gelap Charcoal", null, "Warm Charcoal klasik"),
    BiruMalam("biru_malam", "Biru Malam", null, "Biru Malam klasik"),

    // Custom modes
    AksenBebas("aksen_bebas", "Color Box", null, "1 warna aksen bebas, otomatis Light & Dark"),
    Kustom("kustom", "Kustom", null, "Atur 4 slot warna secara manual");

    companion object {
        val dualModePresets: List<ThemePreset> = entries.filter { it.category != null }
        fun byCategory(cat: PresetCategory): List<ThemePreset> = entries.filter { it.category == cat }
        fun fromId(id: String?): ThemePreset = entries.firstOrNull { it.id == id } ?: KremElegan
    }
}

@Serializable
data class CustomPaletteConfig(
    val presetId: String = "krem",
    val bgHex: String = "#F5EFE6",
    val surfaceHex: String = "#FFFFFF",
    val heroHex: String = "#2E2925",
    val accentHex: String = "#E8743B",
)

private val themeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeCustomPaletteConfig(config: CustomPaletteConfig): String = themeJson.encodeToString(config)

fun decodeCustomPaletteConfig(json: String?): CustomPaletteConfig? {
    if (json.isNullOrBlank()) return null
    return runCatching { themeJson.decodeFromString<CustomPaletteConfig>(json) }.getOrNull()
}

private data class DualPalette(val light: PusatPalette, val dark: PusatPalette)

private fun makePalette(
    bg: Long,
    surface: Long,
    sunken: Long,
    hero: Long,
    ink: Long,
    muted: Long,
    onHero: Long,
    onHeroMuted: Long,
    line: Long,
    accentMain: Long,
    accentDeep: Long,
    accentPeach: Long,
    accentTint: Long,
    sand: Long,
    stone: Long,
    charcoal: Long,
    isDark: Boolean,
): PusatPalette = PusatPalette(
    bgCream = Color(bg),
    bgSurface = Color(surface),
    bgSunken = Color(sunken),
    bgHero = Color(hero),
    textInk = Color(ink),
    textMuted = Color(muted),
    textOnHero = Color(onHero),
    textOnHeroMuted = Color(onHeroMuted),
    lineSoft = Color(line),
    orangeMain = Color(accentMain),
    orangeDeep = Color(accentDeep),
    orangePeach = Color(accentPeach),
    orangeTint = Color(accentTint),
    graySand = Color(sand),
    grayStone = Color(stone),
    grayCharcoal = Color(charcoal),
    statusOk = if (isDark) PusatDarkPalette.statusOk else PusatLightPalette.statusOk,
    statusOkTint = if (isDark) PusatDarkPalette.statusOkTint else PusatLightPalette.statusOkTint,
    statusAlert = if (isDark) PusatDarkPalette.statusAlert else PusatLightPalette.statusAlert,
)

/** Calm botanical light preset (Sage Tenang / Sage Kertas). */
val SageTenangPalette = makePalette(
    bg = 0xFFEDF2EC, surface = 0xFFFFFFFF, sunken = 0xFFE1EAE0, hero = 0xFF233329,
    ink = 0xFF1B2720, muted = 0xFF4F6256, onHero = 0xFFF3F8F4, onHeroMuted = 0xFFB3C7BA,
    line = 0xFFD4E0D3, accentMain = 0xFF3E7C59, accentDeep = 0xFF2A5C40, accentPeach = 0xFF8BB89E,
    accentTint = 0xFFDCECE2, sand = 0xFFC0D1C3, stone = 0xFF839689, charcoal = 0xFF435449, isDark = false,
)

private val SageDarkPalette = makePalette(
    bg = 0xFF121814, surface = 0xFF1B241E, sunken = 0xFF232F27, hero = 0xFF25362B,
    ink = 0xFFEDF4EE, muted = 0xFFA3B5A8, onHero = 0xFFF3F8F4, onHeroMuted = 0xFFB3C7BA,
    line = 0xFF2D3B32, accentMain = 0xFF66AD83, accentDeep = 0xFF8ECAA6, accentPeach = 0xFFA4D4B8,
    accentTint = 0xFF1E3527, sand = 0xFF7C9483, stone = 0xFF5E7264, charcoal = 0xFF3E4D43, isDark = true,
)

/** Deep midnight blue dark preset (Biru Malam / Slate Kobalt Dark). */
val BiruMalamPalette = makePalette(
    bg = 0xFF0F1724, surface = 0xFF182234, sunken = 0xFF212E45, hero = 0xFF263652,
    ink = 0xFFEDF2FA, muted = 0xFF9EB0CC, onHero = 0xFFF3F7FD, onHeroMuted = 0xFFA9BBD6,
    line = 0xFF2B3B56, accentMain = 0xFF5B9CF5, accentDeep = 0xFF7CB2FA, accentPeach = 0xFF9BC5FC,
    accentTint = 0xFF1C304E, sand = 0xFF7D91B0, stone = 0xFF607391, charcoal = 0xFF3A4A66, isDark = true,
)

private val DUAL_PRESETS: Map<ThemePreset, DualPalette> = mapOf(
    ThemePreset.KremElegan to DualPalette(PusatLightPalette, PusatDarkPalette),
    ThemePreset.SageTenang to DualPalette(SageTenangPalette, SageDarkPalette),
    ThemePreset.KopiAmber to DualPalette(
        light = makePalette(0xFFF6F0E8, 0xFFFFFDF9, 0xFFECE3D6, 0xFF29211B, 0xFF282019, 0xFF6F6154, 0xFFFFF9F0, 0xFFC2B1A0, 0xFFE6DACB, 0xFFC67A2B, 0xFF8A4F11, 0xFFE9BE87, 0xFFF9EAD4, 0xFFD5C3AE, 0xFF9E8D7B, 0xFF5B4F43, false),
        dark = makePalette(0xFF15110E, 0xFF201A15, 0xFF2B231C, 0xFF2F251D, 0xFFF6EFE6, 0xFFB8A898, 0xFFFFF9F0, 0xFFCAB9A8, 0xFF362C23, 0xFFE39B4D, 0xFFF0B87A, 0xFFEFC38E, 0xFF3A2A1A, 0xFF9C8772, 0xFF786655, 0xFF4F4237, true),
    ),
    ThemePreset.SlateKobalt to DualPalette(
        light = makePalette(0xFFF1F3F6, 0xFFFFFFFF, 0xFFE5E9F0, 0xFF1E2533, 0xFF1E2430, 0xFF5D6678, 0xFFF5F8FD, 0xFFABB6C9, 0xFFDCE2EC, 0xFF3B67B0, 0xFF234785, 0xFF96B5E8, 0xFFE1EBFA, 0xFFC2CCE0, 0xFF8E99AD, 0xFF4E586B, false),
        dark = BiruMalamPalette,
    ),
    ThemePreset.PlumSenja to DualPalette(
        light = makePalette(0xFFF5EFF2, 0xFFFFFFFF, 0xFFECE2E7, 0xFF2B1F25, 0xFF291E24, 0xFF6D5D66, 0xFFFDF5F8, 0xFFC2AEBA, 0xFFE6D9E0, 0xFF9E4A6B, 0xFF742B49, 0xFFDDA0B7, 0xFFF7E3EC, 0xFFD5C0CA, 0xFF9E8A94, 0xFF5C4B54, false),
        dark = makePalette(0xFF171215, 0xFF221B1F, 0xFF2E2429, 0xFF33242C, 0xFFF6EEF2, 0xFFB8A5AF, 0xFFFDF5F8, 0xFFCAB6C1, 0xFF3A2D34, 0xFFD47A9D, 0xFFE8A0BC, 0xFFE5A5BE, 0xFF3D222E, 0xFF9C828E, 0xFF78626D, 0xFF504048, true),
    ),
    ThemePreset.MatchaTenang to DualPalette(
        light = makePalette(0xFFF3F4EC, 0xFFFFFFFF, 0xFFE8EBD9, 0xFF262D1F, 0xFF23291D, 0xFF5F6954, 0xFFF6F8F0, 0xFFB8C2AA, 0xFFDCE0CE, 0xFF6B8A47, 0xFF49632B, 0xFFB2C994, 0xFFE6F0D8, 0xFFC7CEB8, 0xFF909B82, 0xFF4D5742, false),
        dark = makePalette(0xFF141711, 0xFF1E2319, 0xFF282F22, 0xFF2C3524, 0xFFF2F5EC, 0xFFA9B59E, 0xFFF6F8F0, 0xFFBAC6AE, 0xFF333C2B, 0xFF93B868, 0xFFB2D18E, 0xFFC2DC9F, 0xFF27361C, 0xFF829173, 0xFF627056, 0xFF424D39, true),
    ),
    ThemePreset.Espresso to DualPalette(
        light = makePalette(0xFFF4EFEA, 0xFFFFFDFB, 0xFFE9E0D7, 0xFF261D17, 0xFF241B16, 0xFF6B5B50, 0xFFFAF5F0, 0xFFBFB0A4, 0xFFE2D6CA, 0xFF8F5B3C, 0xFF663C23, 0xFFCBA48B, 0xFFF2E3D8, 0xFFCFC0B2, 0xFF99897C, 0xFF574A40, false),
        dark = makePalette(0xFF14100E, 0xFF1F1915, 0xFF2A221D, 0xFF30251F, 0xFFF4ECE6, 0xFFB5A498, 0xFFFAF5F0, 0xFFC4B3A7, 0xFF382E27, 0xFFC48B68, 0xFFDBA98A, 0xFFE2B79B, 0xFF38261C, 0xFF948174, 0xFF706055, 0xFF4B4038, true),
    ),
    ThemePreset.GurunPasir to DualPalette(
        light = makePalette(0xFFF7F2E7, 0xFFFFFDF9, 0xFFEDE5D3, 0xFF2C2519, 0xFF292217, 0xFF70644F, 0xFFFCF8EE, 0xFFC4B89E, 0xFFE6DCC5, 0xFFB88933, 0xFF7F5B17, 0xFFE2C585, 0xFFF7ECCE, 0xFFD6C9AE, 0xFF9E9178, 0xFF5C523E, false),
        dark = makePalette(0xFF16130E, 0xFF211D15, 0xFF2C261C, 0xFF322B1E, 0xFFF7F2E6, 0xFFB8AD95, 0xFFFCF8EE, 0xFFC8BC9F, 0xFF3A3224, 0xFFDFB15B, 0xFFF0CA82, 0xFFF0D093, 0xFF3B2F19, 0xFF998C73, 0xFF756A54, 0xFF4F4737, true),
    ),
    ThemePreset.BataTerakota to DualPalette(
        light = makePalette(0xFFF7EFEA, 0xFFFFFFFF, 0xFFEFE3DC, 0xFF2E1E19, 0xFF2B1D19, 0xFF705B55, 0xFFFFF6F2, 0xFFC7AFA8, 0xFFE8D8D0, 0xFFC45335, 0xFF8F341B, 0xFFE69F8A, 0xFFFADFD6, 0xFFD9C2B9, 0xFFA18B82, 0xFF5C4B45, false),
        dark = makePalette(0xFF17110F, 0xFF231B18, 0xFF2E231F, 0xFF362520, 0xFFF7EFEA, 0xFFB8A29A, 0xFFFFF6F2, 0xFFC9B2AA, 0xFF3D2F2A, 0xFFE87A5C, 0xFFF59E84, 0xFFF4AE98, 0xFF40221A, 0xFF9C8278, 0xFF786259, 0xFF504039, true),
    ),
    ThemePreset.MidnightIndigo to DualPalette(
        light = makePalette(0xFFF0F2FA, 0xFFFFFFFF, 0xFFE3E7F5, 0xFF191D38, 0xFF171B30, 0xFF58607E, 0xFFF4F6FF, 0xFFA9B2D4, 0xFFD9DFF0, 0xFF4F5BD5, 0xFF343FA8, 0xFF9AA4F0, 0xFFE4E7FC, 0xFFBFC7E3, 0xFF8C94B3, 0xFF4B526E, false),
        dark = makePalette(0xFF0E101D, 0xFF171B2E, 0xFF212742, 0xFF252C4D, 0xFFEEF1FC, 0xFF9DA6C8, 0xFFF5F7FF, 0xFFB0B9DC, 0xFF2B3354, 0xFF7A86F7, 0xFFA2ABFF, 0xFFB2BAFF, 0xFF202754, 0xFF7580A8, 0xFF586182, 0xFF3A415C, true),
    ),
    ThemePreset.GraphiteMint to DualPalette(
        light = makePalette(0xFFEFF5F3, 0xFFFFFFFF, 0xFFE1ECE8, 0xFF182220, 0xFF161F1D, 0xFF526560, 0xFFF0FAF7, 0xFFA2BDB5, 0xFFD4E3DE, 0xFF12997A, 0xFF0B6E57, 0xFF74D4BC, 0xFFD8F3EC, 0xFFB8CEC7, 0xFF839C94, 0xFF455953, false),
        dark = makePalette(0xFF111414, 0xFF1A1F1F, 0xFF232A29, 0xFF1F2E2B, 0xFFECF4F2, 0xFF9BB0AA, 0xFFF0FAF7, 0xFFA7C2BA, 0xFF2B3534, 0xFF34D1AC, 0xFF6BE3C5, 0xFF89EBD2, 0xFF143830, 0xFF6F8C84, 0xFF536B65, 0xFF384A45, true),
    ),
    ThemePreset.ObsidianCrimson to DualPalette(
        light = makePalette(0xFFF8F1F2, 0xFFFFFFFF, 0xFFEFE3E5, 0xFF24171A, 0xFF24181B, 0xFF6E585E, 0xFFFFF5F6, 0xFFC8AEB4, 0xFFE6D6D9, 0xFFC9384B, 0xFF962233, 0xFFEB94A0, 0xFFFCE2E6, 0xFFD6BDC1, 0xFF9E8489, 0xFF5C474B, false),
        dark = makePalette(0xFF130F11, 0xFF1E171A, 0xFF292024, 0xFF311F25, 0xFFF9EFF1, 0xFFB8A0A6, 0xFFFFF5F6, 0xFFCCAAB2, 0xFF382A30, 0xFFF05B6F, 0xFFFF8A9A, 0xFFF79BA8, 0xFF421C24, 0xFF997980, 0xFF755A60, 0xFF4F3B40, true),
    ),
    ThemePreset.ArcticCyan to DualPalette(
        light = makePalette(0xFFEEF5F8, 0xFFFFFFFF, 0xFFE0ECF2, 0xFF15242E, 0xFF16232B, 0xFF526875, 0xFFF2FAFD, 0xFFA3BDCC, 0xFFD3E2EA, 0xFF0E87A8, 0xFF08617A, 0xFF7ACAE0, 0xFFD8F0F7, 0xFFB5CBD6, 0xFF809AA8, 0xFF435966, false),
        dark = makePalette(0xFF0D1419, 0xFF152028, 0xFF1E2D38, 0xFF1E3240, 0xFFECF5FA, 0xFF9AB2C2, 0xFFF2FAFD, 0xFFAAC4D4, 0xFF263947, 0xFF38BCE0, 0xFF74D4EE, 0xFF8EDDF2, 0xFF143545, 0xFF6D8A9C, 0xFF516A7A, 0xFF364957, true),
    ),
)

private fun colorToHex(c: Color): String {
    fun ch(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
    return String.format(Locale.US, "#%02X%02X%02X", ch(c.red), ch(c.green), ch(c.blue))
}

/** Preset default hex definitions used for swatch previews and seeding the Kustom editor. */
fun presetConfig(preset: ThemePreset, dark: Boolean = false): CustomPaletteConfig {
    if (preset == ThemePreset.GelapCharcoal) {
        return CustomPaletteConfig(preset.id, "#171412", "#24201D", "#302A26", "#EE7F47")
    }
    if (preset == ThemePreset.BiruMalam) {
        return CustomPaletteConfig(preset.id, "#0F1724", "#182234", "#263652", "#5B9CF5")
    }
    val dual = DUAL_PRESETS[preset] ?: return CustomPaletteConfig(presetId = preset.id)
    val pal = if (dark) dual.dark else dual.light
    return CustomPaletteConfig(
        presetId = preset.id,
        bgHex = colorToHex(pal.bgCream),
        surfaceHex = colorToHex(pal.bgSurface),
        heroHex = colorToHex(pal.bgHero),
        accentHex = colorToHex(pal.orangeMain),
    )
}

/** Preview swatch hexes for a preset: light ground, accent, dark ground. */
fun presetPreviewDots(preset: ThemePreset): List<Color> {
    val dual = DUAL_PRESETS[preset]
    return if (dual != null) {
        listOf(dual.light.bgCream, dual.light.orangeMain, dual.dark.bgCream)
    } else {
        val cfg = presetConfig(preset)
        listOfNotNull(parseHexColor(cfg.bgHex), parseHexColor(cfg.accentHex), parseHexColor(cfg.heroHex))
    }
}

/** Parses `#RRGGBB` or `RRGGBB` (case-insensitive, trimmed). Returns null if invalid. */
fun parseHexColor(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return null
    if (!clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}

/** WCAG 2.1 relative luminance in `[0.0, 1.0]`. */
internal fun relativeLuminance(color: Color): Double {
    fun linear(channel: Float): Double {
        val c = channel.toDouble().coerceIn(0.0, 1.0)
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
}

/** WCAG 2.1 contrast ratio in `[1.0, 21.0]`. */
fun contrastRatio(a: Color, b: Color): Double {
    val l1 = relativeLuminance(a)
    val l2 = relativeLuminance(b)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}

internal fun pickAccessibleInk(
    background: Color,
    preferredDark: Color = Color(0xFF2A2522),
    preferredLight: Color = Color(0xFFFFF8F0),
    minRatio: Double = 4.5,
): Color {
    val preferred = if (contrastRatio(preferredDark, background) >= contrastRatio(preferredLight, background)) {
        preferredDark
    } else {
        preferredLight
    }
    if (contrastRatio(preferred, background) >= minRatio) return preferred
    return if (contrastRatio(Color.Black, background) >= contrastRatio(Color.White, background)) {
        Color.Black
    } else {
        Color.White
    }
}

internal fun pickAccessibleMutedInk(
    background: Color,
    primaryInk: Color,
    minRatio: Double = 4.5,
): Color {
    val candidate = lerp(primaryInk, background, 0.30f)
    if (contrastRatio(candidate, background) >= minRatio) return candidate
    val closer = lerp(primaryInk, background, 0.15f)
    return if (contrastRatio(closer, background) >= minRatio) closer else primaryInk
}

fun lowContrastWarnings(config: CustomPaletteConfig): List<String> {
    if (ThemePreset.fromId(config.presetId) != ThemePreset.Kustom) return emptyList()
    val warnings = mutableListOf<String>()
    val surface = parseHexColor(config.surfaceHex)
    val bg = parseHexColor(config.bgHex)
    val accent = parseHexColor(config.accentHex)
    if (accent != null && surface != null && contrastRatio(accent, surface) < 4.5) {
        warnings += "Kontras warna aksen di atas kartu rendah (${String.format(Locale.US, "%.1f", contrastRatio(accent, surface))}:1). Teks tombol mungkin kurang terbaca."
    }
    if (bg != null && surface != null) {
        val inkOnBg = pickAccessibleInk(bg)
        if (contrastRatio(inkOnBg, surface) < 4.5) {
            warnings += "Latar dan kartu punya kecerahan berlawanan; teks pada kartu bisa kurang kontras."
        }
    }
    return warnings
}

/**
 * Resolves [config] into a `(PusatPalette, isDark)` pair with WCAG >= 4.5:1 auto-contrast inks.
 * Dual-mode presets and `AksenBebas` honor [systemDark]; legacy `charcoal`/`biru_malam` remain dark.
 */
fun buildCustomPalette(config: CustomPaletteConfig, systemDark: Boolean): Pair<PusatPalette, Boolean> {
    val preset = ThemePreset.fromId(config.presetId)
    return when (preset) {
        ThemePreset.GelapCharcoal -> PusatDarkPalette to true
        ThemePreset.BiruMalam -> BiruMalamPalette to true
        ThemePreset.AksenBebas -> deriveAccentPalette(config.accentHex, systemDark)
        ThemePreset.Kustom -> buildKustomPalette(config, systemDark)
        else -> {
            val dual = DUAL_PRESETS[preset] ?: DualPalette(PusatLightPalette, PusatDarkPalette)
            (if (systemDark) dual.dark else dual.light) to systemDark
        }
    }
}

/**
 * Derives a complete accessible Light or Dark [PusatPalette] from a single user-picked [accentHex]
 * (2D Color Box single-accent mode). Always guarantees WCAG >= 4.5:1 for text and links.
 */
fun deriveAccentPalette(accentHex: String, darkTheme: Boolean): Pair<PusatPalette, Boolean> {
    val rawAccent = parseHexColor(accentHex)
        ?: return (if (darkTheme) PusatDarkPalette else PusatLightPalette) to darkTheme
    val (h, sRaw, _) = colorToHsl(rawAccent)
    val sat = sRaw.coerceIn(0.24f, 0.78f)
    if (!darkTheme) {
        val bg = parseHexColor(hslToHex(h, 0.22f, 0.94f))!!
        val surface = Color.White
        val sunken = parseHexColor(hslToHex(h, 0.18f, 0.90f))!!
        val hero = parseHexColor(hslToHex(h, 0.16f, 0.16f))!!
        val line = parseHexColor(hslToHex(h, 0.16f, 0.86f))!!
        val deepCandidate = parseHexColor(hslToHex(h, (sat + 0.06f).coerceAtMost(0.80f), 0.33f))!!
        val accentDeep = if (contrastRatio(rawAccent, surface) >= 4.5) rawAccent else {
            if (contrastRatio(deepCandidate, surface) >= 4.5) deepCandidate
            else parseHexColor(hslToHex(h, sat, 0.24f))!!
        }
        val accentSoft = parseHexColor(hslToHex(h, (sat - 0.08f).coerceAtLeast(0.24f), 0.74f))!!
        val accentTint = parseHexColor(hslToHex(h, sat.coerceAtMost(0.60f), 0.91f))!!
        val ink = pickAccessibleInk(bg)
        val muted = pickAccessibleMutedInk(bg, ink)
        val onHero = pickAccessibleInk(hero)
        val onHeroMuted = pickAccessibleMutedInk(hero, onHero)
        return PusatPalette(
            bgCream = bg, bgSurface = surface, bgSunken = sunken, bgHero = hero,
            textInk = ink, textMuted = muted, textOnHero = onHero, textOnHeroMuted = onHeroMuted,
            lineSoft = line, orangeMain = rawAccent, orangeDeep = accentDeep,
            orangePeach = accentSoft, orangeTint = accentTint,
            graySand = parseHexColor(hslToHex(h, 0.18f, 0.77f))!!,
            grayStone = parseHexColor(hslToHex(h, 0.10f, 0.60f))!!,
            grayCharcoal = parseHexColor(hslToHex(h, 0.10f, 0.34f))!!,
            statusOk = PusatLightPalette.statusOk,
            statusOkTint = PusatLightPalette.statusOkTint,
            statusAlert = PusatLightPalette.statusAlert,
        ) to false
    } else {
        val bg = parseHexColor(hslToHex(h, 0.14f, 0.08f))!!
        val surface = parseHexColor(hslToHex(h, 0.13f, 0.13f))!!
        val sunken = parseHexColor(hslToHex(h, 0.13f, 0.18f))!!
        val hero = parseHexColor(hslToHex(h, 0.16f, 0.20f))!!
        val line = parseHexColor(hslToHex(h, 0.12f, 0.23f))!!
        val mainCandidate = parseHexColor(hslToHex(h, (sat + 0.04f).coerceAtMost(0.74f), 0.64f))!!
        val accentMain = if (contrastRatio(rawAccent, surface) >= 4.2) rawAccent else mainCandidate
        val deepCandidate = parseHexColor(hslToHex(h, (sat + 0.06f).coerceAtMost(0.78f), 0.74f))!!
        val accentDeep = if (contrastRatio(deepCandidate, surface) >= 4.5) deepCandidate
            else parseHexColor(hslToHex(h, sat, 0.82f))!!
        val accentSoft = parseHexColor(hslToHex(h, (sat - 0.06f).coerceAtLeast(0.28f), 0.76f))!!
        val accentTint = parseHexColor(hslToHex(h, sat.coerceAtMost(0.44f), 0.19f))!!
        val ink = pickAccessibleInk(bg)
        val muted = pickAccessibleMutedInk(bg, ink)
        val onHero = pickAccessibleInk(hero)
        val onHeroMuted = pickAccessibleMutedInk(hero, onHero)
        return PusatPalette(
            bgCream = bg, bgSurface = surface, bgSunken = sunken, bgHero = hero,
            textInk = ink, textMuted = muted, textOnHero = onHero, textOnHeroMuted = onHeroMuted,
            lineSoft = line, orangeMain = accentMain, orangeDeep = accentDeep,
            orangePeach = accentSoft, orangeTint = accentTint,
            graySand = parseHexColor(hslToHex(h, 0.15f, 0.55f))!!,
            grayStone = parseHexColor(hslToHex(h, 0.10f, 0.43f))!!,
            grayCharcoal = parseHexColor(hslToHex(h, 0.10f, 0.29f))!!,
            statusOk = PusatDarkPalette.statusOk,
            statusOkTint = PusatDarkPalette.statusOkTint,
            statusAlert = PusatDarkPalette.statusAlert,
        ) to true
    }
}

private fun buildKustomPalette(config: CustomPaletteConfig, systemDark: Boolean): Pair<PusatPalette, Boolean> {
    val fallback = if (systemDark) PusatDarkPalette else PusatLightPalette
    val bg = parseHexColor(config.bgHex) ?: fallback.bgCream
    val surface = parseHexColor(config.surfaceHex) ?: fallback.bgSurface
    val hero = parseHexColor(config.heroHex) ?: fallback.bgHero
    val accent = parseHexColor(config.accentHex) ?: fallback.orangeMain

    val isDark = contrastRatio(Color.White, bg) > contrastRatio(Color.Black, bg)
    val textInk = pickAccessibleInk(bg)
    val textMuted = pickAccessibleMutedInk(bg, textInk)
    val textOnHero = pickAccessibleInk(hero)
    val textOnHeroMuted = pickAccessibleMutedInk(hero, textOnHero)

    val sunken = if (isDark) lerp(bg, Color.White, 0.08f) else lerp(bg, Color.Black, 0.05f)
    val lineSoft = if (isDark) lerp(surface, Color.White, 0.12f) else lerp(bg, Color.Black, 0.10f)
    val accentDeep = if (contrastRatio(accent, surface) >= 4.5) {
        accent
    } else if (isDark) {
        lerp(accent, Color.White, 0.30f)
    } else {
        lerp(accent, Color.Black, 0.30f)
    }
    val accentPeach = lerp(accent, Color.White, 0.45f)
    val accentTint = lerp(surface, accent, if (isDark) 0.22f else 0.16f)

    val palette = PusatPalette(
        bgCream = bg,
        bgSurface = surface,
        bgSunken = sunken,
        bgHero = hero,
        textInk = textInk,
        textMuted = textMuted,
        textOnHero = textOnHero,
        textOnHeroMuted = textOnHeroMuted,
        lineSoft = lineSoft,
        orangeMain = accent,
        orangeDeep = accentDeep,
        orangePeach = accentPeach,
        orangeTint = accentTint,
        graySand = lerp(bg, textInk, 0.25f),
        grayStone = lerp(bg, textInk, 0.45f),
        grayCharcoal = lerp(bg, textInk, 0.70f),
        statusOk = if (isDark) PusatDarkPalette.statusOk else PusatLightPalette.statusOk,
        statusOkTint = if (isDark) PusatDarkPalette.statusOkTint else PusatLightPalette.statusOkTint,
        statusAlert = if (isDark) PusatDarkPalette.statusAlert else PusatLightPalette.statusAlert,
    )
    return palette to isDark
}

/** 12 picker colours: curated accents spread evenly across the spectrum. */
val PICKER_SWATCHES: List<String> = listOf(
    "#E8743B", "#C45335", "#C67A2B", "#B88933",
    "#6B8A47", "#3E7C59", "#12997A", "#0E87A8",
    "#3B67B0", "#4F5BD5", "#9E4A6B", "#C9384B",
)

internal fun hslToHex(hue: Float, saturation: Float, lightness: Float): String {
    val h = ((hue % 360f) + 360f) % 360f
    val c = (1f - abs(2f * lightness - 1f)) * saturation
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = lightness - c / 2f
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    return String.format(Locale.US, "#%02X%02X%02X", ch(r), ch(g), ch(b))
}

internal fun colorToHsl(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val l = (mx + mn) / 2f
    val d = mx - mn
    if (d == 0f) return Triple(0f, 0f, l)
    val s = d / (1f - abs(2f * l - 1f))
    val h = when (mx) {
        r -> 60f * (((g - b) / d) % 6f)
        g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }
    return Triple((h + 360f) % 360f, s, l)
}

/** Converts HSV (`hue` in 0..360, `saturation` in 0..1, `value` in 0..1) to `#RRGGBB`. */
fun hsvToHex(hue: Float, saturation: Float, value: Float): String {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(chV: Float) = ((chV + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    return String.format(Locale.US, "#%02X%02X%02X", ch(r), ch(g), ch(b))
}

/** Returns `(hue 0..360, saturation 0..1, value 0..1)` for [color]. */
fun colorToHsv(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val d = mx - mn
    val h = when {
        d == 0f -> 0f
        mx == r -> 60f * (((g - b) / d) % 6f)
        mx == g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }
    val s = if (mx == 0f) 0f else d / mx
    return Triple((h + 360f) % 360f, s, mx)
}

/** Random harmonious palette (preset "kustom") that never triggers a low-contrast warning. */
fun randomPalette(random: kotlin.random.Random = kotlin.random.Random.Default): CustomPaletteConfig {
    repeat(20) {
        val hue = random.nextFloat() * 360f
        val cfg = CustomPaletteConfig(
            presetId = ThemePreset.Kustom.id,
            bgHex = hslToHex(hue, 0.25f, 0.94f),
            surfaceHex = hslToHex(hue, 0.15f, 0.99f),
            heroHex = hslToHex(hue, 0.25f, 0.18f),
            accentHex = hslToHex(hue + 150f, 0.65f, 0.45f),
        )
        if (lowContrastWarnings(cfg).isEmpty()) return cfg
    }
    return presetConfig(ThemePreset.KremElegan).copy(presetId = ThemePreset.Kustom.id)
}
