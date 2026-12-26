package id.dwiki.pusatpribadi.ui.nav

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TabPagerNavTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun tabForRouteMapsTabsRootLegacyRoutesAndSubRoutes() {
        assertEquals(Dest.Ringkasan, tabForRoute(TABS_ROUTE))
        assertEquals(Dest.Duit, tabForRoute(TABS_ROUTE, Dest.Duit))
        assertEquals(Dest.Tugas, tabForRoute(TABS_ROUTE, Dest.Tugas))
        assertEquals(Dest.Hermes, tabForRoute(TABS_ROUTE, Dest.Hermes))

        // Legacy tab routes stay mapped for backwards compatibility
        assertEquals(Dest.Ringkasan, tabForRoute("ringkasan"))
        assertEquals(Dest.Duit, tabForRoute("duit"))
        assertEquals(Dest.Tugas, tabForRoute("tugas"))
        assertEquals(Dest.Hermes, tabForRoute("hermes"))

        // Nested sub-routes and global routes
        assertEquals(Dest.Ringkasan, tabForRoute("arsip"))
        assertEquals(Dest.Ringkasan, tabForRoute("arsip/dokumen"))
        assertEquals(Dest.Duit, tabForRoute("duit/goals"))
        assertEquals(Dest.Duit, tabForRoute("duit/investasi"))
        assertNull(tabForRoute("pengaturan"))
        assertNull(tabForRoute("pengaturan/server"))
    }

    @Test
    fun tappingNavigationBarTabsSwitchesActivePagerPageAndTopBar() {
        compose.setContent {
            PusatTheme {
                AppNav(settingsContent = { _, _ -> Text("isi pengaturan") })
            }
        }

        // Starts on Ringkasan
        compose.onNodeWithText("Teras").assertIsDisplayed()

        // Tap Duit -> switches to Duit page and TopAppBar shows Duit
        compose.onNodeWithText("Duit", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Minggu").assertIsDisplayed()

        // Tap Tugas -> switches to Tugas page
        compose.onAllNodesWithText("Tugas", useUnmergedTree = true).onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Tugas", useUnmergedTree = true).onFirst().assertIsDisplayed()

        // Tap Agent -> switches to Agent page
        compose.onAllNodesWithText("Agent", useUnmergedTree = true).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Antigravity 24/7 siap.").assertIsDisplayed()
    }

    @Test
    fun openHermesTickJumpsDirectlyToHermesTab() {
        compose.setContent {
            PusatTheme {
                AppNav(openHermesTick = 1)
            }
        }

        compose.waitForIdle()
        compose.onNodeWithText("Antigravity 24/7 siap.").assertIsDisplayed()
    }

    @Test
    fun reducedMotionTabSwitchScrollsInstantlyToTargetPage() {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                PusatTheme {
                    AppNav(settingsContent = { _, _ -> Text("isi pengaturan") })
                }
            }
        }

        compose.onAllNodesWithText("Agent", useUnmergedTree = true).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Antigravity 24/7 siap.").assertIsDisplayed()

        compose.onNodeWithText("Ringkasan", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Teras").assertIsDisplayed()
    }
}
