package id.dwiki.pusatpribadi.ui.duit.hero

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.remote.AssetItemDto
import id.dwiki.pusatpribadi.data.remote.AssetsDto
import id.dwiki.pusatpribadi.data.remote.DateRange
import id.dwiki.pusatpribadi.data.remote.DayDto
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.PreviousRange
import id.dwiki.pusatpribadi.data.remote.SummaryDto
import id.dwiki.pusatpribadi.ui.components.budgetArcDescription
import id.dwiki.pusatpribadi.ui.duit.assetCollapsedLine
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HeroStyleTest {
    @get:Rule
    val rule = createComposeRule()

    private val empty = SummaryDto(period = "month", range = DateRange("2026-12-01", "2026-12-12"), spent = 0, income = 0,
        spentThisWeek = 0, spentToday = 0, previous = PreviousRange("a", "b", 0))

    @Test
    fun idsAndDefault() {
        assertEquals(HeroStyle.C, HeroStyle.fromId("zzz"))
        assertEquals(HeroStyle.G, HeroStyle.fromId("G"))
        assertEquals(10, HeroStyle.entries.size)
    }

    @Test
    fun limitStylesFallBackWithoutLimitGoals() {
        assertEquals(HeroStyle.C, effectiveStyle(HeroStyle.E, emptyList<GoalDto>()))
        assertEquals(HeroStyle.C, effectiveStyle(HeroStyle.H, emptyList<GoalDto>()))
        assertEquals(HeroStyle.A, effectiveStyle(HeroStyle.A, emptyList<GoalDto>()))
    }

    @Test
    fun projectionIsLinearOnDailyAverage() {
        val days = (1..12).map { DayDto("2026-12-%02d".format(it), if (it == 1) 1_840_000 else 0) }
        assertEquals(4_753_333L, projection(days, 31))
        assertEquals(0L, projection(emptyList(), 31))
    }

    @Test
    fun arcDescriptionAndPaceCopy() {
        assertEquals("Terpakai 61 persen dari budget, waktu 39 persen", budgetArcDescription(61.0, 38.7))
        assertEquals("Belum ada budget", budgetArcDescription(null, 38.7))
        assertEquals("Waktu 39% · pengeluaran 61% → kebablasan", paceText("kebablasan", 61.0, 38.7))
        assertEquals("Atur budget bulanan", paceText(null, null, 38.7))
        assertEquals("Waktu 39% · kebablasan", paceCompactText("kebablasan", 61.0, 38.7))
        assertEquals("Atur budget bulanan", paceCompactText(null, null, 38.7))
    }

    @Test
    fun collapsedAssetLine() {
        val a = AssetsDto(totalIdr = 6_320_000, changeTodayIdr = 16_000,
            items = listOf(AssetItemDto("Gopay", "Lainnya", 239_000)))
        assertEquals("Aset Rp6,32jt · ▲Rp16rb hari ini", assetCollapsedLine(a))
        assertEquals("Aset Rp6,32jt · ▼Rp50rb hari ini", assetCollapsedLine(a.copy(changeTodayIdr = -50_000)))
    }

    @Test
    fun everyStyleRendersAnEmptySummary() {
        rule.setContent {
            androidx.compose.foundation.layout.Column {
                HeroStyle.entries.forEach { DuitHero(it, empty, emptyList(), onOpen = {}, flowCard = {}) }
            }
        }
        rule.waitForIdle()
    }
}
