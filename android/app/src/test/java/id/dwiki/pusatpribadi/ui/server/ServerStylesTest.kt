package id.dwiki.pusatpribadi.ui.server

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.ui.settings.ServerStyle
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ServerStylesTest {
    @get:Rule
    val rule = createComposeRule()

    @Test fun bentoShowsArcLabelAndApps() {
        rule.setContent { PusatTheme { ServerContent(ServerUi(stats = sample()), onRefresh = {}, onAction = {}, style = ServerStyle.A) } }
        rule.onNodeWithText("RAM terpakai dari 7,7 GB").assertExists()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Teras"))
        rule.onNodeWithText("Teras").assertExists()
    }

    @Test fun bentoPreviewRenders() {
        rule.setContent { PusatTheme { ServerBentoPreview(sample()) } }
        rule.onNodeWithText("RAM terpakai dari 7,7 GB").assertExists()
    }

    @Test fun ringsShowRamCpuDiskLabels() {
        rule.setContent { PusatTheme { ServerContent(ServerUi(stats = sample()), onRefresh = {}, onAction = {}, style = ServerStyle.B) } }
        rule.onNodeWithText("RAM").assertExists()
        rule.onNodeWithText("CPU").assertExists()
        rule.onNodeWithText("Disk").assertExists()
        rule.onNodeWithText("65%").assertExists()
    }

    @Test fun ringsPreviewSurvivesZeroTotalAndNulls() {
        val z = sample().let { it.copy(mem = it.mem.copy(totalMb = 0), disk = null, tempC = null) }
        rule.setContent { PusatTheme { ServerRingsPreview(z) } }
        rule.onNodeWithText("RAM").assertExists()
    }

    @Test fun rackListsEveryAppInsideTheRack() {
        rule.setContent { PusatTheme { ServerContent(ServerUi(stats = sample()), onRefresh = {}, onAction = {}, style = ServerStyle.C) } }
        rule.onNodeWithText("Browser Hermes").assertExists()
        rule.onNodeWithText("5,0 / 7,7 GB").assertExists()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Teras"))
        rule.onNodeWithText("Teras").assertExists()
    }

    @Test fun rackPreviewSurvivesZeroTotalAndNulls() {
        val z = sample().let { it.copy(mem = it.mem.copy(totalMb = 0, swapTotalMb = 0), disk = null, tempC = null) }
        rule.setContent { PusatTheme { ServerRackPreview(z) } }
        rule.onNodeWithText("Browser Hermes").assertExists()
    }

    @Test fun rackSlotExpandsAndConfirmsAction() {
        var ran: String? = null
        rule.setContent {
            PusatTheme { ServerContent(ServerUi(stats = sample()), onRefresh = {}, onAction = { ran = it }, style = ServerStyle.C) }
        }
        val list = rule.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Browser Hermes"))
        rule.onNodeWithText("Browser Hermes").performClick()
        list.performScrollToNode(hasText("Tutup browser Hermes"))
        rule.onNodeWithText("chrome 1855 MB").assertExists()
        rule.onNodeWithText("Tutup browser Hermes").performClick()
        assertEquals(null, ran)
        rule.onNodeWithText("Ya, jalankan").performClick()
        assertEquals("close_hermes_browser", ran)
    }
}
