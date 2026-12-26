package id.dwiki.pusatpribadi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

private fun buildColorScheme(palette: PusatPalette, darkTheme: Boolean): ColorScheme {
    val onPrimary = pickAccessibleInk(palette.orangeDeep, preferredDark = Color(0xFF1B1410), preferredLight = Color.White)
    val onSecondary = pickAccessibleInk(palette.orangeMain, preferredDark = Color(0xFF1B1410), preferredLight = Color.White)
    val onError = if (darkTheme) Color(0xFF1B1410) else Color.White
    return if (darkTheme) {
        darkColorScheme(
            primary = palette.orangeDeep,
            onPrimary = onPrimary,
            primaryContainer = palette.orangeTint,
            onPrimaryContainer = palette.orangePeach,
            secondary = palette.orangeMain,
            onSecondary = onSecondary,
            background = palette.bgCream,
            onBackground = palette.textInk,
            surface = palette.bgSurface,
            onSurface = palette.textInk,
            surfaceVariant = palette.bgSunken,
            onSurfaceVariant = palette.textMuted,
            surfaceContainer = palette.bgSurface,
            outline = palette.lineSoft,
            outlineVariant = palette.lineSoft,
            error = palette.statusAlert,
            onError = onError,
        )
    } else {
        lightColorScheme(
            primary = palette.orangeDeep,
            onPrimary = onPrimary,
            primaryContainer = palette.orangeTint,
            onPrimaryContainer = palette.orangeDeep,
            secondary = palette.orangeMain,
            onSecondary = onSecondary,
            background = palette.bgCream,
            onBackground = palette.textInk,
            surface = palette.bgSurface,
            onSurface = palette.textInk,
            surfaceVariant = palette.bgSunken,
            onSurfaceVariant = palette.textMuted,
            surfaceContainer = palette.bgSurface,
            outline = palette.lineSoft,
            outlineVariant = palette.lineSoft,
            error = palette.statusAlert,
            onError = onError,
        )
    }
}

@Composable
fun resolveDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

@Composable
fun PusatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    customConfig: CustomPaletteConfig? = null,
    compactDensity: Boolean = false,
    uiStyle: UiStyle = UiStyle.Siluet,
    content: @Composable () -> Unit,
) {
    val (palette, resolvedDark) = remember(customConfig, darkTheme) {
        if (customConfig != null) {
            buildCustomPalette(customConfig, darkTheme)
        } else {
            (if (darkTheme) PusatDarkPalette else PusatLightPalette) to darkTheme
        }
    }
    val scheme = remember(palette, resolvedDark) { buildColorScheme(palette, resolvedDark) }
    CompositionLocalProvider(
        LocalPusatColors provides palette,
        LocalPusatDark provides resolvedDark,
        LocalCompactDensity provides compactDensity,
        LocalUiStyle provides uiStyle,
    ) {
        MaterialTheme(colorScheme = scheme, typography = PusatTypography, content = content)
    }
}
