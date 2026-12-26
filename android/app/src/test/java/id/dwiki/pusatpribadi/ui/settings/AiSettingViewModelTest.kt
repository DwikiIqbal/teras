package id.dwiki.pusatpribadi.ui.settings

import id.dwiki.pusatpribadi.ui.VmTestBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class AiSettingViewModelTest : VmTestBase() {
    @Test
    fun loadsThenTurnsOff() = runBlocking<Unit> {
        reply("""{"llm_enabled":true}""")
        reply("""{"llm_enabled":false}""")
        val vm = AiSettingViewModel(repo())
        vm.load()
        withTimeout(5_000) { vm.ui.first { it.enabled == true } }
        assertEquals("GET", next().method)
        vm.setEnabled(false)
        val req = next()
        assertEquals("PUT", req.method)
        assertEquals("""{"llm_enabled":false}""", req.body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.enabled == false } }
    }
}
