package id.dwiki.pusatpribadi.sync

import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.InboxItemDto
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class InboxPollerTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() { server.shutdown() }

    private fun api() = ApiFactory.create(server.url("/").toString(), "t0k")
    private val item = """[{"id":3,"transaction_id":7,"summary_line":"−Rp27.000 · Zxqshop","created_at":"2026-12-10T05:00:00Z"}]"""

    @Test
    fun openItemIsShownOnceAcrossPolls() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody(item))
        server.enqueue(MockResponse().setBody(item))
        val shown = mutableListOf<InboxItemDto>()
        val poller = InboxPoller(api = { api() }, seen = MemorySeenInbox(), show = { shown.add(it); true })
        assertEquals(1, poller.pollOnce())
        assertEquals(0, poller.pollOnce())
        assertEquals(listOf("−Rp27.000 · Zxqshop"), shown.map { it.summaryLine })
        assertEquals("/v1/inbox", server.takeRequest(5, TimeUnit.SECONDS)!!.path)
    }

    @Test
    fun itemNotShownWhenNotificationsAreBlockedIsTriedAgain() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody(item))
        server.enqueue(MockResponse().setBody(item))
        var allow = false
        val poller = InboxPoller(api = { api() }, seen = MemorySeenInbox(), show = { allow })
        assertEquals(0, poller.pollOnce())
        allow = true
        assertEquals(1, poller.pollOnce())
    }

    @Test
    fun replySavesNoteThenClosesTheItem() = runBlocking<Unit> {
        server.enqueue(MockResponse().setBody(
            """{"id":7,"occurred_at":"2026-12-10T05:00:00Z","wallet":"Gmail","direction":"out","amount_idr":27000,
               "kind":"spending","source":"gmail"}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(InboxReplySender { api() }.send(transactionId = 7, inboxId = 3, note = "buat kado"))
        val patch = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("PATCH" to "/v1/transactions/7", patch.method to patch.path)
        assertEquals("""{"note":"buat kado"}""", patch.body.readUtf8())
        val done = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST" to "/v1/inbox/3/done", done.method to done.path)
    }

    @Test
    fun swipingThePromptClosesTheItem() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(InboxReplySender { api() }.dismiss(inboxId = 3))
        val done = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST" to "/v1/inbox/3/done", done.method to done.path)
    }

    @Test
    fun seenStoreKeepsTheNewest200() {
        val seen = MemorySeenInbox()
        (1L..250L).forEach(seen::add)
        assertTrue(250L in seen && 51L in seen && 50L !in seen)
    }

    @Test
    fun hermesEventShownOnceAndClosed() = runBlocking<Unit> {
        val hermesItem = """[{"id":5,"kind":"hermes","transaction_id":null,"summary_line":"Ringkasan pagi","body":"Kemarin hemat","created_at":"2026-12-12T07:00:00Z"}]"""
        server.enqueue(MockResponse().setBody(hermesItem))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setBody(hermesItem))

        val shown = mutableListOf<InboxItemDto>()
        val poller = InboxPoller(api = { api() }, seen = MemorySeenInbox(), show = { shown.add(it); true })
        assertEquals(1, poller.pollOnce())
        assertEquals(0, poller.pollOnce())

        assertEquals(listOf("Ringkasan pagi"), shown.map { it.summaryLine })
        assertEquals("/v1/inbox", server.takeRequest(5, TimeUnit.SECONDS)!!.path)
        val done = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST" to "/v1/inbox/hermes/5/done", done.method to done.path)
    }

    @Test
    fun legacySeenIdsStillCountAsGmail() {
        assertEquals(listOf("gmail:3", "gmail:7", "hermes:5"), parseSeenKeys("3,7,hermes:5"))
    }
}
