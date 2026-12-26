package id.dwiki.pusatpribadi.ui

import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import java.util.concurrent.TimeUnit

/** MockWebServer + DuitRepository for ViewModel tests that check which request an action sends. */
@OptIn(ExperimentalCoroutinesApi::class)
open class VmTestBase {
    lateinit var server: MockWebServer

    @Before fun startServer() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server = MockWebServer().apply { start() }
    }

    @After fun stopServer() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    fun repo() = DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = MemoryJsonCache())
    fun reply(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    fun next(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request sent")

    fun tx(id: Long = 7, source: String = "notification", category: String? = "Makan") = TransactionDto(
        id = id, occurredAt = "2026-12-10T05:00:00Z", wallet = "DANA", direction = "out", amountIdr = 25_000,
        counterparty = "WARUNG", category = category, kind = "spending", source = source,
    )

    companion object {
        const val TX_JSON = """{"id":7,"occurred_at":"2026-12-10T05:00:00Z","wallet":"DANA","direction":"out",
            "amount_idr":25000,"counterparty":"WARUNG","category":"Makan","kind":"spending","source":"notification"}"""
        const val GOAL_JSON = """{"id":2,"type":"saving","name":"Laptop","target_idr":8000000,"archived":false,
            "status":{"progress_idr":0,"target_idr":8000000,"pct":0.0,"state":"on_track"}}"""
    }
}
