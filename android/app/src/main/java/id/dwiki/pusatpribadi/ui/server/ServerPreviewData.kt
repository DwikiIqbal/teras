package id.dwiki.pusatpribadi.ui.server

import id.dwiki.pusatpribadi.data.remote.ServerActionInfoDto
import id.dwiki.pusatpribadi.data.remote.ServerDiskDto
import id.dwiki.pusatpribadi.data.remote.ServerGroupDto
import id.dwiki.pusatpribadi.data.remote.ServerItemDto
import id.dwiki.pusatpribadi.data.remote.ServerMemDto
import id.dwiki.pusatpribadi.data.remote.ServerStatsDto
import id.dwiki.pusatpribadi.data.remote.TerasServiceDto

/** Static example stats so Kustomisasi can preview each Server style without a server. */
fun previewStats(): ServerStatsDto = ServerStatsDto(
    uptimeS = 691_200, cpuPercent = 12.5, cores = 4, load = listOf(1.5, 2.7, 1.4), tempC = 44.0,
    mem = ServerMemDto(totalMb = 7856, availableMb = 2764, usedMb = 5092, swapTotalMb = 8063, swapUsedMb = 1638),
    disk = ServerDiskDto(totalGb = 460, usedGb = 83),
    groups = listOf(
        ServerGroupDto("Browser Hermes", 2300, false, listOf(ServerItemDto("chrome", 1855))),
        ServerGroupDto("Teras", 580, true, listOf(ServerItemDto("hermes", 323), ServerItemDto("api", 120))),
    ),
    teras = listOf(TerasServiceDto("api", "running", "Up 10 hours")),
    actions = listOf(ServerActionInfoDto("close_hermes_browser", "Tutup browser Hermes", true)),
)
