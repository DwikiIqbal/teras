package id.dwiki.pusatpribadi.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CustomThemeTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun parseHexColorAcceptsValidAndRejectsInvalid() {
        assertEquals(Color(0xFFF5EFE6), parseHexColor("#F5EFE6"))
        assertEquals(Color(0xFFF5EFE6), parseHexColor("F5EFE6"))
        assertEquals(Color(0xFFE8743B), parseHexColor(" #e8743b "))
        assertEquals(Color(0xFF000000), parseHexColor("000000"))

        assertNull(parseHexColor(""))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("#1234567"))
        assertNull(parseHexColor("#GGGGGG"))
        assertNull(parseHexColor("+12345"))
        assertNull(parseHexColor("-12345"))
        assertNull(parseHexColor("rgb(0,0,0)"))
    }

    @Test
    fun contrastRatioForBlackAndWhiteIs21() {
        val ratio = contrastRatio(Color.Black, Color.White)
        assertEquals(21.0, ratio, 0.05)
        assertEquals(21.0, contrastRatio(Color.White, Color.Black), 0.05)
        assertEquals(1.0, contrastRatio(Color(0xFF7A7A7A), Color(0xFF7A7A7A)), 0.01)
    }

    @Test
    fun buildCustomPaletteGuaranteesWcagContrastForExtremeAndMidToneBackgrounds() {
        val samples = listOf("#FFFFFF", "#000000", "#7A7A7A")
        for (hex in samples) {
            val config = CustomPaletteConfig(
                presetId = ThemePreset.Kustom.id,
                bgHex = hex,
                surfaceHex = hex,
                heroHex = hex,
                accentHex = "#E8743B",
            )
            val (palette, _) = buildCustomPalette(config, systemDark = false)
            val bgContrast = contrastRatio(palette.textInk, palette.bgCream)
            val heroContrast = contrastRatio(palette.textOnHero, palette.bgHero)
            assertTrue("Expected textInk on $hex >= 4.5, was $bgContrast", bgContrast >= 4.5)
            assertTrue("Expected textOnHero on $hex >= 4.5, was $heroContrast", heroContrast >= 4.5)
        }
    }

    @Test
    fun allFourPresetsResolveToDistinctValidPalettes() {
        val presetIds = listOf("krem", "charcoal", "sage", "biru_malam")
        val resolved = presetIds.map { id ->
            buildCustomPalette(CustomPaletteConfig(presetId = id), systemDark = false)
        }
        val palettes = resolved.map { it.first }
        assertEquals(4, palettes.toSet().size)

        for ((index, pair) in resolved.withIndex()) {
            val (palette, _) = pair
            val id = presetIds[index]
            assertTrue(
                "Preset $id textInk on bgCream must be >= 4.5",
                contrastRatio(palette.textInk, palette.bgCream) >= 4.5,
            )
            assertTrue(
                "Preset $id textInk on bgSurface must be >= 4.5",
                contrastRatio(palette.textInk, palette.bgSurface) >= 4.5,
            )
            assertTrue(
                "Preset $id textOnHero on bgHero must be >= 4.5",
                contrastRatio(palette.textOnHero, palette.bgHero) >= 4.5,
            )
        }

        // Krem & Sage are light; Charcoal & Biru Malam are dark.
        assertFalse(resolved[0].second)
        assertTrue(resolved[1].second)
        assertFalse(resolved[2].second)
        assertTrue(resolved[3].second)
        assertNotEquals(palettes[0].bgCream, palettes[2].bgCream)
        assertNotEquals(palettes[1].bgCream, palettes[3].bgCream)
    }

    @Test
    fun customPaletteConfigJsonRoundTripsAndHandlesMalformed() {
        val original = CustomPaletteConfig(
            presetId = "kustom",
            bgHex = "#102030",
            surfaceHex = "#1A2B3C",
            heroHex = "#0B1520",
            accentHex = "#FF9933",
        )
        val encoded = encodeCustomPaletteConfig(original)
        assertEquals(original, decodeCustomPaletteConfig(encoded))
        assertNull(decodeCustomPaletteConfig(null))
        assertNull(decodeCustomPaletteConfig("{not-json"))
    }

    @Test
    fun lowContrastWarningsFlagPoorAccentOnSurface() {
        val low = CustomPaletteConfig(
            presetId = "kustom",
            bgHex = "#FFFFFF",
            surfaceHex = "#FFFFFF",
            heroHex = "#2E2925",
            accentHex = "#F5F5F5",
        )
        assertTrue(lowContrastWarnings(low).isNotEmpty())

        val good = CustomPaletteConfig(
            presetId = "kustom",
            bgHex = "#F5EFE6",
            surfaceHex = "#FFFFFF",
            heroHex = "#2E2925",
            accentHex = "#A6461A",
        )
        assertTrue(lowContrastWarnings(good).isEmpty())
    }

    @Test
    fun settingsStorePersistsCustomThemeAndCompactDensity() = runTest {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val ds = PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("theme.preferences_pb") }
            val store = SettingsStore(ds)

            assertNull(store.customThemeJson.first())
            assertFalse(store.compactDensity.first())

            val json = encodeCustomPaletteConfig(CustomPaletteConfig(presetId = "sage"))
            store.setCustomThemeJson(json)
            store.setCompactDensity(true)

            assertEquals(json, store.customThemeJson.first())
            assertTrue(store.compactDensity.first())

            store.setCustomThemeJson(null)
            assertNull(store.customThemeJson.first())
            assertNotNull(ThemePreset.fromId("biru_malam"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun randomPaletteNeverWarns() {
        for (seed in 0..199) {
            val cfg = randomPalette(kotlin.random.Random(seed))
            assertEquals("kustom", cfg.presetId)
            assertTrue("seed $seed", lowContrastWarnings(cfg).isEmpty())
            listOf(cfg.bgHex, cfg.surfaceHex, cfg.heroHex, cfg.accentHex).forEach {
                assertNotNull("seed $seed $it", parseHexColor(it))
            }
        }
    }

    @Test
    fun randomPaletteVaries() {
        assertNotEquals(
            randomPalette(kotlin.random.Random(1)).accentHex,
            randomPalette(kotlin.random.Random(2)).accentHex,
        )
    }

    @Test
    fun pickerSwatchesAreTwelveValidHexes() {
        assertEquals(12, PICKER_SWATCHES.size)
        PICKER_SWATCHES.forEach { assertNotNull(it, parseHexColor(it)) }
    }

    @Test
    fun allThirteenDualModePresetsMeetWcagInLightAndDark() {
        assertEquals(13, ThemePreset.dualModePresets.size)
        for (preset in ThemePreset.dualModePresets) {
            for (dark in listOf(false, true)) {
                val (palette, resolvedDark) = buildCustomPalette(
                    CustomPaletteConfig(presetId = preset.id),
                    systemDark = dark,
                )
                assertEquals("${preset.id} dark=$dark", dark, resolvedDark)
                assertTrue(
                    "${preset.id} dark=$dark textInk on bgCream",
                    contrastRatio(palette.textInk, palette.bgCream) >= 4.5,
                )
                assertTrue(
                    "${preset.id} dark=$dark textInk on bgSurface",
                    contrastRatio(palette.textInk, palette.bgSurface) >= 4.5,
                )
                assertTrue(
                    "${preset.id} dark=$dark textOnHero on bgHero",
                    contrastRatio(palette.textOnHero, palette.bgHero) >= 4.5,
                )
            }
        }
    }

    @Test
    fun colorBoxDeriveAccentPaletteMaintainsContrastForExtremeHues() {
        val accents = listOf("#FFE600", "#34D1AC", "#101830", "#E8743B", "#C9384B", "#FFFFFF", "#000000")
        for (hex in accents) {
            for (dark in listOf(false, true)) {
                val (palette, isDark) = deriveAccentPalette(hex, dark)
                assertEquals(dark, isDark)
                assertTrue("accent=$hex dark=$dark bg", contrastRatio(palette.textInk, palette.bgCream) >= 4.5)
                assertTrue("accent=$hex dark=$dark hero", contrastRatio(palette.textOnHero, palette.bgHero) >= 4.5)
                assertTrue("accent=$hex dark=$dark deep", contrastRatio(palette.orangeDeep, palette.bgSurface) >= 4.5)
            }
        }
    }

    @Test
    fun hsvRoundTripPreservesHexWithinRounding() {
        val samples = listOf("#E8743B", "#12997A", "#4F5BD5", "#C9384B", "#2A2522", "#FFFFFF")
        for (hex in samples) {
            val c = parseHexColor(hex)!!
            val (h, s, v) = colorToHsv(c)
            val roundTrip = parseHexColor(hsvToHex(h, s, v))!!
            assertEquals(c.red, roundTrip.red, 0.01f)
            assertEquals(c.green, roundTrip.green, 0.01f)
            assertEquals(c.blue, roundTrip.blue, 0.01f)
        }
    }
}
