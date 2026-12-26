package id.dwiki.pusatpribadi.ui.server

import id.dwiki.pusatpribadi.data.remote.ServerActionInfoDto
import id.dwiki.pusatpribadi.data.remote.ServerGroupDto
import id.dwiki.pusatpribadi.data.remote.ServerMemDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerAppsTest {
    private fun stats(total: Long, groups: List<ServerGroupDto>, actions: List<ServerActionInfoDto> = emptyList(), used: Long = total * 2) =
        ServerStatsDto(mem = ServerMemDto(totalMb = total, availableMb = 0, usedMb = used, swapTotalMb = 0, swapUsedMb = 0),
            groups = groups, actions = actions)

    @Test fun sharesClampAndZeroTotalIsSafe() {
        val apps = serverApps(stats(0, listOf(ServerGroupDto("Immich", 1890), ServerGroupDto("tiny", 5))))
        assertEquals(listOf("Immich"), apps.map { it.name })
        assertEquals(1f, apps[0].share)
        // zero total must not divide by zero; used > total clamps to 1
        assertEquals(1f, memFraction(stats(0, emptyList(), used = 500)))
        assertEquals(0f, memFraction(stats(0, emptyList())))
    }

    @Test fun biggestFirstAndFractionOfTotal() {
        val apps = serverApps(stats(1000, listOf(ServerGroupDto("a", 100), ServerGroupDto("b", 400))))
        assertEquals(listOf("b", "a"), apps.map { it.name })
        assertEquals(0.4f, apps[0].share)
    }

    @Test fun actionsAttachToTheirApp() {
        val a = listOf(ServerActionInfoDto("close_hermes_browser", "Tutup browser Hermes"),
            ServerActionInfoDto("restart_teras_api", "Restart API"), ServerActionInfoDto("close_libreoffice", "Tutup LibreOffice"))
        assertEquals(listOf("close_hermes_browser"), actionsFor("Browser Hermes", a).map { it.id })
        assertEquals(listOf("restart_teras_api"), actionsFor("Teras", a).map { it.id })
        assertEquals(listOf("close_libreoffice"), orphanActions(listOf("Browser Hermes", "Teras"), a).map { it.id })
    }
}
