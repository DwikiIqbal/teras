package id.dwiki.pusatpribadi.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorTokensTest {
    @Test
    fun orangeDeepMatchesDesign() {
        assertEquals(Color(0xFFA6461A), PusatLightPalette.orangeDeep)
    }

    @Test
    fun textMutedMatchesDesign() {
        assertEquals(Color(0xFF6E645B), PusatLightPalette.textMuted)
    }

    @Test
    fun creamBackgroundMatchesDesign() {
        assertEquals(Color(0xFFF5EFE6), PusatLightPalette.bgCream)
    }

    @Test
    fun warmCharcoalDarkTokensMatchDesign() {
        assertEquals(Color(0xFF171412), PusatDarkPalette.bgCream)
        assertEquals(Color(0xFF24201D), PusatDarkPalette.bgSurface)
        assertEquals(Color(0xFF302A26), PusatDarkPalette.bgHero)
        assertEquals(Color(0xFFEE7F47), PusatDarkPalette.orangeMain)
    }

    @Test
    fun themeModeDefaultsToSystem() {
        assertEquals(ThemeMode.System, ThemeMode.fromId(null))
        assertEquals(ThemeMode.System, ThemeMode.fromId("unknown"))
        assertEquals(ThemeMode.Light, ThemeMode.fromId("light"))
        assertEquals(ThemeMode.Dark, ThemeMode.fromId("dark"))
    }
}
