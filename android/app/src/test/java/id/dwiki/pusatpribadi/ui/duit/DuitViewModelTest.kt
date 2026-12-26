package id.dwiki.pusatpribadi.ui.duit

import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.Period
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.ringkasan.RingkasanViewModelTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class)
class DuitViewModelTest {
    private lateinit var server: MockWebServer
    private val paths = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val now = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZoneId.of("Asia/Jakarta"))

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    paths += request.path!!
                    return when {
                        request.path!!.startsWith("/v1/summary") -> MockResponse().setBody(RingkasanViewModelTest.SUMMARY)
                        request.path!!.contains("q=gagal") -> MockResponse().setResponseCode(500)
                        request.path!!.contains("q=dimsum") -> MockResponse().setBody(
                            """[{"id":99,"occurred_at":"2026-11-02T05:00:00Z","wallet":"DANA","direction":"in","amount_idr":50000,
                                "counterparty":"jual dimsum","kind":"income","source":"manual"}]""")
                        request.path!!.startsWith("/v1/investments") ->
                            MockResponse().setBody("""{"bibit":{"net_in":0},"reptile":{},"movements":[]}""")
                        else -> MockResponse().setBody("[]")
                    }
                }
            }
            start()
        }
    }

    @After fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    private fun tx(id: Long, at: String) = TransactionDto(id = id, occurredAt = at, wallet = "DANA", direction = "out",
        amountIdr = 10_000, kind = "spending", category = "Makan", source = "notification")

    @Test
    fun switchingToMingguAsksForWeek() = runBlocking {
        val repo = DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())
        val vm = DuitViewModel(repo) { now }
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.summary.data != null } }
        vm.setPeriod(Period.WEEK)
        assertEquals(Period.WEEK, vm.ui.value.period)
        withTimeout(5_000) { while (paths.none { it.startsWith("/v1/summary?period=week&date=2026-12-11") }) kotlinx.coroutines.delay(20) }
        assertTrue(paths.any { it.startsWith("/v1/summary?period=month") })
    }

    private fun vm(): DuitViewModel {
        val repo = DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())
        return DuitViewModel(repo, searchDebounceMs = 0) { now }
    }

    @Test
    fun searchQueriesServerAndRestores() = runBlocking<Unit> {
        val vm = vm()
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.summary.data != null } }
        vm.search("dimsum")
        withTimeout(5_000) { vm.ui.first { it.searchResults?.map { t -> t.id } == listOf(99L) } }
        assertTrue(paths.any { it.startsWith("/v1/transactions?") && it.contains("q=dimsum") && it.contains("limit=50") && !it.contains("from=") })
        assertEquals("dimsum", vm.ui.value.query)
        vm.search("")
        assertEquals(null, vm.ui.value.searchResults)
        assertEquals("", vm.ui.value.query)
    }

    @Test
    fun failedSearchStopsSearching() = runBlocking<Unit> {
        val vm = vm()
        vm.search("gagal")
        // Not stuck on "Mencari…" (searchResults == null): the list shows "Tidak ada yang cocok."
        withTimeout(5_000) { vm.ui.first { it.searchResults == emptyList<TransactionDto>() } }
        assertTrue(vm.ui.value.message != null)
    }

    private suspend fun waitPath(pred: (String) -> Boolean) =
        withTimeout(5_000) { while (paths.none(pred)) kotlinx.coroutines.delay(20) }

    @Test
    fun modeSwitchKeepsSummary() = runBlocking {
        val vm = vm()
        vm.refresh()
        withTimeout(5_000) { vm.ui.first { it.summary.data != null && !it.summary.loading } }
        val before = paths.count { it.startsWith("/v1/summary") }
        vm.setMode(FlowMode.Masuk)
        assertEquals(FlowMode.Masuk, vm.ui.value.mode)
        assertTrue(vm.ui.value.summary.data != null)
        assertEquals(before, paths.count { it.startsWith("/v1/summary") })
    }

    @Test
    fun prevPeriodRequestsPastAnchor() = runBlocking {
        val vm = vm()
        vm.refresh()
        vm.prevPeriod()
        assertEquals(java.time.LocalDate.of(2026, 11, 1), vm.ui.value.anchor)
        waitPath { it.startsWith("/v1/summary?period=month&date=2026-11-") }
    }

    @Test
    fun nextPeriodStopsAtCurrent() = runBlocking {
        val vm = vm()
        vm.refresh()
        vm.nextPeriod()
        assertEquals(now.toLocalDate(), vm.ui.value.anchor)
        vm.prevPeriod()
        vm.nextPeriod()
        assertEquals(now.toLocalDate(), vm.ui.value.anchor)
        assertTrue(vm.ui.value.isCurrent)
    }

    @Test
    fun selectBucketLoadsRangeAndKind() = runBlocking {
        val vm = vm()
        vm.refresh()
        vm.selectBucket(0, "2026-12-01", "2026-12-07")
        assertEquals(0, vm.ui.value.selectedBucket)
        waitPath { it.startsWith("/v1/transactions?from=2026-12-01&to=2026-12-07&kind=spending") }
        vm.selectBucket(0, "2026-12-01", "2026-12-07")
        assertEquals(null, vm.ui.value.selectedBucket)
    }

    @Test
    fun selisihBucketLoadsBothKinds() = runBlocking {
        val vm = vm()
        vm.refresh()
        vm.setMode(FlowMode.Selisih)
        vm.selectBucket(1, "2026-12-08", "2026-12-14")
        waitPath { it.contains("from=2026-12-08&to=2026-12-14&kind=spending") }
        waitPath { it.contains("from=2026-12-08&to=2026-12-14&kind=income") }
    }

    @Test
    fun lateOldResponseIsIgnored() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.path!!
                val p = request.path!!
                return when {
                    p.startsWith("/v1/summary?period=month&date=2026-11") ->
                        MockResponse().setBody(RingkasanViewModelTest.SUMMARY.replace("1850000", "999"))
                            .setBodyDelay(600, java.util.concurrent.TimeUnit.MILLISECONDS)
                    p.startsWith("/v1/summary") -> MockResponse().setBody(RingkasanViewModelTest.SUMMARY)
                    p.startsWith("/v1/investments") -> MockResponse().setBody("""{"bibit":{"net_in":0},"reptile":{},"movements":[]}""")
                    else -> MockResponse().setBody("[]")
                }
            }
        }
        val vm = vm()
        vm.refresh()
        vm.prevPeriod()
        vm.nextPeriod()
        withTimeout(5_000) { vm.ui.first { it.summary.data?.spent == 1_850_000L && !it.summary.loading } }
        kotlinx.coroutines.delay(900)
        assertEquals(1_850_000L, vm.ui.value.summary.data?.spent)
    }

    @Test
    fun toggleCategoryLoadsFive() = runBlocking {
        val vm = vm()
        vm.refresh()
        vm.toggleCategory("Makan")
        assertEquals("Makan", vm.ui.value.expandedCategory)
        waitPath { it.startsWith("/v1/transactions?from=2026-12-01&to=2026-12-11&category=Makan") && it.contains("limit=5") }
        vm.toggleCategory("Makan")
        assertEquals(null, vm.ui.value.expandedCategory)
    }

    @Test
    fun groupsByDayWithIndonesianLabels() {
        val incomeTx = tx(5, "2026-12-11T04:00:00Z").copy(direction = "in", kind = "income", amountIdr = 100_000, category = null)
        val transferTx = tx(6, "2026-12-11T02:00:00Z").copy(kind = "transfer", amountIdr = 500_000, category = null)
        val oldYearTx = tx(7, "2025-11-15T05:00:00Z")
        val groups = groupByDay(
            listOf(tx(1, "2026-12-11T03:00:00Z"), incomeTx, transferTx, tx(2, "2026-12-11T01:00:00Z"),
                tx(3, "2026-12-10T05:00:00Z"), tx(4, "2026-12-07T20:00:00Z"), oldYearTx),
            now,
        )
        assertEquals(listOf("Hari ini", "Kemarin", "Sel, 8 Des", "Sab, 15 Nov 2025"), groups.map { it.label })
        assertEquals(20_000L, groups[0].total)
        assertEquals(100_000L, groups[0].income)
        assertEquals("Desember 2026", groups[0].monthKey)
        assertEquals("November 2025", groups[3].monthKey)
        assertEquals(listOf(5L, 1L, 6L, 2L), groups[0].items.map { it.id })
    }

    @Test
    fun yearPeriodNavigatesAndOpensMonth() = runBlocking {
        assertEquals("2026", periodLabel(Period.YEAR, now.toLocalDate()))
        assertEquals("Naik 12% dari 2025", changeLine(12.1, "2025-01-01", Period.YEAR))

        val vm = vm()
        vm.setPeriod(Period.YEAR)
        assertEquals(Period.YEAR, vm.ui.value.period)
        waitPath { it.startsWith("/v1/summary?period=year&date=2026-12-11") }

        vm.prevPeriod()
        assertEquals(2025, vm.ui.value.anchor.year)
        waitPath { it.startsWith("/v1/summary?period=year&date=2025-01-01") }
        waitPath { it.startsWith("/v1/transactions?from=2025-01-01&to=2025-12-31") }

        vm.nextPeriod()
        assertEquals(2026, vm.ui.value.anchor.year)
        vm.nextPeriod() // stops at current year
        assertEquals(2026, vm.ui.value.anchor.year)

        vm.openMonth(2026, 10)
        assertEquals(Period.MONTH, vm.ui.value.period)
        assertEquals(java.time.LocalDate.of(2026, 10, 1), vm.ui.value.anchor)
        waitPath { it.startsWith("/v1/summary?period=month&date=2026-10-01") }
    }

    @Test
    fun changeLineBySign() {
        assertEquals("Naik 12% dari November", changeLine(12.1, "2026-11-01"))
        assertEquals("Turun 5% dari November", changeLine(-5.0, "2026-11-01"))
        assertEquals("Sama seperti November", changeLine(0.2, "2026-11-01"))
        assertEquals(null, changeLine(null, "2026-11-01"))
    }

    @Test
    fun correctingAWalletPutsTheBalanceAndReloadsAssets() = runBlocking {
        val vm = vm()
        vm.setAssetBalance("Bank Jago", 120_000)
        waitPath { it == "/v1/assets/Bank%20Jago/balance" }
        waitPath { it.startsWith("/v1/assets") && !it.contains("balance") }
    }
}
