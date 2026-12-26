package id.dwiki.pusatpribadi.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val id: String, val label: String) {
    System("system", "Ikuti sistem"),
    Light("light", "Terang"),
    Dark("dark", "Gelap");

    companion object {
        fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: System
    }
}

@Immutable
data class PusatPalette(
    val bgCream: Color,
    val bgSurface: Color,
    val bgSunken: Color,
    val bgHero: Color,
    val textInk: Color,
    val textMuted: Color,
    val textOnHero: Color,
    val textOnHeroMuted: Color,
    val lineSoft: Color,
    val orangeMain: Color,
    val orangeDeep: Color,
    val orangePeach: Color,
    val orangeTint: Color,
    val graySand: Color,
    val grayStone: Color,
    val grayCharcoal: Color,
    val statusOk: Color,
    val statusOkTint: Color,
    val statusAlert: Color,
)

/** Light palette from DESIGN.md (v2 · Krem elegan). */
val PusatLightPalette = PusatPalette(
    bgCream = Color(0xFFF5EFE6),
    bgSurface = Color(0xFFFFFFFF),
    bgSunken = Color(0xFFEFE8DD),
    bgHero = Color(0xFF2E2925),
    textInk = Color(0xFF2A2522),
    textMuted = Color(0xFF6E645B),
    textOnHero = Color(0xFFFFF8F0),
    textOnHeroMuted = Color(0xFFBBAEA1),
    lineSoft = Color(0xFFE8DFD2),
    orangeMain = Color(0xFFE8743B),
    orangeDeep = Color(0xFFA6461A),
    orangePeach = Color(0xFFF4B68C),
    orangeTint = Color(0xFFFBE5D5),
    graySand = Color(0xFFD8C7B3),
    grayStone = Color(0xFFA0968C),
    grayCharcoal = Color(0xFF5A524B),
    statusOk = Color(0xFF557F61),
    statusOkTint = Color(0xFFE3EDE3),
    statusAlert = Color(0xFFBF4128),
)

/** Warm Charcoal dark palette (DESIGN.md · Gelap hangat). */
val PusatDarkPalette = PusatPalette(
    bgCream = Color(0xFF171412),
    bgSurface = Color(0xFF24201D),
    bgSunken = Color(0xFF2F2925),
    bgHero = Color(0xFF302A26),
    textInk = Color(0xFFF5EFE6),
    textMuted = Color(0xFFB0A498),
    textOnHero = Color(0xFFFFF8F0),
    textOnHeroMuted = Color(0xFFBBAEA1),
    lineSoft = Color(0xFF38312C),
    orangeMain = Color(0xFFEE7F47),
    orangeDeep = Color(0xFFF3925E),
    orangePeach = Color(0xFFF4B68C),
    orangeTint = Color(0xFF3B261C),
    graySand = Color(0xFF9C8E7E),
    grayStone = Color(0xFF7B7167),
    grayCharcoal = Color(0xFF4B433D),
    statusOk = Color(0xFF6FA37E),
    statusOkTint = Color(0xFF1F3124),
    statusAlert = Color(0xFFE8654C),
)

val LocalPusatColors = staticCompositionLocalOf { PusatLightPalette }
val LocalPusatDark = staticCompositionLocalOf { false }
val LocalCompactDensity = staticCompositionLocalOf { false }
val LocalUiStyle = staticCompositionLocalOf { UiStyle.Siluet }

/** Theme-aware colour tokens provided by [PusatTheme]. */
object PusatColors {
    val bgCream: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.bgCream
    val bgSurface: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.bgSurface
    val bgSunken: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.bgSunken
    val bgHero: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.bgHero
    val textInk: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.textInk
    val textMuted: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.textMuted
    val textOnHero: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.textOnHero
    val textOnHeroMuted: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.textOnHeroMuted
    val lineSoft: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.lineSoft
    val orangeMain: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.orangeMain
    val orangeDeep: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.orangeDeep
    val orangePeach: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.orangePeach
    val orangeTint: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.orangeTint
    val graySand: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.graySand
    val grayStone: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.grayStone
    val grayCharcoal: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.grayCharcoal
    val statusOk: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.statusOk
    val statusOkTint: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.statusOkTint
    val statusAlert: Color @Composable @ReadOnlyComposable get() = LocalPusatColors.current.statusAlert
}
