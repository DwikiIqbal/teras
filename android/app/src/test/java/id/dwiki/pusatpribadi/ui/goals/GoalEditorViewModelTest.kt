package id.dwiki.pusatpribadi.ui.goals

import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.GoalStatusDto
import id.dwiki.pusatpribadi.ui.VmTestBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class GoalEditorViewModelTest : VmTestBase() {
    @Test
    fun limitNeedsCategory() {
        val vm = GoalEditorViewModel(repo(), null)
        vm.save(type = "limit", name = "Makan", target = "1jt", category = null, deadline = null)
        assertEquals("Pilih kategori untuk batas belanja", vm.ui.value.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun createSaving() = runBlocking<Unit> {
        reply(GOAL_JSON)
        val vm = GoalEditorViewModel(repo(), null)
        vm.save(type = "saving", name = " Laptop ", target = "8jt", category = "Makan", deadline = "2027-06-30")
        val req = next()
        assertEquals("POST", req.method)
        assertEquals("""{"type":"saving","name":"Laptop","target_idr":8000000,"deadline":"2027-06-30"}""", req.body.readUtf8())
        withTimeout(5_000) { vm.ui.first { it.saved } }
    }

    @Test
    fun createLimitSendsCategoryNotDeadline() = runBlocking<Unit> {
        reply(GOAL_JSON)
        GoalEditorViewModel(repo(), null).save("limit", "Jajan", "500rb", "Makan", "2027-01-01")
        assertEquals("""{"type":"limit","name":"Jajan","target_idr":500000,"category":"Makan"}""", next().body.readUtf8())
    }

    @Test
    fun editAndArchivePatch() = runBlocking<Unit> {
        reply(GOAL_JSON); reply(GOAL_JSON)
        val g = GoalDto(2, "saving", "Laptop", 8_000_000, status = GoalStatusDto(0, 8_000_000, 0.0, "on_track"))
        val vm = GoalEditorViewModel(repo(), g)
        vm.save("saving", "Laptop baru", "9jt", null, null)
        val req = next()
        assertEquals("PATCH", req.method)
        assertEquals("/v1/goals/2", req.path)
        assertEquals("""{"name":"Laptop baru","target_idr":9000000}""", req.body.readUtf8())
        vm.archive()
        assertEquals("""{"archived":true}""", next().body.readUtf8())
    }
}
