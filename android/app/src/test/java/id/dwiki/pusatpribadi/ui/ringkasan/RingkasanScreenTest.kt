package id.dwiki.pusatpribadi.ui.ringkasan

import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import id.dwiki.pusatpribadi.data.DuitRepository
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import id.dwiki.pusatpribadi.ui.tugas.TugasScreen
import id.dwiki.pusatpribadi.ui.tugas.TugasViewModel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Screens load when shown (resumed), not once per ViewModel lifetime, so returning to the app refreshes. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RingkasanScreenTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = MockResponse().setBody("[]")
            }
            start()
        }
    }

    @After fun tearDown() { server.shutdown() }

    private fun repo() = TugasRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())

    @Test
    fun ringkasanFetchesWhenShownNotWhenCreated() {
        val vm = RingkasanViewModel(repo())
        Thread.sleep(300)
        assertEquals(0, server.requestCount)
        compose.setContent { PusatTheme { RingkasanScreen(vm) {} } }
        compose.waitUntil(5_000) { server.requestCount >= 1 }
    }

    @Test
    fun showsMonthTotalAndChangeChip() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.path!!.startsWith("/v1/summary") -> MockResponse().setBody(RingkasanViewModelTest.SUMMARY)
                else -> MockResponse().setBody("[]")
            }
        }
        val duit = DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())
        val vm = RingkasanViewModel(repo(), duit)
        compose.setContent { PusatTheme { RingkasanScreen(vm) {} } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Rp1.850.000").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("12% dari Nov").assertExists()
        compose.onNodeWithText("Minggu ini Rp412rb").assertExists()
    }

    @Test
    fun tugasFetchesWhenShownNotWhenCreated() {
        val vm = TugasViewModel(repo())
        Thread.sleep(300)
        assertEquals(0, server.requestCount)
        compose.setContent { PusatTheme { TugasScreen(vm) } }
        compose.waitUntil(5_000) { server.requestCount >= 3 } // open, done, sources
    }

    @Test
    fun hiddenSectionsAreNotShown() {
        val vm = RingkasanViewModel(repo())
        compose.setContent { PusatTheme { RingkasanScreen(vm, layout = listOf("transaksi")) {} } }
        compose.onNodeWithText("Transaksi terakhir").assertExists()
        compose.onNodeWithText("Hari ini").assertDoesNotExist()
        compose.onNodeWithText("Server").assertDoesNotExist()
        compose.onNodeWithText("Mulai scan").assertDoesNotExist()
    }

    @Test
    fun aksesSectionShowsQuickAccessCard() {
        val vm = RingkasanViewModel(repo())
        var scans = 0
        compose.setContent { PusatTheme { RingkasanScreen(vm, layout = listOf("akses"), onScan = { scans++ }) {} } }
        compose.onNodeWithText("Mulai scan").performClick()
        assertEquals(1, scans)
    }
}
