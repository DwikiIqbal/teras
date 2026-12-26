package id.dwiki.pusatpribadi.ui.akses

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.remote.ScanDto
import id.dwiki.pusatpribadi.data.remote.ScanSummaryDto
import id.dwiki.pusatpribadi.ui.layout.Sections
import id.dwiki.pusatpribadi.ui.layout.parseLayout
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AksesCepatTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-12T09:05:00Z")
    private val sample = ScanSummaryDto(
        counts = mapOf("tugas" to 6, "berkas" to 4, "pribadi" to 3, "lainnya" to 1),
        latest = ScanDto(7, "tugas", "Tugas Basis Data", 3, 1000, "2026-12-12T07:05:00Z"),
    )

    @Test
    fun everyStyleRendersWithAndWithoutData() {
        var style by mutableStateOf(AksesStyle.A)
        var summary by mutableStateOf<ScanSummaryDto?>(null)
        compose.setContent { PusatTheme { AksesCepat(style, summary, onScan = {}, onOpenFolder = {}, now = now) } }
        for (s in AksesStyle.entries) for (data in listOf(null, sample)) {
            style = s; summary = data
            compose.waitForIdle()
            assertTrue("$s scan label", compose.onAllNodesWithText("Scan", substring = true).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun styleBShowsFolderChipsWithCounts() {
        var opened: String? = "none"
        compose.setContent { PusatTheme { AksesCepat(AksesStyle.B, sample, onScan = {}, onOpenFolder = { opened = it }, now = now) } }
        compose.onNodeWithText("Tugas · 6").assertExists()
        compose.onNodeWithText("Berkas · 4").performClick()
        assertEquals("berkas", opened)
    }

    @Test
    fun styleDShowsLatestScan() {
        compose.setContent { PusatTheme { AksesCepat(AksesStyle.D, sample, onScan = {}, onOpenFolder = {}, now = now) } }
        compose.onNodeWithText("Tugas Basis Data").assertExists()
        compose.onNodeWithText("14 dokumen").assertExists()
        compose.onNodeWithText("Tugas · 2 jam lalu").assertExists()
    }

    @Test
    fun tappingScanCallsOnScanAndArsipOpensRoot() {
        var scans = 0
        var opened: String? = "none"
        compose.setContent { PusatTheme { AksesCepat(AksesStyle.A, sample, onScan = { scans++ }, onOpenFolder = { opened = it }, now = now) } }
        compose.onNodeWithText("Scan").performClick()
        compose.onNodeWithText("Arsip").performClick()
        assertEquals(1, scans)
        assertEquals(null, opened)
    }

    @Test
    fun aksesIsSecondInDefaultRingkasanLayout() {
        assertEquals(listOf("hero", "akses", "tugas"), parseLayout(null, Sections.RINGKASAN.map { it.first }).take(3).map { it.id })
    }

    @Test
    fun styleIdsAndDefault() {
        assertEquals(listOf("A", "B", "C", "D", "E"), AksesStyle.entries.map { it.id })
        assertEquals(AksesStyle.B, AksesStyle.fromId(null))
        assertEquals(AksesStyle.B, AksesStyle.fromId("Z"))
    }

    @Test
    fun styleEMatchesTheDeskMockup() {
        var scans = 0
        var opened: String? = "none"
        compose.setContent { PusatTheme { AksesCepat(AksesStyle.E, sample, onScan = { scans++ }, onOpenFolder = { opened = it }, now = now) } }
        compose.onNodeWithText("kamera").assertExists()
        compose.onNodeWithText("4 folder").assertExists()
        compose.onNodeWithText("Scan").performClick()
        compose.onNodeWithText("Simpan").performClick()
        assertEquals(1, scans)
        assertEquals(null, opened)
    }

    @Test
    fun everyStyleHasCatatanEntryCallingOnOpenKeep() {
        var style by mutableStateOf(AksesStyle.A)
        var keepClicks = 0
        compose.setContent {
            PusatTheme {
                AksesCepat(style, sample, onScan = {}, onOpenFolder = {}, onOpenKeep = { keepClicks++ }, now = now)
            }
        }
        AksesStyle.entries.forEachIndexed { idx, s ->
            style = s
            compose.waitForIdle()
            compose.onNodeWithText("Catatan").performClick()
            assertEquals("Style $s should invoke onOpenKeep", idx + 1, keepClicks)
        }
    }
}
