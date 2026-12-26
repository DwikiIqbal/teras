package id.dwiki.pusatpribadi.ui.layout

import id.dwiki.pusatpribadi.data.remote.DayDto
import id.dwiki.pusatpribadi.ui.duit.hero.calendarStats
import org.junit.Assert.assertEquals
import org.junit.Test

class SectionLayoutTest {
    private val ids = listOf("hero", "tugas", "target", "transaksi")

    @Test
    fun emptyStoreGivesDefaultsAllVisible() {
        assertEquals(ids.map { LayoutEntry(it, true) }, parseLayout(null, ids))
    }

    @Test
    fun storedOrderAndHiddenSurviveAndNewSectionsAppear() {
        val l = parseLayout("transaksi,-target,hero,gone", ids)
        assertEquals(listOf(LayoutEntry("transaksi", true), LayoutEntry("target", false), LayoutEntry("hero", true),
            LayoutEntry("tugas", true)), l)
        assertEquals("transaksi,-target,hero,tugas", serializeLayout(l))
    }

    @Test
    fun newSectionLandsAfterItsDefaultNeighbourInASavedLayout() {
        val l = parseLayout("hero,tugas,-target,-server,transaksi", Sections.RINGKASAN.map { it.first })
        assertEquals("hero,akses,tugas,-target,-server,transaksi", serializeLayout(l))
    }

    @Test
    fun moveAndToggle() {
        val l = parseLayout(null, ids)
        assertEquals(listOf("tugas", "hero", "target", "transaksi"), moveSection(l, "tugas", -1).map { it.id })
        assertEquals(l, moveSection(l, "hero", -1))
        assertEquals(l, moveSection(l, "transaksi", 1))
        assertEquals(LayoutEntry("target", false), toggleSection(l, "target").first { it.id == "target" })
        assertEquals(listOf("hero", "tugas", "transaksi"), visibleIds(toggleSection(l, "target")))
    }

    @Test
    fun calendarStatsSummariseTheMonth() {
        val days = listOf(DayDto("2026-12-01", 220_000), DayDto("2026-12-02", 0), DayDto("2026-12-03", 90_000),
            DayDto("2026-12-04", 0))
        val s = calendarStats(days)
        assertEquals(310_000L, s.total)
        assertEquals(77_500L, s.averagePerDay)
        assertEquals(2, s.noSpendDays)
        assertEquals("2026-12-01", s.busiest?.date)
    }
}
