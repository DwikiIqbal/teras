package id.dwiki.pusatpribadi.ui.nav

import org.junit.Assert.assertTrue
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AppNavTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bottomBarIsRingkasanDuitTugasHermes() {
        compose.setContent { PusatTheme { AppNav() } }
        listOf("Ringkasan", "Duit", "Tugas", "Agent").forEach {
            // Ringkasan also shows a "Tugas" card, so match at least one node per tab label.
            compose.onAllNodesWithText(it, useUnmergedTree = true).onFirst().assertExists()
        }
        compose.onAllNodesWithText("Server", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun ringkasanShowsTerasLogoAndNameInTopBar() {
        compose.setContent {
            PusatTheme { AppNav(settingsContent = { _, _ -> Text("isi pengaturan") }) }
        }
        compose.onAllNodesWithText("Ringkasan", useUnmergedTree = true).assertCountEquals(1) // bottom-nav label only
        compose.onNodeWithText("Teras").assertIsDisplayed()
        compose.onNodeWithContentDescription("Logo Teras").assertExists()
        compose.onNodeWithContentDescription("Pengaturan").assertExists()
    }

    @Test
    fun gearOpensSettings() {
        compose.setContent {
            PusatTheme { AppNav(settingsContent = { _, _ -> Text("isi pengaturan") }) }
        }
        compose.onNodeWithContentDescription("Pengaturan").performClick()
        compose.onNodeWithText("isi pengaturan").assertIsDisplayed()
    }

    @Test
    fun serverOpensFromPengaturan() {
        compose.setContent {
            PusatTheme {
                AppNav(settingsContent = { _, onOpenServer ->
                    Button(onClick = onOpenServer) { Text("Status server") }
                })
            }
        }
        compose.onNodeWithContentDescription("Pengaturan").performClick()
        compose.onNodeWithText("Status server").performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Server").fetchSemanticsNodes().isNotEmpty())  // the Server page title
    }

    @Test
    fun clickingDuitShowsDuitScreen() {
        compose.setContent { PusatTheme { AppNav() } }
        compose.onNodeWithText("Duit", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Minggu").assertIsDisplayed()
    }

    @Test
    fun clickingTabFromSettingsReturnsDirectlyToThatTabForAllTabs() {
        compose.setContent {
            PusatTheme { AppNav(settingsContent = { _, _ -> Text("isi pengaturan") }) }
        }

        // 1. Ringkasan -> Settings -> Ringkasan
        compose.onNodeWithContentDescription("Pengaturan").performClick()
        compose.onNodeWithText("isi pengaturan").assertIsDisplayed()
        compose.onNodeWithText("Ringkasan", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Teras").assertIsDisplayed()

        // 2. Duit -> Settings -> Duit
        compose.onNodeWithText("Duit", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Minggu").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pengaturan").performClick()
        compose.onNodeWithText("isi pengaturan").assertIsDisplayed()
        compose.onNodeWithText("Duit", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Minggu").assertIsDisplayed()

        // 3. Tugas -> Settings -> Ringkasan (cross-tab from settings)
        compose.onNodeWithText("Tugas", useUnmergedTree = true).performClick()
        compose.onNodeWithContentDescription("Pengaturan").performClick()
        compose.onNodeWithText("isi pengaturan").assertIsDisplayed()
        compose.onNodeWithText("Ringkasan", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Teras").assertIsDisplayed()

        // 4. Agent -> Settings -> Agent
        compose.onAllNodesWithText("Agent", useUnmergedTree = true).onFirst().performClick()
        compose.onNodeWithText("Antigravity 24/7 siap.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pengaturan").performClick()
        compose.onNodeWithText("isi pengaturan").assertIsDisplayed()
        compose.onAllNodesWithText("Agent", useUnmergedTree = true).onFirst().performClick()
        compose.onNodeWithText("Antigravity 24/7 siap.").assertIsDisplayed()
    }

    @Test
    fun tabForRouteMapsNestedSubScreensToOwningTab() {
        assertEquals(Dest.Ringkasan, tabForRoute("ringkasan"))
        assertEquals(Dest.Ringkasan, tabForRoute("arsip"))
        assertEquals(Dest.Ringkasan, tabForRoute("arsip/tugas"))
        assertEquals(Dest.Ringkasan, tabForRoute("arsip/doc/12"))
        assertEquals(Dest.Ringkasan, tabForRoute(KEEP_ROUTE))
        assertEquals(Dest.Duit, tabForRoute("duit"))
        assertEquals(Dest.Duit, tabForRoute("duit/goals"))
        assertEquals(Dest.Tugas, tabForRoute("tugas"))
        assertEquals(Dest.Hermes, tabForRoute("hermes"))
        assertNull(tabForRoute("pengaturan"))
        assertNull(tabForRoute("pengaturan/server"))
    }

    @Test
    fun quickThemeToggleCallsCallback() {
        var clicks = 0
        compose.setContent {
            PusatTheme(darkTheme = false) {
                AppNav(
                    settingsContent = { _, _ -> Text("isi pengaturan") },
                    isDark = false,
                    onToggleTheme = { clicks++ },
                )
            }
        }
        compose.onNodeWithContentDescription("Mode gelap").performClick()
        assertEquals(1, clicks)
    }
}
