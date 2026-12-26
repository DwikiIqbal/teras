package id.dwiki.pusatpribadi.ui.hermes

import id.dwiki.pusatpribadi.data.HermesRepository
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class HermesViewModelTest {
    private lateinit var server: MockWebServer
    private lateinit var mainExec: ExecutorService

    @Before
    fun setUp() {
        mainExec = Executors.newSingleThreadExecutor()
        Dispatchers.setMain(mainExec.asCoroutineDispatcher())
        server = MockWebServer()
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
        mainExec.shutdownNow()
    }

    private fun vm(pollMs: Long = 20L): HermesViewModel {
        val repo = HermesRepository { ApiFactory.create(server.url("/").toString(), "t0k") }
        return HermesViewModel(repo, pollIntervalMs = pollMs, maxPollMs = 5_000L)
    }

    @Test
    fun sendPostsThenPollsUntilDone() = runBlocking {
        val polls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/v1/hermes/chat" -> MockResponse().setBody(
                    """[
                        {"id":1,"role":"user","kind":"text","content":"Cek pengeluaran","status":"done","created_at":"2026-12-12T07:00:00Z"},
                        {"id":2,"role":"assistant","kind":"text","content":"","status":"pending","created_at":"2026-12-12T07:00:00Z"}
                    ]""",
                )
                request.path!!.startsWith("/v1/hermes/messages") -> {
                    val body = if (polls.incrementAndGet() == 1) {
                        """[{"id":2,"role":"assistant","kind":"text","content":"","status":"pending","created_at":"2026-12-12T07:00:00Z"}]"""
                    } else {
                        """[{"id":2,"role":"assistant","kind":"text","content":"Jawaban Hermes","status":"done","created_at":"2026-12-12T07:00:02Z"}]"""
                    }
                    MockResponse().setBody(body)
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()

        val model = vm()
        model.send("Cek pengeluaran")
        val doneUi = withTimeout(5_000) {
            model.ui.first { ui -> ui.messages.size == 2 && ui.messages[1].status == "done" }
        }
        assertEquals("Jawaban Hermes", doneUi.messages[1].content)
    }

    @Test
    fun blankTextSendsNothing() = runBlocking {
        server.start()
        val model = vm()
        model.send("   \n\t ")
        assertEquals(0, server.requestCount)
        assertEquals(0, model.ui.value.messages.size)
    }

    @Test
    fun approvePostsAndUpdatesCard() = runBlocking {
        val approved = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/v1/hermes/confirmations/7/approve" -> {
                    approved.incrementAndGet()
                    MockResponse().setBody("""{"id":7,"status":"approved","result":"Target dihapus"}""")
                }
                request.path == "/v1/hermes/status" -> MockResponse().setBody("""{"reachable":true}""")
                request.path!!.startsWith("/v1/hermes/messages") -> {
                    val body = if (approved.get() == 0) {
                        """[{
                            "id":10,"role":"assistant","kind":"confirmation","content":"Hapus target?","status":"done",
                            "created_at":"2026-12-12T07:00:00Z",
                            "confirmation":{"id":7,"summary":"Hapus target?","status":"pending"}
                        }]"""
                    } else {
                        """[
                            {"id":10,"role":"assistant","kind":"confirmation","content":"Hapus target?","status":"done","created_at":"2026-12-12T07:00:00Z","confirmation":{"id":7,"summary":"Hapus target?","status":"approved"}},
                            {"id":11,"role":"system","kind":"status","content":"Disetujui: Hapus target?","status":"done","created_at":"2026-12-12T07:00:01Z"}
                        ]"""
                    }
                    MockResponse().setBody(body)
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()

        val model = vm()
        model.refresh()
        withTimeout(5_000) { model.ui.first { it.messages.size == 1 } }

        model.approve(7)
        val updated = withTimeout(5_000) {
            model.ui.first { ui -> ui.messages.firstOrNull()?.confirmation?.status == "approved" && ui.messages.size == 2 }
        }
        assertEquals("approved", updated.messages[0].confirmation?.status)
    }

    @Test
    fun errorReplyShowsRetry() = runBlocking {
        val chatBodies = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path!!.startsWith("/v1/hermes/messages") -> MockResponse().setBody(
                    """[
                        {"id":1,"role":"user","kind":"text","content":"Ringkas hari ini","status":"done","created_at":"2026-12-12T07:00:00Z"},
                        {"id":2,"role":"assistant","kind":"text","content":"Hermes belum bisa dihubungi.","status":"error","created_at":"2026-12-12T07:00:01Z"}
                    ]""",
                )
                request.path == "/v1/hermes/status" -> MockResponse().setBody("""{"reachable":true}""")
                request.path == "/v1/hermes/chat" -> {
                    chatBodies += request.body.readUtf8()
                    MockResponse().setBody(
                        """[
                            {"id":3,"role":"user","kind":"text","content":"Ringkas hari ini","status":"done","created_at":"2026-12-12T07:01:00Z"},
                            {"id":4,"role":"assistant","kind":"text","content":"Sudah normal kembali","status":"done","created_at":"2026-12-12T07:01:01Z"}
                        ]""",
                    )
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()

        val model = vm()
        model.refresh()
        withTimeout(5_000) { model.ui.first { it.messages.size == 2 } }

        model.retry(2L)
        val afterRetry = withTimeout(5_000) {
            model.ui.first { it.messages.size == 4 && it.messages.last().status == "done" }
        }
        assertEquals("Sudah normal kembali", afterRetry.messages.last().content)
        assertEquals(listOf("""{"text":"Ringkas hari ini"}"""), chatBodies.toList())
    }

    @Test
    fun uploadAttachmentThenSendIncludesAttachmentId() = runBlocking {
        val chatBodies = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/v1/hermes/attachments" -> MockResponse().setResponseCode(201).setBody(
                    """{"id":15,"filename":"modul.pdf","content_type":"application/pdf","size_bytes":2048,"text_preview":"Isi modul","created_at":"2026-12-12T08:00:00Z"}""",
                )
                request.path == "/v1/hermes/chat" -> {
                    chatBodies += request.body.readUtf8()
                    MockResponse().setBody(
                        """[
                            {"id":1,"role":"user","kind":"text","content":"Ringkas","status":"done","created_at":"2026-12-12T08:01:00Z","attachment":{"id":15,"filename":"modul.pdf","content_type":"application/pdf","size_bytes":2048}},
                            {"id":2,"role":"assistant","kind":"text","content":"Oke","status":"done","created_at":"2026-12-12T08:01:02Z"}
                        ]""",
                    )
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()

        val model = vm()
        model.uploadAttachment("modul.pdf", "application/pdf", "%PDF-1.4".toByteArray())
        withTimeout(5_000) { model.ui.first { it.pendingAttachment?.id == 15L } }

        model.send("")
        val sent = withTimeout(5_000) { model.ui.first { it.messages.size == 2 } }
        assertEquals(null, sent.pendingAttachment)
        assertEquals("modul.pdf", sent.messages[0].attachment?.filename)
        assertEquals(true, chatBodies.single().contains("\"attachment_id\":15"))
    }
}
