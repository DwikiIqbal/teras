package id.dwiki.pusatpribadi.ui.server

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ServerScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun screenShowsMemoryGroupsAndAsksBeforeAnAction() {
        val parsed = sample()
        var ran: String? = null
        compose.setContent { PusatTheme { ServerContent(ServerUi(stats = parsed), onRefresh = {}, onAction = { ran = it }) } }
        compose.onNodeWithText("5,0", substring = true).assertExists()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Browser Hermes"))
        compose.onNodeWithText("Browser Hermes").assertExists()
        compose.onNodeWithText("Browser Hermes").performClick()  // expand the app card
        list.performScrollToNode(hasText("Tutup browser Hermes"))
        compose.onNodeWithText("Tutup browser Hermes").performClick()
        assertEquals(null, ran)  // a confirmation comes first
        compose.onNodeWithText("Ya, jalankan").performClick()
        assertEquals("close_hermes_browser", ran)
    }
}
