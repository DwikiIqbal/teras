package id.dwiki.pusatpribadi.data.local

import id.dwiki.pusatpribadi.data.remote.*
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class LocalPusatApiTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val fixedNow = Instant.parse("2026-12-26T05:00:00Z") // 12:00 WIB

    private fun createApi(
        geminiKey: String? = null,
        geminiBaseUrl: String = LocalPusatApi.DEFAULT_GEMINI_BASE_URL,
    ): LocalPusatApi = LocalPusatApi(
        rootDir = tmp.root,
        geminiKeyProvider = { geminiKey },
        geminiBaseUrl = geminiBaseUrl,
        nowInstant = { fixedNow },
    )

    @Test
    fun duitQuickTextAndSummaryPersistAcrossReload() = runBlocking {
        val api1 = createApi()
        api1.postEntry(EntryRequest(type = "cash", text = "kopi susu 25rb"))
        api1.postEntry(EntryRequest(type = "cash", text = "+gaji 1,5jt"))

        // Reload fresh instance from disk to verify JSON persistence.
        val api2 = createApi()
        val summary = api2.summary("month", "2026-12-26")
        assertEquals(25_000L, summary.spent)
        assertEquals(1_500_000L, summary.income)
        assertEquals(25_000L, summary.spentToday)
        assertEquals("Makan", summary.categories.first().name)
    }

    @Test
    fun postRawAutoCapturesPaymentNotificationAndDeduplicates() = runBlocking {
        val api = createApi()
        val item = RawIn(
            notificationKey = "k1",
            pkg = "id.co.bri.brimo",
            title = "Pembayaran QRIS",
            text = "Pembayaran sebesar Rp 32.500 di Warung Mbak berhasil.",
            bigText = null,
            postedAt = "2026-12-26T12:10:00+07:00",
        )
        val first = api.postRaw(RawBatchIn(listOf(item)))
        val second = api.postRaw(RawBatchIn(listOf(item)))
        assertEquals(1, first.accepted)
        assertEquals(0, first.duplicates)
        assertEquals(0, second.accepted)
        assertEquals(1, second.duplicates)

        val txs = api.transactions()
        assertEquals(1, txs.size)
        assertEquals(32_500L, txs.first().amountIdr)
        assertEquals("BRImo", txs.first().wallet)
        assertEquals("spending", txs.first().kind)
    }

    @Test
    fun tugasParsesIndonesianDateAndTogglesCompletion() = runBlocking {
        val api = createApi()
        val preview = api.parseTask(TaskTextIn("Kumpul laporan besok 14:30"))
        assertEquals("Kumpul laporan", preview.title)
        assertNotNull(preview.dueAt)

        val created = api.createTask(TaskCreateIn(text = "Kumpul laporan besok 14:30"))
        assertEquals(1, api.tasks("open").size)
        api.patchTask(created.id, TaskPatchIn(done = true))
        assertEquals(0, api.tasks("open").size)
        assertEquals(1, api.tasks("done").size)
    }

    @Test
    fun keepNotesSupportChecklistsConversionAndSearch() = runBlocking {
        val api = createApi()
        val note = api.createKeepNote(
            KeepNoteCreateIn(
                title = "Belanja mingguan",
                listItems = listOf(ChecklistItemDto("Telur", false), ChecklistItemDto("Susu", true)),
                labels = listOf("rumah"),
            ),
        )
        assertEquals(1, api.keepNotes(q = "telur").size)
        assertEquals(1, api.keepNotes(label = "rumah").size)

        val converted = api.patchKeepNote(note.id, KeepNotePatchIn(body = "Telur\nSusu", clearListItems = true).toJson())
        assertNull(converted.listItems)
        assertEquals("Telur\nSusu", converted.body)
        assertTrue(api.keepStatus().configured)
    }

    @Test
    fun scanUploadAndFoldersWorkLocally() = runBlocking {
        val api = createApi()
        val customFolder = api.createScanFolder(ScanFolderCreate(name = "Semester 5", parentPath = "tugas"))
        assertEquals("tugas/semester-5", customFolder.path)

        val text = "text/plain".toMediaType()
        val pdfBytes = "%PDF-1.4 sample".toByteArray()
        val uploaded = api.uploadScan(
            clientId = "cid-1".toRequestBody(text),
            folder = customFolder.path.toRequestBody(text),
            title = "Catatan Kuliah".toRequestBody(text),
            pages = "2".toRequestBody(text),
            pdf = MultipartBody.Part.createFormData("pdf", "a.pdf", pdfBytes.toRequestBody("application/pdf".toMediaType())),
            thumb = null,
        )
        assertEquals(customFolder.path, uploaded.folder)
        assertEquals(pdfBytes.size.toLong(), api.scanPdf(uploaded.id).bytes().size.toLong())
        assertEquals(1, api.scans(customFolder.path).size)
    }

    @Test
    fun byokGeminiAgentCallsRestApiWithKeyAndStreamsReply() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """{"candidates":[{"content":{"parts":[{"text":"Halo dari Gemini lokal!"}]}}]}""",
                    ),
            )
            val api = createApi(geminiKey = "AIzaTestKey1234567890", geminiBaseUrl = server.url("/").toString())
            assertTrue(api.agentStatus().daemonConfigured)
            assertFalse(api.listAgentModels().any { it.id == "gemini-2.5-pro" })

            val session = api.createAgentSession(AgentSessionCreateIn(title = "New Chat"))
            val collected = async { api.streamEvents(session.id).take(2).toList() }
            // Ensure collector is subscribed before sending.
            kotlinx.coroutines.yield()
            api.sendAgentMessage(session.id, AgentMessageIn("Halo!"))

            val events = collected.await()
            assertEquals(AgentStreamEvent.Token("Halo dari Gemini lokal!"), events[0])
            assertEquals(AgentStreamEvent.Done("idle"), events[1])

            val req = server.takeRequest()
            assertEquals("AIzaTestKey1234567890", req.getHeader("x-goog-api-key"))
            assertTrue(req.path!!.contains("/v1beta/models/${LocalPusatApi.DEFAULT_BYOK_MODEL}:generateContent"))
            assertEquals(2, api.listAgentMessages(session.id).size)
        } finally {
            server.shutdown()
        }
    }
}
