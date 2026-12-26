package id.dwiki.pusatpribadi.data

import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.TaskSourceIn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TugasRepositoryTest {
    private lateinit var server: MockWebServer
    private val cache = MemoryJsonCache()

    private val taskJson = """[{"id":1,"source_id":2,"title":"Laporan","course_name":"Basis Data","type":"assignment",
        "due_at":"2026-12-12T06:00:00Z","status":"todo","url":"https://x/1","label":"IFLab"}]"""

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun repo() = TugasRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = cache)

    @Test
    fun emitsCacheThenNetworkAndStoresFresh() = runTest {
        server.enqueue(MockResponse().setBody(taskJson))
        server.enqueue(MockResponse().setBody(taskJson.replace("Laporan", "Laporan v2")))
        val first = repo().open().toList()
        assertEquals("Laporan", first.last().data!!.single().title)

        val second = repo().open().toList()
        assertTrue(second.first().loading)
        assertEquals("Laporan", second.first().data!!.single().title) // cached first
        assertEquals("Laporan v2", second.last().data!!.single().title)
        assertFalse(second.last().loading)
        assertNull(second.last().error)
        val req = server.takeRequest()
        assertTrue(req.path!!.startsWith("/v1/tasks?state=open"))
    }

    @Test
    fun networkFailureKeepsCachedDataWithError() = runTest {
        server.enqueue(MockResponse().setBody(taskJson))
        repo().open().toList()
        server.enqueue(MockResponse().setResponseCode(500))
        val emissions = repo().open().toList()
        assertEquals("Laporan", emissions.last().data!!.single().title)
        assertTrue(emissions.last().error != null)
        assertFalse(emissions.last().loading)
    }

    @Test
    fun notConfiguredReportsError() = runTest {
        val r = TugasRepository(api = { null }, cache = cache)
        val last = r.open().toList().last()
        assertEquals("Server belum diatur", last.error)
    }

    @Test
    fun saveTaskSourceSurfacesServerDetail() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"detail":"Token tidak valid"}"""))
        val result = repo().saveTaskSource(TaskSourceIn("moodle", "IFLab", "https://praktikum-iflab.gunadarma.ac.id", "x"))
        assertEquals("Token tidak valid", result.exceptionOrNull()?.message)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"base_url\":\"https://praktikum-iflab.gunadarma.ac.id\""))
    }

    @Test
    fun syncRateLimitSurfacesServerMessage() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"detail":"Tunggu sebentar sebelum menyegarkan lagi"}"""))
        val result = repo().syncTaskSource(3)
        assertEquals("Tunggu sebentar sebelum menyegarkan lagi", result.exceptionOrNull()?.message)
        assertEquals("/v1/task-sources/3/sync", server.takeRequest().path)
    }

    @Test
    fun patchAndDeleteHitTheRightPaths() = runTest {
        server.enqueue(MockResponse().setBody(taskJson.trim().removePrefix("[").removeSuffix("]").replace("todo", "done")))
        server.enqueue(MockResponse().setResponseCode(204))
        assertEquals("done", repo().setDone(1, true).getOrThrow().status)
        assertTrue(repo().deleteTask(1).isSuccess)
        assertEquals("PATCH", server.takeRequest().method)
        val del = server.takeRequest()
        assertEquals("DELETE", del.method)
        assertEquals("/v1/tasks/1", del.path)
    }
}
