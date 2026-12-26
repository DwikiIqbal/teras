package id.dwiki.pusatpribadi.data

import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.EntryRequest
import id.dwiki.pusatpribadi.data.remote.TxPatch
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class DuitRepositoryTest {
    private lateinit var server: MockWebServer
    private val cache = MemoryJsonCache()
    private val day = LocalDate.of(2026, 12, 11)

    private val summaryJson = """{"period":"month","range":{"start":"2026-12-01","end":"2026-12-11"},
        "spent":1850000,"income":2500000,"spent_this_week":412000,"spent_today":325000,
        "previous":{"start":"2026-11-01","end":"2026-11-11","spent":1650000},"change_pct":12.1,
        "categories":[{"name":"Makan","amount":780000,"share":42.2,"colour_token":"orange/main"}],
        "arc":[{"name":"Makan","share":42.2}],"weeks":[{"label":"Mg 1","current":380000,"previous":310000}],
        "needs_review":2}"""

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun repo() = DuitRepository(api = { ApiFactory.create(server.url("/").toString(), "t0k") }, cache = cache)

    @Test
    fun emptyCacheThenFresh() = runBlocking {
        server.enqueue(MockResponse().setBody(summaryJson))
        val states = repo().summary(Period.MONTH, day).toList()
        assertEquals(2, states.size)
        assertTrue(states[0].loading && states[0].data == null)
        assertEquals(1_850_000L, states[1].data!!.spent)
        assertEquals(12.1, states[1].data!!.changePct!!, 0.0)
        assertNull(states[1].error)
        val req = server.takeRequest()
        assertEquals("/v1/summary?period=month&date=2026-12-11", req.path)
    }

    @Test
    fun cachedDataStaysWhenServerIsDown() = runBlocking {
        server.enqueue(MockResponse().setBody(summaryJson))
        repo().summary(Period.MONTH, day).toList()
        server.shutdown()
        val states = repo().summary(Period.MONTH, day).toList()
        assertEquals(1_850_000L, states[0].data!!.spent)
        val last = states.last()
        assertEquals(1_850_000L, last.data!!.spent)
        assertTrue(last.stale)
        assertEquals(UNREACHABLE, last.error)
    }

    @Test
    fun unauthorizedSaysTokenSalah() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"detail":"unauthorized"}"""))
        assertEquals("Token salah", repo().goals().toList().last().error)
    }

    @Test
    fun patchSendsOnlyChosenFieldsAndUnlinkSendsNullGoal() = runBlocking {
        server.enqueue(MockResponse().setBody(TX))
        server.enqueue(MockResponse().setBody(TX))
        repo().patchTransaction(7, TxPatch(category = "Makan", applyPast = true))
        repo().patchTransaction(7, TxPatch(unlinkGoal = true))
        val first = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(setOf("category", "remember", "apply_past"), first.keys)
        val second = server.takeRequest()
        assertEquals("PATCH", second.method)
        assertEquals("""{"goal_id":null}""", second.body.readUtf8())
    }

    @Test
    fun entryPostsTypeAndText() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"id":3,"type":"cash"}"""))
        val r = repo().postEntry(EntryRequest(type = "cash", text = "makan 15rb"))
        assertEquals(3L, r.getOrThrow().id)
        assertEquals("""{"type":"cash","text":"makan 15rb"}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun entryWithoutAmountShowsServerMessage() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"detail":"Nominal tidak terbaca"}"""))
        val r = repo().postEntry(EntryRequest(type = "cash", text = "makan siang"))
        assertEquals("Nominal tidak terbaca", r.exceptionOrNull()!!.message)
    }

    companion object {
        const val TX = """{"id":7,"occurred_at":"2026-12-10T05:00:00Z","wallet":"DANA","direction":"out",
            "amount_idr":25000,"counterparty":"WARUNG","category":"Makan","kind":"spending","investment_type":null,
            "goal_id":null,"source":"notification","note":null}"""
    }
}
