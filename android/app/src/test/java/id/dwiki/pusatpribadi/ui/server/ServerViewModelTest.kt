package id.dwiki.pusatpribadi.ui.server

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import id.dwiki.pusatpribadi.data.ServerRepository
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.ui.VmTestBase
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ServerViewModelTest : VmTestBase() {
    private val stats = """{"at":"2026-12-13T00:00:00Z","uptime_s":691200,"cpu_percent":12.5,"cores":4,"load":[1.5,2.7,1.4],
        "temp_c":44.0,"mem":{"total_mb":7856,"available_mb":2764,"used_mb":5092,"swap_total_mb":8063,"swap_used_mb":1638},
        "disk":{"total_gb":460,"used_gb":83},
        "groups":[{"name":"Browser Hermes","mb":2300,"container":false,"items":[{"name":"chrome","mb":1855}]},
                  {"name":"Teras","mb":580,"container":true,"items":[{"name":"hermes","mb":323},{"name":"api","mb":120}]}],
        "teras":[{"service":"api","state":"running","status":"Up 10 hours"}],
        "actions":[{"id":"close_hermes_browser","label":"Tutup browser Hermes","available":true},
                   {"id":"close_libreoffice","label":"Tutup LibreOffice","available":false}]}"""

    private fun serverRepo() = ServerRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") })

    @Test
    fun loadsStatsAndRunsAnAction() = runBlocking<Unit> {
        reply(stats)
        reply("""{"id":"close_hermes_browser","message":"3 proses ditutup"}""")
        reply(stats)
        val vm = ServerViewModel(serverRepo(), autoRefreshMs = null)
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.stats != null } }
        assertEquals("/v1/server", next().path)
        vm.run("close_hermes_browser")
        val req = next()
        assertEquals("/v1/server/actions/close_hermes_browser", req.path)
        assertEquals("POST", req.method)
        withTimeout(5_000) { vm.ui.first { it.message == "3 proses ditutup" } }
    }

    @Test
    fun agentDownShowsTheServerMessage() = runBlocking<Unit> {
        reply("""{"detail":"Agen server belum jalan (teras-agent). Jalankan deploy ulang."}""", 503)
        val vm = ServerViewModel(serverRepo(), autoRefreshMs = null)
        vm.refresh()
        val ui = withTimeout(5_000) { vm.ui.first { it.message != null } }
        assertTrue(ui.message!!.contains("Agen server"))
    }
}
