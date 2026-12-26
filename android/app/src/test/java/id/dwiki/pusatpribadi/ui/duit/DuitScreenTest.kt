package id.dwiki.pusatpribadi.ui.duit

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.ui.ringkasan.RingkasanViewModelTest
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DuitScreenTest {
    @get:Rule val compose = createComposeRule()
    private val server = MockWebServer()

    @After fun tearDown() { server.shutdown() }

    @Test
    fun emptyStateOffersFirstGoalAndHidesEmptyChart() {
        val vm = start(0, weeks = """[{"label":"Mg 1","current":0,"previous":0},{"label":"Mg 2","current":0,"previous":0}]""")
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Rp1.850.000").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Belum ada target. Ketuk untuk menambah.").assertExists()
        compose.onNodeWithText("Belum ada pengeluaran di periode ini.").assertExists()
        compose.onNodeWithText("Mg 1").assertDoesNotExist()
    }

    @Test
    fun asetCardShowsTotalAndNonZeroAccounts() {
        val vm = start(0, assets = """{"total_idr":2600000,"as_of":"2026-12-11T05:09:31Z","items":[
            {"name":"Bibit","group":"Tabungan","balance_idr":2000000},{"name":"Tunai","group":"Tunai","balance_idr":600000},
            {"name":"Kartu","group":"Kartu","balance_idr":0}]}""")
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Rp1.850.000").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithTag("duit-list").performScrollToNode(hasText("Rp2.600.000")) }.isSuccess
        }
        compose.onNodeWithText("Aset").assertExists()
        compose.onNodeWithText("Rp2.000.000").assertExists()
        compose.onNodeWithText("Kartu").assertDoesNotExist()
        compose.onNodeWithText("hari ini", substring = true).assertExists()
    }

    private fun start(needsReview: Int, weeks: String = "[]", assets: String? = null, income: Long = 0,
                      bucketTx: String = "[]"): DuitViewModel {
        val summary = RingkasanViewModelTest.SUMMARY.replace("\"needs_review\":0", "\"needs_review\":$needsReview")
            .replace("\"weeks\":[]", "\"weeks\":$weeks").replace("\"income\":0", "\"income\":$income")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.path!!.startsWith("/v1/summary") -> MockResponse().setBody(summary)
                request.path!!.startsWith("/v1/assets") ->
                    MockResponse().setBody(assets ?: """{"total_idr":0,"as_of":null,"items":[]}""")
                request.path!!.startsWith("/v1/transactions?from=") -> MockResponse().setBody(bucketTx)
                request.path!!.startsWith("/v1/investments") ->
                    MockResponse().setBody("""{"bibit":{"net_in":0},"reptile":{},"movements":[]}""")
                else -> MockResponse().setBody("[]")
            }
        }
        server.start()
        return DuitViewModel(DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache()))
    }

    @Test
    fun reviewBannerHiddenWhenNothingToCheck() {
        val vm = start(0)
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Rp1.850.000").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Perlu dicek", substring = true).assertDoesNotExist()
    }

    @Test
    fun reviewBannerShowsCount() {
        val vm = start(2)
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Perlu dicek (2)").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Naik 12% dari November").assertExists()
    }

    private fun shown(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun periodHeaderShowsMonth() {
        val vm = start(0)
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        shown("Desember 2026")
        compose.onNodeWithText("Hari ini").assertDoesNotExist()
    }

    @Test
    fun toggleShowsIncomeTotal() {
        val vm = start(0, income = 2_500_000)
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        shown("Rp1.850.000")
        compose.onNodeWithTag("seg-Pemasukan").performClick()
        shown("+Rp2.500.000")
    }

    @Test
    fun netNegativeShowsMinus() {
        val vm = start(0, income = 850_000)
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        shown("Rp1.850.000")
        compose.onNodeWithTag("seg-Selisih").performClick()
        shown("−Rp1.000.000")
    }

    @Test
    fun tappingBarShowsBucketList() {
        val vm = start(0, weeks = """[{"label":"Mg 1","start":"2026-12-01","end":"2026-12-07","current":40000,"previous":10000}]""",
            bucketTx = """[{"id":9,"occurred_at":"2026-12-02T05:00:00Z","wallet":"DANA","direction":"out","amount_idr":40000,
                "counterparty":"Warung Bu Sri","kind":"spending","category":"Makan","source":"notification"}]""")
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        shown("Mg 1")
        compose.onNodeWithTag("bar-0").performClick()
        shown("Warung Bu Sri")
    }

    @Test
    fun yearTabAndDailyIncomeSpendingDisplayCleanly() {
        val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Jakarta"))
        val txs = """[
            {"id":1,"occurred_at":"${today}T02:00:00Z","wallet":"DANA","direction":"in","amount_idr":100000,"counterparty":"Bonus","kind":"income","source":"manual"},
            {"id":2,"occurred_at":"${today}T03:00:00Z","wallet":"Tunai","direction":"out","amount_idr":25000,"counterparty":"Kopi","kind":"spending","category":"Makan","source":"manual"}
        ]"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.path!!.startsWith("/v1/summary?period=year") -> MockResponse().setBody(
                    """{"period":"year","range":{"start":"2026-01-01","end":"2026-12-12"},"spent":500000,"income":1500000,"spent_this_week":0,"spent_today":0,
                        "previous":{"start":"2025-01-01","end":"2025-12-12","spent":400000},"change_pct":25.0,"categories":[],"arc":[],
                        "weeks":[{"label":"Jan","start":"2026-01-01","end":"2026-01-31","current":200000,"previous":100000,"income":1500000,"previous_income":0}],"needs_review":0}""",
                )
                request.path!!.startsWith("/v1/summary") -> MockResponse().setBody(RingkasanViewModelTest.SUMMARY)
                request.path!!.startsWith("/v1/assets") -> MockResponse().setBody("""{"total_idr":0,"as_of":null,"items":[]}""")
                request.path!!.startsWith("/v1/investments") -> MockResponse().setBody("""{"bibit":{"net_in":0},"reptile":{},"movements":[]}""")
                request.path!!.startsWith("/v1/transactions") -> MockResponse().setBody(txs)
                else -> MockResponse().setBody("[]")
            }
        }
        server.start()
        val vm = DuitViewModel(DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache()))
        compose.setContent { PusatTheme { DuitScreen(vm) } }
        compose.onNodeWithTag("duit-list").performScrollToNode(hasText("Bonus"))
        shown("+Rp100.000")
        shown("−Rp25.000")

        compose.onNodeWithTag("duit-list").performScrollToNode(hasText("Tahun"))
        compose.onNodeWithTag("seg-Tahun").performClick()
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithTag("duit-list").performScrollToNode(hasText("Ringkasan per bulan")) }.isSuccess
        }
        shown("Januari")
    }
}
