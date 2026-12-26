package id.dwiki.pusatpribadi.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.capture.NoteRepository
import id.dwiki.pusatpribadi.data.local.AppDatabase
import id.dwiki.pusatpribadi.data.local.OutboxDao
import id.dwiki.pusatpribadi.data.local.PendingNoteDao
import id.dwiki.pusatpribadi.data.local.PendingNoteEntity
import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.PusatApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncRunnerTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: OutboxDao
    private lateinit var pendingNotes: PendingNoteDao
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = db.outboxDao()
        pendingNotes = db.pendingNoteDao()
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    private val api: PusatApi get() = ApiFactory.create(server.url("/").toString(), "t0k")

    private suspend fun insert(n: Int, startMs: Long = 1796967605000L) {
        repeat(n) { i ->
            dao.insertIgnore(
                RawNotificationEntity(key = "k$i", pkg = "id.dana", title = "Pembayaran", text = "Rp$i",
                    bigText = null, postedAtEpochMs = startMs + i * 1000L, zoneId = "Asia/Jakarta"),
            )
        }
    }

    private fun ok(n: Int) = MockResponse().setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody("""{"accepted":$n,"duplicates":0}""")

    private fun noteOk(rawId: Int = 1) = MockResponse().setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody("""{"updated":true,"raw_id":$rawId}""")

    private fun items(body: String) = Json.parseToJsonElement(body).jsonObject["items"]!!.jsonArray.map { it.jsonObject }

    @Test
    fun sendsPendingWithBearerAndOffsetTimestamp() = runTest {
        insert(3)
        server.enqueue(ok(3))
        val result = SyncRunner(dao) { api }.runOnce()
        assertEquals(SyncResult.Sent(3), result)
        assertTrue(dao.pending().isEmpty())
        val req = server.takeRequest()
        assertEquals("/v1/raw-notifications", req.path)
        assertEquals("Bearer t0k", req.getHeader("Authorization"))
        val first: JsonObject = items(req.body.readUtf8()).first()
        assertEquals("2026-12-11T12:40:05+07:00", first["posted_at"]!!.jsonPrimitive.content)
        assertEquals("id.dana", first["package"]!!.jsonPrimitive.content)
        assertEquals("k0", first["notification_key"]!!.jsonPrimitive.content)
    }

    @Test
    fun serverErrorKeepsRowsAndCountsAttempt() = runTest {
        insert(2)
        server.enqueue(MockResponse().setResponseCode(503))
        val result = SyncRunner(dao) { api }.runOnce()
        assertTrue(result is SyncResult.Failed)
        assertEquals(2, dao.pending().size)
        assertTrue(dao.pending().all { it.attempts == 1 })
    }

    @Test
    fun unauthorizedDoesNotBumpAttempts() = runTest {
        insert(1)
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(SyncResult.Failed("unauthorized"), SyncRunner(dao) { api }.runOnce())
        assertEquals(0, dao.pending().single().attempts)
    }

    @Test
    fun largeOutboxIsSentInBatchesOf200InOrder() = runTest {
        insert(450)
        server.enqueue(ok(200)); server.enqueue(ok(200)); server.enqueue(ok(50))
        assertEquals(SyncResult.Sent(450), SyncRunner(dao) { api }.runOnce())
        val batches = (1..3).map { items(server.takeRequest().body.readUtf8()) }
        assertEquals(listOf(200, 200, 50), batches.map { it.size })
        val keys = batches.flatten().map { it["notification_key"]!!.jsonPrimitive.content }
        assertEquals((0 until 450).map { "k$it" }, keys)
    }

    @Test
    fun outageThenRecoverySendsEverythingOldestFirst() = runTest {
        insert(5)
        val deadPort = ServerSocket(0).use { it.localPort }
        val deadApi = ApiFactory.create("http://127.0.0.1:$deadPort/", "t0k")
        val runnerDown = SyncRunner(dao) { deadApi }
        assertTrue(runnerDown.runOnce() is SyncResult.Failed)
        assertTrue(runnerDown.runOnce() is SyncResult.Failed)
        assertEquals(5, dao.pending().size)

        server.enqueue(ok(5))
        assertEquals(SyncResult.Sent(5), SyncRunner(dao) { api }.runOnce())
        val keys = items(server.takeRequest().body.readUtf8()).map { it["notification_key"]!!.jsonPrimitive.content }
        assertEquals(listOf("k0", "k1", "k2", "k3", "k4"), keys)
        assertTrue(dao.pending().isEmpty())
    }

    @Test
    fun notConfiguredWhenApiMissing() = runTest {
        insert(1)
        assertEquals(SyncResult.NotConfigured, SyncRunner(dao) { null }.runOnce())
    }

    @Test
    fun nothingToSendWhenOutboxEmpty() = runTest {
        assertEquals(SyncResult.NothingToSend, SyncRunner(dao) { api }.runOnce())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun outboxItemWithUserNoteIncludesUserNoteInPostRaw() = runTest {
        dao.insertIgnore(
            RawNotificationEntity(
                key = "k-note",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp25.000",
                bigText = null,
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "kopi",
            ),
        )
        server.enqueue(ok(1))

        val result = SyncRunner(dao) { api }.runOnce()

        assertEquals(SyncResult.Sent(1), result)
        assertTrue(dao.pending().isEmpty())
        val req = server.takeRequest()
        assertEquals("/v1/raw-notifications", req.path)
        val first: JsonObject = items(req.body.readUtf8()).first()
        assertEquals("kopi", first["user_note"]?.jsonPrimitive?.content)
        val stored = dao.allForExport().single()
        assertTrue(stored.sent)
        assertTrue((stored.sentAtEpochMs ?: 0L) > 0L)
    }

    @Test
    fun pendingNoteSendsPostNoteWithBearerAndDeletesOn200() = runTest {
        dao.insertIgnore(
            RawNotificationEntity(
                key = "k-raw",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp10.000",
                bigText = null,
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
            ),
        )
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-late",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "parkir",
                createdAtEpochMs = 1796967610000L,
            ),
        )
        server.enqueue(ok(1))
        server.enqueue(noteOk(42))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Sent(2), result)
        assertTrue(dao.pending().isEmpty())
        assertTrue(pendingNotes.pending().isEmpty())
        assertEquals(2, server.requestCount)

        val rawReq = server.takeRequest()
        assertEquals("/v1/raw-notifications", rawReq.path)

        val noteReq = server.takeRequest()
        assertEquals("/v1/raw-notifications/note", noteReq.path)
        assertEquals("Bearer t0k", noteReq.getHeader("Authorization"))
        val body = Json.parseToJsonElement(noteReq.body.readUtf8()).jsonObject
        assertEquals("id.dana", body["package"]!!.jsonPrimitive.content)
        assertEquals("k-late", body["notification_key"]!!.jsonPrimitive.content)
        assertEquals("2026-12-11T12:40:05+07:00", body["posted_at"]!!.jsonPrimitive.content)
        assertEquals("parkir", body["user_note"]!!.jsonPrimitive.content)
    }

    @Test
    fun pendingNote404KeepsRowIncrementsAttemptsAndReturnsFailed() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-missing",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "kopi",
                createdAtEpochMs = 1796967610000L,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(404))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Failed("http 404"), result)
        val stored = pendingNotes.pending().single()
        assertEquals("k-missing", stored.key)
        assertEquals(1, stored.attempts)
    }

    @Test
    fun outboxEmptyWithOnePendingNoteReturnsSentOne() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-only-note",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "bensin",
                createdAtEpochMs = 1796967610000L,
            ),
        )
        server.enqueue(noteOk(7))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Sent(1), result)
        assertTrue(pendingNotes.pending().isEmpty())
        assertEquals("/v1/raw-notifications/note", server.takeRequest().path)
    }

    @Test
    fun pendingNote401DoesNotBumpAttempts() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-unauth",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "kopi",
                createdAtEpochMs = 1796967610000L,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(401))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Failed("unauthorized"), result)
        assertEquals(0, pendingNotes.pending().single().attempts)
    }

    @Test
    fun pendingNote503AndIoErrorBumpAttemptsAndReturnFailed() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-retry",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "makan",
                createdAtEpochMs = 1796967610000L,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(503))

        val httpFail = SyncRunner(dao, pendingNotes) { api }.runOnce()
        assertEquals(SyncResult.Failed("http 503"), httpFail)
        assertEquals(1, pendingNotes.pending().single().attempts)

        val deadPort = ServerSocket(0).use { it.localPort }
        val deadApi = ApiFactory.create("http://127.0.0.1:$deadPort/", "t0k")
        val ioFail = SyncRunner(dao, pendingNotes) { deadApi }.runOnce()
        assertTrue(ioFail is SyncResult.Failed)
        assertEquals(2, pendingNotes.pending().single().attempts)
    }

    @Test
    fun pendingNoteNotConfiguredWhenOutboxEmptyAndNotePending() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-noconfig",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "jajan",
                createdAtEpochMs = 1796967610000L,
            ),
        )

        assertEquals(SyncResult.NotConfigured, SyncRunner(dao, pendingNotes) { null }.runOnce())
    }

    @Test
    fun pendingNotePartialProgressDeletesSucceededNoteBeforeFailingLaterNote() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-1",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "pertama",
                createdAtEpochMs = 1000L,
            ),
        )
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-2",
                postedAtEpochMs = 1796967606000L,
                zoneId = "Asia/Jakarta",
                userNote = "kedua",
                createdAtEpochMs = 2000L,
            ),
        )
        server.enqueue(noteOk(10))
        server.enqueue(MockResponse().setResponseCode(404))

        val partial = SyncRunner(dao, pendingNotes) { api }.runOnce()
        assertEquals(SyncResult.Failed("http 404"), partial)
        val remaining = pendingNotes.pending().single()
        assertEquals("k-2", remaining.key)
        assertEquals(1, remaining.attempts)

        server.enqueue(noteOk(11))
        val recovered = SyncRunner(dao, pendingNotes) { api }.runOnce()
        assertEquals(SyncResult.Sent(1), recovered)
        assertTrue(pendingNotes.pending().isEmpty())
    }

    @Test
    fun nothingToSendWhenBothOutboxAndPendingNotesEmpty() = runTest {
        assertEquals(SyncResult.NothingToSend, SyncRunner(dao, pendingNotes) { api }.runOnce())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun midFlightNoteSaveDuringPostRawQueuesPendingNoteAndDrainsInSameRun() = runTest {
        val outboxId = dao.insertIgnore(
            RawNotificationEntity(
                key = "k-race",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp25.000",
                bigText = null,
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = null,
            ),
        )
        var enqueueCount = 0
        val noteRepo = NoteRepository(dao, pendingNotes) { enqueueCount++ }
        val rawBodies = CopyOnWriteArrayList<String>()
        val noteBodies = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/v1/raw-notifications" -> {
                    rawBodies += request.body.clone().readUtf8()
                    // Simulate user tapping Direct Reply while postRaw is in-flight over the network.
                    runBlocking {
                        noteRepo.saveNote(
                            outboxId = outboxId,
                            pkg = "id.dana",
                            key = "k-race",
                            postedAtEpochMs = 1796967605000L,
                            zoneId = "Asia/Jakarta",
                            rawNote = "kopi tengah jalan",
                        )
                    }
                    ok(1)
                }
                "/v1/raw-notifications/note" -> {
                    noteBodies += request.body.clone().readUtf8()
                    noteOk(99)
                }
                else -> MockResponse().setResponseCode(404)
            }
        }

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Sent(2), result)
        assertEquals(1, enqueueCount)
        assertTrue(dao.pending().isEmpty())
        assertTrue(pendingNotes.pending().isEmpty())
        val stored = dao.allForExport().single()
        assertTrue(stored.sent)
        assertEquals("kopi tengah jalan", stored.userNote)

        assertEquals(1, rawBodies.size)
        val rawItem = items(rawBodies.single()).single()
        assertNull(rawItem["user_note"])

        assertEquals(1, noteBodies.size)
        val noteJson = Json.parseToJsonElement(noteBodies.single()).jsonObject
        assertEquals("k-race", noteJson["notification_key"]!!.jsonPrimitive.content)
        assertEquals("kopi tengah jalan", noteJson["user_note"]!!.jsonPrimitive.content)
    }

    @Test
    fun midFlightNoteEditWithoutPendingNotesLeavesEditedOutboxRowForReupload() = runTest {
        val outboxId = dao.insertIgnore(
            RawNotificationEntity(
                key = "k-race-no-pending",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp35.000",
                bigText = null,
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = null,
            ),
        )
        val rawCalls = AtomicInteger(0)
        val rawBodies = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/v1/raw-notifications") {
                    val call = rawCalls.incrementAndGet()
                    rawBodies += request.body.clone().readUtf8()
                    if (call == 1) {
                        runBlocking { dao.updateUserNoteIfPending(outboxId, "revisi") }
                    }
                    return ok(1)
                }
                return MockResponse().setResponseCode(404)
            }
        }

        val result = SyncRunner(dao) { api }.runOnce()

        assertEquals(SyncResult.Sent(1), result)
        assertEquals(2, rawBodies.size)
        assertNull(items(rawBodies[0]).single()["user_note"])
        assertEquals("revisi", items(rawBodies[1]).single()["user_note"]?.jsonPrimitive?.content)
        val stored = dao.allForExport().single()
        assertTrue(stored.sent)
        assertEquals("revisi", stored.userNote)
    }

    @Test
    fun pendingNote404AtHeadDoesNotBlockSecondNoteFromSyncing() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-missing",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "hilang",
                createdAtEpochMs = 1000L,
            ),
        )
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-good",
                postedAtEpochMs = 1796967606000L,
                zoneId = "Asia/Jakarta",
                userNote = "kopi",
                createdAtEpochMs = 2000L,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(noteOk(55))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Failed("http 404"), result)
        assertEquals(2, server.requestCount)
        val firstReq = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val secondReq = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("k-missing", firstReq["notification_key"]!!.jsonPrimitive.content)
        assertEquals("k-good", secondReq["notification_key"]!!.jsonPrimitive.content)

        val remaining = pendingNotes.pending().single()
        assertEquals("k-missing", remaining.key)
        assertEquals(1, remaining.attempts)
    }

    @Test
    fun pendingNote422BelowMaxAttemptsBumpsAndContinuesToNextNote() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-422",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "bad",
                createdAtEpochMs = 1000L,
                attempts = 0,
            ),
        )
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-good",
                postedAtEpochMs = 1796967606000L,
                zoneId = "Asia/Jakarta",
                userNote = "oke",
                createdAtEpochMs = 2000L,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(422))
        server.enqueue(noteOk(56))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Failed("http 422"), result)
        assertEquals(2, server.requestCount)
        val remaining = pendingNotes.pending().single()
        assertEquals("k-422", remaining.key)
        assertEquals(1, remaining.attempts)
    }

    @Test
    fun pendingNoteDropsDead422And404NotesAfterMaxAttemptsWithoutBlocking() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-dead-422",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "bad",
                createdAtEpochMs = 1000L,
                attempts = 4,
            ),
        )
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-dead-404",
                postedAtEpochMs = 1796967606000L,
                zoneId = "Asia/Jakarta",
                userNote = "missing",
                createdAtEpochMs = 2000L,
                attempts = 23,
            ),
        )
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-good",
                postedAtEpochMs = 1796967607000L,
                zoneId = "Asia/Jakarta",
                userNote = "parkir",
                createdAtEpochMs = 3000L,
                attempts = 0,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(422))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(noteOk(57))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Sent(1), result)
        assertEquals(3, server.requestCount)
        assertTrue(pendingNotes.pending().isEmpty())
    }

    @Test
    fun pendingNote401AbortsImmediatelyWithoutSendingSubsequentNotes() = runTest {
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-unauth-1",
                postedAtEpochMs = 1796967605000L,
                zoneId = "Asia/Jakarta",
                userNote = "satu",
                createdAtEpochMs = 1000L,
            ),
        )
        pendingNotes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-unauth-2",
                postedAtEpochMs = 1796967606000L,
                zoneId = "Asia/Jakarta",
                userNote = "dua",
                createdAtEpochMs = 2000L,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(401))

        val result = SyncRunner(dao, pendingNotes) { api }.runOnce()

        assertEquals(SyncResult.Failed("unauthorized"), result)
        assertEquals(1, server.requestCount)
        assertEquals(listOf("k-unauth-1", "k-unauth-2"), pendingNotes.pending().map { it.key })
        assertTrue(pendingNotes.pending().all { it.attempts == 0 })
    }

    private fun choice(key: String = "k0") = id.dwiki.pusatpribadi.data.local.PendingChoiceEntity(
        pkg = "id.dana", key = key, postedAtEpochMs = 1796967605000L, zoneId = "Asia/Jakarta", kind = "spending",
        note = "nasi padang", category = "Makan", targetWallet = null, amountIdr = null, createdAtEpochMs = 1L)

    @Test
    fun choiceAfterRawWasSentIsPostedAndCleared() = runTest {
        val choices = db.pendingChoiceDao()
        choices.upsert(choice())
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
            .setBody("""{"raw_id":1,"transaction_id":2}"""))
        val result = SyncRunner(dao, pendingNotes, choices) { api }.runOnce()
        assertEquals(SyncResult.Sent(0), result)
        val req = server.takeRequest()
        assertEquals("/v1/raw-notifications/choice", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("\"spending\"", body["kind"].toString())
        assertEquals("\"Makan\"", body["category"].toString())
        assertEquals(emptyList<Any>(), choices.pending())
    }

    @Test
    fun choiceForRowNotYetOnServerStaysQueued() = runTest {
        val choices = db.pendingChoiceDao()
        choices.upsert(choice())
        server.enqueue(MockResponse().setResponseCode(404))
        SyncRunner(dao, pendingNotes, choices) { api }.runOnce()
        assertEquals(1, choices.pending().single().attempts)
    }

    @Test
    fun stuckNoteDoesNotHoldBackChoices() = runTest {
        pendingNotes.upsert(PendingNoteEntity(pkg = "id.dana", key = "k-missing", postedAtEpochMs = 1796967605000L,
            zoneId = "Asia/Jakarta", userNote = "kopi", createdAtEpochMs = 1796967610000L))
        val choices = db.pendingChoiceDao()
        choices.upsert(choice())
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
            .setBody("""{"raw_id":1,"transaction_id":2}"""))
        val result = SyncRunner(dao, pendingNotes, choices) { api }.runOnce()
        assertEquals(SyncResult.Failed("http 404"), result)
        assertEquals(emptyList<Any>(), choices.pending())
    }

    private fun scanFiles(): Pair<java.io.File, java.io.File> {
        val dir = kotlin.io.path.createTempDirectory("scan").toFile()
        val pdf = java.io.File(dir, "s.pdf").apply { writeBytes("%PDF-1.4 test".toByteArray()) }
        val jpg = java.io.File(dir, "s.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1)) }
        return pdf to jpg
    }

    @Test
    fun pendingScanIsUploadedAsMultipartAndCleared() = runTest {
        val scans = db.pendingScanDao()
        val (pdf, jpg) = scanFiles()
        scans.insert(id.dwiki.pusatpribadi.data.local.PendingScanEntity(clientId = "c-1", folder = "tugas",
            title = "Scan 12 Des 14.05", pages = 2, pdfPath = pdf.path, thumbPath = jpg.path, createdAtEpochMs = 1L))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(
            """{"id":7,"folder":"tugas","title":"Scan 12 Des 14.05","pages":2,"size_bytes":13,"created_at":"2026-12-12T07:05:00Z"}"""))
        val result = SyncRunner(dao, pendingNotes, null, scans) { api }.runOnce()
        assertEquals(SyncResult.Sent(0), result)
        val req = server.takeRequest()
        assertEquals("/v1/scans", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("name=\"client_id\"") && body.contains("c-1"))
        assertTrue(body.contains("name=\"pdf\"") && body.contains("%PDF-1.4 test"))
        assertEquals(emptyList<Any>(), scans.pending())
        assertTrue(!pdf.exists() && !jpg.exists())
    }

    @Test
    fun serverDownKeepsScanQueued() = runTest {
        val scans = db.pendingScanDao()
        val (pdf, jpg) = scanFiles()
        scans.insert(id.dwiki.pusatpribadi.data.local.PendingScanEntity(clientId = "c-2", folder = "berkas",
            title = "KTP", pages = 1, pdfPath = pdf.path, thumbPath = jpg.path, createdAtEpochMs = 1L))
        server.enqueue(MockResponse().setResponseCode(503))
        val result = SyncRunner(dao, pendingNotes, null, scans) { api }.runOnce()
        assertTrue("5xx must be reported so WorkManager retries: $result", result is SyncResult.Failed)
        assertEquals(1, scans.pending().single().attempts)
        assertTrue(pdf.exists())
    }

    @Test
    fun rejectedScanIsDroppedWithItsFiles() = runTest {
        val scans = db.pendingScanDao()
        val (pdf, jpg) = scanFiles()
        scans.insert(id.dwiki.pusatpribadi.data.local.PendingScanEntity(clientId = "c-3", folder = "tugas",
            title = "x", pages = 1, pdfPath = pdf.path, thumbPath = jpg.path, createdAtEpochMs = 1L))
        server.enqueue(MockResponse().setResponseCode(422))
        SyncRunner(dao, pendingNotes, null, scans) { api }.runOnce()
        assertEquals(emptyList<Any>(), scans.pending())
        assertTrue(!pdf.exists() && !jpg.exists())
    }
}
