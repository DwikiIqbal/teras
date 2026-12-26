package id.dwiki.pusatpribadi.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.data.local.AppDatabase
import id.dwiki.pusatpribadi.data.local.PendingNoteEntity
import id.dwiki.pusatpribadi.data.local.RawNotificationEntity
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncWorkerTest {
    private lateinit var app: PusatApp
    private lateinit var db: AppDatabase
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase("pusat.db")
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
        app.container.database.close()
        app.deleteDatabase("pusat.db")
    }

    @Test
    fun doWorkPrunesSentOutboxOlderThan30DaysWhileKeepingRecentAndUnsent() = runTest {
        val dayMs = 24L * 60 * 60 * 1000L
        val now = System.currentTimeMillis()
        val outbox = app.container.database.outboxDao()

        val oldSentId = outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-old-sent",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp10.000",
                bigText = null,
                postedAtEpochMs = now - 35L * dayMs,
                zoneId = "Asia/Jakarta",
            ),
        )
        val recentSentId = outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-recent-sent",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp20.000",
                bigText = null,
                postedAtEpochMs = now - 10L * dayMs,
                zoneId = "Asia/Jakarta",
            ),
        )
        outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-old-unsent",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp30.000",
                bigText = null,
                postedAtEpochMs = now - 45L * dayMs,
                zoneId = "Asia/Jakarta",
            ),
        )
        outbox.markSent(listOf(oldSentId), now - 31L * dayMs)
        outbox.markSent(listOf(recentSentId), now - 5L * dayMs)

        val worker = TestListenableWorkerBuilder<SyncWorker>(app).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(
            setOf("k-recent-sent", "k-old-unsent"),
            outbox.allForExport().map { it.key }.toSet(),
        )
    }

    @Test
    fun executeSyncPassesPendingNotesAndPrunesSentOlderThan30DaysOnSuccess() = runTest {
        val dayMs = 24L * 60 * 60 * 1000L
        val now = System.currentTimeMillis()
        val outbox = db.outboxDao()
        val notes = db.pendingNoteDao()

        val oldSentId = outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-old-sent",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp10.000",
                bigText = null,
                postedAtEpochMs = now - 40L * dayMs,
                zoneId = "Asia/Jakarta",
            ),
        )
        outbox.markSent(listOf(oldSentId), now - 30L * dayMs - 1L)
        val boundarySentId = outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-boundary-sent",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp15.000",
                bigText = null,
                postedAtEpochMs = now - 30L * dayMs,
                zoneId = "Asia/Jakarta",
            ),
        )
        outbox.markSent(listOf(boundarySentId), now - 30L * dayMs)
        outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-new-pending",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp25.000",
                bigText = null,
                postedAtEpochMs = now - 1_000L,
                zoneId = "Asia/Jakarta",
                userNote = "kopi",
            ),
        )
        notes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-late-note",
                postedAtEpochMs = now - 2_000L,
                zoneId = "Asia/Jakarta",
                userNote = "parkir",
                createdAtEpochMs = now - 500L,
            ),
        )

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"accepted":1,"duplicates":0}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"updated":true,"raw_id":99}"""),
        )

        val api = ApiFactory.create(server.url("/").toString(), "t0k")
        val result = SyncWorker.executeSync(outbox, notes, nowMs = { now }) { api }

        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(notes.pending().isEmpty())
        assertEquals(2, server.requestCount)
        assertEquals("/v1/raw-notifications", server.takeRequest().path)
        assertEquals("/v1/raw-notifications/note", server.takeRequest().path)
        assertEquals(
            setOf("k-boundary-sent", "k-new-pending"),
            outbox.allForExport().map { it.key }.toSet(),
        )
    }

    @Test
    fun executeSyncDoesNotPruneWhenSyncFails() = runTest {
        val dayMs = 24L * 60 * 60 * 1000L
        val now = System.currentTimeMillis()
        val outbox = db.outboxDao()
        val notes = db.pendingNoteDao()

        val oldSentId = outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-old-sent",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp10.000",
                bigText = null,
                postedAtEpochMs = now - 40L * dayMs,
                zoneId = "Asia/Jakarta",
            ),
        )
        outbox.markSent(listOf(oldSentId), now - 35L * dayMs)
        outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-pending",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp25.000",
                bigText = null,
                postedAtEpochMs = now - 1_000L,
                zoneId = "Asia/Jakarta",
            ),
        )

        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(401))
        val api = ApiFactory.create(server.url("/").toString(), "t0k")

        val retryResult = SyncWorker.executeSync(outbox, notes, nowMs = { now }) { api }
        val failureResult = SyncWorker.executeSync(outbox, notes, nowMs = { now }) { api }

        assertEquals(ListenableWorker.Result.retry(), retryResult)
        assertEquals(ListenableWorker.Result.failure(), failureResult)
        assertEquals(
            setOf("k-old-sent", "k-pending"),
            outbox.allForExport().map { it.key }.toSet(),
        )
    }

    @Test
    fun executeSyncPrunesOldSentOutboxWhenOutboxSucceededAndPendingNoteRetries() = runTest {
        val dayMs = 24L * 60 * 60 * 1000L
        val now = System.currentTimeMillis()
        val outbox = db.outboxDao()
        val notes = db.pendingNoteDao()

        val oldSentId = outbox.insertIgnore(
            RawNotificationEntity(
                key = "k-old-sent",
                pkg = "id.dana",
                title = "Pembayaran",
                text = "Rp10.000",
                bigText = null,
                postedAtEpochMs = now - 40L * dayMs,
                zoneId = "Asia/Jakarta",
            ),
        )
        outbox.markSent(listOf(oldSentId), now - 35L * dayMs)
        notes.upsert(
            PendingNoteEntity(
                pkg = "id.dana",
                key = "k-retrying-note",
                postedAtEpochMs = now - 1_000L,
                zoneId = "Asia/Jakarta",
                userNote = "parkir",
                createdAtEpochMs = now - 500L,
            ),
        )

        server.enqueue(MockResponse().setResponseCode(404))
        val api = ApiFactory.create(server.url("/").toString(), "t0k")

        val result = SyncWorker.executeSync(outbox, notes, nowMs = { now }) { api }

        assertEquals(ListenableWorker.Result.retry(), result)
        assertTrue(outbox.allForExport().isEmpty())
    }
}
