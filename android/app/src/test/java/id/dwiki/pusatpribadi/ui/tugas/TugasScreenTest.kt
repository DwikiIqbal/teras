package id.dwiki.pusatpribadi.ui.tugas

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.MemoryJsonCache
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TugasScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var server: MockWebServer
    private val now = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZoneId.of("Asia/Jakarta"))

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val json = MockResponse().setHeader("Content-Type", "application/json")
                return when {
                    request.path == "/v1/task-sources" -> json.setBody(
                        """[{"id":2,"kind":"ical","name":"IFLab","base_url":"https://praktikum-iflab.gunadarma.ac.id","last_sync_at":"2026-12-11T02:00:00Z","last_error":null,"has_secret":true}]""",
                    )
                    request.path == "/v1/tasks?state=open" -> json.setBody(
                        """[
                            {"id":10,"source_id":2,"title":"Laporan Basis Data","course_name":"Sistem Basis Data","type":"assignment","due_at":"2026-12-12T10:00:00Z","status":"todo","label":"IFLab","submission_status":"draft","description":"Buat ERD lengkap"}
                        ]""",
                    )
                    request.path == "/v1/tasks?state=done" -> json.setBody("[]")
                    else -> json.setBody("[]")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun displaysLiveStatusBadgeIcalBannerAndAskHermesAction() {
        val repo = TugasRepository(
            api = { ApiFactory.create(server.url("/").toString(), "t0k") },
            cache = MemoryJsonCache(),
        )
        val vm = TugasViewModel(repo)
        var hermesPrompt = ""

        compose.setContent {
            PusatTheme {
                TugasScreen(
                    vm = vm,
                    now = { now },
                    onOpenSources = {},
                    onAskHermes = { hermesPrompt = it },
                )
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Laporan Basis Data").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Draf").assertIsDisplayed()
        compose.onNodeWithText("Atur Token").assertIsDisplayed()

        compose.onNodeWithText("Laporan Basis Data").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Bantu kerjakan di Agent").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Bantu kerjakan di Agent").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(hermesPrompt.contains("Laporan Basis Data"))
    }
}
