package id.dwiki.pusatpribadi.ui.server

import id.dwiki.pusatpribadi.data.remote.ServerStatsDto

internal const val SAMPLE_STATS_JSON = """{"at":"2026-12-13T00:00:00Z","uptime_s":691200,"cpu_percent":12.5,"cores":4,"load":[1.5,2.7,1.4],
        "temp_c":44.0,"mem":{"total_mb":7856,"available_mb":2764,"used_mb":5092,"swap_total_mb":8063,"swap_used_mb":1638},
        "disk":{"total_gb":460,"used_gb":83},
        "groups":[{"name":"Browser Hermes","mb":2300,"container":false,"items":[{"name":"chrome","mb":1855}]},
                  {"name":"Teras","mb":580,"container":true,"items":[{"name":"hermes","mb":323},{"name":"api","mb":120}]}],
        "teras":[{"service":"api","state":"running","status":"Up 10 hours"}],
        "actions":[{"id":"close_hermes_browser","label":"Tutup browser Hermes","available":true},
                   {"id":"close_libreoffice","label":"Tutup LibreOffice","available":false}]}"""

internal fun sample(json: String = SAMPLE_STATS_JSON): ServerStatsDto =
    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(ServerStatsDto.serializer(), json)
