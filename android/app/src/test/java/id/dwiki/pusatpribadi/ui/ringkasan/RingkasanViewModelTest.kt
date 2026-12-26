package id.dwiki.pusatpribadi.ui.ringkasan

import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.JsonCache
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.Period
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class RingkasanViewModelTest {
    private lateinit var server: MockWebServer
    private val now = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZoneId.of("Asia/Jakarta"))

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { start() }
    }

    @After fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    private fun t(id: Int, due: String?) =
        """{"id":$id,"title":"T$id","type":"assignment","status":"todo","label":"IFLab","due_at":${due?.let { "\"$it\"" } ?: "null"}}"""

    @Test
    fun exposesTwoNearestOpenTasksAndCount() = runBlocking {
        server.enqueue(MockResponse().setBody(
            "[" + listOf(t(1, null), t(2, "2026-12-20T16:59:00Z"), t(3, "2026-12-12T02:00:00Z"), t(4, "2026-12-11T06:00:00Z"))
                .joinToString(",") + "]",
        ))
        val repo = TugasRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())
        val vm = RingkasanViewModel(repo) { now }
        vm.refresh()
        val summary = withTimeout(5_000) { vm.tugas.first { it != null && !it.loading } }!!
        assertEquals(4, summary.openCount)
        assertEquals(listOf(4L, 3L), summary.nearest.map { it.id })
    }

    @Test
    fun greetingByHour() {
        assertEquals("Selamat pagi, Dwiki", greetingFor(4))
        assertEquals("Selamat pagi, Dwiki", greetingFor(10))
        assertEquals("Selamat siang, Dwiki", greetingFor(13))
        assertEquals("Selamat sore, Dwiki", greetingFor(15))
        assertEquals("Selamat malam, Dwiki", greetingFor(18))
        assertEquals("Selamat malam, Dwiki", greetingFor(3))
        assertEquals("Selamat pagi, Budi", greetingFor(8, "Budi"))
        assertEquals("Selamat malam", greetingFor(22, "   "))
    }

    @Test
    fun dateLabelAndChangeChip() {
        assertEquals("Jumat, 11 Desember", dateLabelFor(now.toLocalDate()))
        assertEquals("12% dari Nov", changeChipText(12.1, "2026-11-01"))
        assertEquals("5% dari Nov", changeChipText(-5.0, "2026-11-01"))
        assertEquals(null, changeChipText(null, "2026-11-01"))
    }

    @Test
    fun staleSummaryMeansOffline() = runBlocking {
        val cache = MemoryJsonCache()
        server.enqueue(MockResponse().setBody(SUMMARY))
        val duit = DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = cache)
        duit.summary(Period.MONTH, now.toLocalDate()).collect { }
        server.shutdown()
        val tugas = TugasRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())
        val vm = RingkasanViewModel(tugas, duit) { now }
        vm.refresh()
        val ui = withTimeout(5_000) { vm.ui.first { !it.summary.loading } }
        assertEquals(1_850_000L, ui.summary.data!!.spent)
        assertEquals(true, ui.offline)
        assertEquals("Selamat siang, Dwiki".substringAfter(","), ui.greeting.substringAfter(","))
    }

    @Test
    fun dueChipText() {
        assertEquals("Hari ini", dueChip("2026-12-11T06:00:00Z", now).text)
        assertEquals("Besok", dueChip("2026-12-12T02:00:00Z", now).text)
        assertEquals(true, dueChip("2026-12-12T02:00:00Z", now).urgent)
        assertEquals("Terlambat", dueChip("2026-12-10T02:00:00Z", now).text)
        assertEquals("Min 20 Des", dueChip("2026-12-20T02:00:00Z", now).text)
        assertEquals(false, dueChip("2026-12-20T02:00:00Z", now).urgent)
    }

    @Test
    fun subsequentRefreshKeepsLoadedDataWithoutLoadingFlash() = runBlocking {
        // Cache returns null on get (simulating slow/uncached read) while server responds, so refresh()
        // emits Loadable(data=null, loading=true) before fresh data arrives.
        val noReadCache = object : JsonCache {
            override suspend fun get(key: String): String? = null
            override suspend fun put(key: String, value: String) {}
        }
        var delayMs = 0L
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = when {
                    path.startsWith("/v1/tasks") -> "[${t(1, "2026-12-12T02:00:00Z")}]"
                    path.startsWith("/v1/summary") -> SUMMARY
                    path.startsWith("/v1/assets") -> """{"total_idr":0,"items":[]}"""
                    else -> "[]"
                }
                return MockResponse().setBody(body).apply {
                    if (delayMs > 0L) setBodyDelay(delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                }
            }
        }

        val tugas = TugasRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = noReadCache)
        val duit = DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = noReadCache)
        val vm = RingkasanViewModel(tugas, duit) { now }
        vm.refresh()
        withTimeout(5_000) {
            vm.ui.first { !it.summary.loading && it.summary.data != null }
            vm.tugas.first { it != null && !it.loading }
        }

        // Trigger a second refresh when server hangs/slows down -> existing data remains visible
        delayMs = 500L
        vm.refresh()
        assertEquals(1_850_000L, vm.ui.value.summary.data?.spent)
        assertEquals(1, vm.tugas.value?.nearest?.size)
    }

    @Test
    fun emptyTugasLoadedOnceRemainsTrueOnRefresh() = runBlocking {
        server.enqueue(MockResponse().setBody("[]"))
        val repo = TugasRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())
        val vm = RingkasanViewModel(repo) { now }
        vm.refresh()
        val loaded = withTimeout(5_000) { vm.tugas.first { it != null && !it.loading } }!!
        assertEquals(true, loaded.loadedOnce)
        assertEquals(0, loaded.openCount)

        server.enqueue(MockResponse().setBody("[]").setBodyDelay(400, java.util.concurrent.TimeUnit.MILLISECONDS))
        vm.refresh()
        assertEquals(true, vm.tugas.value?.loadedOnce)
    }

    companion object {
        const val SUMMARY = """{"period":"month","range":{"start":"2026-12-01","end":"2026-12-11"},
            "spent":1850000,"income":0,"spent_this_week":412000,"spent_today":0,
            "previous":{"start":"2026-11-01","end":"2026-11-11","spent":1650000},"change_pct":12.1,
            "categories":[],"arc":[{"name":"Makan","share":42.2}],"weeks":[],"needs_review":0}"""
    }
}
