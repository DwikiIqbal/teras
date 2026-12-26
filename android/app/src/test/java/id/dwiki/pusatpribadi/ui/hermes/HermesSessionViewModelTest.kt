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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class HermesSessionViewModelTest {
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
    fun refreshLoadsSessionsAndSelectsLatest() = runBlocking {
        val requestedPaths = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requestedPaths += path
                return when {
                    path == "/v1/hermes/sessions" -> MockResponse().setBody(
                        """[
                            {"id":20,"title":"Sesi Terbaru","created_at":"2026-12-14T08:00:00Z","updated_at":"2026-12-14T09:00:00Z","last_message_preview":"Halo terbaru"},
                            {"id":10,"title":"Obrolan Utama","created_at":"2026-12-12T07:00:00Z","updated_at":"2026-12-12T08:00:00Z","last_message_preview":"Halo lama"}
                        ]""",
                    )
                    path.startsWith("/v1/hermes/messages") -> MockResponse().setBody(
                        """[
                            {"id":201,"role":"user","kind":"text","content":"Halo terbaru","status":"done","created_at":"2026-12-14T09:00:00Z","session_id":20}
                        ]""",
                    )
                    path == "/v1/hermes/status" -> MockResponse().setBody("""{"reachable":true}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val model = vm()
        model.refresh()

        val state = withTimeout(5_000) {
            model.ui.first { it.sessions.size == 2 && it.activeSessionId == 20L && it.messages.size == 1 }
        }
        assertEquals(20L, state.activeSessionId)
        assertEquals("Sesi Terbaru", state.sessions.first().title)
        assertEquals("Halo terbaru", state.messages.single().content)
        assertTrue(requestedPaths.any { it.contains("/v1/hermes/messages") && it.contains("session_id=20") })
    }

    @Test
    fun switchingActiveSessionReloadsMessagesForThatSession() = runBlocking {
        val chatBodies = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/v1/hermes/sessions" -> MockResponse().setBody(
                        """[
                            {"id":20,"title":"Sesi B","created_at":"2026-12-14T08:00:00Z","updated_at":"2026-12-14T09:00:00Z"},
                            {"id":10,"title":"Sesi A","created_at":"2026-12-12T07:00:00Z","updated_at":"2026-12-12T08:00:00Z"}
                        ]""",
                    )
                    path.startsWith("/v1/hermes/messages") && path.contains("session_id=20") -> MockResponse().setBody(
                        """[{"id":201,"role":"user","kind":"text","content":"Pesan sesi B","status":"done","created_at":"2026-12-14T09:00:00Z","session_id":20}]""",
                    )
                    path.startsWith("/v1/hermes/messages") && path.contains("session_id=10") -> MockResponse().setBody(
                        """[{"id":101,"role":"user","kind":"text","content":"Pesan sesi A","status":"done","created_at":"2026-12-12T08:00:00Z","session_id":10}]""",
                    )
                    path == "/v1/hermes/chat" -> {
                        chatBodies += request.body.readUtf8()
                        MockResponse().setResponseCode(201).setBody(
                            """[
                                {"id":102,"role":"user","kind":"text","content":"Lanjut di A","status":"done","created_at":"2026-12-14T09:05:00Z","session_id":10},
                                {"id":103,"role":"assistant","kind":"text","content":"Siap","status":"done","created_at":"2026-12-14T09:05:01Z","session_id":10}
                            ]""",
                        )
                    }
                    path == "/v1/hermes/status" -> MockResponse().setBody("""{"reachable":true}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val model = vm()
        model.refresh()
        withTimeout(5_000) { model.ui.first { it.activeSessionId == 20L && it.messages.size == 1 } }

        model.selectSession(10L)
        val switched = withTimeout(5_000) {
            model.ui.first { it.activeSessionId == 10L && it.messages.firstOrNull()?.id == 101L }
        }
        assertEquals(1, switched.messages.size)
        assertEquals("Pesan sesi A", switched.messages.single().content)

        model.send("Lanjut di A")
        withTimeout(5_000) { model.ui.first { it.messages.size == 3 } }
        assertTrue(chatBodies.single().contains("\"session_id\":10"))
    }

    @Test
    fun createSessionSelectsNewSessionAndClearsMessages() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/v1/hermes/sessions" -> MockResponse().setBody(
                        """[{"id":10,"title":"Obrolan Utama","created_at":"2026-12-12T07:00:00Z","updated_at":"2026-12-12T08:00:00Z"}]""",
                    )
                    request.method == "POST" && path == "/v1/hermes/sessions" -> MockResponse().setResponseCode(201).setBody(
                        """{"id":30,"title":"Obrolan baru","created_at":"2026-12-14T10:00:00Z","updated_at":"2026-12-14T10:00:00Z","last_message_preview":null}""",
                    )
                    path.startsWith("/v1/hermes/messages") -> MockResponse().setBody(
                        """[{"id":101,"role":"user","kind":"text","content":"Pesan lama","status":"done","created_at":"2026-12-12T08:00:00Z","session_id":10}]""",
                    )
                    path == "/v1/hermes/status" -> MockResponse().setBody("""{"reachable":true}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val model = vm()
        model.refresh()
        withTimeout(5_000) { model.ui.first { it.activeSessionId == 10L && it.messages.size == 1 } }

        model.createSession()
        val afterCreate = withTimeout(5_000) {
            model.ui.first { it.activeSessionId == 30L }
        }
        assertEquals(2, afterCreate.sessions.size)
        assertEquals(30L, afterCreate.sessions.first().id)
        assertEquals("Obrolan baru", afterCreate.sessions.first().title)
        assertTrue(afterCreate.messages.isEmpty())
    }

    @Test
    fun renameSessionUpdatesTitleInList() = runBlocking {
        val patchBodies = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/v1/hermes/sessions" -> MockResponse().setBody(
                        """[{"id":10,"title":"Obrolan baru","created_at":"2026-12-12T07:00:00Z","updated_at":"2026-12-12T08:00:00Z"}]""",
                    )
                    request.method == "PATCH" && path == "/v1/hermes/sessions/10" -> {
                        patchBodies += request.body.readUtf8()
                        MockResponse().setBody(
                            """{"id":10,"title":"Audit Skripsi","created_at":"2026-12-12T07:00:00Z","updated_at":"2026-12-14T10:15:00Z"}""",
                        )
                    }
                    path.startsWith("/v1/hermes/messages") -> MockResponse().setBody("""[]""")
                    path == "/v1/hermes/status" -> MockResponse().setBody("""{"reachable":true}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val model = vm()
        model.refresh()
        withTimeout(5_000) { model.ui.first { it.sessions.size == 1 } }

        model.renameSession(10L, "Audit Skripsi")
        val renamed = withTimeout(5_000) {
            model.ui.first { it.sessions.firstOrNull()?.title == "Audit Skripsi" }
        }
        assertEquals("Audit Skripsi", renamed.sessions.single().title)
        assertTrue(patchBodies.single().contains("\"title\":\"Audit Skripsi\""))
    }

    @Test
    fun deletingActiveSessionFallsBackToNextAvailableSession() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/v1/hermes/sessions" -> MockResponse().setBody(
                        """[
                            {"id":20,"title":"Sesi Aktif","created_at":"2026-12-14T08:00:00Z","updated_at":"2026-12-14T09:00:00Z"},
                            {"id":10,"title":"Sesi Cadangan","created_at":"2026-12-12T07:00:00Z","updated_at":"2026-12-12T08:00:00Z"}
                        ]""",
                    )
                    request.method == "DELETE" && path == "/v1/hermes/sessions/20" -> MockResponse().setResponseCode(204)
                    path.startsWith("/v1/hermes/messages") && path.contains("session_id=20") -> MockResponse().setBody(
                        """[{"id":201,"role":"user","kind":"text","content":"Pesan 20","status":"done","created_at":"2026-12-14T09:00:00Z","session_id":20}]""",
                    )
                    path.startsWith("/v1/hermes/messages") && path.contains("session_id=10") -> MockResponse().setBody(
                        """[{"id":101,"role":"user","kind":"text","content":"Pesan cadangan","status":"done","created_at":"2026-12-12T08:00:00Z","session_id":10}]""",
                    )
                    path == "/v1/hermes/status" -> MockResponse().setBody("""{"reachable":true}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val model = vm()
        model.refresh()
        withTimeout(5_000) { model.ui.first { it.activeSessionId == 20L && it.messages.size == 1 } }

        model.deleteSession(20L)
        val afterDelete = withTimeout(5_000) {
            model.ui.first { it.activeSessionId == 10L && it.messages.firstOrNull()?.id == 101L }
        }
        assertEquals(1, afterDelete.sessions.size)
        assertEquals(10L, afterDelete.sessions.single().id)
        assertEquals("Pesan cadangan", afterDelete.messages.single().content)
    }

    @Test
    fun sendWithNoActiveSessionAdoptsReturnedSessionIdAndRefreshesSessions() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "POST" && path == "/v1/hermes/chat" -> MockResponse().setResponseCode(201).setBody(
                        """[
                            {"id":301,"role":"user","kind":"text","content":"Mulai baru","status":"done","created_at":"2026-12-14T11:00:00Z","session_id":55},
                            {"id":302,"role":"assistant","kind":"text","content":"Halo!","status":"done","created_at":"2026-12-14T11:00:01Z","session_id":55}
                        ]""",
                    )
                    request.method == "GET" && path == "/v1/hermes/sessions" -> MockResponse().setBody(
                        """[{"id":55,"title":"Mulai baru","created_at":"2026-12-14T11:00:00Z","updated_at":"2026-12-14T11:00:01Z","last_message_preview":"Halo!"}]""",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val model = vm()
        model.send("Mulai baru")
        val state = withTimeout(5_000) {
            model.ui.first { it.activeSessionId == 55L && it.sessions.size == 1 }
        }
        assertEquals(55L, state.activeSessionId)
        assertEquals("Mulai baru", state.sessions.single().title)
        assertEquals(2, state.messages.size)
    }
}
