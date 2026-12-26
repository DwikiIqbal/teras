package id.dwiki.pusatpribadi.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ServerMemDto(
    @SerialName("total_mb") val totalMb: Long,
    @SerialName("available_mb") val availableMb: Long,
    @SerialName("used_mb") val usedMb: Long,
    @SerialName("swap_total_mb") val swapTotalMb: Long,
    @SerialName("swap_used_mb") val swapUsedMb: Long,
)

@Serializable
data class ServerDiskDto(@SerialName("total_gb") val totalGb: Long, @SerialName("used_gb") val usedGb: Long)

@Serializable
data class ServerItemDto(val name: String, val mb: Long)

@Serializable
data class ServerGroupDto(val name: String, val mb: Long, val container: Boolean = false,
                          val items: List<ServerItemDto> = emptyList())

@Serializable
data class TerasServiceDto(val service: String, val state: String, val status: String = "")

@Serializable
data class ServerActionInfoDto(val id: String, val label: String, val available: Boolean = true)

@Serializable
data class ServerStatsDto(
    @SerialName("uptime_s") val uptimeS: Long = 0,
    @SerialName("cpu_percent") val cpuPercent: Double = 0.0,
    val cores: Int = 1,
    val load: List<Double> = emptyList(),
    @SerialName("temp_c") val tempC: Double? = null,
    val mem: ServerMemDto,
    val disk: ServerDiskDto? = null,
    val groups: List<ServerGroupDto> = emptyList(),
    val teras: List<TerasServiceDto> = emptyList(),
    val actions: List<ServerActionInfoDto> = emptyList(),
)

@Serializable
data class ServerActionDto(val id: String, val message: String)
