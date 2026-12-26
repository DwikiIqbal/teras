package id.dwiki.pusatpribadi.ui.arsip

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.local.AppDatabase
import id.dwiki.pusatpribadi.data.local.PendingScanEntity
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.ScanFolderDto
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ArsipTest {
    @get:Rule
    val compose = createComposeRule()
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<String>()
    private lateinit var db: AppDatabase

    private val doc = """{"id":7,"folder":"tugas","title":"Tugas Basis Data","pages":3,"size_bytes":1000,"created_at":"2026-12-12T07:05:00Z"}"""

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.path}"
                val json = MockResponse().setHeader("Content-Type", "application/json")
                return when {
                    request.path!!.startsWith("/v1/scans/summary") -> json.setBody(
                        """{"counts":{"tugas":6,"berkas":4,"pribadi":0,"lainnya":1},"latest":$doc}""")
                    request.method == "DELETE" -> MockResponse().setResponseCode(204)
                    request.path == "/v1/scans/7/pages" -> json.setBody(
                        """{"id":7,"folder":"tugas","title":"Tugas Basis Data","pages":5,"size_bytes":2400,"created_at":"2026-12-12T07:05:00Z"}""")
                    request.path!!.contains("/thumb") -> MockResponse().setResponseCode(404)
                    request.path!!.startsWith("/v1/scans") -> json.setBody("[$doc]")
                    else -> json.setBody("[]")
                }
            }
        }
        server.start()
    }

    @After fun tearDown() { server.shutdown(); db.close() }

    private fun vm() = ArsipViewModel({ ApiFactory.create(server.url("/").toString(), "t0k") }, db.pendingScanDao())

    @Test
    fun foldersShowCountsFromSummary() {
        val vm = vm()
        compose.setContent { ArsipScreen(vm, onOpenFolder = {}, onScan = {}) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("6 dokumen").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Berkas").assertExists()
        compose.onNodeWithText("4 dokumen").assertExists()
        compose.onNodeWithText("Kosong").assertExists()
    }

    @Test
    fun folderListShowsServerAndWaitingScans() = runBlocking {
        db.pendingScanDao().insert(PendingScanEntity(clientId = "p", folder = "tugas", title = "Scan 12 Des 15.00",
            pages = 1, pdfPath = "/x.pdf", thumbPath = null, createdAtEpochMs = 1L))
        val vm = vm()
        compose.setContent { ArsipFolderScreen(vm, "tugas", onOpenDoc = {}, onScan = {}) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Tugas Basis Data").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Scan 12 Des 15.00").assertExists()
        compose.onNodeWithText("menunggu kirim", substring = true).assertExists()
        Unit
    }

    @Test
    fun deleteCallsServerAndDropsTheRow() {
        val vm = vm()
        vm.loadFolder("tugas")
        pump { vm.ui.value.items.isNotEmpty() }
        vm.delete(7)
        pump { vm.ui.value.items.isEmpty() }
        assertTrue(requests.contains("DELETE /v1/scans/7"))
    }

    @Test
    fun appendPdfBytesUpdatesPagesAndInvalidatesCache() = runBlocking {
        val cacheDir = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "scans-test")
        cacheDir.mkdirs()
        val cached = java.io.File(cacheDir, "7.pdf").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val vm = vm()
        vm.loadFolder("tugas")
        pump { vm.ui.value.items.isNotEmpty() }

        val result = vm.appendPdfBytes(7, "%PDF-1.4\n%%EOF".toByteArray(), cacheDir)
        assertTrue(result.isSuccess)
        assertEquals(5, result.getOrNull()?.pages)
        assertEquals(5, vm.ui.value.items.first().pages)
        assertTrue(!cached.exists())
        Unit
    }

    @Test
    fun deleteNonEmptyCustomFolderPassesMoveDocsToParentAndBlocksSystemFolder() {
        val sysFolder = ScanFolderDto(id = 1, name = "Tugas", slug = "tugas", parentId = null, path = "tugas", isSystem = true, docCount = 2, childCount = 1)
        val customSub = ScanFolderDto(id = 11, name = "Akuntansi Lanjut A", slug = "akuntansi-lanjut-a", parentId = 1, path = "tugas/akuntansi-lanjut-a", isSystem = false, docCount = 3, childCount = 0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.path}"
                val json = MockResponse().setHeader("Content-Type", "application/json")
                return when {
                    request.path == "/v1/scan-folders" && request.method == "GET" -> json.setBody(
                        """[{"id":1,"name":"Tugas","slug":"tugas","parent_id":null,"path":"tugas","is_system":true,"doc_count":2,"child_count":1},{"id":11,"name":"Akuntansi Lanjut A","slug":"akuntansi-lanjut-a","parent_id":1,"path":"tugas/akuntansi-lanjut-a","is_system":false,"doc_count":3,"child_count":0}]""",
                    )
                    request.path!!.startsWith("/v1/scan-folders/11") && request.method == "DELETE" -> MockResponse().setResponseCode(204)
                    request.path!!.startsWith("/v1/scans/summary") -> json.setBody("""{"counts":{"tugas":5},"latest":null}""")
                    else -> json.setBody("[]")
                }
            }
        }
        val vm = vm()
        vm.loadFolders()
        pump { vm.ui.value.folders.size == 2 }

        // System folder cannot be deleted
        vm.deleteFolder(sysFolder)
        pump { vm.ui.value.error != null }
        assertTrue(requests.none { it.startsWith("DELETE /v1/scan-folders/1") })

        // Non-empty custom subfolder always passes move_docs_to=<parent>
        var deleted = false
        vm.deleteFolder(customSub, onDeleted = { deleted = true })
        pump { deleted }
        assertTrue(requests.contains("DELETE /v1/scan-folders/11?move_docs_to=tugas"))
    }

    @Test
    fun nestedFolderScreenShowsBreadcrumbsAndSubfolders() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val json = MockResponse().setHeader("Content-Type", "application/json")
                return when {
                    request.path == "/v1/scan-folders" -> json.setBody(
                        """[
                            {"id":1,"name":"Tugas","slug":"tugas","parent_id":null,"path":"tugas","is_system":true,"doc_count":1,"child_count":1},
                            {"id":11,"name":"Akuntansi Lanjut A","slug":"akuntansi-lanjut-a","parent_id":1,"path":"tugas/akuntansi-lanjut-a","is_system":false,"doc_count":2,"child_count":0}
                        ]""",
                    )
                    request.path!!.startsWith("/v1/scans") -> json.setBody("[$doc]")
                    else -> json.setBody("[]")
                }
            }
        }
        val vm = vm()
        compose.setContent {
            ArsipFolderScreen(vm, "tugas", onOpenDoc = {}, onScan = {})
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Akuntansi Lanjut A").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Arsip").assertExists()
        compose.onNodeWithText("Tugas").assertExists()
        compose.onNodeWithText("Akuntansi Lanjut A").assertExists()
        compose.onNodeWithText("+ Folder").assertExists()
    }

    @Test
    fun scanSaveSheetSupportsInlineFolderCreationAndSelectsNewFolder() {
        val folders = listOf(
            ScanFolderDto(id = 1, name = "Tugas", slug = "tugas", parentId = null, path = "tugas", isSystem = true),
            ScanFolderDto(id = 2, name = "Berkas", slug = "berkas", parentId = null, path = "berkas", isSystem = true),
        )
        var saved: Pair<String, String>? = null
        compose.setContent {
            ScanSaveSheet(
                defaultName = "Scan 14 Des 10.00",
                pages = 2,
                folders = folders,
                initialFolderPath = "tugas",
                onCreateFolder = { name, parentPath ->
                    Result.success(
                        ScanFolderDto(
                            id = 99,
                            name = name,
                            slug = "pajak",
                            parentId = 1,
                            path = "${parentPath ?: "tugas"}/pajak",
                            isSystem = false,
                        ),
                    )
                },
                onSave = { path, title -> saved = path to title },
                onCancel = {},
            )
        }
        compose.onNodeWithText("+ Folder baru").performClick()
        compose.onNodeWithTag("inline-new-folder-name").performTextInput("Pajak")
        compose.onNodeWithText("Buat").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("inline-new-folder-name").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Pajak").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Simpan").performClick()
        assertEquals("tugas/pajak" to "Scan 14 Des 10.00", saved)
    }

    /** viewModelScope runs on the paused Robolectric main looper: drive it until [done]. */
    private fun pump(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!done()) {
            check(System.currentTimeMillis() < end) { "timed out" }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }
}
