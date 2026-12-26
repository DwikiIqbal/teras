package id.dwiki.pusatpribadi.ui.common

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.capture.QuickNoteTarget
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class QuickNoteSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val sampleTarget = QuickNoteTarget(
        outboxId = 12L,
        pkg = "id.dana",
        key = "k-sheet",
        postedAtEpochMs = 1_700_000_000_000L,
        zoneId = "Asia/Jakarta",
        summary = "DANA · Pembayaran Rp25.000",
    )

    @Test
    fun quickChipPopulatesNoteAndSavesTrimmedText() {
        val savedNotes = mutableListOf<String>()
        var dismissed = 0

        compose.setContent {
            PusatTheme {
                QuickNoteSheetContent(
                    target = sampleTarget,
                    onSave = { savedNotes += it },
                    onDismiss = { dismissed++ },
                )
            }
        }

        compose.onNodeWithText("DANA · Pembayaran Rp25.000").assertIsDisplayed()
        compose.onNodeWithText("Simpan catatan").assertIsNotEnabled()

        compose.onNodeWithText("Makan").performClick()
        compose.onNodeWithText("Simpan catatan").assertIsEnabled()
        compose.onNodeWithText("Simpan catatan").performClick()

        assertEquals(listOf("Makan"), savedNotes)
        assertEquals(0, dismissed)
    }

    @Test
    fun customTextNoteIsTrimmedOnSaveAndSkipDismisses() {
        val savedNotes = mutableListOf<String>()
        var dismissed = 0

        compose.setContent {
            PusatTheme {
                QuickNoteSheetContent(
                    target = sampleTarget,
                    onSave = { savedNotes += it },
                    onDismiss = { dismissed++ },
                )
            }
        }

        compose.onNodeWithText("Catatan singkat").performTextInput("  Nasi goreng spesial  ")
        compose.onNodeWithText("Simpan catatan").performClick()
        assertEquals(listOf("Nasi goreng spesial"), savedNotes)

        compose.onNodeWithText("Lewati").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun displaysCounterpartyDetailAndDisablesControlsWhileSaving() {
        val targetWithDetail = QuickNoteTarget(
            outboxId = 13L,
            pkg = "id.co.bri.brimo",
            key = "k-detail",
            postedAtEpochMs = 1_700_000_000_000L,
            zoneId = "Asia/Jakarta",
            summary = "BRImo · Transaksi IDR 45.000",
            detail = "Pembayaran QRIS IDR 45.000 di KEDAI KOPI",
        )

        compose.setContent {
            PusatTheme {
                QuickNoteSheetContent(
                    target = targetWithDetail,
                    onSave = {},
                    onDismiss = {},
                    saving = true,
                )
            }
        }

        compose.onNodeWithText("BRImo · Transaksi IDR 45.000").assertIsDisplayed()
        compose.onNodeWithText("Pembayaran QRIS IDR 45.000 di KEDAI KOPI").assertIsDisplayed()
        compose.onNodeWithText("Makan").assertIsNotEnabled()
        compose.onNodeWithText("Catatan singkat").assertIsNotEnabled()
        compose.onNodeWithText("Menyimpan…").assertIsNotEnabled()
        compose.onNodeWithText("Lewati").assertIsNotEnabled()
    }
}
