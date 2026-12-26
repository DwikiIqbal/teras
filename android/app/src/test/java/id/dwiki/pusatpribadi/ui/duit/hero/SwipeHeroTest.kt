package id.dwiki.pusatpribadi.ui.duit.hero

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.remote.AssetItemDto
import id.dwiki.pusatpribadi.data.remote.AssetsDto
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SwipeHeroTest {
    @get:Rule
    val rule = createComposeRule()

    private val assets = AssetsDto(totalIdr = 6_406_500, changeTodayIdr = 94_000,
        items = listOf(AssetItemDto("Bibit", "Investasi", 2_833_000), AssetItemDto("Bank BRI", "Bank", 586_000)))

    @Test
    fun tappingTheAsetDotShowsTotalAssets() {
        rule.setContent { PusatTheme { SwipeHero(assets, onOpenAssets = {}) { Text("PENGELUARAN") } } }
        rule.onNodeWithText("PENGELUARAN").assertExists()
        rule.onNodeWithContentDescription("Aset").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Rp6.406.500").assertExists()
        rule.onNodeWithText("Rp2.833.000").assertExists()
    }

    @Test
    fun withoutAssetsThereIsOnePageAndNoDots() {
        rule.setContent { PusatTheme { SwipeHero(null, onOpenAssets = {}) { Text("PENGELUARAN") } } }
        rule.onNodeWithText("PENGELUARAN").assertExists()
        rule.onNodeWithContentDescription("Aset").assertDoesNotExist()
    }

    @Test
    fun minimizeCollapsesAndExpandsSmoothlyForBothPages() {
        var collapsed by mutableStateOf(false)
        rule.setContent {
            PusatTheme {
                SwipeHero(
                    assets = assets,
                    onOpenAssets = {},
                    collapsed = collapsed,
                    onToggleCollapse = { collapsed = !collapsed },
                    spendingCollapsedTitle = "Pengeluaran bulan ini",
                    spendingCollapsedSummary = "Rp1.840.000",
                ) {
                    Text("KARTU PENGELUARAN LENGKAP")
                }
            }
        }
        rule.onNodeWithText("KARTU PENGELUARAN LENGKAP").assertExists()
        rule.onNodeWithContentDescription("Perkecil kartu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Pengeluaran bulan ini").assertExists()
        rule.onNodeWithText("Rp1.840.000").assertExists()
        rule.onNodeWithText("KARTU PENGELUARAN LENGKAP").assertDoesNotExist()

        // Switching dot to Aset while minimized updates compact summary to total aset
        rule.onNodeWithContentDescription("Aset").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Total aset").assertExists()
        rule.onNodeWithText("Rp6.406.500", substring = true).assertExists()

        // Expanding brings back the full Aset card
        rule.onNodeWithContentDescription("Perbesar kartu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Rp2.833.000").assertExists()
    }

    @Test
    fun swipingMinimizedCardSwitchesPagesWithoutExpanding() {
        var collapsed by mutableStateOf(true)
        rule.setContent {
            PusatTheme {
                SwipeHero(
                    assets = assets,
                    onOpenAssets = {},
                    collapsed = collapsed,
                    onToggleCollapse = { collapsed = !collapsed },
                    spendingCollapsedTitle = "Pengeluaran bulan ini",
                    spendingCollapsedSummary = "Rp1.840.000",
                ) {
                    Text("KARTU PENGELUARAN LENGKAP")
                }
            }
        }
        rule.onNodeWithText("Pengeluaran bulan ini").assertExists()
        rule.onNodeWithText("Pengeluaran bulan ini").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue(collapsed)
        rule.onNodeWithText("Total aset").assertExists()
        rule.onNodeWithText("Rp6.406.500", substring = true).assertExists()
        rule.onNodeWithText("Rp2.833.000").assertDoesNotExist()
    }
}
